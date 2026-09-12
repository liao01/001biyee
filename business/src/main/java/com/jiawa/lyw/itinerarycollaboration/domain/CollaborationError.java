package com.jiawa.lyw.itinerarycollaboration.domain;

/** 行程协作模块对外稳定的领域错误分类。 */
public enum CollaborationError {
    INVALID_MEMBER_STATE,
    INVALID_MEMBER_ROLE,
    INVITATION_NOT_FOUND,
    MEMBER_ALREADY_ACTIVE,
    MEMBER_NOT_ACTIVE,
    INVITEE_NOT_ELIGIBLE,
    OWNER_OPERATION_REQUIRED,
    IDEMPOTENCY_CONFLICT
}
