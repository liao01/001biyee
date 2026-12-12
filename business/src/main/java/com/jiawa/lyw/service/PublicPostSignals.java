package com.jiawa.lyw.service;

import com.jiawa.lyw.enums.UserActionTypeEnum;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Community-owned, thresholded aggregates. Individual identities never leave this boundary. */
@Service
public final class PublicPostSignals {
    private final JdbcTemplate jdbc;
    public PublicPostSignals(JdbcTemplate jdbc) { this.jdbc = jdbc; }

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
