package com.jiawa.lyw.discovery.application;

import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.service.PublicPostLookup;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Rehydrates only still-linked and currently public travelogues. */
public final class TravelogueVisibility {
    private final PublishedTravelogueIds links;
    private final PublicPostLookup posts;

    public TravelogueVisibility(PublishedTravelogueIds links, PublicPostLookup posts) {
        this.links = links;
        this.posts = posts;
    }

    public List<PublicSearchDocument> current(List<PublicSearchDocument> candidates) {
        if (candidates.size() > 100) throw new IllegalArgumentException("Too many search candidates");
        var ids = new ArrayList<Long>();
        for (var candidate : candidates) {
            if (!DiscoveryKind.TRAVELOGUE.code().equals(candidate.type())) continue;
            try {
                long id = Long.parseLong(candidate.id());
                if (id > 0) ids.add(id);
            } catch (NumberFormatException ignored) { }
        }
        var stillLinked = links.linked(ids).stream().collect(Collectors.toSet());
        var current = posts.find(ids).stream().filter(post -> stillLinked.contains(post.id()))
                .collect(Collectors.toMap(PublicPostLookup.PublicPost::id, post -> post));
        return ids.stream().filter(current::containsKey).map(id -> {
            var post = current.get(id);
            return new PublicSearchDocument(DiscoveryKind.TRAVELOGUE.code(), Long.toString(id), post.title(), List.of());
        }).toList();
    }
}
