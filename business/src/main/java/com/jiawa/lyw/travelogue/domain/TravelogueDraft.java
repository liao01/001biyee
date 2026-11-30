package com.jiawa.lyw.travelogue.domain;

/** A generated draft remains private until the author explicitly confirms publication. */
public record TravelogueDraft(long id, long itineraryId, long authorId, String title, String content,
                             String runId, String modelName, long version, Long postId) {
    public Publication preparePublication(long actor, long expectedVersion, boolean confirmed) {
        if (actor != authorId || !confirmed || title == null || title.isBlank()
                || content == null || content.isBlank()) {
            throw new IllegalArgumentException("游记发布信息无效");
        }
        if (version != expectedVersion || postId != null) {
            throw new IllegalStateException("游记已更新或发布");
        }
        return new Publication(title, content);
    }

    public record Publication(String title, String content) {
    }
}
