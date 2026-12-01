package com.jiawa.lyw.discovery.application;

import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.service.PublicPostLookup;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Rebuilds the disposable discovery projection from public application interfaces. */
public final class DiscoveryRebuild {
    @FunctionalInterface
    public interface BatchRebuilder {
        void rebuild(Consumer<Consumer<List<PublicSearchDocument>>> source);
    }

    private static final int PAGE_SIZE = 100;
    private final ItineraryPublicationApplicationService publications;
    private final PublishedTravelogueIds travelogues;
    private final PublicPostLookup posts;
    private final BatchRebuilder rebuild;
    private final Consumer<UUID> removeItinerary;
    private final java.util.function.LongConsumer removePost;

    public DiscoveryRebuild(ItineraryPublicationApplicationService publications, PublishedTravelogueIds travelogues,
                            PublicPostLookup posts, Consumer<List<PublicSearchDocument>> write) {
        this(publications, travelogues, posts, write, id -> {}, id -> {});
    }

    public DiscoveryRebuild(ItineraryPublicationApplicationService publications, PublishedTravelogueIds travelogues,
                            PublicPostLookup posts, Consumer<List<PublicSearchDocument>> write,
                            Consumer<UUID> removeItinerary, java.util.function.LongConsumer removePost) {
        this(publications, travelogues, posts, source -> {
            var all = new ArrayList<PublicSearchDocument>();
            source.accept(all::addAll);
            write.accept(all);
        }, removeItinerary, removePost, true);
    }

    private DiscoveryRebuild(ItineraryPublicationApplicationService publications, PublishedTravelogueIds travelogues,
                             PublicPostLookup posts, BatchRebuilder rebuild,
                             Consumer<UUID> removeItinerary, java.util.function.LongConsumer removePost, boolean ignored) {
        this.publications = publications; this.travelogues = travelogues; this.posts = posts;
        this.rebuild = rebuild; this.removeItinerary = removeItinerary; this.removePost = removePost;
    }

    public static DiscoveryRebuild batching(ItineraryPublicationApplicationService publications, PublishedTravelogueIds travelogues,
                                             PublicPostLookup posts, BatchRebuilder rebuild,
                                             Consumer<UUID> removeItinerary, java.util.function.LongConsumer removePost) {
        return new DiscoveryRebuild(publications, travelogues, posts, rebuild, removeItinerary, removePost, true);
    }

    public void rebuild() { rebuild.rebuild(this::readPages); }

    private void readPages(Consumer<List<PublicSearchDocument>> write) {
        UUID after = null;
        while (true) {
            var page = publications.publicationsAfter(after, PAGE_SIZE);
            if (page.isEmpty()) break;
            var docs = new ArrayList<PublicSearchDocument>();
            for (var publication : page) {
                docs.add(PublicSearchDocument.itinerary(publication));
                if (docs.size() == PAGE_SIZE) { write.accept(List.copyOf(docs)); docs.clear(); }
                for (int i = 0; i < publication.plan().destinations().size(); i++) {
                    docs.add(PublicSearchDocument.destination(publication, i));
                    if (docs.size() == PAGE_SIZE) { write.accept(List.copyOf(docs)); docs.clear(); }
                }
            }
            if (!docs.isEmpty()) write.accept(List.copyOf(docs));
            after = page.get(page.size() - 1).publicId();
        }
        long postId = 0;
        while (true) {
            var ids = travelogues.after(postId, PAGE_SIZE);
            if (ids.isEmpty()) break;
            var docs = posts.find(ids).stream().map(post -> new PublicSearchDocument(DiscoveryKind.TRAVELOGUE.code(),
                    Long.toString(post.id()), post.title(), List.of(), post.content())).toList();
            write.accept(docs);
            postId = ids.get(ids.size() - 1);
        }
    }

    public void removeItinerary(UUID id) { removeItinerary.accept(id); }
    public void removePost(long id) { removePost.accept(id); }
}
