package com.trevorism.service

import com.trevorism.model.OpenBounty
import com.trevorism.model.WorkItem
import groovy.transform.TypeChecked
import jakarta.inject.Singleton
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.math.RoundingMode
import java.util.concurrent.ConcurrentHashMap

@Singleton
@TypeChecked
class BountyBadges {

    static final long SNAPSHOT_MILLIS = 60_000L
    static final String LABEL = "bounty"
    static final String CLAIMABLE_COLOR = "#2ea44f"
    static final String QUIET_COLOR = "#8b949e"

    private static final Logger log = LoggerFactory.getLogger(BountyBadges)

    static class Snapshot {
        long takenAt
        List<OpenBounty> bounties
    }

    private final BountyService bounties
    private final ConcurrentHashMap<String, Snapshot> snapshots = new ConcurrentHashMap<>()

    BountyBadges(BountyService bounties) {
        this.bounties = bounties
    }

    String badgeFor(String itemId, String networkName) {
        if (!DocketClient.isItemId(itemId)) {
            throw new IllegalArgumentException("'${itemId}' is not a docket item id")
        }
        String feed = WorkItem.FEED_PREFIX + itemId
        long now = now()
        List<OpenBounty> onItem
        try {
            onItem = lockedOn(networkName, now).findAll { OpenBounty bounty -> bounty.feedName == feed }
        } catch (IllegalArgumentException e) {
            throw e
        } catch (Exception e) {
            log.warn("Could not read the bounties on {} for its badge: {}", feed, e.message)
            return BadgeSvg.render(LABEL, "unavailable", QUIET_COLOR)
        }
        List<OpenBounty> claimable = onItem.findAll { OpenBounty bounty -> bounty.deadline > now }
        if (claimable) {
            BigInteger total = claimable.inject(BigInteger.ZERO) { BigInteger sum, OpenBounty bounty ->
                sum + (bounty.lovelace ?: BigInteger.ZERO)
            } as BigInteger
            return BadgeSvg.render(LABEL, "${ada(total)} ADA".toString(), CLAIMABLE_COLOR)
        }
        return BadgeSvg.render(LABEL, onItem ? "expired" : "closed", QUIET_COLOR)
    }

    static String ada(BigInteger lovelace) {
        return new BigDecimal(lovelace).movePointLeft(6).setScale(6, RoundingMode.UNNECESSARY).stripTrailingZeros().toPlainString()
    }

    protected long now() {
        return System.currentTimeMillis()
    }

    private List<OpenBounty> lockedOn(String networkName, long now) {
        Snapshot held = snapshots.get(networkName)
        if (held != null && now - held.takenAt < SNAPSHOT_MILLIS) {
            return held.bounties
        }
        List<OpenBounty> fresh = bounties.lockedAt(networkName)
        snapshots.put(networkName, new Snapshot(takenAt: now, bounties: fresh))
        return fresh
    }
}
