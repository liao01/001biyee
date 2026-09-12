package com.jiawa.lyw.identity.application;

import java.util.Optional;

/** 为受控协作场景查询已验证会员的最小展示资料。 */
public interface MemberDirectoryApplicationService {
    record MemberEntry(long memberId, String displayName) {
    }

    Optional<MemberEntry> findVerifiedByEmail(String email);
}
