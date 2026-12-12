package com.jiawa.lyw.moderation.api;

import com.jiawa.lyw.context.LoginUserContext;
import com.jiawa.lyw.moderation.application.ContentRiskService;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import com.jiawa.lyw.moderation.application.ModerationSubmissionService;
import com.jiawa.lyw.moderation.application.ModerationTarget;
import com.jiawa.lyw.moderation.infrastructure.ModerationStore;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin/moderation")
public class ModerationAdminController {
    public record Option(String code, String label) { }
    public record Options(List<Option> kinds, List<Option> risks, List<Option> states, List<Option> actions,
                          Map<ModerationReviewService.State, List<ModerationReviewService.Action>> allowedActions) { }
    public record CaseView(UUID id, String kind, String risk, String riskReason, String riskEvidence,
                           String title, String content, String target, long sourceVersion, String state, Instant createdAt,
                           int attachmentCount, boolean attachmentsAvailable) {
        static CaseView from(ModerationSubmissionService.Submission item, int attachmentCount) {
            var entry = item.reviewCase();
            var candidate = entry.candidate();
            var assessment = item.assessment();
            return new CaseView(candidate.id(), candidate.kind().name(), assessment.risk().name(),
                    assessment.reason(), assessment.evidence(), candidate.title(), candidate.content(), entry.target(),
                    entry.sourceVersion(), entry.state().name(), item.createdAt(), attachmentCount,
                    attachmentCount > 0 && canPreview(entry.state()));
        }
    }
    public record DecisionView(UUID commandId, UUID caseId, String adminId, String action, String reason, Instant createdAt) {
        static DecisionView from(ModerationReviewService.Decision decision) {
            return new DecisionView(decision.commandId(), decision.caseId(), Long.toString(decision.adminId()),
                    decision.action().name(), decision.reason(), decision.at());
        }
    }
    public record DecisionRequest(UUID commandId, ModerationReviewService.Action action, String reason) { }

    private final ModerationStore store;
    private final ModerationReviewService review;
    private final ObjectProvider<ModerationTarget> targets;

    public ModerationAdminController(ModerationStore store, ModerationReviewService review, ObjectProvider<ModerationTarget> targets) {
        this.store = store;
        this.review = review;
        this.targets = targets;
    }

    @GetMapping("/options")
    public ResponseEntity<CommonResp<Options>> options() {
        var allowed = new EnumMap<ModerationReviewService.State, List<ModerationReviewService.Action>>(ModerationReviewService.State.class);
        for (var state : ModerationReviewService.State.values()) {
            allowed.put(state, Arrays.stream(ModerationReviewService.Action.values()).filter(state::allows).toList());
        }
        return ok(new Options(Arrays.stream(ContentRiskService.Kind.values()).map(v -> new Option(v.name(), v.label())).toList(),
                Arrays.stream(ContentRiskService.Risk.values()).map(v -> new Option(v.name(), v.label())).toList(),
                Arrays.stream(ModerationReviewService.State.values()).map(v -> new Option(v.name(), v.label())).toList(),
                Arrays.stream(ModerationReviewService.Action.values()).map(v -> new Option(v.name(), v.label())).toList(), allowed));
    }

    @GetMapping("/cases")
    public ResponseEntity<CommonResp<ModerationStore.Page<CaseView>>> pending(@RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) ModerationReviewService.State state,
            @RequestParam(required = false) String cursor) {
        var selected = state == null ? ModerationReviewService.State.PENDING : state;
        return ok(store.page(selected, limit, cursor, item -> CaseView.from(item, target(item.reviewCase()).attachmentCount(item.reviewCase()))));
    }

    @GetMapping("/cases/{id}/attachments/{index}")
    public ResponseEntity<byte[]> attachment(@PathVariable UUID id, @PathVariable int index) {
        var entry = store.find(id).orElseThrow(() -> new IllegalArgumentException("审核候选不存在")).reviewCase();
        if (!canPreview(entry.state()))
            throw new IllegalStateException("审核候选不可用");
        var image = target(entry).attachment(entry, index);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff").contentType(MediaType.parseMediaType(image.mediaType())).body(image.bytes());
    }

    private static boolean canPreview(ModerationReviewService.State state) {
        return state == ModerationReviewService.State.PENDING || state == ModerationReviewService.State.RESTRICTED;
    }

    private ModerationTarget target(ModerationReviewService.Case entry) {
        var matching = targets.orderedStream().filter(t -> t.kind() == entry.candidate().kind()).toList();
        if (matching.size() != 1) throw new IllegalStateException("审核目标不可用");
        return matching.get(0);
    }

    @GetMapping("/cases/{id}/decisions")
    public ResponseEntity<CommonResp<List<DecisionView>>> history(@PathVariable UUID id) {
        return ok(store.history(id).stream().map(DecisionView::from).toList());
    }

    @PostMapping("/cases/{id}/decisions")
    public ResponseEntity<Void> decide(@PathVariable UUID id, @RequestBody DecisionRequest request) {
        review.decide(LoginUserContext.getId(), request.commandId(), id, request.action(), request.reason());
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<CommonResp<Void>> invalid() { return error(HttpStatus.BAD_REQUEST, "审核请求无效"); }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<CommonResp<Void>> conflict() { return error(HttpStatus.CONFLICT, "审核候选不可用或已变更"); }

    private static <T> ResponseEntity<CommonResp<T>> ok(T value) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(new CommonResp<>(value));
    }

    private static ResponseEntity<CommonResp<Void>> error(HttpStatus status, String message) {
        var body = new CommonResp<Void>();
        body.setSuccess(false);
        body.setMessage(message);
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }
}
