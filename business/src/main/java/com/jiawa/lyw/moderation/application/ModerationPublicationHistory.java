package com.jiawa.lyw.moderation.application;

import java.util.UUID;

/** Immutable audit evidence used while the caller holds the case lock. */
public interface ModerationPublicationHistory {
    boolean wasApproved(UUID caseId);
    boolean wasPublished(UUID caseId);
    /** Successful itinerary review transitions after the original publication; caller holds the case lock. */
    long itineraryTransitionsAfterFirstPublication(UUID caseId);
}
