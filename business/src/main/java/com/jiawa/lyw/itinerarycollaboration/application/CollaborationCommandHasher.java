package com.jiawa.lyw.itinerarycollaboration.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 为协作写命令生成稳定摘要；摘要不保存邮箱等原始敏感输入。 */
public final class CollaborationCommandHasher {
    private static final String SEPARATOR = "\u001f";

    public String hash(String operation, long actorMemberId, long itineraryId, String payload) {
        if (operation == null || operation.isBlank() || actorMemberId <= 0 || itineraryId <= 0) {
            throw new IllegalArgumentException("command identity is required");
        }
        String canonical = String.join(SEPARATOR, operation, Long.toString(actorMemberId),
                Long.toString(itineraryId), payload == null ? "" : payload);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    canonical.getBytes(StandardCharsets.UTF_8)
            ));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
