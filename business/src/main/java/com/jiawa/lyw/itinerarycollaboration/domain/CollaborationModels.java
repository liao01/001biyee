package com.jiawa.lyw.itinerarycollaboration.domain;

import java.time.Instant;

/** 行程协作的供应商无关领域值。负责人不在此模型中重复存储。 */
public final class CollaborationModels {
    private CollaborationModels() {
    }

    public enum MemberRole {
        EDITOR,
        READER
    }

    public enum MemberState {
        INVITED,
        ACTIVE,
        DECLINED,
        REVOKED,
        REMOVED;

        public MemberState accept() {
            if (this != INVITED) {
                throw CollaborationModels.invalidState();
            }
            return ACTIVE;
        }

        public MemberState decline() {
            if (this != INVITED) {
                throw CollaborationModels.invalidState();
            }
            return DECLINED;
        }

        public MemberState revoke() {
            if (this != INVITED) {
                throw CollaborationModels.invalidState();
            }
            return REVOKED;
        }

        public MemberState remove() {
            if (this != ACTIVE) {
                throw CollaborationModels.invalidState();
            }
            return REMOVED;
        }

        public boolean active() {
            return this == ACTIVE;
        }
    }

    public enum ChangeType {
        INVITED,
        ACCEPTED,
        DECLINED,
        REVOKED,
        ROLE_CHANGED,
        REMOVED,
        OWNER_TRANSFERRED
    }

    public enum NotificationType {
        INVITATION_RECEIVED,
        INVITATION_ACCEPTED,
        INVITATION_DECLINED,
        INVITATION_REVOKED,
        ROLE_CHANGED,
        MEMBER_REMOVED,
        OWNERSHIP_TRANSFERRED
    }

    public record Member(
            long id,
            long itineraryId,
            long memberId,
            MemberRole role,
            MemberState state,
            long invitedByMemberId,
            Instant invitedAt,
            Instant acceptedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        public boolean active() {
            return state.active();
        }
    }

    private static CollaborationException invalidState() {
        return new CollaborationException(CollaborationError.INVALID_MEMBER_STATE, "成员关系状态无效");
    }
}
