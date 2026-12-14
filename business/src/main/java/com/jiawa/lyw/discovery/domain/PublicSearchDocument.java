package com.jiawa.lyw.discovery.domain;

import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService.PublicView;

import java.util.List;

/** Search projection: intentionally does not carry the full public itinerary snapshot. */
public record PublicSearchDocument(String type, String id, String title, List<String> destinations, String content, String sourceTitle) {
    public PublicSearchDocument {
        destinations = List.copyOf(destinations);
        content = content == null ? "" : content;
        sourceTitle = sourceTitle == null ? "" : sourceTitle;
    }

    public PublicSearchDocument(String type, String id, String title, List<String> destinations) {
        this(type, id, title, destinations, "", "");
    }

    public PublicSearchDocument(String type, String id, String title, List<String> destinations, String content) {
        this(type, id, title, destinations, content, "");
    }

    public static PublicSearchDocument itinerary(PublicView publication) {
        return new PublicSearchDocument(DiscoveryKind.ITINERARY.code(), publication.publicId().toString(), publication.plan().title(),
                publication.plan().destinations().stream().map(destination -> destination.name()).toList());
    }

    public static PublicSearchDocument destination(PublicView publication, int position) {
        var destination = publication.plan().destinations().get(position);
        return new PublicSearchDocument(DiscoveryKind.DESTINATION.code(), publication.publicId() + "-" + position,
                destination.name(), List.of(destination.name()), "", publication.plan().title());
    }
}
