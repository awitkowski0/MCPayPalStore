package bond.thematic.paypalstore.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BillingTest {
    private static final long START = Billing.millis("2026-12-25T12:00:00Z");
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    /** Bought on Dec 25, first payment not reported yet. */
    private static PlayerSubscription bought() {
        PlayerSubscription sub = new PlayerSubscription();
        sub.itemId = "vip";
        sub.paypalSubscriptionId = "I-1";
        sub.startTime = START;
        sub.expiryTime = Billing.addPeriod(START, "MONTH", 1);
        sub.active = true;
        return sub;
    }

    private static boolean update(PlayerSubscription sub, String status, String paid, String next, long now) {
        return Billing.update(sub, status, paid, next, "MONTH", 1, now);
    }

    @Test
    void aMissingIntervalIsAMonth() {
        assertEquals("MONTH", Billing.interval(null));
        assertEquals("MONTH", Billing.interval(""));
        assertEquals("WEEK", Billing.interval("weekly"));
        assertEquals(1, Billing.count(0));
        assertEquals("month", Billing.describe(null, 0));
        assertEquals("3 months", Billing.describe("MONTH", 3));
        assertEquals(Billing.millis("2027-01-25T12:00:00Z"), Billing.addPeriod(START, null, 0));
    }

    @Test
    void aNewPriceNeedsANewPlan() {
        String key = Billing.planKey(false, 15, "USD", "MONTH", 1);
        assertEquals(key, Billing.planKey(false, 15.0, "USD", null, 0));
        assertNotEquals(key, Billing.planKey(false, 20, "USD", "MONTH", 1));
        assertNotEquals(key, Billing.planKey(true, 15, "USD", "MONTH", 1));
    }

    @Test
    void theFirstPaymentIsNotRewardedTwice() {
        PlayerSubscription sub = bought();
        assertFalse(update(sub, "ACTIVE", null, null, START));
        assertFalse(update(sub, "ACTIVE", "2026-12-25T12:01:00Z", "2027-01-25T10:00:00Z", START + HOUR));
        assertEquals(Billing.millis("2027-01-25T10:00:00Z"), sub.expiryTime);
        assertFalse(update(sub, "ACTIVE", "2026-12-25T12:01:00Z", "2027-01-25T10:00:00Z", START + 2 * HOUR));
    }

    @Test
    void aRenewalIsRewardedOnceAndMovesTheEnd() {
        PlayerSubscription sub = bought();
        update(sub, "ACTIVE", "2026-12-25T12:01:00Z", "2027-01-25T10:00:00Z", START);
        long later = Billing.millis("2027-01-25T11:00:00Z");
        assertFalse(Billing.lapsed(sub, later), "perks stay until the renewal is seen");
        assertTrue(update(sub, "ACTIVE", "2027-01-25T10:05:00Z", "2027-02-25T10:00:00Z", later));
        assertFalse(update(sub, "ACTIVE", "2027-01-25T10:05:00Z", "2027-02-25T10:00:00Z", later + HOUR));
        assertEquals(Billing.millis("2027-02-25T10:00:00Z"), sub.expiryTime);
    }

    @Test
    void aCancelledSubscriptionLastsToTheEndOfThePaidPeriod() {
        PlayerSubscription sub = bought();
        update(sub, "ACTIVE", "2026-12-25T12:01:00Z", "2027-01-25T10:00:00Z", START);
        update(sub, "CANCELLED", "2026-12-25T12:01:00Z", null, START + 5 * DAY);
        assertTrue(sub.active);
        assertFalse(Billing.lapsed(sub, sub.expiryTime - 1));
        assertTrue(Billing.lapsed(sub, sub.expiryTime + 1));
        assertFalse(Billing.worthPolling(sub));
        assertFalse(Billing.willCharge(sub));
    }

    @Test
    void aLatePaymentBringsThePerksBack() {
        PlayerSubscription sub = bought();
        update(sub, "ACTIVE", "2026-12-25T12:01:00Z", "2027-01-25T10:00:00Z", START);
        assertFalse(Billing.lapsed(sub, sub.expiryTime + 2 * DAY));
        assertTrue(Billing.lapsed(sub, sub.expiryTime + 4 * DAY));
        sub.active = false;
        assertTrue(Billing.worthPolling(sub));
        assertTrue(update(sub, "ACTIVE", "2027-01-30T10:00:00Z", "2027-02-25T10:00:00Z", Billing.millis("2027-01-30T11:00:00Z")));
        assertTrue(sub.active);
    }

    @Test
    void aSuspendedOneEndsWithThePeriodButCanBeSubscribedAgain() {
        PlayerSubscription sub = bought();
        update(sub, "SUSPENDED", null, null, START + DAY);
        assertTrue(Billing.lapsed(sub, sub.expiryTime + 1));
        assertTrue(Billing.worthPolling(sub));
        assertFalse(Billing.willCharge(sub));
    }

    @Test
    void anOpenLinkIsGivenUpOnlyWhenOldOrEnded() {
        PendingSubscription pending = new PendingSubscription("u", "vip", START);
        assertFalse(pending.abandoned("APPROVAL_PENDING", START + DAY));
        assertTrue(pending.abandoned("APPROVAL_PENDING", START + 4 * DAY));
        assertTrue(pending.abandoned("CANCELLED", START));
        assertEquals(5, pending.secondsToNextCheck(START + HOUR / 4));
        assertEquals(600, pending.secondsToNextCheck(START + HOUR));
    }
}
