package com.jiawa.lyw.moderation.infrastructure;

import com.jiawa.lyw.moderation.application.*;
import com.jiawa.lyw.moderation.application.GovernanceService.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.*;
import java.util.*;

@Repository
public class GovernanceStore {
    private final JdbcTemplate jdbc;
    public GovernanceStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<UUID> publishedCase(ReportSource.Evidence source) {
        if (source.publicationCommand() != null) {
            return jdbc.query("SELECT id FROM content_moderation_case WHERE id=?",
                    (r,n)->UUID.fromString(r.getString(1)), source.publicationCommand().toString()).stream().findFirst();
        }
        var ids = jdbc.query("""
                SELECT id FROM content_moderation_case WHERE kind=? AND target_ref=? AND source_version=?
                  AND author_member_id=? AND (state IN (?,?) OR
                    (state=? AND JSON_UNQUOTE(JSON_EXTRACT(candidate_json,'$.payload')) LIKE ?))
                LIMIT 2
                """, (r,n)->UUID.fromString(r.getString(1)), source.kind().name(), source.target(), source.version(),
                source.author(), ModerationReviewService.State.PASSED.name(), ModerationReviewService.State.APPROVED.name(),
                ModerationReviewService.State.PENDING.name(), ReportSource.LEGACY + "%");
        if (ids.size()>1) throw new IllegalStateException("无法确认原始版本");
        return ids.stream().findFirst();
    }

    public Optional<Request> request(UUID id, boolean lock) {
        return jdbc.query("SELECT * FROM content_governance_request WHERE command_id=?" + (lock ? " FOR UPDATE" : ""),
                (rs,n)->read(rs), id.toString()).stream().findFirst();
    }

    public void insert(Request r) {
        jdbc.update("""
            INSERT INTO content_governance_request(command_id,case_id,reporter_id,appealed_command_id,public_ref,reason,created_at)
            VALUES (?,?,?,?,?,?,?)
            """,r.id().toString(),r.caseId().toString(),r.reporter(),Objects.toString(r.appealed(),null),
                r.reference(),r.reason(),Timestamp.from(r.at()));
    }

    /** 举报人在给定时刻之后提交的举报数；使用 (reporter_id, created_at) 索引。 */
    public int reportsSince(long reporter, java.time.Instant since) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM content_governance_request WHERE reporter_id=? AND created_at>?",
                Integer.class, reporter, Timestamp.from(since));
        return count == null ? 0 : count;
    }

    public List<Request> requests(UUID caseId) {
        return jdbc.query("SELECT * FROM content_governance_request WHERE case_id=? ORDER BY created_at,command_id",
                (rs,n)->read(rs),caseId.toString());
    }

    private Request read(ResultSet rs) throws SQLException {
        var appealed = rs.getString("appealed_command_id");
        return new Request(UUID.fromString(rs.getString("command_id")),UUID.fromString(rs.getString("case_id")),
                rs.getObject("reporter_id",Long.class),appealed == null ? null : UUID.fromString(appealed),
                rs.getString("public_ref"),rs.getString("reason"),rs.getTimestamp("created_at").toInstant());
    }

    private Resolution resolution(ResultSet rs) throws SQLException {
        return new Resolution(UUID.fromString(rs.getString("command_id")),UUID.fromString(rs.getString("request_id")),
                rs.getLong("admin_id"),Outcome.valueOf(rs.getString("outcome")),rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant());
    }

    public Optional<Resolution> resolved(UUID request) {
        return jdbc.query("SELECT * FROM content_governance_resolution WHERE request_id=?",
                (rs,n)->resolution(rs),request.toString()).stream().findFirst();
    }

    public List<Resolution> resolutions(UUID caseId) {
        return jdbc.query("""
                SELECT d.* FROM content_governance_resolution d
                JOIN content_governance_request r ON d.request_id=r.command_id
                WHERE r.case_id=? ORDER BY d.created_at,d.command_id
                """,(rs,n)->resolution(rs),caseId.toString());
    }

    public void resolve(Resolution resolution) {
        jdbc.update("INSERT INTO content_governance_resolution(command_id,request_id,admin_id,outcome,reason,created_at) VALUES (?,?,?,?,?,?)",
                resolution.id().toString(),resolution.requestId().toString(),resolution.adminId(),
                resolution.outcome().name(),resolution.reason(),Timestamp.from(resolution.at()));
    }

    public List<Notice> notices(long member, int page, java.time.Instant now) {
        // Derive the inbox from the committed records, including decisions made without a report.
        return jdbc.query("""
                SELECT d.command_id,d.created_at,d.action AS code,d.reason,1 AS original,
                       (a.command_id IS NULL AND NOT EXISTS (
                         SELECT 1 FROM content_moderation_decision newer
                         WHERE newer.case_id=d.case_id AND newer.id>d.id)) AS eligible,
                       JSON_UNQUOTE(JSON_EXTRACT(c.candidate_json,'$.title')) title
                FROM content_moderation_decision d
                JOIN content_moderation_case c ON c.id=d.case_id
                LEFT JOIN content_governance_request a ON a.appealed_command_id=d.command_id
                WHERE c.author_member_id=? AND d.action IN (?,?)
                UNION ALL
                SELECT d.command_id,d.created_at,d.outcome,d.reason,0,0,
                       JSON_UNQUOTE(JSON_EXTRACT(c.candidate_json,'$.title')) title
                FROM content_governance_resolution d
                JOIN content_governance_request r ON r.command_id=d.request_id
                JOIN content_moderation_case c ON c.id=r.case_id
                WHERE r.reporter_id=? OR (r.appealed_command_id IS NOT NULL AND c.author_member_id=?)
                ORDER BY created_at DESC,command_id DESC LIMIT 30 OFFSET ?
                """,(rs,n)->{
                    var at=rs.getTimestamp("created_at").toInstant();
                    boolean original=rs.getBoolean("original");
                    var until=original ? at.plus(GovernanceService.APPEAL_PERIOD) : null;
                    var code=rs.getString("code");
                    String action=original ? ModerationReviewService.Action.valueOf(code).label() : Outcome.valueOf(code).label();
                    return new Notice(UUID.fromString(rs.getString("command_id")),at,rs.getString("title"),action,
                            rs.getString("reason"),until,rs.getBoolean("eligible") && now.isBefore(until));
                },member,ModerationReviewService.Action.RESTRICT.name(),ModerationReviewService.Action.DELETE.name(),
                member,member,page*30L);
    }

    public List<QueueItem> queue(boolean closed, int page) {
        return jdbc.query("""
                SELECT r.command_id,r.appealed_command_id,r.created_at,c.kind,
                       JSON_UNQUOTE(JSON_EXTRACT(c.candidate_json,'$.title')) title
                FROM content_governance_request r JOIN content_moderation_case c ON c.id=r.case_id
                LEFT JOIN content_governance_resolution d ON d.request_id=r.command_id
                WHERE (d.command_id IS NOT NULL)=?
                ORDER BY r.created_at,r.command_id LIMIT 30 OFFSET ?
                """, (rs,n)->new QueueItem(UUID.fromString(rs.getString(1)),rs.getString(2)!=null,
                rs.getTimestamp(3).toInstant(), ContentRiskService.Kind.valueOf(rs.getString(4)).label(),rs.getString(5)),
                closed, page * 30L);
    }
}
