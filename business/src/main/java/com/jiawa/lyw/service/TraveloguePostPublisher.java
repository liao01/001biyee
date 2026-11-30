package com.jiawa.lyw.service;

import com.jiawa.lyw.domain.Post;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.mapper.PostMapper;

import java.util.Date;
import java.util.function.LongSupplier;

/** Community-owned publication boundary for a user-confirmed travelogue. */
public class TraveloguePostPublisher {
    private final PostMapper posts;
    private final PostCategoryService categories;
    private final LongSupplier ids;

    public TraveloguePostPublisher(PostMapper posts, PostCategoryService categories, LongSupplier ids) {
        this.posts = posts;
        this.categories = categories;
        this.ids = ids;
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
}
