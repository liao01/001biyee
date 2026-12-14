package com.jiawa.lyw.service;

import com.jiawa.lyw.recommendation.application.RecommendablePosts;
import com.jiawa.lyw.enums.PostStatusEnum;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Community-owned public projection bounded to the text used by recommendation. */
@Service
public class PublicRecommendationPostLookup implements RecommendablePosts {
    private final JdbcTemplate jdbc;
    public PublicRecommendationPostLookup(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public List<RecommendablePost> find(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        if (ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new IllegalArgumentException("Invalid public post identities");
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        var args = new ArrayList<Object>(); args.add(PostStatusEnum.OPEN.getCode()); args.addAll(ids);
        return jdbc.query("SELECT id, title, LEFT(content, 2000) AS content, category_code FROM post "
                        + "WHERE status = ? AND id IN (" + marks + ")",
                (row, index) -> new RecommendablePost(row.getLong("id"), row.getString("title"),
                        row.getString("content"), row.getString("category_code")), args.toArray());
    }
}
