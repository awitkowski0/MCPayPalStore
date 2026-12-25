package bond.thematic.paypalstore.sale;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** What an item costs right now. */
public record Price(double regular, double amount, Sale sale) {
    private static final BigDecimal SMALLEST = new BigDecimal("0.01");

    /** The price with the best running sale taken off; sales do not add up. */
    public static Price of(String itemId, double regular, List<Sale> sales, long now) {
        Sale best = null;
        for (Sale sale : sales) {
            if (sale != null && sale.covers(itemId) && sale.runsAt(now) && (best == null || sale.percentOff > best.percentOff)) {
                best = sale;
            }
        }
        return best == null ? new Price(regular, regular, null) : new Price(regular, discounted(regular, best.percentOff), best);
    }

    private static double discounted(double regular, double percentOff) {
        return BigDecimal.valueOf(regular)
                .multiply(BigDecimal.valueOf(100).subtract(BigDecimal.valueOf(percentOff)))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                .max(SMALLEST).doubleValue();
    }

    public boolean onSale() {
        return sale != null;
    }

    /** "25" or "12.5". */
    public String percent() {
        return BigDecimal.valueOf(sale.percentOff).stripTrailingZeros().toPlainString();
    }
}
