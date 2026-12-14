package com.jiawa.lyw.operations.api;

import com.jiawa.lyw.context.LoginUserContext;
import com.jiawa.lyw.moderation.application.ModerationStatistics;
import com.jiawa.lyw.operations.application.AiCallMetrics;
import com.jiawa.lyw.operations.application.OperationsTasks;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/admin/operations")
public class OperationsController {
    private final AiCallMetrics metrics;
    private final OperationsTasks tasks;
    private final ModerationStatistics risks;

    public OperationsController(AiCallMetrics metrics, OperationsTasks tasks, ModerationStatistics risks) {
        this.metrics = metrics;
        this.tasks = tasks;
        this.risks = risks;
    }

    public record Dashboard(Instant since, List<AiCallMetrics.Summary> calls, List<ModerationStatistics.Count> risks,
                            List<OperationsTasks.Task> tasks, Map<OperationsTasks.Action,String> actions) {}

    @GetMapping
    public ResponseEntity<CommonResp<Dashboard>> read() {
        var since = metrics.now().minus(Duration.ofDays(1));
        var actions = Arrays.stream(OperationsTasks.Action.values())
                .collect(Collectors.toMap(action -> action, action -> action.label));
        var result = new Dashboard(since, metrics.since(since), risks.since(since), tasks.recent(), actions);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(result));
    }

    @PostMapping("/tasks/{id}/decisions")
    public ResponseEntity<Void> decide(@PathVariable UUID id, @RequestBody OperationsTasks.Command command) {
        tasks.decide(LoginUserContext.getId(), id, command);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Void> conflict() { return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build(); }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Void> invalid() { return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build(); }
}
