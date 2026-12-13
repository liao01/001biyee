package com.jiawa.lyw.recommendation.infrastructure;

import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicView;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.recommendation.application.RecommendationSource;
import com.jiawa.lyw.recommendation.domain.ColdStartRanker.Candidate;
import com.jiawa.lyw.recommendation.domain.TravelPreferences.Pace;
import com.jiawa.lyw.service.PublicPostLookup;
import com.jiawa.lyw.service.PublicRecommendationPostLookup;
import com.jiawa.lyw.service.PublicPostSignals;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/** Enumerates application-owned public facts; never reads private itinerary or expense data. */
@Component
public final class PublicRecommendationSource implements RecommendationSource {
    private final ItineraryPublicationApplicationService publications;
    private final PublishedTravelogueIds links;
    private final PublicRecommendationPostLookup posts;
    private final PublicPostSignals signals;
    public PublicRecommendationSource(ItineraryPublicationApplicationService publications, PublishedTravelogueIds links,
                                      PublicRecommendationPostLookup posts, PublicPostSignals signals) {
        this.publications=publications; this.links=links; this.posts=posts; this.signals=signals;
    }

    @Override
    public void forEach(Consumer<Candidate> sink) {
        UUID after = null;
        while (true) {
            var page = publications.publicationsAfter(after, 100);
            if (page.isEmpty()) break;
            for (var view : page) {
                sink.accept(itinerary(view));
                for (int i=0; i<view.plan().destinations().size(); i++) sink.accept(destination(view, i));
            }
            after = page.get(page.size()-1).publicId();
        }
        long afterPost = 0;
        while (true) {
            var ids = links.after(afterPost, 100);
            if (ids.isEmpty()) break;
            var current = posts.find(ids);
            var popularity = popularity(current.stream().map(PublicPostLookup.PublicPost::id).toList());
            current.forEach(post -> sink.accept(travelogue(post, popularity.get(post.id()))));
            afterPost = ids.get(ids.size()-1);
        }
    }

    @Override
    public List<Candidate> current(List<Candidate> candidates) {
        var result = new ArrayList<Candidate>();
        var publicationIds = new LinkedHashSet<UUID>();
        for (var candidate : candidates) {
            if (!candidate.type().equals(DiscoveryKind.ITINERARY.code()) && !candidate.type().equals(DiscoveryKind.DESTINATION.code())) continue;
            try { publicationIds.add(UUID.fromString(candidate.id().substring(0, 36))); }
            catch (IllegalArgumentException | IndexOutOfBoundsException ignored) { }
        }
        Map<UUID, PublicView> currentPublications = publications.findPublicViews(List.copyOf(publicationIds)).stream()
                .collect(Collectors.toMap(PublicView::publicId, view -> view));
        var postIds = candidates.stream().filter(c -> c.type().equals(DiscoveryKind.TRAVELOGUE.code()))
                .map(c -> Long.parseLong(c.id())).toList();
        Set<Long> linked = Set.copyOf(links.linked(postIds));
        var currentPosts = posts.find(postIds).stream().filter(post -> linked.contains(post.id()))
                .collect(Collectors.toMap(PublicPostLookup.PublicPost::id, post -> post));
        var popularity = popularity(List.copyOf(currentPosts.keySet()));
        for (var candidate : candidates) {
            if (candidate.type().equals(DiscoveryKind.TRAVELOGUE.code())) {
                var post = currentPosts.get(Long.parseLong(candidate.id()));
                if (post != null) result.add(travelogue(post, popularity.get(post.id())));
            } else {
                try {
                    UUID id = UUID.fromString(candidate.id().substring(0, 36));
                    var view = currentPublications.get(id);
                    if (view == null) continue;
                    if (candidate.type().equals(DiscoveryKind.ITINERARY.code())) result.add(itinerary(view));
                    else if (candidate.type().equals(DiscoveryKind.DESTINATION.code())) {
                        int position = Integer.parseInt(candidate.id().substring(37));
                        if (position >= 0 && position < view.plan().destinations().size()) result.add(destination(view, position));
                    }
                } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) { }
            }
        }
        return List.copyOf(result);
    }

    private Map<Long, Integer> popularity(List<Long> ids) {
        try {
            return signals.popularity(ids);
        } catch (DataAccessException unavailable) {
            // Optional engagement data can be absent. Public visibility checks must still succeed.
            return Map.of();
        }
    }

    private static Candidate itinerary(PublicView view) {
        var plan = view.plan();
        Set<String> destinations = plan.destinations().stream().map(d -> d.name()).collect(Collectors.toSet());
        var details = new LinkedHashSet<String>(); add(details, plan.title());
        plan.days().forEach(day -> day.items().forEach(item -> add(details, item.title())));
        int itemCount = plan.days().stream().mapToInt(day -> day.items().size()).sum();
        Pace pace = itemCount == 0 || plan.days().isEmpty() ? null :
                itemCount <= 2 * plan.days().size() ? Pace.RELAXED :
                itemCount <= 4 * plan.days().size() ? Pace.BALANCED : Pace.FAST;
        int quality = ((plan.title()!=null && !plan.title().isBlank()) ? 1 : 0)
                + (!destinations.isEmpty() ? 1 : 0) + (itemCount > 0 ? 1 : 0);
        return new Candidate(DiscoveryKind.ITINERARY.code(), view.publicId().toString(), plan.title(), destinations, details,
                quality * 100 / 3, null, "", pace);
    }

    private static Candidate destination(PublicView view, int position) {
        var place = view.plan().destinations().get(position);
        int quality = ((place.name()!=null && !place.name().isBlank()) ? 1 : 0)
                + ((view.plan().title()!=null && !view.plan().title().isBlank()) ? 1 : 0)
                + ((place.countryCode()!=null && !place.countryCode().isBlank()) ? 1 : 0);
        return new Candidate(DiscoveryKind.DESTINATION.code(), view.publicId() + "-" + position, place.name(), Set.of(place.name()),
                Set.of(view.plan().title()), quality * 100 / 3, null, view.plan().title(), null);
    }

    private static Candidate travelogue(PublicPostLookup.PublicPost post, Integer popularity) {
        var text = new LinkedHashSet<String>(); add(text, post.title()); add(text, post.category());
        if (post.content()!=null) add(text, post.content().substring(0, Math.min(2000, post.content().length())));
        int quality = ((post.title()!=null && !post.title().isBlank()) ? 1 : 0)
                + ((post.content()!=null && !post.content().isBlank()) ? 1 : 0)
                + ((post.category()!=null && !post.category().isBlank()) ? 1 : 0);
        return new Candidate(DiscoveryKind.TRAVELOGUE.code(), Long.toString(post.id()), post.title() == null ? "" : post.title(), text, text,
                quality * 100 / 3, popularity, "", null, post.category());
    }

    private static void add(Set<String> values, String text) { if (text != null && !text.isBlank()) values.add(text); }
}
