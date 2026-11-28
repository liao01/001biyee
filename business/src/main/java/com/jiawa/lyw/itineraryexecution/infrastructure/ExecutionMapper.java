package com.jiawa.lyw.itineraryexecution.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

@Mapper
public interface ExecutionMapper {
    @Select("""
            SELECT id, itinerary_id, actor_member_id, command_id, request_hash, planned_item_id,
                   place_name, experience, visited_at, expense_id
            FROM itinerary_execution_record WHERE command_id = #{commandId}
            """)
    Row byCommand(@Param("commandId") String commandId);

    @Select("""
            SELECT id, itinerary_id, actor_member_id, command_id, request_hash, planned_item_id,
                   place_name, experience, visited_at, expense_id
            FROM itinerary_execution_record WHERE itinerary_id = #{itineraryId}
            ORDER BY visited_at, id
            """)
    List<Row> byItinerary(@Param("itineraryId") long itineraryId);

    @Insert("""
            INSERT INTO itinerary_execution_record
            (id, itinerary_id, actor_member_id, command_id, request_hash, planned_item_id,
             place_name, experience, visited_at, expense_id)
            VALUES (#{id}, #{itineraryId}, #{actorMemberId}, #{commandId}, #{requestHash}, #{plannedItemId},
                    #{placeName}, #{experience}, #{visitedAt}, #{expenseId})
            """)
    void insert(Row row);

    record Row(long id, long itineraryId, long actorMemberId, String commandId, String requestHash,
               Long plannedItemId, String placeName, String experience, Instant visitedAt, Long expenseId) {
    }
}
