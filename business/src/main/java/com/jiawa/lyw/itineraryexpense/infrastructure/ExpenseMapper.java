package com.jiawa.lyw.itineraryexpense.infrastructure;

import com.jiawa.lyw.itineraryexpense.application.ExpenseRepository.StoredCommand;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Category;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Entry;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.ExpenseType;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Visibility;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Mapper
public interface ExpenseMapper {
    String ENTRY_FIELDS = """
            e.id, e.itinerary_id, e.replaces_expense_id, e.expense_type, e.category,
            e.visibility, e.description, e.amount, e.currency, e.paid_by_member_id, e.created_at
            """;

    @Select("SELECT " + ENTRY_FIELDS + """
            FROM itinerary_expense e
            WHERE e.itinerary_id = #{itineraryId}
              AND (e.paid_by_member_id = #{actor}
                   OR (e.visibility = 'SHARED' AND EXISTS (
                       SELECT 1 FROM itinerary_expense_share participant
                       WHERE participant.expense_id = e.id AND participant.member_id = #{actor}
                   )))
              AND NOT EXISTS (SELECT 1 FROM itinerary_expense correction WHERE correction.replaces_expense_id = e.id)
            ORDER BY e.created_at DESC, e.id DESC
            """)
    List<EntryRow> visibleActive(@Param("itineraryId") long itineraryId, @Param("actor") long actor);

    @Select("SELECT " + ENTRY_FIELDS + """
            FROM itinerary_expense e
            WHERE e.itinerary_id = #{itineraryId} AND e.paid_by_member_id = #{actor}
            """)
    List<EntryRow> payerHistory(@Param("itineraryId") long itineraryId, @Param("actor") long actor);

    @Select("SELECT " + ENTRY_FIELDS + """
            FROM itinerary_expense e WHERE e.itinerary_id = #{itineraryId} AND e.id = #{id}
            """)
    EntryRow byId(@Param("itineraryId") long itineraryId, @Param("id") long id);

    @Select("""
            <script>
            SELECT expense_id, member_id, share_amount FROM itinerary_expense_share
            WHERE expense_id IN
              <foreach collection="expenseIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY expense_id, member_id
            </script>
            """)
    List<ShareRow> shares(@Param("expenseIds") List<Long> expenseIds);

    @Select("""
            SELECT itinerary_id, actor_member_id, operation, request_hash, result_expense_id
            FROM itinerary_expense_command WHERE command_id = #{commandId}
            """)
    StoredCommand byCommand(@Param("commandId") String commandId);

    @Insert("""
            INSERT INTO itinerary_expense_command
              (command_id, itinerary_id, actor_member_id, operation, request_hash, created_at)
            VALUES (#{commandId}, #{itineraryId}, #{actor}, #{operation}, #{hash}, #{now})
            """)
    void reserve(@Param("commandId") String commandId, @Param("itineraryId") long itineraryId,
                 @Param("actor") long actor, @Param("operation") String operation,
                 @Param("hash") String hash, @Param("now") Instant now);

    @Insert("""
            INSERT INTO itinerary_expense
              (id, itinerary_id, replaces_expense_id, expense_type, category, visibility, description,
               amount, currency, paid_by_member_id, created_at)
            VALUES (#{id}, #{itineraryId}, #{replacesExpenseId}, #{type}, #{category}, #{visibility},
                    #{description}, #{amount}, #{currency}, #{paidByMemberId}, #{createdAt})
            """)
    void insert(Entry entry);

    @Insert("""
            <script>
            INSERT INTO itinerary_expense_share (expense_id, member_id, share_amount) VALUES
            <foreach collection="shares" item="share" separator=",">
              (#{id}, #{share.memberId}, #{share.amount})
            </foreach>
            </script>
            """)
    void insertShares(@Param("id") long expenseId,
                      @Param("shares") List<com.jiawa.lyw.itineraryexpense.domain.ExpenseModels.Share> shares);

    @Select("SELECT EXISTS (SELECT 1 FROM itinerary_expense WHERE replaces_expense_id = #{expenseId})")
    boolean isCorrected(@Param("expenseId") long expenseId);

    @Update("UPDATE itinerary_expense_command SET result_expense_id = #{expenseId} WHERE command_id = #{commandId}")
    void complete(@Param("commandId") String commandId, @Param("expenseId") long expenseId);

    record EntryRow(long id, long itineraryId, Long replacesExpenseId, ExpenseType expenseType, Category category,
                    Visibility visibility, String description, BigDecimal amount, String currency,
                    long paidByMemberId, Instant createdAt) {
    }

    record ShareRow(long expenseId, long memberId, BigDecimal shareAmount) {
    }
}
