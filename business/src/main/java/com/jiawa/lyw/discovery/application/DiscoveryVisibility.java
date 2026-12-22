package com.jiawa.lyw.discovery.application;

import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Resolves search candidates against the current MySQL-backed public source. */
public final class DiscoveryVisibility {
    private final ItineraryPublicationApplicationService publications;

    public DiscoveryVisibility(ItineraryPublicationApplicationService publications) {
        this.publications = publications;
    }

    public List<PublicSearchDocument> currentItineraries(List<PublicSearchDocument> candidates) {
        return current(candidates, DiscoveryKind.ITINERARY);
    }

    public List<PublicSearchDocument> currentDestinations(List<PublicSearchDocument> candidates) {
        return current(candidates, DiscoveryKind.DESTINATION);
    }

    private List<PublicSearchDocument> current(List<PublicSearchDocument> candidates, DiscoveryKind kind) {
        record Key(UUID id, int position) {}
        var keys = new ArrayList<Key>();
        for (var candidate : candidates) {
            if (!kind.code().equals(candidate.type())) continue;
            try {
                if (kind == DiscoveryKind.ITINERARY) {
                    keys.add(new Key(UUID.fromString(candidate.id()), 0));
                } else if (candidate.id().length() >= 38 && candidate.id().charAt(36) == '-') {
                    keys.add(new Key(UUID.fromString(candidate.id().substring(0, 36)), Integer.parseInt(candidate.id().substring(37))));
                }
            } catch (IllegalArgumentException ignored) {
                // Malformed derived index entries never become public results.
            }
        }
        if (keys.isEmpty()) return List.of();
        var views = publications.findPublicViews(keys.stream().map(Key::id).distinct().toList()).stream()
                .collect(Collectors.toMap(ItineraryPublicationApplicationService.PublicView::publicId, view -> view));
        var result = new ArrayList<PublicSearchDocument>();
        for (var key : keys) {
            var view = views.get(key.id());
            if (view == null) continue;
            if (kind == DiscoveryKind.ITINERARY) result.add(PublicSearchDocument.itinerary(view));
            else if (key.position() >= 0 && key.position() < view.plan().destinations().size())
                result.add(PublicSearchDocument.destination(view, key.position()));
        }
        return List.copyOf(result);
    }
}
