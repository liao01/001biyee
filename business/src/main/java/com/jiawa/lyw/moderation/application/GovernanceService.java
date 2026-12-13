package com.jiawa.lyw.moderation.application;

import com.jiawa.lyw.moderation.infrastructure.GovernanceStore;
import com.jiawa.lyw.moderation.infrastructure.ModerationStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class GovernanceService {
    public static final Duration APPEAL_PERIOD = Duration.ofDays(7);
    /** 每名会员在滚动窗口内最多提交的举报数；重复请求同一命令不计入新举报。 */
    public static final int REPORT_LIMIT = 20;
    public static final Duration REPORT_WINDOW = Duration.ofHours(24);

    /** 举报次数达到上限；不写入任何记录。 */
    public static final class ReportLimitExceeded extends RuntimeException {
        public ReportLimitExceeded() { super("举报过于频繁，请稍后再试"); }
    }
    public enum Outcome {
        DISMISS("驳回举报"), RESTRICT("限制"), DELETE("删除"), UPHOLD("维持原决定"), OVERTURN("撤销原决定");
        private final String label;
        Outcome(String label) { this.label=label; }
        public String label() { return label; }
    }
    public record Option(Outcome code,String label) {}
    public record Resolution(UUID id, UUID requestId, long adminId, Outcome outcome, String reason, Instant at) {}
    public record Notice(UUID commandId, Instant at, String title, String outcome, String reason, Instant appealUntil, boolean canAppeal) {}
    public record Request(UUID id, UUID caseId, Long reporter, UUID appealed, String reference, String reason, Instant at) {}
    public record QueueItem(UUID id, boolean appeal, Instant at, String type, String title) {}
    public record Event(Instant at, String action, String actor, String reason, UUID commandId) {}
    public record Evidence(UUID caseId, String content, String risk, String riskReason, String riskEvidence,
                           int imageCount, List<Event> timeline, List<Option> options, String requestReason) {}

    private final GovernanceStore store;
    private final ModerationStore moderation;
    private final ModerationReviewService review;
    private final List<ReportSource> sources;
    private final Clock clock;

    public GovernanceService(GovernanceStore store, ModerationStore moderation, ModerationReviewService review,
                             List<ReportSource> sources, Clock clock) {
        this.store = store;
        this.moderation = moderation;
        this.review = review;
        this.sources = sources;
        this.clock = clock;
    }

    private ReportSource source(ReportSource.Surface surface) {
        return sources.stream().filter(s->s.supports(surface)).findFirst().orElseThrow(IllegalStateException::new);
    }

    private static String reason(UUID id, String reason) {
        if (id == null || reason == null || reason.isBlank() || reason.length()>500) throw new IllegalArgumentException();
        return reason.strip();
    }

    public void report(long member, UUID id, ReportSource.Surface surface, String publicId, String raw) {
        String reason = reason(id, raw);
        String ref = surface.name() + "/" + publicId;
        var previous = store.request(id,false);
        if (previous.isPresent()) {
            var r = previous.get();
            if (!Objects.equals(member,r.reporter()) || !r.reference().equals(ref) || !r.reason().equals(reason))
                throw new IllegalStateException();
            return;
        }
        // 并发提交可能让同一会员略微超过上限；上限用于抑制滥用，不是精确配额。
        if (store.reportsSince(member, clock.instant().minus(REPORT_WINDOW)) >= REPORT_LIMIT)
            throw new ReportLimitExceeded();
        var current = source(surface).lockPublic(surface,publicId);
        if (current.author()==member) throw new IllegalArgumentException("不能举报自己的内容");
        var caseId = store.publishedCase(current).orElseGet(()->registerLegacy(current));
        var entry = moderation.lock(caseId).orElseThrow(IllegalStateException::new);
        var candidate = entry.candidate();
        if (candidate.kind()!=current.kind() || candidate.authorId()!=current.author()
                || !candidate.title().equals(current.title()) || !candidate.content().equals(current.content())
                || entry.state()==ModerationReviewService.State.DELETED || entry.state()==ModerationReviewService.State.RESTRICTED
                || (entry.state()==ModerationReviewService.State.PENDING && !ReportSource.legacy(entry)))
            throw new IllegalStateException("公开版本已变化");
        store.insert(new Request(id,caseId,member,null,ref,reason,clock.instant()));
    }

    private UUID registerLegacy(ReportSource.Evidence evidence) {
        UUID id = evidence.publicationCommand()==null ? UUID.randomUUID() : evidence.publicationCommand();
        var candidate = new ContentRiskService.Candidate(id,evidence.author(),evidence.kind(),evidence.title(),evidence.content());
        var entry = new ModerationReviewService.Case(candidate,evidence.target(),evidence.version(),
                ReportSource.LEGACY + evidence.legacyData(),ModerationReviewService.State.PENDING);
        var assessment = new ContentRiskService.Assessment(candidate,ContentRiskService.Risk.UNKNOWN,"历史公开内容，未执行自动审核","");
        moderation.insert(new ModerationSubmissionService.Submission(entry,assessment,clock.instant()));
        return id;
    }

    public List<QueueItem> queue(boolean closed, int page) {
        if (page<0) throw new IllegalArgumentException();
        return store.queue(closed,page);
    }

    private ReportSource source(ModerationReviewService.Case item) {
        return source(ReportSource.surface(item.candidate().kind()));
    }

    public List<Notice> notices(long member, int page) {
        if (page<0) throw new IllegalArgumentException();
        return store.notices(member,page,clock.instant());
    }

    private boolean latest(ModerationReviewService.Decision decision) {
        var history=moderation.history(decision.caseId());
        return !history.isEmpty() && history.get(history.size()-1).commandId().equals(decision.commandId());
    }

    public void appeal(long member, UUID id, UUID original, String text) {
        var reason=reason(id,text);
        var decision=moderation.findDecision(original).orElseThrow(IllegalStateException::new);
        var entry=moderation.lock(decision.caseId()).orElseThrow(IllegalStateException::new);
        if (entry.candidate().authorId()!=member || decision.action()==ModerationReviewService.Action.APPROVE)
            throw new IllegalStateException();
        var previous=store.request(id,false);
        if (previous.isPresent()) {
            var request=previous.get();
            if (!original.equals(request.appealed()) || !request.reason().equals(reason)) throw new IllegalStateException();
            return;
        }
        Instant at=clock.instant();
        if (!latest(decision) || !at.isBefore(decision.at().plus(APPEAL_PERIOD))) throw new IllegalStateException();
        store.insert(new Request(id,decision.caseId(),null,original,"decision/"+original,reason,at));
    }

    private List<Outcome> outcomes(Request request, ModerationReviewService.Case entry,long admin) {
        if (store.resolved(request.id()).isPresent()) return List.of();
        if (request.appealed()!=null) {
            var decision=moderation.findDecision(request.appealed()).orElseThrow(IllegalStateException::new);
            if (decision.adminId()==admin) return List.of();
            return List.of(Outcome.UPHOLD,Outcome.OVERTURN);
        }
        return switch (entry.state()) {
            case DELETED, RESTRICTED -> List.of(Outcome.DISMISS);
            default -> List.of(Outcome.DISMISS,Outcome.RESTRICT,Outcome.DELETE);
        };
    }

    public void resolve(long admin, UUID requestId, UUID id, Outcome outcome, String raw) {
        String reason=reason(id,raw);
        if (outcome==null) throw new IllegalArgumentException();
        var request=store.request(requestId,true).orElseThrow(IllegalArgumentException::new);
        var prior=store.resolved(requestId);
        if (prior.isPresent()) {
            var r=prior.get();
            if (!id.equals(r.id()) || admin!=r.adminId() || outcome!=r.outcome() || !reason.equals(r.reason()))
                throw new IllegalStateException();
            return;
        }
        var entry=moderation.lock(request.caseId()).orElseThrow(IllegalStateException::new);
        if (!outcomes(request,entry,admin).contains(outcome) || moderation.findDecision(id).isPresent())
            throw new IllegalStateException();
        // Resolve under the case lock before applying the decision. Both writes roll back on failure.
        store.resolve(new Resolution(id,requestId,admin,outcome,reason,clock.instant()));
        switch(outcome) {
            case DELETE, RESTRICT -> review.decide(admin,id,request.caseId(),
                    outcome==Outcome.DELETE ? ModerationReviewService.Action.DELETE : ModerationReviewService.Action.RESTRICT,reason);
            case OVERTURN -> {
                var original=moderation.findDecision(request.appealed()).orElseThrow(IllegalStateException::new);
                if (original.action()==ModerationReviewService.Action.RESTRICT && latest(original)
                        && entry.state()==ModerationReviewService.State.RESTRICTED)
                    review.decide(admin,id,request.caseId(),ModerationReviewService.Action.APPROVE,reason);
            }
            default -> { }
        }
    }

    public ModerationTarget.Attachment attachment(UUID id,int index) {
        var request=store.request(id,false).orElseThrow(IllegalArgumentException::new);
        var entry=moderation.find(request.caseId()).orElseThrow(IllegalStateException::new).reviewCase();
        return source(entry).image(entry,index);
    }

    public Evidence evidence(UUID id,long admin) {
        var request = store.request(id,false).orElseThrow(IllegalArgumentException::new);
        var submission = moderation.find(request.caseId()).orElseThrow(IllegalStateException::new);
        var entry = submission.reviewCase();
        var assessment = submission.assessment();
        List<Event> timeline = new ArrayList<>();
        timeline.add(new Event(submission.createdAt(),ReportSource.legacy(entry)?"登记历史公开内容":"原始审核",
                "系统",assessment.reason(),request.caseId()));
        // Stable ordering also preserves causality when several writes share a millisecond.
        Map<UUID, Event> appeals = new LinkedHashMap<>();
        for (var item : store.requests(request.caseId())) {
            if (item.appealed() == null)
                timeline.add(new Event(item.at(), "举报", "会员 " + item.reporter(), item.reason(), item.id()));
            else
                appeals.put(item.appealed(), new Event(item.at(), "申诉", "会员 " + entry.candidate().authorId(),
                        item.reason(), item.id()));
        }
        Map<UUID, Resolution> resolutions = new LinkedHashMap<>();
        for (var item : store.resolutions(request.caseId())) resolutions.put(item.id(), item);
        for (var decision : moderation.history(request.caseId())) {
            timeline.add(new Event(decision.at(), decision.action().label(), "管理员 " + decision.adminId(),
                    decision.reason(), decision.commandId()));
            var resolution = resolutions.remove(decision.commandId());
            if (resolution != null) timeline.add(closure(resolution, decision.at()));
            var appeal = appeals.remove(decision.commandId());
            if (appeal != null) timeline.add(appeal);
        }
        timeline.addAll(appeals.values());
        for (var item : resolutions.values()) timeline.add(closure(item, item.at()));
        timeline.sort(Comparator.comparing(Event::at));
        return new Evidence(request.caseId(),entry.candidate().content(),assessment.risk().label(),assessment.reason(),
                assessment.evidence(),source(entry).images(entry),timeline,
                outcomes(request,entry,admin).stream().map(v->new Option(v,v.label())).toList(),request.reason());
    }

    private Event closure(Resolution item, Instant effectiveAt) {
        return new Event(effectiveAt, "结案：" + item.outcome().label(), "管理员 " + item.adminId(),
                item.reason(), item.id());
    }
}
