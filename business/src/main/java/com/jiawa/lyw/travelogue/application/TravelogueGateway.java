package com.jiawa.lyw.travelogue.application;

/** External text generation is isolated from persistence and publishing. */
public interface TravelogueGateway {
    Generated generate(long actorMemberId, TravelogueInput input);

    record Generated(String title, String content, String runId, String modelName) {
    }
}
