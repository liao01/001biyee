package com.jiawa.lyw.mapper;

import com.jiawa.lyw.resp.CommentResp;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface CommentMapperCust {
    record LockedComment(Long id, Long postId, Long userId, String content, long moderationVersion) { }

    @Select("SELECT id, post_id AS postId, user_id AS userId, content, moderation_version AS moderationVersion FROM comment WHERE id = #{id} FOR UPDATE")
    LockedComment lockComment(@Param("id") Long id);

    @Select("SELECT status FROM post WHERE id = #{postId} FOR UPDATE")
    String lockPostStatus(@Param("postId") Long postId);

    @Update("UPDATE comment SET content = #{content}, moderation_version = moderation_version + 1, create_time = CURRENT_TIMESTAMP WHERE id = #{id} AND user_id = #{author} AND moderation_version = #{version}")
    int updateReviewed(@Param("id") Long id, @Param("author") long author, @Param("version") long version, @Param("content") String content);
    List<CommentResp> findCommentByPostId(@Param("postId") Long postId);

    CommentResp findCommentById(@Param("id") Long id);
}
