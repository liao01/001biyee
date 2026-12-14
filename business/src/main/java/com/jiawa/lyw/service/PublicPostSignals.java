package com.jiawa.lyw.service;

import com.jiawa.lyw.recommendation.application.CommunityPostSignals;
import com.jiawa.lyw.enums.UserActionTypeEnum;
import com.jiawa.lyw.enums.PostStatusEnum;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Community-owned, thresholded aggregates. Individual identities never leave this boundary. */
@Service
public final class PublicPostSignals implements CommunityPostSignals {
    private final JdbcTemplate jdbc;
    public PublicPostSignals(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public List<CategoryActivity> viewed(long memberId, Instant after, Instant through) {
        return jdbc.query("""
                SELECT p.category_code, MAX(v.view_time) AS last_action
                FROM post_view v JOIN post p ON p.id = v.post_id
                WHERE v.user_id = ? AND p.status = ? AND p.category_code IS NOT NULL
                  AND v.view_time > ? AND v.view_time <= ?
                GROUP BY p.category_code ORDER BY last_action DESC, p.category_code LIMIT 100
                """, (row, i) -> new CategoryActivity(row.getString(1), row.getTimestamp(2).toInstant()),
                memberId, PostStatusEnum.OPEN.getCode(), Timestamp.from(after), Timestamp.from(through));
    }

    @Override
    public List<CategoryActivity> interacted(long memberId, Interaction interaction, Instant after, Instant through) {
        var action = interaction == Interaction.LIKE ? UserActionTypeEnum.LIKE : UserActionTypeEnum.FAVORITE;
        return jdbc.query("""
                SELECT p.category_code, MAX(a.create_time) AS last_action
                FROM user_action a JOIN post p ON p.id = a.post_id
                WHERE a.user_id = ? AND a.action_type = ? AND p.status = ? AND p.category_code IS NOT NULL
                  AND a.create_time > ? AND a.create_time <= ?
                GROUP BY p.category_code ORDER BY last_action DESC, p.category_code LIMIT 100
                """, (row, i) -> new CategoryActivity(row.getString(1), row.getTimestamp(2).toInstant()),
                memberId, action.getCode(), PostStatusEnum.OPEN.getCode(), Timestamp.from(after), Timestamp.from(through));
    }

    @Override
    public Map<Long, Integer> popularity(List<Long> publicPostIds) {
        if (publicPostIds.isEmpty()) return Map.of();
        if (publicPostIds.size() > 100 || publicPostIds.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Invalid public post identities");
        String marks = String.join(",", Collections.nCopies(publicPostIds.size(), "?"));
        var result = new HashMap<Long, Integer>();
        var args = new ArrayList<Object>(publicPostIds);
        args.add(UserActionTypeEnum.LIKE.getCode()); args.add(UserActionTypeEnum.FAVORITE.getCode());
        jdbc.query("SELECT post_id, COUNT(DISTINCT user_id) AS actors FROM user_action WHERE post_id IN ("
                + marks + ") AND action_type IN (?,?) GROUP BY post_id HAVING COUNT(DISTINCT user_id) >= 5",
                (org.springframework.jdbc.core.RowCallbackHandler) row ->
                        result.put(row.getLong("post_id"), (int) Math.min(100, row.getLong("actors") * 5)),
                args.toArray());
        return Map.copyOf(result);
    }
}
