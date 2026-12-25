package bond.thematic.paypalstore.billing;

/** What a subscription costs for its first period, before the normal price: {@code 30 for 3 months}. */
public class Intro {
    public double price;
    /** DAY, WEEK, MONTH or YEAR. */
    public String interval = "MONTH";
    public int intervalCount = 1;
}
