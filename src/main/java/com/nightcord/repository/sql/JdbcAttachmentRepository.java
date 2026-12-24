package com.nightcord.repository.sql;

import com.nightcord.dto.AttachmentInfo;
import com.nightcord.repository.AttachmentRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
class JdbcAttachmentRepository implements AttachmentRepository {
    private static final RowMapper<AttachmentInfo> ROW = (rs, index) -> new AttachmentInfo(
            rs.getString("id"), rs.getString("comment_id"), rs.getString("original_name"),
            rs.getString("media_type"), rs.getLong("byte_size"), rs.getLong("created_at"));
    private final NamedParameterJdbcTemplate jdbc;

    JdbcAttachmentRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean storeUploadHashIfPending(String commentId, String tokenHash) {
        return jdbc.update("""
                UPDATE comments SET upload_token_hash = :hash
                WHERE id = :id AND status = 'PENDING' AND version = 0 AND upload_token_hash IS NULL
                """, Map.of("hash", tokenHash, "id", commentId)) == 1;
    }

    @Override
    public Optional<String> findPendingUploadHash(String commentId, long earliestCreation) {
        return jdbc.query("""
                SELECT upload_token_hash FROM comments
                WHERE id = :id AND status = 'PENDING' AND created_at >= :earliest
                  AND upload_token_hash IS NOT NULL
                """, Map.of("id", commentId, "earliest", earliestCreation),
                (rs, row) -> rs.getString("upload_token_hash")).stream().findFirst();
    }

    @Override
    public boolean lockComment(String commentId) {
        return jdbc.update("UPDATE comments SET version = version + 1 WHERE id = :id",
                Map.of("id", commentId)) == 1;
    }

    @Override
    public long count(String commentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM attachments WHERE comment_id = :id",
                Map.of("id", commentId), Long.class);
    }

    @Override
    public void insert(AttachmentInfo info) {
        jdbc.update("""
                INSERT INTO attachments (id, comment_id, original_name, media_type, byte_size, created_at)
                VALUES (:id, :comment, :name, :type, :size, :created)
                """, Map.of("id", info.id(), "comment", info.commentId(), "name", info.originalName(),
                "type", info.mediaType(), "size", info.byteSize(), "created", info.createdAt()));
    }

    @Override
    public Optional<AttachmentInfo> find(String id) {
        return jdbc.query("SELECT * FROM attachments WHERE id = :id", Map.of("id", id), ROW)
                .stream().findFirst();
    }

    @Override
    public List<AttachmentInfo> forComments(Collection<String> ids) {
        return jdbc.query("""
                SELECT * FROM attachments WHERE comment_id IN (:ids)
                ORDER BY comment_id, created_at, id
                """, Map.of("ids", ids), ROW);
    }

    @Override
    public boolean delete(String id) {
        return jdbc.update("DELETE FROM attachments WHERE id = :id", Map.of("id", id)) == 1;
    }
}
