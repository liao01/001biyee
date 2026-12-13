package com.jiawa.lyw.operations.application;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** A single outstanding reconciliation per projection. No database locks are held during external I/O. */
@Service
public class OperationsTasks {
    private static final int AUTO_ATTEMPTS = 3;
    private static final int TOTAL_ATTEMPTS = 6;
    private static final String DISCOVERY = "DISCOVERY_REBUILD";

    public enum State {
        WAITING("等待"), RUNNING("运行中"), SUCCEEDED("成功"), RETRYABLE("等待自动重试"), FAILED("终止失败");
        public final String label;
        State(String label) { this.label = label; }
    }
    public enum Action {
        RETRY("重试一次"), TERMINATE("终止");
        public final String label;
        Action(String label) { this.label = label; }
    }
    public enum Failure {
        SEARCH_UNAVAILABLE("搜索服务不可用"), REBUILD_FAILED("索引重建失败"), LEASE_EXPIRED("执行超时或进程中断");
        public final String description;
        Failure(String description) { this.description = description; }
    }
    public record Command(UUID commandId, long expectedVersion, Action action) {}
    public record Lease(UUID id, long version, int attempts) {}
    public record Task(UUID id, String name, State state, String stateLabel, int attempts, long version,
                       String failure, LocalDateTime updatedAt, LocalDateTime nextRun, List<Action> actions) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OperationsTasks(JdbcTemplate jdbc, PlatformTransactionManager manager, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }

    private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }

    public void enqueueDiscovery() {
        var time = now();
        jdbc.update("""
                INSERT INTO operations_task(id,task_type,active_key,state,attempts,version,available_at,updated_at)
                VALUES(?,?,?,?,0,0,?,?) ON DUPLICATE KEY UPDATE id=id
                """, UUID.randomUUID().toString(), DISCOVERY, DISCOVERY, State.WAITING.name(), time, time);
    }

    public List<Task> recent() {
        return jdbc.query("SELECT * FROM operations_task ORDER BY active_key IS NULL, updated_at DESC, id DESC LIMIT 50", TASK);
    }

    private static final RowMapper<Task> TASK = (row, index) -> {
        State state = State.valueOf(row.getString("state"));
        int attempts = row.getInt("attempts");
        boolean active = row.getString("active_key") != null;
        boolean failed = state == State.RETRYABLE || state == State.FAILED;
        List<Action> actions = !active || !failed ? List.of() :
                attempts < TOTAL_ATTEMPTS ? List.of(Action.RETRY, Action.TERMINATE) : List.of(Action.TERMINATE);
        String code = row.getString("failure_code");
        String reason = code == null ? null : Failure.valueOf(code).description;
        return new Task(UUID.fromString(row.getString("id")), "发现页索引对账", state,
                state == State.FAILED ? (active ? "重试已耗尽" : "已终止") : state.label,
                attempts, row.getLong("version"), reason, row.getObject("updated_at", LocalDateTime.class),
                state == State.WAITING || state == State.RETRYABLE ? row.getObject("available_at", LocalDateTime.class) : null, actions);
    };

    public Optional<Lease> claim() {
        return tx.execute(status -> {
            var rows = jdbc.query("SELECT * FROM operations_task WHERE active_key=? AND available_at<=? FOR UPDATE SKIP LOCKED",
                    TASK, DISCOVERY, now());
            if (rows.isEmpty()) return Optional.empty();
            var job = rows.get(0);
            if (job.state() == State.RUNNING) {
                finish(new Lease(job.id(), job.version(), job.attempts()), Failure.LEASE_EXPIRED);
                return Optional.empty();
            }
            if (job.state() != State.WAITING && job.state() != State.RETRYABLE) return Optional.empty();
            jdbc.update("""
                    UPDATE operations_task SET state=?, attempts=attempts+1, version=version+1, available_at=?, updated_at=?
                    WHERE id=?
                    """, State.RUNNING.name(), now().plusMinutes(30), now(), job.id().toString());
            return Optional.of(new Lease(job.id(), job.version()+1, job.attempts()+1));
        });
    }

    public boolean finish(Lease lease, Failure failure) {
        var state = failure == null ? State.SUCCEEDED : lease.attempts() < AUTO_ATTEMPTS ? State.RETRYABLE : State.FAILED;
        var time = now();
        return jdbc.update("""
                UPDATE operations_task SET state=?, active_key=?, failure_code=?, version=version+1, available_at=?, updated_at=?
                WHERE id=? AND state=? AND version=? AND attempts=? AND (available_at<=?)=?
                """, state.name(), failure == null ? null : DISCOVERY, failure == null ? null : failure.name(),
                time.plusSeconds(30L * lease.attempts()), time, lease.id().toString(), State.RUNNING.name(), lease.version(),
                lease.attempts(), time, failure == Failure.LEASE_EXPIRED) == 1;
    }

    public void work(Runnable rebuild) {
        claim().ifPresent(lease -> {
            Failure reason = null;
            try { rebuild.run(); }
            catch (IllegalStateException unavailable) { reason = Failure.SEARCH_UNAVAILABLE; }
            catch (RuntimeException failed) { reason = Failure.REBUILD_FAILED; }
            finish(lease, reason);
        });
    }

    public void decide(long admin, UUID taskId, Command command) {
        if (admin <= 0 || taskId == null || command == null || command.action() == null
                || command.commandId() == null || command.expectedVersion() < 0)
            throw new IllegalArgumentException("任务操作无效");
        try {
            tx.executeWithoutResult(status -> {
                var tasks = jdbc.query("SELECT * FROM operations_task WHERE id=? FOR UPDATE", TASK, taskId.toString());
                if (tasks.isEmpty()) throw new IllegalStateException("任务不存在");
                var current = tasks.get(0);
                var prior = jdbc.query("""
                        SELECT admin_id, task_id, action, expected_version FROM operations_command WHERE command_id=?
                        """, (rs, n) -> admin == rs.getLong("admin_id") && taskId.toString().equals(rs.getString("task_id"))
                        && command.action().name().equals(rs.getString("action"))
                        && command.expectedVersion() == rs.getLong("expected_version"), command.commandId().toString());
                if (!prior.isEmpty()) {
                    if (prior.get(0)) return;
                    throw new IllegalStateException("任务命令冲突");
                }
                if (current.version() != command.expectedVersion() || !current.actions().contains(command.action()))
                    throw new IllegalStateException("任务已变化或不允许操作");
                boolean retry = command.action() == Action.RETRY;
                jdbc.update("""
                        INSERT INTO operations_command(command_id,task_id,admin_id,expected_version,action,created_at)
                        VALUES(?,?,?,?,?,?)
                        """, command.commandId().toString(), taskId.toString(), admin, command.expectedVersion(), command.action().name(), now());
                jdbc.update("""
                        UPDATE operations_task SET version=version+1,state=?,active_key=?,updated_at=?,available_at=? WHERE id=?
                        """, retry ? State.WAITING.name() : State.FAILED.name(), retry ? DISCOVERY : null, now(), now(), taskId.toString());
            });
        } catch (DuplicateKeyException conflict) {
            throw new IllegalStateException("任务命令冲突");
        }
    }
}
