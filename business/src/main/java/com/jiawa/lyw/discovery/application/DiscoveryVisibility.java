package com.jiawa.lyw.discovery.application;

import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Resolves search candidates against the current MySQL-backed public source. */
public final class DiscoveryVisibility {
    private final ItineraryPublicationApplicationService publications;

    public DiscoveryVisibility(ItineraryPublicationApplicationService publications) {
        this.publications = publications;
    }

    public List<PublicSearchDocument> currentItineraries(List<PublicSearchDocument> candidates) {
        var result = new ArrayList<PublicSearchDocument>();
        for (var candidate : candidates) {
            if (!DiscoveryKind.ITINERARY.code().equals(candidate.type())) continue;
            UUID publicId;
            try {
                publicId = UUID.fromString(candidate.id());
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            publications.findPublicView(publicId).map(PublicSearchDocument::itinerary).ifPresent(result::add);
        }
        return List.copyOf(result);
    }

    public List<PublicSearchDocument> currentDestinations(List<PublicSearchDocument> candidates) {
        var result = new ArrayList<PublicSearchDocument>();
        for (var candidate : candidates) {
            if (!DiscoveryKind.DESTINATION.code().equals(candidate.type()) || candidate.id().length() < 38 || candidate.id().charAt(36) != '-') continue;
            try {
                var id = UUID.fromString(candidate.id().substring(0, 36));
                int position = Integer.parseInt(candidate.id().substring(37));
                var publication = publications.findPublicView(id);
                if (publication.isPresent() && position >= 0 && position < publication.get().plan().destinations().size())
                    result.add(PublicSearchDocument.destination(publication.get(), position));
            } catch (IllegalArgumentException ignored) {
                // Malformed derived index entries never become public results.
            }
        }
        return List.copyOf(result);
    }
}
