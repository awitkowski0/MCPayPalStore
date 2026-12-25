package bond.thematic.paypalstore.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bond.thematic.paypalstore.billing.Billing;
import bond.thematic.paypalstore.billing.Intro;
import bond.thematic.paypalstore.billing.PlayerSubscription;
import com.google.gson.Gson;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class OfferTest {
    private static final long START = Instant.parse("2026-12-25T12:00:00Z").toEpochMilli();

    private static StoreConfig.StoreItem item(String json) {
        return new Gson().fromJson(json, StoreConfig.StoreItem.class);
    }

    private static Intro threeMonthsFor30() {
        Intro intro = new Intro();
        intro.price = 30;
        intro.intervalCount = 3;
        return intro;
    }

    @Test
    void anOfferLeavesTheStoreOnItsDate() {
        StoreConfig.StoreItem offer = item("{\"id\":\"vip3\",\"availableUntil\":\"2027-02-25T23:59:59-05:00\"}");
        long end = Instant.parse("2027-02-26T04:59:59Z").toEpochMilli();
        assertTrue(offer.offeredAt(end - 1));
        assertFalse(offer.offeredAt(end));
        assertTrue(item("{\"id\":\"vip\"}").offeredAt(end));
        assertFalse(item("{\"id\":\"vip\",\"availableUntil\":\"soon\"}").offeredAt(0), "a bad date must not sell forever");
    }

    @Test
    void itemsShareTheirPerksOnlyWhenTheySaySo() {
        StoreConfig.ConfigData data = new StoreConfig.ConfigData();
        data.items.clear();
        data.items.add(item("{\"id\":\"vip\",\"perks\":\"vip\"}"));
        data.items.add(item("{\"id\":\"vip3\",\"perks\":\"vip\"}"));
        data.items.add(item("{\"id\":\"mvp\"}"));
        StoreConfig.use(data);
        assertTrue(StoreConfig.samePerks("vip", "vip3"));
        assertTrue(StoreConfig.samePerks("gone", "gone"));
        assertFalse(StoreConfig.samePerks("vip", "mvp"));
        assertFalse(StoreConfig.samePerks("mvp", "gone"));
    }

    @Test
    void theTermsSayBothPrices() {
        assertEquals("30.00 USD for 3 months, then 15.00 USD / month", Billing.terms(15, "USD", "MONTH", 1, threeMonthsFor30()));
        assertEquals("15.00 USD / month", Billing.terms(15, "USD", null, 1, null));
    }

    @Test
    void anIntroNeedsItsOwnPlan() {
        String plain = Billing.planKey(false, 15, "USD", "MONTH", 1);
        assertEquals(plain, Billing.planKey(false, 15, "USD", "MONTH", 1, null), "plans already made stay in use");
        assertNotEquals(plain, Billing.planKey(false, 15, "USD", "MONTH", 1, threeMonthsFor30()));
    }

    @Test
    void theIntroLastsThreeMonthsAndRenewsByTheMonth() {
        PlayerSubscription sub = new PlayerSubscription();
        sub.active = true;
        sub.startTime = START;
        sub.expiryTime = Billing.firstPeriodEnd(START, "MONTH", 1, threeMonthsFor30());
        assertEquals(Instant.parse("2027-03-25T12:00:00Z").toEpochMilli(), sub.expiryTime);

        assertFalse(Billing.update(sub, "ACTIVE", "2026-12-25T12:00:10Z", "2027-03-25T12:00:00Z", "MONTH", 1, START + 20_000));
        long renewal = Instant.parse("2027-03-25T13:00:00Z").toEpochMilli();
        assertTrue(Billing.update(sub, "ACTIVE", "2027-03-25T12:30:00Z", null, "MONTH", 1, renewal));
        assertEquals(Instant.parse("2027-04-25T13:00:00Z").toEpochMilli(), sub.expiryTime);
    }
}
