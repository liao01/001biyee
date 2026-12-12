package com.jiawa.lyw.identity.application;

/** Checks and locks the member account for the duration of the caller's publication transaction. */
public interface MemberPublicationAuthorization {
    void requireActiveForPublication(long memberId);
}
