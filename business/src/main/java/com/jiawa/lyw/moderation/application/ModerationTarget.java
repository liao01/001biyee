package com.jiawa.lyw.moderation.application;

/** Formal boundary owned by the source domain; implementations must verify the permit and current source state. */
public interface ModerationTarget {
    record Attachment(String mediaType, byte[] bytes) { }
    ContentRiskService.Kind kind();
    void apply(ModerationReviewService.Case reviewed, ModerationReviewService.Action action, ModerationPermit permit);
    default int attachmentCount(ModerationReviewService.Case reviewed) { return 0; }
    default Attachment attachment(ModerationReviewService.Case reviewed, int index) {
        throw new IllegalArgumentException("审核附件不存在");
    }
}
