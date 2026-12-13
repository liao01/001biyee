package com.jiawa.lyw.moderation.api;

import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.context.LoginUserContext;
import com.jiawa.lyw.moderation.application.GovernanceService;
import com.jiawa.lyw.moderation.application.ReportSource;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
public class GovernanceController {
    private final GovernanceService service;
    public GovernanceController(GovernanceService service) { this.service=service; }
    public record Report(UUID commandId, String postId, String commentId, UUID publicId, String reason) {}
    public record Appeal(UUID commandId,String reason) {}
    public record Resolution(UUID commandId,GovernanceService.Outcome outcome,String reason) {}
    static final class Unauthorized extends RuntimeException {}
    private long member() {
        if (LoginMemberContext.getMember()==null || LoginMemberContext.getId()==null || LoginMemberContext.getId()<=0)
            throw new Unauthorized();
        return LoginMemberContext.getId();
    }
    private long admin() {
        if (LoginUserContext.getUser()==null || LoginUserContext.getId()==null || LoginUserContext.getId()<=0)
            throw new Unauthorized();
        return LoginUserContext.getId();
    }

    @PostMapping("/web/governance/reports")
    public ResponseEntity<Void> report(@RequestBody Report body) {
        long member = member();
        if ((body.postId()!=null?1:0)+(body.commentId()!=null?1:0)+(body.publicId()!=null?1:0)!=1)
            throw new IllegalArgumentException();
        var surface = body.postId()!=null ? ReportSource.Surface.POST : body.commentId()!=null ?
                ReportSource.Surface.COMMENT : ReportSource.Surface.ITINERARY;
        String id = body.postId()!=null?body.postId():body.commentId()!=null?body.commentId():body.publicId().toString();
        if (body.publicId()==null && !id.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException();
        service.report(member,body.commandId(),surface,id,body.reason());
        return done();
    }

    @GetMapping("/admin/governance/requests")
    public ResponseEntity<?> queue(@RequestParam(defaultValue="false") boolean closed, @RequestParam(defaultValue="0") int page) {
        admin();
        return ok(service.queue(closed,page));
    }
    @GetMapping("/admin/governance/requests/{id}")
    public ResponseEntity<?> evidence(@PathVariable UUID id) {
        return ok(service.evidence(id,admin()));
    }

    @GetMapping("/admin/governance/requests/{id}/attachments/{index}")
    public ResponseEntity<byte[]> image(@PathVariable UUID id,@PathVariable int index) {
        admin();
        var image=service.attachment(id,index);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
                .contentType(org.springframework.http.MediaType.parseMediaType(image.mediaType())).body(image.bytes());
    }

    @PostMapping("/admin/governance/requests/{id}/resolution")
    public ResponseEntity<Void> resolve(@PathVariable UUID id,@RequestBody Resolution body) {
        service.resolve(admin(),id,body.commandId(),body.outcome(),body.reason());
        return done();
    }

    @GetMapping("/web/governance/notices")
    public ResponseEntity<?> notices(@RequestParam(defaultValue="0") int page) {
        return ok(service.notices(member(),page));
    }

    @PostMapping("/web/governance/decisions/{id}/appeals")
    public ResponseEntity<Void> appeal(@PathVariable UUID id,@RequestBody Appeal body) {
        service.appeal(member(),body.commandId(),id,body.reason());
        return done();
    }

    private ResponseEntity<Void> done() { return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build(); }
    private ResponseEntity<?> ok(Object body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(body)); }
    @ExceptionHandler(Unauthorized.class)
    ResponseEntity<Void> unauthorized() { return ResponseEntity.status(401).cacheControl(CacheControl.noStore()).build(); }
    @ExceptionHandler(GovernanceService.ReportLimitExceeded.class)
    ResponseEntity<Void> tooMany() { return ResponseEntity.status(429).cacheControl(CacheControl.noStore()).build(); }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Void> invalid() { return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build(); }
    @ExceptionHandler({IllegalStateException.class, DuplicateKeyException.class})
    ResponseEntity<Void> conflict() { return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).build(); }
}
