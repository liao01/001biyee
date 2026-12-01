package com.jiawa.lyw.discovery.infrastructure;

import com.jiawa.lyw.discovery.application.DiscoveryRebuild;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import com.jiawa.lyw.itinerary.application.PublicItineraryWithdrawn;
import com.jiawa.lyw.service.PublicPostDeleted;

/** Reconciles from MySQL again after transient search failures; MySQL remains authoritative. */
public final class DiscoverySync {
    private static final Logger LOG = LoggerFactory.getLogger(DiscoverySync.class);
    private final DiscoveryRebuild rebuild;

    public DiscoverySync(DiscoveryRebuild rebuild) { this.rebuild = rebuild; }

    @Scheduled(initialDelay = 5000, fixedDelayString = "${app.discovery.sync-delay-ms:300000}")
    public void reconcile() {
        try { rebuild.rebuild(); }
        catch (RuntimeException error) { LOG.warn("Discovery reconciliation failed; a later run will retry"); }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void withdrawn(PublicItineraryWithdrawn event) {
        try { rebuild.removeItinerary(event.publicId()); }
        catch (RuntimeException error) { LOG.warn("Discovery withdrawal synchronization failed; reconciliation will retry"); }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void deleted(PublicPostDeleted event) {
        try { rebuild.removePost(event.postId()); }
        catch (RuntimeException error) { LOG.warn("Discovery deletion synchronization failed; reconciliation will retry"); }
    }
}
