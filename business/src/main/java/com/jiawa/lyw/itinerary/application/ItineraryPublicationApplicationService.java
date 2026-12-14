package com.jiawa.lyw.itinerary.application;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 公开读模型只包含已发布快照，禁止下游复用行程私有详情。 */
public interface ItineraryPublicationApplicationService {
    record PublicationStatus(UUID publicId) {
    }

    record PublicationOutcome(UUID reviewId, boolean pendingReview) { }

    record PublicView(UUID publicId, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant publishedAt, PublicPlan plan) {
    }

    record PublicPlan(
            String title,
            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate startDate,
            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate endDate,
            String timeZone, String baseCurrency,
            List<PublicDestination> destinations, List<PublicDay> days
    ) {
        public PublicPlan {
            destinations = List.copyOf(destinations);
            days = List.copyOf(days);
        }
    }

    record PublicDestination(String name, String countryCode, String timeZone) {
    }

    record PublicDay(@JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate date, List<PublicItem> items) {
        public PublicDay {
            items = List.copyOf(items);
        }
    }

    record PublicItem(String title,
                      @JsonFormat(shape = JsonFormat.Shape.STRING) LocalTime startTime,
                      @JsonFormat(shape = JsonFormat.Shape.STRING) LocalTime endTime) {
    }

    PublicationStatus publicationStatus(long actorMemberId, long itineraryId);

    PublicationOutcome changePublication(long actorMemberId, long itineraryId,
                                         ItineraryCommands.CommandEnvelope<ItineraryCommands.ChangePublication> command);

    PublicView publicView(UUID publicId);

    Optional<PublicView> findPublicView(UUID publicId);

    /** Rechecks at most 100 published snapshots in one bounded application query. */
    List<PublicView> findPublicViews(List<UUID> publicIds);

    /** Enumerates currently published snapshots in public ID order for rebuildable projections. */
    List<PublicView> publicationsAfter(UUID after, int limit);

    ItineraryCommands.CommandResult copyPublication(long actorMemberId, UUID publicId, UUID commandId);

    record CopiedDestination(String name, Instant copiedAt) { }

    /** Only destinations of the member's own copies whose exact source version is still public. */
    List<CopiedDestination> copiedDestinations(long memberId, Instant after, Instant through);
}
