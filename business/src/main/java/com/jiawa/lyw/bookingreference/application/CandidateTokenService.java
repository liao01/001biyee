package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CandidateDraft;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.VerifiedCandidate;

import java.time.Instant;

/** 签发和校验一次性候选快照；签名验证与到期验证分开，支持合法命令重放。 */
public interface CandidateTokenService {
    String issue(CandidateDraft candidate, Instant expiresAt);

    VerifiedCandidate verifySignature(String token);

    void requireUnexpired(VerifiedCandidate candidate, Instant now);
}
