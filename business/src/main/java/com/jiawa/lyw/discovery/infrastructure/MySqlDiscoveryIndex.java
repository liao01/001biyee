package com.jiawa.lyw.discovery.infrastructure;

import com.jiawa.lyw.discovery.application.DiscoveryIndex;
import com.jiawa.lyw.discovery.application.PublicPostMatches;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.itinerary.application.PublicPlanMatches;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueIds;
import org.springframework.dao.DataAccessException;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** Live keyset pagination. The encrypted cursor holds the deadline and last key, never a JDBC connection. */
final class MySqlDiscoveryIndex implements DiscoveryIndex {
    private final PublicPlanMatches plans;
    private final PublishedTravelogueIds links;
    private final PublicPostMatches posts;
    private final Clock clock;

    MySqlDiscoveryIndex(PublicPlanMatches plans, PublishedTravelogueIds links, PublicPostMatches posts, Clock clock) {
        this.plans = plans;
        this.links = links;
        this.posts = posts;
        this.clock = clock;
    }

    @Override
    public String openSnapshot() {
        return Long.toString(clock.instant().plusSeconds(120).toEpochMilli());
    }

    @Override
    public CandidatePage search(String snapshot, String keyword, String type, List<String> after, int size) {
        if (clock.millis() >= Long.parseLong(snapshot)) throw new SnapshotExpired();
        var kind = DiscoveryKind.fromCode(type);
        String term = keyword.strip();
        try {
            if (kind == DiscoveryKind.TRAVELOGUE) return travelogues(term, type, after, size);
            boolean destinations = kind == DiscoveryKind.DESTINATION;
            var rows = plans.after(term, destinations, after == null ? "" : after.get(0),
                    after == null ? -1 : Integer.parseInt(after.get(1)), size + 1);
            var hits = rows.stream().limit(size).map(row -> candidate(type, destinations
                    ? row.publicId() + "-" + row.position() : row.publicId())).toList();
            if (rows.size() <= size) return new CandidatePage(hits, null);
            var last = rows.get(size - 1);
            return new CandidatePage(hits, List.of(last.publicId(), Integer.toString(last.position())));
        } catch (DataAccessException failure) {
            throw new IllegalStateException("Discovery query unavailable", failure);
        }
    }

    private CandidatePage travelogues(String keyword, String type, List<String> after, int size) {
        long from = after == null ? 0 : Long.parseLong(after.get(0));
        var hits = new ArrayList<PublicSearchDocument>();
        while (true) {
            var ids = links.after(from, 100);
            if (ids.isEmpty()) break;
            for (long id : posts.matching(ids, keyword)) {
                if (hits.size() == size) {
                    return new CandidatePage(hits, List.of(hits.get(size - 1).id(), "0"));
                }
                hits.add(candidate(type, Long.toString(id)));
            }
            if (ids.size() < 100) break;
            from = ids.get(ids.size() - 1);
        }
        return new CandidatePage(hits, null);
    }

    private static PublicSearchDocument candidate(String type, String id) {
        return new PublicSearchDocument(type, id, "", List.of());
    }
}
