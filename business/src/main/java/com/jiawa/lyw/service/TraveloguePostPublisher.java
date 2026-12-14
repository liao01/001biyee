package com.jiawa.lyw.service;

import com.jiawa.lyw.domain.Post;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.mapper.PostMapper;
import com.jiawa.lyw.mapper.PostMapperCust;
import com.jiawa.lyw.moderation.application.ModerationReviewService;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Date;
import java.util.function.LongSupplier;

/** Community-owned publication boundary for a user-confirmed travelogue. */
public class TraveloguePostPublisher {
    private final PostMapper posts;
    private final PostCategoryService categories;
    private final LongSupplier ids;
    private final PostMapperCust customPosts;
    private final ApplicationEventPublisher events;

    public TraveloguePostPublisher(PostMapper posts, PostCategoryService categories, LongSupplier ids) {
        this(posts, categories, ids, null, event -> { });
    }

    public TraveloguePostPublisher(PostMapper posts, PostCategoryService categories, LongSupplier ids,
                                   PostMapperCust customPosts, ApplicationEventPublisher events) {
        this.posts = posts;
        this.categories = categories;
        this.ids = ids;
        this.customPosts = customPosts;
        this.events = events;
    }

    public long publish(long actor, String category, String title, String content) {
        categories.requireEnabled(category);
        long id = ids.getAsLong();
        Date now = new Date();
        Post post = new Post();
        post.setId(id);
        post.setUserId(actor);
        post.setTitle(title);
        post.setContent(content);
        post.setCategoryCode(category);
        post.setStatus(PostStatusEnum.OPEN.getCode());
        post.setCreateTime(now);
        post.setUpdateTime(now);
        posts.insert(post);
        return id;
    }

    public void validateCategory(String category) { categories.requireEnabled(category); }

    public void restore(long actor, long postId, String category, String title, String content, boolean deleted) {
        String hidden = deleted ? PostStatusEnum.DELETE.getCode() : PostStatusEnum.GRASS.getCode();
        if (customPosts == null || customPosts.restoreExactTravelogue(postId, actor, title, content, category,
                PostStatusEnum.OPEN.getCode(), hidden) != 1)
            throw new IllegalStateException("公开游记已变更或不存在");
    }

    public void moderate(long actor, long postId, String title, String content, ModerationReviewService.Action action) {
        if (customPosts == null || action == ModerationReviewService.Action.APPROVE)
            throw new IllegalStateException("游记处置不可用");
        String status = action == ModerationReviewService.Action.DELETE ? PostStatusEnum.DELETE.getCode() : PostStatusEnum.GRASS.getCode();
        if (customPosts.moderateExactPost(postId, actor, status, PostStatusEnum.OPEN.getCode(), PostStatusEnum.GRASS.getCode(), title, content) != 1)
            throw new IllegalStateException("公开游记已变更");
        events.publishEvent(new PublicPostDeleted(postId));
    }
}
