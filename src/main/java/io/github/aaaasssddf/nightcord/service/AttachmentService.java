package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;
import io.github.aaaasssddf.nightcord.repository.AttachmentRepository;
import io.github.aaaasssddf.nightcord.repository.CommentWriteLock;
import io.github.aaaasssddf.nightcord.storage.AttachmentStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AttachmentService implements AttachmentMetadata {
    private static final Logger LOG = LoggerFactory.getLogger(AttachmentService.class);
    private static final int PROBE_SIZE = 65536;
    private final AttachmentRepository repository;
    private final CommentWriteLock commentLock;
    private final AttachmentStorage storage;
    private final UploadTokenVerifier authorization;
    private final CommentVisibility comments;
    private final long maxBytes;
    private final int maxPerComment;

    AttachmentService(AttachmentRepository repository, CommentWriteLock commentLock, AttachmentStorage storage,
                      UploadTokenVerifier authorization, CommentVisibility comments,
                      @Value("${nightcord.storage.max-bytes:20971520}") long maxBytes,
                      @Value("${nightcord.storage.max-per-comment:5}") int maxPerComment) {
        if (maxBytes < 1 || maxPerComment < 1) throw new IllegalArgumentException("Invalid attachment limits");
        this.repository = repository;
        this.commentLock = commentLock;
        this.storage = storage;
        this.authorization = authorization;
        this.comments = comments;
        this.maxBytes = maxBytes;
        this.maxPerComment = maxPerComment;
    }

    @Override
    public Map<String, List<AttachmentInfo>> metadata(Collection<String> commentIds) {
        var ids = commentIds.stream().distinct().toList();
        var result = new HashMap<String, List<AttachmentInfo>>();
        for (int i = 0; i < ids.size(); i += 500) {
            var batch = ids.subList(i, Math.min(i + 500, ids.size()));
            for (var item : repository.forComments(batch)) {
                result.computeIfAbsent(item.commentId(), key -> new ArrayList<>()).add(item);
            }
        }
        return result;
    }

    @Transactional(rollbackFor = IOException.class)
    public AttachmentInfo upload(String commentId, MultipartFile file, String token, boolean admin) throws IOException {
        if (!admin && (token == null || token.isBlank())) throw forbidden();
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty file");
        if (file.getSize() > maxBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "File exceeds the attachment limit");
        }
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank() || name.length() > 255 || name.matches("(?s).*[/\\\\:<>\\\"|?*\\p{Cntrl}].*")
                || name.equals(".") || name.equals("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid attachment name");
        }

        // 先锁定评论行，再读取上传令牌或统计附件数量，避免上传和审核并发修改同一条评论。
        boolean found = commentLock.lockComment(commentId);
        if (!admin && (!found || !authorization.matches(commentId, token))) throw forbidden();
        if (!found) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found");
        if (repository.count(commentId) >= maxPerComment) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Too many attachments for this comment");
        }

        UUID id = UUID.randomUUID();
        try (var input = new BufferedInputStream(file.getInputStream(), PROBE_SIZE)) {
            input.mark(PROBE_SIZE);
            var media = AttachmentMedia.detect(input.readNBytes(PROBE_SIZE), file.getSize());
            if (!storage.supportedTypes().contains(media.type())) {
                throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                        "Attachment type not supported by the configured storage");
            }
            input.reset();
            var info = new AttachmentInfo(id.toString(), commentId, name, media.mediaType(), file.getSize(),
                    System.currentTimeMillis());
            storage.save(id, input, file.getSize());
            deleteOnCompletion(id, TransactionSynchronization.STATUS_ROLLED_BACK);
            repository.insert(info);
            return info;
        }
    }

    @Transactional(readOnly = true)
    public Download download(UUID id, boolean admin) throws IOException {
        var info = repository.find(id.toString()).orElseThrow(AttachmentService::notFound);
        if (!admin && !comments.isVisible(info.commentId())) throw notFound();
        try {
            return new Download(info, storage.open(id));
        } catch (NoSuchFileException missing) {
            throw notFound();
        }
    }

    @Transactional
    public void delete(UUID id) {
        var info = repository.find(id.toString()).orElseThrow(AttachmentService::notFound);
        if (!commentLock.lockComment(info.commentId()) || !repository.delete(id.toString())) throw notFound();
        deleteOnCompletion(id, TransactionSynchronization.STATUS_COMMITTED);
    }

    private void deleteOnCompletion(UUID id, int outcome) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != outcome) return;
                try {
                    storage.delete(id);
                } catch (IOException error) {
                    LOG.error("Cannot remove attachment {} from storage", id, error);
                }
            }
        });
    }

    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid or expired upload token");
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Attachment not found");
    }

    public record Download(AttachmentInfo info, Resource content) {}
}
