package com.jiawa.lyw.itinerarycollaboration.application;

import com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver;

/** 把协作模块的已接受角色收敛为行程模块所需的最小访问结论。 */
public final class RepositoryBackedItineraryMemberAccessResolver implements ItineraryMemberAccessResolver {
    private final CollaborationRepository repository;

    public RepositoryBackedItineraryMemberAccessResolver(CollaborationRepository repository) {
        this.repository = repository;
    }

    @Override
    public Access findActiveAccess(long itineraryId, long memberId) {
        return repository.findActiveRole(itineraryId, memberId)
                .map(role -> role == com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole.EDITOR
                        ? Access.EDITOR : Access.READER)
                .orElse(Access.NONE);
    }

    @Override
    public java.util.Map<Long, Access> findActiveItineraries(long memberId) {
        return repository.findActiveMemberships(memberId).entrySet().stream().collect(
                java.util.stream.Collectors.toUnmodifiableMap(java.util.Map.Entry::getKey,
                        entry -> entry.getValue() == com.jiawa.lyw.itinerarycollaboration.domain.CollaborationModels.MemberRole.EDITOR
                                ? Access.EDITOR : Access.READER));
    }
}
