package io.github.aaaasssddf.nightcord.storage;

import io.github.aaaasssddf.nightcord.entity.AttachmentType;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.util.Set;
import java.util.UUID;

/** 附件内容的读写端口。元数据、可见性和事务补偿由附件服务负责。 */
public interface AttachmentStorage {
    /**
     * 声明可接收的新附件类别。默认兼容原有三类媒体，空集表示停止接收上传。
     * 该声明只能收窄业务层允许的范围，不限制已有附件的读取和删除。
     */
    default Set<AttachmentType> supportedTypes() {
        return Set.of(AttachmentType.IMAGE, AttachmentType.AUDIO, AttachmentType.VIDEO);
    }

    /** 按 UUID 独占创建文件，核对实际字节数。失败时只清理本次写入，输入流由调用方关闭。 */
    void save(UUID id, InputStream data, long size) throws IOException;

    /**
     * 返回可重复开流且能报告长度的资源，供下载及范围请求使用。
     * @throws NoSuchFileException 对象缺失时在本方法中抛出，以便服务返回 404
     */
    Resource open(UUID id) throws IOException;

    /** 事务完成后调用。重复删除已不存在的对象应成功，其他存储故障通过 IOException 报告。 */
    void delete(UUID id) throws IOException;
}
