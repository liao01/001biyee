package com.jiawa.lyw.moderation.application;

import java.util.Map;
import java.util.Set;

/** Projects current moderation restrictions without exposing the review store. */
public interface ModerationVisibility {
    record CommentVersion(String content, long version) { }
    Set<String> hiddenComments(Map<String, CommentVersion> currentContentById);
}
