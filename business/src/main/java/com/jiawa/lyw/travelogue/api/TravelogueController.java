package com.jiawa.lyw.travelogue.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.resp.CommonResp;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.TravelogueInput;
import com.jiawa.lyw.travelogue.application.TraveloguePostVisibility;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/web/itineraries/{itineraryId}/travelogues")
public class TravelogueController {
    private final TravelogueApplication application;
    private final CurrentMemberProvider current;

    private final TraveloguePostVisibility visibility;

    public TravelogueController(TravelogueApplication application, CurrentMemberProvider current, TraveloguePostVisibility visibility) {
        this.application = application;
        this.current = current;
        this.visibility = visibility;
    }

    @GetMapping
    public ResponseEntity<CommonResp<List<DraftResponse>>> list(@PathVariable long itineraryId) {
        var drafts = application.list(current.memberId(), itineraryId);
        var visible = visibility.visibleIds(drafts.stream().map(TravelogueDraft::postId).filter(Objects::nonNull).toList());
        return ok(drafts.stream().map(draft -> DraftResponse.from(draft, visible, null, false)).toList());
    }

    @GetMapping("/commands/{commandId}")
    public ResponseEntity<CommonResp<TravelogueApplication.CommandStatus>> status(@PathVariable long itineraryId,
            @PathVariable UUID commandId) {
        return ok(application.status(current.memberId(), itineraryId, commandId));
    }

    @PostMapping("/commands/{commandId}/cancel")
    public ResponseEntity<CommonResp<TravelogueApplication.CommandStatus>> cancel(@PathVariable long itineraryId,
            @PathVariable UUID commandId) {
        return ok(application.cancel(current.memberId(), itineraryId, commandId));
    }

    @GetMapping("/{draftId}")
    public ResponseEntity<CommonResp<DraftResponse>> get(@PathVariable long itineraryId, @PathVariable long draftId) {
        return ok(response(application.get(current.memberId(), itineraryId, draftId)));
    }

    @PostMapping("/generate")
    public ResponseEntity<CommonResp<DraftResponse>> generate(@PathVariable long itineraryId,
            @RequestBody GenerateRequest request) {
        return ok(response(application.generate(current.memberId(), itineraryId,
                request.commandId(), request.selected())));
    }

    @RequestMapping(method = {RequestMethod.PATCH, RequestMethod.POST}, path = "/{draftId}")
    public ResponseEntity<CommonResp<DraftResponse>> edit(@PathVariable long itineraryId, @PathVariable long draftId,
            @RequestBody EditRequest request) {
        return ok(response(application.edit(current.memberId(), itineraryId, draftId,
                request.commandId(), request.version(), request.title(), request.content())));
    }

    @PostMapping("/{draftId}/publish")
    public ResponseEntity<CommonResp<DraftResponse>> publish(@PathVariable long itineraryId, @PathVariable long draftId,
            @RequestBody PublishRequest request) {
        var result = application.publish(current.memberId(), itineraryId, draftId,
                request.commandId(), request.version(), request.confirmed(), request.category());
        return ResponseEntity.status(result.pendingReview() ? 202 : 200).cacheControl(CacheControl.noStore())
                .body(new CommonResp<>(DraftResponse.from(result.draft(), visibleIds(result.draft()), result.reviewId(), result.pendingReview())));
    }

    private DraftResponse response(TravelogueDraft draft) {
        return DraftResponse.from(draft, visibleIds(draft), null, false);
    }

    private Set<Long> visibleIds(TravelogueDraft draft) {
        return draft.postId() == null ? Set.of() : visibility.visibleIds(List.of(draft.postId()));
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(value));
    }

    public record GenerateRequest(UUID commandId, List<TravelogueInput.SelectedVisit> selected) { }
    public record EditRequest(UUID commandId, long version, String title, String content) { }
    public record PublishRequest(UUID commandId, long version, boolean confirmed, String category) { }
    public record DraftResponse(String id, String itineraryId, String title, String content,
                                String runId, String modelName, long version, String postId,
                                boolean publiclyVisible, String reviewId, boolean pendingReview) {
        static DraftResponse from(TravelogueDraft draft, Set<Long> visible, UUID reviewId, boolean pendingReview) {
            return new DraftResponse(Long.toString(draft.id()), Long.toString(draft.itineraryId()), draft.title(),
                    draft.content(), draft.runId(), draft.modelName(), draft.version(),
                    draft.postId() == null ? null : Long.toString(draft.postId()),
                    draft.postId() != null && visible.contains(draft.postId()),
                    reviewId == null ? null : reviewId.toString(), pendingReview);
        }
    }
}
