package com.jiawa.lyw.moderation.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationVisibility;
import com.jiawa.lyw.moderation.application.ReportSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** The stored JSON is the immutable publication candidate, never a public read model. */
public final class ModerationStore implements ModerationSubmissionService.Repository, ModerationReviewService.Repository {
    private static final String FIELDS = "id,author_member_id,kind,target_ref,source_version,candidate_json,risk,risk_reason,risk_evidence,state,created_at";
    private record Snapshot(String title, String content, String payload) { }

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ModerationStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.json = Objects.requireNonNull(json);
    }

    @Override
    public Optional<ModerationSubmissionService.Submission> find(UUID id) {
        return one("SELECT " + FIELDS + " FROM content_moderation_case WHERE id = ?", id);
    }

    @Override
    public Optional<ModerationReviewService.Case> lock(UUID id) {
        return one("SELECT " + FIELDS + " FROM content_moderation_case WHERE id = ? FOR UPDATE", id)
                .map(ModerationSubmissionService.Submission::reviewCase);
    }

    private Optional<ModerationSubmissionService.Submission> one(String sql, UUID id) {
        if (id == null) return Optional.empty();
        return jdbc.query(sql, (rs, row) -> read(rs), id.toString()).stream().findFirst();
    }

    public <T> List<T> pending(int limit, Function<ModerationSubmissionService.Submission, T> projection) {
        return byState(ModerationReviewService.State.PENDING, limit, projection);
    }

    public <T> List<T> byState(ModerationReviewService.State state, int limit, Function<ModerationSubmissionService.Submission, T> projection) {
        return page(state, limit, null, projection).items();
    }

    public record Page<T>(List<T> items, String nextCursor) { }
    private record Cursor(ModerationReviewService.State state, java.time.Instant createdAt, UUID id) { }

    public <T> Page<T> page(ModerationReviewService.State state, int limit, String cursor, Function<ModerationSubmissionService.Submission, T> projection) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("审核列表数量无效");
        Objects.requireNonNull(state);
        Objects.requireNonNull(projection);
        Cursor after = parseCursor(state, cursor);
        List<T> result = new ArrayList<>();
        List<Cursor> positions = new ArrayList<>();
        jdbc.query(connection -> {
            PreparedStatement statement = connection.prepareStatement("SELECT " + FIELDS
                    + " FROM content_moderation_case WHERE state = ?"
                    + " AND JSON_UNQUOTE(JSON_EXTRACT(candidate_json,'$.payload')) NOT LIKE ?"
                    + (after == null ? "" : " AND (created_at > ? OR (created_at = ? AND id > ?))")
                    + " ORDER BY created_at,id LIMIT ?",
                    ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
            // MySQL Connector/J streams rows with this value instead of buffering all image snapshots.
            statement.setFetchSize(Integer.MIN_VALUE);
            statement.setString(1, state.name());
            statement.setString(2, ReportSource.LEGACY + "%");
            int parameter = 3;
            if (after != null) {
                statement.setTimestamp(parameter++, Timestamp.from(after.createdAt()));
                statement.setTimestamp(parameter++, Timestamp.from(after.createdAt()));
                statement.setString(parameter++, after.id().toString());
            }
            statement.setInt(parameter, limit + 1);
            return statement;
        }, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
            if (positions.size() < limit) result.add(projection.apply(read(rs)));
            positions.add(new Cursor(state, rs.getTimestamp("created_at").toInstant(), UUID.fromString(rs.getString("id"))));
        });
        String next = positions.size() > limit ? encodeCursor(positions.get(limit - 1)) : null;
        return new Page<>(List.copyOf(result), next);
    }

    private static String encodeCursor(Cursor cursor) {
        String value = cursor.state().name() + ":" + cursor.createdAt().toEpochMilli() + ":" + cursor.id();
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static Cursor parseCursor(ModerationReviewService.State state, String encoded) {
        if (encoded == null) return null;
        try {
            if (encoded.isBlank() || encoded.length() > 160 || !encoded.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException();
            String value = new String(java.util.Base64.getUrlDecoder().decode(encoded), StandardCharsets.US_ASCII);
            String[] parts = value.split(":", -1);
            if (parts.length != 3 || !parts[0].equals(state.name())) throw new IllegalArgumentException();
            var cursor = new Cursor(state, java.time.Instant.ofEpochMilli(Long.parseLong(parts[1])), UUID.fromString(parts[2]));
            if (!encodeCursor(cursor).equals(encoded)) throw new IllegalArgumentException();
            return cursor;
        } catch (RuntimeException error) { throw new IllegalArgumentException("审核分页游标无效"); }
    }

    @Override
    public void insert(ModerationSubmissionService.Submission submission) {
        var entry = submission.reviewCase();
        var candidate = entry.candidate();
        var assessment = submission.assessment();
        if (!candidate.equals(assessment.candidate())) throw new IllegalArgumentException("审核结果与候选不匹配");
        try {
            String snapshot = json.writeValueAsString(new Snapshot(candidate.title(), candidate.content(), entry.candidatePayload()));
            if (candidate.kind() == ContentRiskService.Kind.POST) {
                Long packetLimit = jdbc.queryForObject("SELECT @@max_allowed_packet", Long.class);
                long required = snapshot.getBytes(StandardCharsets.UTF_8).length + 65536L;
                if (packetLimit == null || packetLimit < required)
                    throw new IllegalStateException("审核数据库包大小不足");
            }
            jdbc.update("INSERT INTO content_moderation_case (" + FIELDS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    candidate.id().toString(), candidate.authorId(), candidate.kind().name(), entry.target(), entry.sourceVersion(),
                    snapshot, assessment.risk().name(), assessment.reason(), assessment.evidence(), entry.state().name(),
                    Timestamp.from(submission.createdAt()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("无法保存审核候选");
        }
    }

    @Override
    public void record(ModerationReviewService.Decision decision) {
        var next = switch (decision.action()) {
            case APPROVE -> ModerationReviewService.State.APPROVED;
            case RESTRICT -> ModerationReviewService.State.RESTRICTED;
            case DELETE -> ModerationReviewService.State.DELETED;
        };
        int changed = jdbc.update("UPDATE content_moderation_case SET state = ? WHERE id = ?", next.name(), decision.caseId().toString());
        if (changed != 1) throw new IllegalStateException("审核候选不存在");
        jdbc.update("INSERT INTO content_moderation_decision (command_id,case_id,admin_user_id,action,reason,created_at) VALUES (?,?,?,?,?,?)",
                decision.commandId().toString(), decision.caseId().toString(), decision.adminId(), decision.action().name(),
                decision.reason(), Timestamp.from(decision.at()));
    }

    @Override
    public Optional<ModerationReviewService.Decision> findDecision(UUID commandId) {
        return jdbc.query("SELECT command_id,case_id,admin_user_id,action,reason,created_at FROM content_moderation_decision WHERE command_id = ?",
                (rs, row) -> readDecision(rs), commandId.toString()).stream().findFirst();
    }

    public List<ModerationReviewService.Decision> history(UUID caseId) {
        if (caseId == null) throw new IllegalArgumentException("审核候选无效");
        return jdbc.query("SELECT command_id,case_id,admin_user_id,action,reason,created_at FROM content_moderation_decision WHERE case_id = ? ORDER BY id",
                (rs, row) -> readDecision(rs), caseId.toString());
    }

    @Override
    public boolean pendingAppeal(UUID caseId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM content_governance_request r
                    LEFT JOIN content_governance_resolution d ON d.request_id=r.command_id
                    WHERE r.case_id=? AND r.appealed_command_id IS NOT NULL AND d.command_id IS NULL)
                """, Boolean.class, caseId.toString()));
    }

    public boolean wasApproved(UUID caseId) {
        if (caseId == null) throw new IllegalArgumentException("审核候选无效");
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_decision WHERE case_id = ? AND action = ?",
                Long.class, caseId.toString(), ModerationReviewService.Action.APPROVE.name());
        return count != null && count > 0;
    }

    public boolean wasPublished(UUID caseId) {
        if (caseId == null) throw new IllegalArgumentException("审核候选无效");
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM content_moderation_case c WHERE c.id = ? AND "
                        + "(JSON_UNQUOTE(JSON_EXTRACT(candidate_json,'$.payload')) LIKE ? OR (c.risk = ? AND c.state <> ?) "
                        + "OR EXISTS (SELECT 1 FROM content_moderation_decision d WHERE d.case_id = c.id AND d.action = ?))",
                Long.class, caseId.toString(), ReportSource.LEGACY + "%", ContentRiskService.Risk.LOW.name(),
                ModerationReviewService.State.PENDING.name(), ModerationReviewService.Action.APPROVE.name());
        return count != null && count > 0;
    }

    public long itineraryTransitionsAfterFirstPublication(UUID caseId) {
        var submission = find(caseId).orElseThrow(() -> new IllegalArgumentException("审核候选不存在"));
        if (submission.reviewCase().candidate().kind() != ContentRiskService.Kind.ITINERARY)
            throw new IllegalArgumentException("审核候选类型无效");
        boolean everPublished = submission.assessment().risk() == ContentRiskService.Risk.LOW
                || ReportSource.legacy(submission.reviewCase());
        boolean published = everPublished;
        long transitions = 0;
        for (var decision : history(caseId)) {
            switch (decision.action()) {
                case APPROVE -> {
                    if (published) throw new IllegalStateException("审核历史不一致");
                    if (everPublished) transitions = Math.addExact(transitions, 1);
                    everPublished = true;
                    published = true;
                }
                case RESTRICT -> {
                    if (published) {
                        transitions = Math.addExact(transitions, 1);
                        published = false;
                    } else if (everPublished) throw new IllegalStateException("审核历史不一致");
                }
                case DELETE -> {
                    // 删除公开行程会撤下公开页并推进版本；从限制状态删除不改变行程。
                    if (published) {
                        transitions = Math.addExact(transitions, 1);
                        published = false;
                    }
                }
            }
        }
        if (!everPublished || published) throw new IllegalStateException("审核历史不可恢复");
        return transitions;
    }

    public Set<String> hiddenComments(Map<String, ModerationVisibility.CommentVersion> contentById) {
        Objects.requireNonNull(contentById);
        var ids = new ArrayList<>(contentById.keySet());
        var hidden = new HashSet<String>();
        for (int start = 0; start < ids.size(); start += 500) {
            var batch = ids.subList(start, Math.min(start + 500, ids.size()));
            var params = new ArrayList<Object>();
            params.add(ContentRiskService.Kind.COMMENT.name());
            params.add(ModerationReviewService.State.RESTRICTED.name());
            params.add(ModerationReviewService.State.DELETED.name());
            params.add(ContentRiskService.Risk.LOW.name());
            params.add(ModerationReviewService.Action.APPROVE.name());
            params.add(ReportSource.LEGACY + "%");
            params.addAll(batch);
            String placeholders = String.join(",", java.util.Collections.nCopies(batch.size(), "?"));
            jdbc.query("SELECT target_ref, source_version, JSON_UNQUOTE(JSON_EXTRACT(candidate_json, '$.content')) AS reviewed_content "
                            + "FROM content_moderation_case c WHERE kind = ? AND state IN (?,?) "
                            + "AND (risk = ? OR EXISTS (SELECT 1 FROM content_moderation_decision d WHERE d.case_id = c.id AND d.action = ?) "
                            + "OR JSON_UNQUOTE(JSON_EXTRACT(candidate_json, '$.payload')) LIKE ?) "
                            + "AND target_ref IN (" + placeholders + ")",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                        String id = rs.getString("target_ref");
                        var current = contentById.get(id);
                        if (current != null && current.version() == rs.getLong("source_version")
                                && Objects.equals(current.content(), rs.getString("reviewed_content"))) hidden.add(id);
                    }, params.toArray());
        }
        return hidden;
    }

    private ModerationReviewService.Decision readDecision(ResultSet rs) throws SQLException {
        return new ModerationReviewService.Decision(UUID.fromString(rs.getString("command_id")),
                UUID.fromString(rs.getString("case_id")), rs.getLong("admin_user_id"),
                ModerationReviewService.Action.valueOf(rs.getString("action")), rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant());
    }

    private ModerationSubmissionService.Submission read(ResultSet rs) throws SQLException {
        try {
            var snapshot = json.readValue(rs.getString("candidate_json"), Snapshot.class);
            var candidate = new ContentRiskService.Candidate(UUID.fromString(rs.getString("id")),
                    rs.getLong("author_member_id"), ContentRiskService.Kind.valueOf(rs.getString("kind")),
                    snapshot.title(), snapshot.content());
            var entry = new ModerationReviewService.Case(candidate, rs.getString("target_ref"), rs.getLong("source_version"),
                    snapshot.payload(), ModerationReviewService.State.valueOf(rs.getString("state")));
            var assessment = new ContentRiskService.Assessment(candidate, ContentRiskService.Risk.valueOf(rs.getString("risk")),
                    rs.getString("risk_reason"), rs.getString("risk_evidence"));
            if (entry.state() == ModerationReviewService.State.PASSED && assessment.risk() != ContentRiskService.Risk.LOW)
                throw new IllegalStateException("审核状态与风险结果不一致");
            return new ModerationSubmissionService.Submission(entry, assessment, rs.getTimestamp("created_at").toInstant());
        } catch (Exception error) {
            throw new IllegalStateException("无法读取审核候选");
        }
    }
}
