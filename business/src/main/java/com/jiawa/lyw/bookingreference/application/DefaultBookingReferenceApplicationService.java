package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceError;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceException;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.itinerary.application.ItineraryArrangementApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryCommands;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** 预订参考的用例编排；行程只通过正式的安排追加接口参与同一事务。 */
public class DefaultBookingReferenceApplicationService implements BookingReferenceApplicationService {
    private final BookingReferenceRepository repository;
    private final ItineraryArrangementApplicationService arrangements;
    private final BookingReferenceSearchGateway gateway;
    private final BookingReferenceSearchCache cache;
    private final CandidateTokenService tokens;
    private final BookingReferenceCommandHasher hasher;
    private final ItineraryIdGenerator ids;
    private final Clock clock;
    private final Duration freshTtl;
    private final Duration fallbackTtl;

    public DefaultBookingReferenceApplicationService(
            BookingReferenceRepository repository,
            ItineraryArrangementApplicationService arrangements,
            BookingReferenceSearchGateway gateway,
            BookingReferenceSearchCache cache,
            CandidateTokenService tokens,
            BookingReferenceCommandHasher hasher,
            ItineraryIdGenerator ids,
            Clock clock,
            Duration freshTtl,
            Duration fallbackTtl
    ) {
        this.repository = repository;
        this.arrangements = arrangements;
        this.gateway = gateway;
        this.cache = cache;
        this.tokens = tokens;
        this.hasher = hasher;
        this.ids = ids;
        this.clock = clock;
        if (freshTtl == null || fallbackTtl == null || freshTtl.isNegative() || freshTtl.isZero()
                || fallbackTtl.compareTo(freshTtl) < 0) {
            throw new IllegalArgumentException("Booking reference cache TTL is invalid");
        }
        this.freshTtl = freshTtl;
        this.fallbackTtl = fallbackTtl;
    }

    @Override
    public BookingReferenceModels.SearchResponse search(
            long actorMemberId,
            long itineraryId,
            BookingReferenceModels.SearchQuery query
    ) {
        arrangements.requireReferenceDay(actorMemberId, itineraryId, query.targetDayId());
        Instant now = clock.instant();
        BookingReferenceModels.SearchCacheKey key = key(query);
        Optional<BookingReferenceModels.CachedSearch> cached = cache.find(key);
        if (cached.isPresent() && cached.get().freshUntil().isAfter(now)) {
            return response(BookingReferenceModels.SearchStatus.CACHED, cached.get(), false);
        }
        try {
            List<BookingReferenceModels.CandidateDraft> candidates = gateway.search(query);
            BookingReferenceModels.CachedSearch saved = new BookingReferenceModels.CachedSearch(
                    candidates, now.plus(freshTtl), now.plus(fallbackTtl)
            );
            cache.put(key, saved, fallbackTtl);
            return response(BookingReferenceModels.SearchStatus.LIVE, saved, false);
        } catch (BookingReferenceException exception) {
            if (cached.isPresent() && cached.get().validUntil().isAfter(now)) {
                return response(BookingReferenceModels.SearchStatus.CACHED, cached.get(), true);
            }
            return BookingReferenceModels.SearchResponse.manualRequired();
        }
    }

    @Override
    public List<BookingReferenceModels.ConfirmedReference> list(long actorMemberId, long itineraryId) {
        arrangements.requireReferenceItinerary(actorMemberId, itineraryId);
        List<BookingReferenceModels.ConfirmedReference> references = repository.findByItinerary(itineraryId);
        return references;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingReferenceModels.ConfirmationResult confirmExternal(
            long actorMemberId,
            long itineraryId,
            BookingReferenceModels.ConfirmExternal command
    ) {
        BookingReferenceModels.VerifiedCandidate verified = tokens.verifySignature(command.candidateToken());
        BookingReferenceModels.CandidateDraft candidate = verified.candidate();
        String requestHash = hasher.hashExternal(actorMemberId, itineraryId, command.dayId(), candidate);
        Optional<BookingReferenceModels.ConfirmedReference> existing = repository.findByConfirmationCommand(command.commandId());
        if (existing.isPresent()) {
            return replayExisting(actorMemberId, itineraryId, command.commandId(), command.expectedVersion(),
                    command.dayId(), candidate, requestHash, existing.get());
        }
        tokens.requireUnexpired(verified, clock.instant());
        return confirmNew(actorMemberId, itineraryId, command.commandId(), command.expectedVersion(), command.dayId(),
                candidate, requestHash);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingReferenceModels.ConfirmationResult confirmManual(
            long actorMemberId,
            long itineraryId,
            BookingReferenceModels.ConfirmManual command
    ) {
        BookingReferenceModels.CandidateDraft candidate = BookingReferenceModels.manualDraft(
                command.reference(), clock.instant()
        );
        String requestHash = hasher.hashManual(actorMemberId, itineraryId, command.dayId(), candidate);
        Optional<BookingReferenceModels.ConfirmedReference> existing = repository.findByConfirmationCommand(command.commandId());
        if (existing.isPresent()) {
            return replayExisting(actorMemberId, itineraryId, command.commandId(), command.expectedVersion(),
                    command.dayId(), candidate, requestHash, existing.get());
        }
        return confirmNew(actorMemberId, itineraryId, command.commandId(), command.expectedVersion(), command.dayId(),
                candidate, requestHash);
    }

    private BookingReferenceModels.ConfirmationResult confirmNew(
            long actorMemberId,
            long itineraryId,
            UUID commandId,
            long expectedVersion,
            long dayId,
            BookingReferenceModels.CandidateDraft candidate,
            String requestHash
    ) {
        ItineraryArrangementApplicationService.ReferenceDay day = arrangements.requireReferenceDay(
                actorMemberId, itineraryId, dayId
        );
        ItineraryCommands.CommandResult item = appendItem(
                actorMemberId, itineraryId, commandId, expectedVersion, candidate, day
        );
        Instant now = clock.instant();
        BookingReferenceModels.NewConfirmedReference reference = new BookingReferenceModels.NewConfirmedReference(
                ids.nextId(), itineraryId, day.dayId(), requiredItemId(item), candidate, commandId,
                requestHash, actorMemberId, now
        );
        try {
            repository.insert(reference);
            return new BookingReferenceModels.ConfirmationResult(
                    reference.id(), item.itemId(), item.version(), item.replayed()
            );
        } catch (DuplicateKeyException conflict) {
            BookingReferenceModels.ConfirmedReference existing = repository.findByConfirmationCommand(commandId)
                    .orElseThrow(() -> conflict);
            return replayExisting(actorMemberId, itineraryId, commandId, expectedVersion, dayId,
                    candidate, requestHash, existing);
        }
    }

    private BookingReferenceModels.ConfirmationResult replayExisting(
            long actorMemberId,
            long itineraryId,
            UUID commandId,
            long expectedVersion,
            long dayId,
            BookingReferenceModels.CandidateDraft candidate,
            String requestHash,
            BookingReferenceModels.ConfirmedReference existing
    ) {
        if (existing.confirmedByMemberId() != actorMemberId || !existing.requestHash().equals(requestHash)
                || existing.itineraryId() != itineraryId || existing.dayId() != dayId) {
            throw idempotencyConflict();
        }
        ItineraryArrangementApplicationService.ReferenceDay day = arrangements.requireReferenceDay(
                actorMemberId, itineraryId, existing.dayId()
        );
        ItineraryCommands.CommandResult item = appendItem(
                actorMemberId, itineraryId, commandId, expectedVersion, candidate, day
        );
        if (!item.replayed() || item.itemId() == null || item.itemId() != existing.itemId()) {
            throw idempotencyConflict();
        }
        return new BookingReferenceModels.ConfirmationResult(existing.id(), existing.itemId(), item.version(), true);
    }

    private ItineraryCommands.CommandResult appendItem(
            long actorMemberId,
            long itineraryId,
            UUID commandId,
            long expectedVersion,
            BookingReferenceModels.CandidateDraft candidate,
            ItineraryArrangementApplicationService.ReferenceDay day
    ) {
        ItineraryCommands.AddItem payload = new ItineraryCommands.AddItem(
                day.dayId(), itemTitle(candidate.title()), candidate.placeName(), null, null, null,
                sameCurrency(candidate.currency(), day.baseCurrency()) ? candidate.referencePrice() : null
        );
        return arrangements.appendReferenceItem(
                actorMemberId, itineraryId, new ItineraryCommands.CommandEnvelope<>(commandId, expectedVersion, payload)
        );
    }

    private BookingReferenceModels.SearchResponse response(
            BookingReferenceModels.SearchStatus status,
            BookingReferenceModels.CachedSearch search,
            boolean stale
    ) {
        return new BookingReferenceModels.SearchResponse(
                status,
                search.candidates().stream()
                        .map(candidate -> new BookingReferenceModels.Candidate(
                                tokens.issue(candidate, search.validUntil()), candidate
                        ))
                        .toList(),
                stale
        );
    }

    private static String itemTitle(String title) {
        return title.length() <= 120 ? title : title.substring(0, 120);
    }

    private static boolean sameCurrency(String candidateCurrency, String baseCurrency) {
        return candidateCurrency != null && baseCurrency != null
                && candidateCurrency.equals(baseCurrency.toUpperCase(Locale.ROOT));
    }

    private static long requiredItemId(ItineraryCommands.CommandResult result) {
        if (result.itemId() == null || result.itemId() <= 0) {
            throw new IllegalStateException("Itinerary item creation did not return an item id");
        }
        return result.itemId();
    }

    private static BookingReferenceModels.SearchCacheKey key(BookingReferenceModels.SearchQuery query) {
        String canonical = String.join("\u001f",
                query.type().name(), value(query.origin()), query.destination(), query.startDate().toString(),
                value(query.endDate() == null ? null : query.endDate().toString()), Integer.toString(query.limit())
        );
        try {
            return new BookingReferenceModels.SearchCacheKey(HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))
            ));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static BookingReferenceException idempotencyConflict() {
        return new BookingReferenceException(BookingReferenceError.IDEMPOTENCY_CONFLICT, "预订确认命令冲突");
    }
}
