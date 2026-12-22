package com.jiawa.lyw.discovery.application;

import java.util.List;

/** Filters linked post IDs by current publication state and literal text, in ID order. */
public interface PublicPostMatches {
    List<Long> matching(List<Long> ids, String keyword);
}
