package com.jiawa.lyw.recommendation.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.recommendation.application.PreferenceRepository;
import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcPreferenceRepository implements PreferenceRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcPreferenceRepository(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    @Override
    public Optional<TravelPreferences> find(long memberId) {
        return jdbc.query("SELECT preference_json FROM travel_preference WHERE member_id = ?",
                (row, index) -> decode(row.getString(1)), memberId).stream().findFirst();
    }

    @Override
    public void save(long memberId, TravelPreferences preferences) {
        try {
            jdbc.update("INSERT INTO travel_preference (member_id, preference_json) VALUES (?, ?) "
                    + "ON DUPLICATE KEY UPDATE preference_json = VALUES(preference_json)",
                    memberId, json.writeValueAsString(preferences));
        } catch (JsonProcessingException error) { throw new IllegalArgumentException("无法保存偏好", error); }
    }

    private TravelPreferences decode(String value) {
        try { return json.readValue(value, TravelPreferences.class); }
        catch (JsonProcessingException error) { throw new IllegalStateException("偏好数据无效", error); }
    }
}
