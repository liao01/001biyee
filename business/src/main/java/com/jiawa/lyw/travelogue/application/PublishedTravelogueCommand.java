package com.jiawa.lyw.travelogue.application;

import java.util.Optional;
import java.util.UUID;

/** Associates a public community post with the originating publication command. */
public interface PublishedTravelogueCommand {
    Optional<UUID> findByPost(long postId);
}
