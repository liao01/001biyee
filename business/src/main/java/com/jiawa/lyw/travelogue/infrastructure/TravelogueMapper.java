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
    @Select("SELECT command_id FROM itinerary_travelogue_command WHERE post_id=#{id} AND operation='publish'")
    String publicationCommand(@Param("id") long postId);
    @Select("""
            SELECT post_id FROM itinerary_travelogue_draft
            WHERE post_id IS NOT NULL AND post_id > #{after} ORDER BY post_id LIMIT #{limit}
            """)
    List<Long> publishedPostIdsAfter(@Param("after") long after, @Param("limit") int limit);

    @Select({"<script>SELECT post_id FROM itinerary_travelogue_draft WHERE post_id IN ",
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>"})
    List<Long> linkedPostIds(@Param("ids") List<Long> ids);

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
            SELECT command_id, actor_member_id, itinerary_id, operation, request_hash, draft_id, post_id, lease_token, lease_until, result_title, result_content, result_version
            FROM itinerary_travelogue_command WHERE command_id = #{id}
            """)
    CommandRow command(@Param("id") String id);

    @Select("SELECT COUNT(*) FROM itinerary_travelogue_command WHERE command_id=#{id} AND lease_until > CURRENT_TIMESTAMP(3)")
    int leaseActive(@Param("id") String id);

    @Select("""
            SELECT command_id, actor_member_id, itinerary_id, operation, request_hash, draft_id, post_id, lease_token, lease_until, result_title, result_content, result_version
            FROM itinerary_travelogue_command WHERE command_id = #{id} FOR UPDATE
            """)
    CommandRow lockCommand(@Param("id") String id);

    @Insert("""
            INSERT INTO itinerary_travelogue_command (command_id,actor_member_id,itinerary_id,operation,request_hash,lease_token,lease_until)
            VALUES (#{id},#{actor},#{itinerary},'generate',#{hash},#{token},DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL 300 SECOND))
            """)
    void reserveGeneration(@Param("id") String id, @Param("actor") long actor, @Param("itinerary") long itinerary,
                           @Param("hash") String hash, @Param("token") String token);

    @Update("""
            UPDATE itinerary_travelogue_command SET lease_token=#{token}, lease_until=DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL 300 SECOND)
            WHERE command_id=#{id} AND draft_id IS NULL AND lease_until <= CURRENT_TIMESTAMP(3)
            """)
    int reclaim(@Param("id") String id, @Param("token") String token);

    @Update("""
            UPDATE itinerary_travelogue_command SET lease_until=CURRENT_TIMESTAMP(3)
            WHERE command_id=#{id} AND draft_id IS NULL AND lease_token=#{token}
            """)
    int release(@Param("id") String id, @Param("token") String token);

    @Update("""
            UPDATE itinerary_travelogue_command SET draft_id=#{draft}, lease_token=NULL, lease_until=NULL
            WHERE command_id=#{id} AND draft_id IS NULL AND lease_token=#{token} AND lease_until > CURRENT_TIMESTAMP(3)
            """)
    int finishGeneration(@Param("id") String id, @Param("draft") long draft, @Param("token") String token);

    @Update("""
            UPDATE itinerary_travelogue_command SET draft_id=#{draft},result_title=#{title},result_content=#{content},result_version=#{version}
            WHERE command_id=#{id} AND draft_id IS NULL
            """)
    int finishEdit(@Param("id") String id, @Param("draft") long draft, @Param("title") String title,
                   @Param("content") String content, @Param("version") long version);

    @Insert("""
            INSERT INTO itinerary_travelogue_command(command_id,actor_member_id,itinerary_id,operation,request_hash)
            VALUES(#{id},#{actor},#{itinerary},'cancel',REPEAT('0',64))
            """)
    void insertCancellation(@Param("id") String id, @Param("actor") long actor, @Param("itinerary") long itinerary);

    @Update("""
            UPDATE itinerary_travelogue_command SET operation='cancel',lease_token=NULL,lease_until=NULL
            WHERE command_id=#{id} AND draft_id IS NULL AND (lease_until IS NULL OR lease_until <= CURRENT_TIMESTAMP(3))
            """)
    int cancelExpired(@Param("id") String id);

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
                      String requestHash, Long draftId, Long postId, String leaseToken, java.time.LocalDateTime leaseUntil, String resultTitle, String resultContent, Long resultVersion) { }
}
