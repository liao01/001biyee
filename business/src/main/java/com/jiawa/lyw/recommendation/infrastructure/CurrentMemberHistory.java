package com.jiawa.lyw.recommendation.infrastructure;

import com.jiawa.lyw.itinerary.application.ItineraryPublicationApplicationService;
import com.jiawa.lyw.itineraryexecution.application.VisitedPlaces;
import com.jiawa.lyw.recommendation.application.CommunityPostSignals;
import com.jiawa.lyw.recommendation.application.MemberHistory;
import com.jiawa.lyw.recommendation.domain.HybridRanker.Kind;
import com.jiawa.lyw.recommendation.domain.HybridRanker.Signal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

@Component
public final class CurrentMemberHistory implements MemberHistory {
    private static final Logger LOG = LoggerFactory.getLogger(CurrentMemberHistory.class);
    private final CommunityPostSignals posts;
    private final ItineraryPublicationApplicationService publications;
    private final VisitedPlaces visits;

    public CurrentMemberHistory(CommunityPostSignals posts, ItineraryPublicationApplicationService publications,
                                VisitedPlaces visits) {
        this.posts = posts;
        this.publications = publications;
        this.visits = visits;
    }

    @Override
    public List<Signal> signals(long memberId, Instant now) {
        if (memberId <= 0) throw new IllegalArgumentException("会员无效");
        var result = new ArrayList<Signal>();
        for (var kind : Kind.values()) {
            var after = kind.after(now);
            try {
                switch (kind) {
                    case VIEW -> posts.viewed(memberId, after, now)
                            .forEach(c -> result.add(new Signal(kind, c.code(), c.at())));
                    case LIKE, FAVORITE -> posts.interacted(memberId,
                                    kind == Kind.LIKE ? CommunityPostSignals.Interaction.LIKE : CommunityPostSignals.Interaction.FAVORITE, after, now)
                            .forEach(c -> result.add(new Signal(kind, c.code(), c.at())));
                    case COPY -> publications.copiedDestinations(memberId, after, now)
                            .forEach(d -> result.add(new Signal(kind, d.name(), d.copiedAt())));
                    case VISIT -> visits.recent(memberId, after, now)
                            .forEach(p -> result.add(new Signal(kind, p.name(), p.visitedAt())));
                }
            } catch (DataAccessException unavailable) {
                LOG.warn("Recommendation signal unavailable: {}", kind);
            }
        }
        return List.copyOf(result);
    }
}
