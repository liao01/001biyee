package com.jiawa.lyw.mapper;

import com.jiawa.lyw.resp.PostResp;
import com.jiawa.lyw.resp.PostUserResp;
import com.jiawa.lyw.resp.StatisticDateResp;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface PostMapperCust {
    @Select("""
            <script>
            SELECT id FROM post WHERE status = #{status} AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            <if test="keyword != ''">
              AND (LOCATE(LOWER(#{keyword}), LOWER(title)) &gt; 0
                OR LOCATE(LOWER(#{keyword}), LOWER(content)) &gt; 0)
            </if>
            ORDER BY id
            </script>
            """)
    List<Long> matchingPublicIds(@Param("ids") List<Long> ids, @Param("keyword") String keyword,
                                 @Param("status") String status);

    @Select("SELECT COUNT(*) FROM post_image i JOIN post p ON p.id = i.post_id WHERE BINARY i.image_url = BINARY #{url} AND BINARY p.status = BINARY #{status}")
    long countPublicImage(@Param("url") String url, @Param("status") String status);
    List<PostResp> findAll(@Param("view") String view, @Param("categoryCode") String categoryCode);
    PostResp findPublicDetailById(@Param("postId") Long postId);
    List<PostResp> searchPostsByKeyword(@Param("keyword") String keyword);
    List<PostUserResp> selectPostDetailsByUserId(@Param("userId") Long userId);
    List<PostResp> UserPostQuery(@Param("userId") Long userId);
    List<PostResp> listFavoritePostsByUserId(@Param("userId") Long userId);
    List<StatisticDateResp> selectDailyPostCountLast30Days();
    @Update("UPDATE post SET status = #{status} WHERE id = #{postId} AND user_id = #{userId}")
    int updateStatusForAuthor(@Param("postId") Long postId, @Param("userId") Long userId, @Param("status") String status);
    @Update("UPDATE post SET status = #{status} WHERE id = #{postId} AND user_id = #{userId} "
            + "AND status IN (#{open}, #{privateStatus}) AND BINARY title = BINARY #{title} AND BINARY content = BINARY #{content}")
    int moderateExactPost(@Param("postId") Long postId, @Param("userId") Long userId, @Param("status") String status,
                          @Param("open") String open, @Param("privateStatus") String privateStatus,
                          @Param("title") String title, @Param("content") String content);
    @Update("UPDATE post SET status = #{open} WHERE id = #{postId} AND user_id = #{userId} "
            + "AND BINARY status = BINARY #{privateStatus} AND BINARY title = BINARY #{title} "
            + "AND BINARY content = BINARY #{content} AND BINARY category_code = BINARY #{category}")
    int restoreExactTravelogue(@Param("postId") Long postId, @Param("userId") Long userId,
            @Param("title") String title, @Param("content") String content, @Param("category") String category,
            @Param("open") String open, @Param("privateStatus") String privateStatus);
    @Update("UPDATE post SET status = #{status} WHERE id = #{postId}")
    int updateStatus(@Param("postId") Long postId, @Param("status") String status);
    List<PostUserResp> searchPublicPostsForAdmin(@Param("keyword") String keyword, @Param("categoryCode") String categoryCode);
}
