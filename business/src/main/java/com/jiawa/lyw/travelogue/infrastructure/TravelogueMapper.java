package com.jiawa.lyw.travelogue.infrastructure;

import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface TravelogueMapper {
    @Select("""
            SELECT id, itinerary_id, author_id, title, content, run_id, model_name, version, post_id
            FROM itinerary_travelogue_draft WHERE id = #{id} FOR UPDATE
            """)
    TravelogueDraft find(@Param("id") long id);

    @Select("""
            SELECT id, itinerary_id, author_id, title, content, run_id, model_name, version, post_id
            FROM itinerary_travelogue_draft WHERE itinerary_id = #{itinerary} AND author_id = #{actor}
            ORDER BY id DESC
            """)
    List<TravelogueDraft> list(@Param("actor") long actor, @Param("itinerary") long itinerary);

    @Select("""
            SELECT command_id, actor_member_id, itinerary_id, operation, request_hash, draft_id, post_id
            FROM itinerary_travelogue_command WHERE command_id = #{id}
            """)
    CommandRow command(@Param("id") String id);

    @Insert("""
            INSERT INTO itinerary_travelogue_command
              (command_id, actor_member_id, itinerary_id, operation, request_hash)
            VALUES (#{id}, #{actor}, #{itinerary}, #{operation}, #{hash})
            """)
    void reserve(@Param("id") String id, @Param("actor") long actor, @Param("itinerary") long itinerary,
                 @Param("operation") String operation, @Param("hash") String hash);

    @Update("""
            UPDATE itinerary_travelogue_command SET draft_id = #{draft}, post_id = #{post}
            WHERE command_id = #{id} AND draft_id IS NULL
            """)
    int complete(@Param("id") String id, @Param("draft") long draftId, @Param("post") Long postId);

    @Insert("""
            INSERT INTO itinerary_travelogue_draft
              (id, itinerary_id, author_id, title, content, run_id, model_name, version, post_id)
            VALUES (#{id}, #{itineraryId}, #{authorId}, #{title}, #{content}, #{runId}, #{modelName}, #{version}, #{postId})
            """)
    void insert(TravelogueDraft draft);

    @Update("""
            UPDATE itinerary_travelogue_draft SET title = #{title}, content = #{content},
              version = #{version}, post_id = #{postId}
            WHERE id = #{id} AND version = #{previousVersion} AND post_id IS NULL
            """)
    int replace(@Param("id") long id, @Param("title") String title, @Param("content") String content,
                @Param("version") long version, @Param("previousVersion") long previousVersion,
                @Param("postId") Long postId);

    @Insert("""
            INSERT INTO itinerary_travelogue_source (draft_id, visit_id, public_description)
            VALUES (#{draftId}, #{visitId}, #{description})
            """)
    void insertSource(@Param("draftId") long draftId, @Param("visitId") long visitId,
                      @Param("description") String description);

    record CommandRow(String commandId, long actorMemberId, long itineraryId, String operation,
                      String requestHash, Long draftId, Long postId) { }
}
