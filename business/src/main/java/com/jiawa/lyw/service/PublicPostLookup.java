package com.jiawa.lyw.service;

import com.jiawa.lyw.domain.PostExample;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.mapper.PostMapper;
import com.jiawa.lyw.travelogue.application.TraveloguePostVisibility;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The community module alone decides whether a post is currently public. */
@Service
public class PublicPostLookup implements TraveloguePostVisibility {
    private static final int BATCH_SIZE = 100;
    public record PublicPost(long id, String title, String content, String category) { }

    private final PostMapper mapper;

    public PublicPostLookup(PostMapper mapper) {
        this.mapper = mapper;
    }

    public List<PublicPost> find(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        if (ids.size() > BATCH_SIZE) throw new IllegalArgumentException("Too many post IDs");
        return mapper.selectByExampleWithBLOBs(publicQuery(ids)).stream()
                .map(post -> new PublicPost(post.getId(), post.getTitle(), post.getContent(), post.getCategoryCode()))
                .toList();
    }

    @Override
    public Set<Long> visibleIds(List<Long> ids) {
        var visible = new HashSet<Long>();
        for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
            var batch = ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()));
            mapper.selectByExample(publicQuery(batch)).forEach(post -> visible.add(post.getId()));
        }
        return visible;
    }

    private static PostExample publicQuery(List<Long> ids) {
        var query = new PostExample();
        query.createCriteria().andIdIn(ids).andStatusEqualTo(PostStatusEnum.OPEN.getCode());
        return query;
    }
}
