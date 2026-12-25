package io.github.aaaasssddf.nightcord.mapper;

import io.github.aaaasssddf.nightcord.repository.CommentWriteLock;
import io.github.aaaasssddf.nightcord.repository.UploadTokenRepository;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Optional;

/** 两个操作都依赖评论版本，调用方各自只持有所需的仓储接口。 */
@Mapper
public interface CommentUploadMapper extends UploadTokenRepository, CommentWriteLock {
    @Override
    @Update("""
            UPDATE comments SET upload_token_hash = #{tokenHash}
            WHERE id = #{commentId} AND status = 'PENDING' AND version = 0 AND upload_token_hash IS NULL
            """)
    boolean storeUploadHashIfPending(@Param("commentId") String commentId, @Param("tokenHash") String tokenHash);

    @Override
    @Select("""
            SELECT upload_token_hash FROM comments
            WHERE id = #{commentId} AND status = 'PENDING' AND created_at >= #{earliestCreation}
              AND upload_token_hash IS NOT NULL
            """)
    Optional<String> findPendingUploadHash(@Param("commentId") String commentId,
                                           @Param("earliestCreation") long earliestCreation);

    @Override
    @Update("UPDATE comments SET version = version + 1 WHERE id = #{commentId}")
    boolean lockComment(@Param("commentId") String commentId);
}
