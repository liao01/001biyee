package com.jiawa.lyw.travelogue.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.resp.CommonResp;
import com.jiawa.lyw.travelogue.application.TravelogueApplication;
import com.jiawa.lyw.travelogue.application.TravelogueInput;
import com.jiawa.lyw.travelogue.domain.TravelogueDraft;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/web/itineraries/{itineraryId}/travelogues")
public class TravelogueController {
    private final TravelogueApplication application;
    private final CurrentMemberProvider current;

    public TravelogueController(TravelogueApplication application, CurrentMemberProvider current) {
        this.application = application;
        this.current = current;
    }

    @GetMapping
    public ResponseEntity<CommonResp<List<DraftResponse>>> list(@PathVariable long itineraryId) {
        return ok(application.list(current.memberId(), itineraryId).stream().map(DraftResponse::from).toList());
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
        return ok(DraftResponse.from(application.get(current.memberId(), itineraryId, draftId)));
    }

    @PostMapping("/generate")
    public ResponseEntity<CommonResp<DraftResponse>> generate(@PathVariable long itineraryId,
            @RequestBody GenerateRequest request) {
        return ok(DraftResponse.from(application.generate(current.memberId(), itineraryId,
                request.commandId(), request.selected())));
    }

    @PatchMapping("/{draftId}")
    public ResponseEntity<CommonResp<DraftResponse>> edit(@PathVariable long itineraryId, @PathVariable long draftId,
            @RequestBody EditRequest request) {
        return ok(DraftResponse.from(application.edit(current.memberId(), itineraryId, draftId,
                request.commandId(), request.version(), request.title(), request.content())));
    }

    @PostMapping("/{draftId}/publish")
    public ResponseEntity<CommonResp<DraftResponse>> publish(@PathVariable long itineraryId, @PathVariable long draftId,
            @RequestBody PublishRequest request) {
        return ok(DraftResponse.from(application.publish(current.memberId(), itineraryId, draftId,
                request.commandId(), request.version(), request.confirmed(), request.category())));
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(value));
    }

    public record GenerateRequest(UUID commandId, List<TravelogueInput.SelectedVisit> selected) { }
    public record EditRequest(UUID commandId, long version, String title, String content) { }
    public record PublishRequest(UUID commandId, long version, boolean confirmed, String category) { }
    public record DraftResponse(String id, String itineraryId, String title, String content,
                                String runId, String modelName, long version, String postId) {
        static DraftResponse from(TravelogueDraft draft) {
            return new DraftResponse(Long.toString(draft.id()), Long.toString(draft.itineraryId()), draft.title(),
                    draft.content(), draft.runId(), draft.modelName(), draft.version(),
                    draft.postId() == null ? null : Long.toString(draft.postId()));
        }
    }
}
