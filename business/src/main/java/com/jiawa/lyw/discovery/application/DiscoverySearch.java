package com.jiawa.lyw.discovery.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import java.util.Base64;
import java.util.List;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Keeps index pagination stable while rechecking every returned candidate. */
public final class DiscoverySearch {
    public record Page(List<PublicSearchDocument> items, String nextCursor) { }
    private record Cursor(String snapshot, String type, String keyword, List<String> after) { }
    private final DiscoveryIndex index;
    private final DiscoveryVisibility itineraries;
    private final TravelogueVisibility travelogues;
    private final ObjectMapper json;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec cursorKey;

    public DiscoverySearch(DiscoveryIndex index, DiscoveryVisibility itineraries,
                           TravelogueVisibility travelogues, ObjectMapper json) {
        this.index = index;
        this.itineraries = itineraries;
        this.travelogues = travelogues;
        this.json = json;
        byte[] key = new byte[32];
        random.nextBytes(key);
        this.cursorKey = new SecretKeySpec(key, "AES");
    }

    public Page search(String type, String keyword, String cursor, int limit) {
        var kind = DiscoveryKind.fromCode(type);
        if (keyword == null || keyword.length() > 200
                || limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid discovery query");
        Cursor state = cursor == null || cursor.isBlank() ? new Cursor(index.openSnapshot(), type, keyword, null) : decode(cursor);
        if (!type.equals(state.type()) || !keyword.equals(state.keyword())) throw new IllegalArgumentException("Cursor does not match query");
        boolean retained = false;
        try {
        var candidates = index.search(state.snapshot(), keyword, type, state.after(), limit);
        var current = switch (kind) {
            case ITINERARY -> itineraries.currentItineraries(candidates.hits());
            case DESTINATION -> itineraries.currentDestinations(candidates.hits());
            case TRAVELOGUE -> travelogues.current(candidates.hits());
        };
        String next = candidates.nextSort() != null
                ? encode(new Cursor(state.snapshot(), type, keyword, candidates.nextSort())) : null;
        retained = next != null;
        return new Page(current, next);
        } catch (RuntimeException failure) {
            try { index.closeSnapshot(state.snapshot()); }
            catch (RuntimeException closeFailure) { failure.addSuppressed(closeFailure); }
            retained = true;
            throw failure;
        } finally {
            if (!retained) index.closeSnapshot(state.snapshot());
        }
    }

    public void closeCursor(String cursor) { index.closeSnapshot(decode(cursor).snapshot()); }

    private String encode(Cursor cursor) {
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, cursorKey, new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(json.writeValueAsBytes(cursor));
            byte[] token = java.nio.ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        }
        catch (Exception error) { throw new IllegalStateException("Cannot encode discovery cursor", error); }
    }

    private Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank() || cursor.length() > 32768) throw new IllegalArgumentException("Invalid discovery cursor");
        try {
            byte[] token = Base64.getUrlDecoder().decode(cursor);
            if (token.length < 29) throw new IllegalArgumentException("Invalid discovery cursor");
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, cursorKey, new GCMParameterSpec(128, token, 0, 12));
            var result = json.readValue(cipher.doFinal(token, 12, token.length - 12), Cursor.class);
            if (result.snapshot() == null || result.snapshot().isBlank() || result.snapshot().length() > 16384
                    || result.after() == null || result.after().size() != 2) throw new IllegalArgumentException("Invalid discovery cursor");
            return result;
        } catch (Exception error) { throw new IllegalArgumentException("Invalid discovery cursor"); }
    }
}
