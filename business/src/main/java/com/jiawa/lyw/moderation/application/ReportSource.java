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
    Evidence lockPublic(Surface surface, String publicId);
    void applyLegacy(ModerationReviewService.Case item, ModerationReviewService.Action action, ModerationPermit permit);
    default int images(ModerationReviewService.Case item) { return 0; }
    default ModerationTarget.Attachment image(ModerationReviewService.Case item, int index) {
        throw new IllegalArgumentException("无图片");
    }
}
