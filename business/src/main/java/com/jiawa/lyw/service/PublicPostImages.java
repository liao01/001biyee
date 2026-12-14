package com.jiawa.lyw.service;

import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.mapper.PostMapperCust;
import org.springframework.stereotype.Service;

/** Decides whether a stored post image URL is still linked to a public post. */
@Service
public class PublicPostImages {
    private final PostMapperCust posts;

    public PublicPostImages(PostMapperCust posts) { this.posts = posts; }

    public boolean isPublic(String url) {
        return posts.countPublicImage(url, PostStatusEnum.OPEN.getCode()) > 0;
    }
}
