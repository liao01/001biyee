package com.jiawa.lyw.service;

import com.jiawa.lyw.domain.PostExample;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.mapper.PostMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/** The community module alone decides whether a post is currently public. */
@Service
public class PublicPostLookup {
    public record PublicPost(long id, String title, String content, String category) { }

    private final PostMapper mapper;

    public PublicPostLookup(PostMapper mapper) {
        this.mapper = mapper;
    }

    public List<PublicPost> find(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        if (ids.size() > 100) throw new IllegalArgumentException("Too many post IDs");
        var query = new PostExample();
        query.createCriteria().andIdIn(ids).andStatusEqualTo(PostStatusEnum.OPEN.getCode());
        return mapper.selectByExampleWithBLOBs(query).stream()
                .map(post -> new PublicPost(post.getId(), post.getTitle(), post.getContent(), post.getCategoryCode()))
                .toList();
    }
}
