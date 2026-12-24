package com.nightcord.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.nightcord.dto.CommentLineage;
import com.nightcord.dto.CommentTotals;
import com.nightcord.dto.CommentView;
import com.nightcord.dto.CommentWindow;
import com.nightcord.dto.PageCount;
import com.nightcord.entity.CommentEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CommentMapper extends BaseMapper<CommentEntity> {
    @Insert("INSERT INTO comment_numbers(comment_id) VALUES(#{id})")
    void allocateNumber(String id);

    @Select("SELECT comment_id FROM comment_numbers WHERE public_id = #{number}")
    String resolveNumber(long number);

    @Update("""
            UPDATE comments
            SET status = #{status}, pinned = #{pinned}, updated_at = #{updatedAt},
                version = version + 1, upload_token_hash = NULL
            WHERE id = #{id} AND version = #{version}
            """)
    int updateModeration(CommentEntity comment);

    List<CommentEntity> findForModeration(String status, String siteKey, String articleId, long offset, int limit);

    List<CommentEntity> findVisible(String pageId);

    CommentLineage lineage(String id);

    CommentTotals countVisible(String pageId);

    CommentView findView(String id);

    CommentView findApprovedByNumber(long number);

    List<CommentView> findWindow(String pageId, CommentWindow window, int take);

    List<CommentView> findCursorWindow(String pageId, CommentWindow window, int take);

    List<CommentView> findReplies(String pageId, List<String> roots);

    List<PageCount> countByArticle(String siteKey, List<String> keys);
}
