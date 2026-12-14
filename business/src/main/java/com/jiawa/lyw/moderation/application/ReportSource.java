package com.jiawa.lyw.moderation.application;

import java.util.UUID;

/** Source modules resolve a public reference under a row lock. No identity or evidence comes from the reporter. */
public interface ReportSource {
    enum Surface { POST, COMMENT, ITINERARY }
    record Evidence(ContentRiskService.Kind kind, String target, long author, long version, String title,
                    String content, UUID publicationCommand, String legacyData) { }

    String LEGACY = "legacy-public:";
    static boolean legacy(ModerationReviewService.Case item) { return item.candidatePayload().startsWith(LEGACY); }

    static Surface surface(ContentRiskService.Kind kind) {
        return switch (kind) {
            case ITINERARY -> Surface.ITINERARY;
            case COMMENT -> Surface.COMMENT;
            case POST, TRAVELOGUE -> Surface.POST;
        };
    }
    boolean supports(Surface surface);
    /** 不加锁读取公开内容，只用于定位审核案件；写入前必须再调用 {@link #lockPublic} 并核对结果。 */
    Evidence readPublic(Surface surface, String publicId);
    /** 锁定公开内容。调用方应先锁定已有审核案件，与审核决定的加锁顺序（案件在前、内容在后）一致。 */
    Evidence lockPublic(Surface surface, String publicId);
    void applyLegacy(ModerationReviewService.Case item, ModerationReviewService.Action action, ModerationPermit permit);
    default int images(ModerationReviewService.Case item) { return 0; }
    default ModerationTarget.Attachment image(ModerationReviewService.Case item, int index) {
        throw new IllegalArgumentException("无图片");
    }
}
