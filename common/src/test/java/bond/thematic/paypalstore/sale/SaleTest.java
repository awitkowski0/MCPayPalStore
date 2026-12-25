package bond.thematic.paypalstore.sale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class SaleTest {
    private static final long NOON = Instant.parse("2026-12-26T12:00:00Z").toEpochMilli();
    private static final long HOUR = 3_600_000L;

    private static Sale sale(double percent, String starts, String ends, String... items) {
        Sale sale = new Sale();
        sale.percentOff = percent;
        sale.starts = starts;
        sale.ends = ends;
        sale.items = List.of(items);
        return sale;
    }

    @Test
    void itRunsFromItsStartUpToItsEnd() {
        Sale sale = sale(25, "2026-12-26T12:00Z", "2026-12-26T14:00Z");
        assertNull(sale.problem());
        assertFalse(sale.runsAt(NOON - 1));
        assertTrue(sale.runsAt(NOON));
        assertTrue(sale.runsAt(NOON + 2 * HOUR - 1));
        assertFalse(sale.runsAt(NOON + 2 * HOUR));
        assertTrue(sale.isOver(NOON + 2 * HOUR));
        assertNull(sale(25, null, "2026-12-27T00:00").problem(), "no start means now, no offset means the server's zone");
    }

    @Test
    void aBrokenSaleNeverApplies() {
        assertNotNull(sale(0, null, "2026-12-27T00:00Z").problem());
        assertNotNull(sale(100, null, "2026-12-27T00:00Z").problem());
        assertNotNull(sale(Double.NaN, null, "2026-12-27T00:00Z").problem());
        assertNotNull(sale(25, null, null).problem());
        assertNotNull(sale(25, null, "tomorrow").problem());
        assertNotNull(sale(25, "2026-12-28T00:00Z", "2026-12-27T00:00Z").problem());
        assertFalse(sale(100, null, "2026-12-27T00:00Z").runsAt(NOON));
    }

    @Test
    void theBestSaleWinsAndTheyDoNotAddUp() {
        List<Sale> sales = List.of(sale(10, null, "2026-12-27T00:00Z"), sale(25, null, "2026-12-27T00:00Z", "general"),
                sale(90, null, "2026-12-26T00:00Z"));
        assertEquals(18.75, Price.of("general", 25, sales, NOON).amount());
        assertEquals(22.5, Price.of("valiant", 25, sales, NOON).amount());
        Price full = Price.of("valiant", 25, List.of(), NOON);
        assertFalse(full.onSale());
        assertEquals(25, full.amount());
    }

    @Test
    void pricesRoundToACentAndAreNeverFree() {
        assertEquals(10.05, Price.of("a", 15, List.of(sale(33, null, "2026-12-27T00:00Z")), NOON).amount());
        assertEquals(0.67, Price.of("a", 1, List.of(sale(33.3, null, "2026-12-27T00:00Z")), NOON).amount());
        assertEquals(0.01, Price.of("a", 0.05, List.of(sale(99, null, "2026-12-27T00:00Z")), NOON).amount());
        assertEquals("12.5", Price.of("a", 1, List.of(sale(12.5, null, "2026-12-27T00:00Z")), NOON).percent());
        assertEquals("20", Price.of("a", 1, List.of(sale(20, null, "2026-12-27T00:00Z")), NOON).percent());
    }

    @Test
    void durationsReadAndDescribe() {
        assertEquals(84 * HOUR, Sale.parseDuration("3d12h"));
        assertEquals(90 * 60_000, Sale.parseDuration("90m"));
        assertEquals(-1, Sale.parseDuration("3 days"));
        assertEquals(-1, Sale.parseDuration("0d"));
        assertEquals(-1, Sale.parseDuration(""));
        assertEquals(-1, Sale.parseDuration("99999d"));
        assertEquals("3d 12h", Sale.describe(84 * HOUR));
        assertEquals("1h 30m", Sale.describe(90 * 60_000));
        assertEquals("1m", Sale.describe(1));
    }

    @Test
    void oneMadeByTheCommandRunsAtOnce() {
        Sale sale = Sale.lasting("Winter Sale", 25, NOON, 48 * HOUR, List.of("general"));
        assertNull(sale.problem());
        assertTrue(sale.runsAt(NOON));
        assertEquals(NOON + 48 * HOUR, sale.endMillis());
        assertTrue(sale.covers("general"));
        assertFalse(sale.covers("valiant"));
    }
}
