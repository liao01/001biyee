package com.jiawa.lyw.itinerary.application;

import java.util.UUID;

/** A previously public snapshot was withdrawn in the current transaction. */
public record PublicItineraryWithdrawn(UUID publicId) { }
