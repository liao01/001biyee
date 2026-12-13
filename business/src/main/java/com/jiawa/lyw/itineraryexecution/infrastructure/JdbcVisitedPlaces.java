package com.jiawa.lyw.itineraryexecution.infrastructure;

import com.jiawa.lyw.itineraryexecution.application.VisitedPlaces;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public final class JdbcVisitedPlaces implements VisitedPlaces {
    private final JdbcTemplate jdbc;

    public JdbcVisitedPlaces(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public List<Place> recent(long memberId, Instant after, Instant through) {
        if (memberId <= 0 || !through.isAfter(after)) throw new IllegalArgumentException("到访查询无效");
        return jdbc.query("""
                SELECT place_name COLLATE utf8mb4_bin AS name, MAX(visited_at) AS last_visit
                FROM itinerary_execution_record
                WHERE actor_member_id = ? AND visited_at > ? AND visited_at <= ?
                GROUP BY name ORDER BY last_visit DESC, name LIMIT 100
                """, (row, i) -> new Place(row.getString("name"), row.getTimestamp("last_visit").toInstant()),
                memberId, Timestamp.from(after), Timestamp.from(through));
    }
}
