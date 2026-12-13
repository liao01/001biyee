package com.jiawa.lyw.operations.application;

import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Receives operator-provided dimensions only. No prompt, actor, response or exception is accepted. */
@Service
public class AiCallMetrics {
    public enum Capability {
        ITINERARY("行程规划"), TRAVELOGUE("游记生成"), CHAT("流式对话");
        private final String label;
        Capability(String label) { this.label = label; }
    }

    public record Descriptor(Capability capability, String model, String template) {
        public Descriptor {
            Objects.requireNonNull(capability);
            model = dimension(model);
            template = dimension(template);
        }
        private static String dimension(String value) {
            return value != null && value.matches("[a-zA-Z0-9][a-zA-Z0-9./_:-]{0,79}")
                    && !value.matches("(?i)^(sk-|api[-_]?key|bearer|eyJ|app-).*") ? value : "unknown";
        }
    }

    public record Charge(BigDecimal amount, String currency) {
        public Charge {
            if (amount == null || amount.signum() < 0 || amount.scale() > 8 || amount.precision() - amount.scale() > 12)
                throw new IllegalArgumentException("调用成本无效");
            Currency.getInstance(currency);
        }
        public static Charge of(String amount, String currency) {
            if (amount == null || !amount.matches("[0-9]{1,12}(\\.[0-9]{1,8})?")
                    || currency == null || !currency.matches("[A-Z]{3}")) return null;
            try { return new Charge(new BigDecimal(amount), currency); }
            catch (IllegalArgumentException invalid) { return null; }
        }
    }

    public record Summary(String capability, String model, String template, long calls, long averageMs,
                          long failures, double failureRate, long unknownCosts, Map<String,String> costs) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public AiCallMetrics(JdbcTemplate jdbc, PlatformTransactionManager manager, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public static final class Attempt implements AutoCloseable {
        private final AiCallMetrics metrics;
        private final Descriptor descriptor;
        private final long start = System.nanoTime();
        private final AtomicBoolean finished = new AtomicBoolean();
        private Charge charge;
        public Attempt(AiCallMetrics metrics, Descriptor descriptor) {
            this.metrics = metrics;
            this.descriptor = descriptor;
        }
        public void reportCharge(String amount, String currency) {
            charge = Charge.of(amount, currency);
        }
        public void finish(boolean success) {
            if (metrics != null && finished.compareAndSet(false, true)) {
                metrics.record(descriptor, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), success, charge);
            }
        }
        @Override public void close() { finish(false); }
    }

    public void record(Descriptor descriptor, long elapsedMs, boolean success, Charge charge) {
        try {
            tx.executeWithoutResult(status -> jdbc.update("""
                    INSERT INTO ai_call_metric(capability,model_name,template_version,elapsed_ms,outcome,cost,currency,recorded_at)
                    VALUES(?,?,?,?,?,?,?,?)
                    """, descriptor.capability().name(), descriptor.model(), descriptor.template(), Math.max(0,elapsedMs),
                    success ? "SUCCESS" : "FAILURE", charge == null ? null : charge.amount(),
                    charge == null ? null : charge.currency(), LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)));
        } catch (RuntimeException unavailable) {
            LoggerFactory.getLogger(AiCallMetrics.class).warn("AI metric unavailable");
        }
    }

    private static class Totals {
        long calls, elapsed, failures, unknown;
        final Map<String,String> costs = new TreeMap<>();
        Summary summary(Descriptor key) {
            return new Summary(key.capability().label, key.model(), key.template(), calls,
                    Math.round((double)elapsed / calls), failures, (double)failures / calls, unknown, Map.copyOf(costs));
        }
    }

    public Instant now() { return clock.instant(); }

    public List<Summary> since(Instant start) {
        var groups = new LinkedHashMap<Descriptor,Totals>();
        jdbc.query("""
                SELECT capability,model_name,template_version,currency,COUNT(*) AS calls,SUM(elapsed_ms) AS elapsed,
                       SUM(outcome='FAILURE') AS failures, SUM(cost) AS total_cost
                FROM ai_call_metric WHERE recorded_at>=?
                GROUP BY capability,model_name,template_version,currency ORDER BY capability,model_name,template_version
                """, (org.springframework.jdbc.core.RowCallbackHandler) row -> {
            var key = new Descriptor(Capability.valueOf(row.getString("capability")),
                    row.getString("model_name"), row.getString("template_version"));
            var totals = groups.computeIfAbsent(key, ignored -> new Totals());
            totals.calls += row.getLong("calls");
            totals.failures += row.getLong("failures");
            totals.elapsed += row.getLong("elapsed");
            var currency = row.getString("currency");
            if (currency == null) totals.unknown += row.getLong("calls");
            else totals.costs.put(currency, row.getBigDecimal("total_cost").stripTrailingZeros().toPlainString());
        }, LocalDateTime.ofInstant(start, ZoneOffset.UTC));
        return groups.entrySet().stream().map(group -> group.getValue().summary(group.getKey())).toList();
    }
}
