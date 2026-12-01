package com.jiawa.lyw.discovery.application;

import com.jiawa.lyw.discovery.domain.PublicSearchDocument;
import java.util.List;

/** Search is a derived external index, never the source of publication state. */
public interface DiscoveryIndex {
    final class SnapshotExpired extends IllegalArgumentException {
        public SnapshotExpired() { super("Search snapshot expired; restart the search"); }
    }
    record CandidatePage(List<PublicSearchDocument> hits, List<String> nextSort) { }
    String openSnapshot();
    default void closeSnapshot(String snapshot) { }
    CandidatePage search(String snapshot, String keyword, String type, List<String> after, int size);
}
