package com.jiawa.lyw.service;

import com.jiawa.lyw.discovery.application.PublicPostTexts;
import com.jiawa.lyw.discovery.application.PublicPostMatches;
import com.jiawa.lyw.mapper.PostMapperCust;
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
public class PublicPostLookup implements TraveloguePostVisibility, PublicPostTexts, PublicPostMatches {
    private static final int BATCH_SIZE = 100;

    private final PostMapper mapper;

    private final PostMapperCust queries;

    public PublicPostLookup(PostMapper mapper, PostMapperCust queries) {
        this.mapper = mapper;
        this.queries = queries;
    }

    @Override
    public List<Long> matching(List<Long> ids, String keyword) {
        if (ids.size() > BATCH_SIZE) throw new IllegalArgumentException("Too many post IDs");
        return ids.isEmpty() ? List.of() : queries.matchingPublicIds(ids, keyword, PostStatusEnum.OPEN.getCode());
    }

    @Override
    public List<PublicPostText> find(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        if (ids.size() > BATCH_SIZE) throw new IllegalArgumentException("Too many post IDs");
        return mapper.selectByExampleWithBLOBs(publicQuery(ids)).stream()
                .map(post -> new PublicPostText(post.getId(), post.getTitle(), post.getContent()))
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
