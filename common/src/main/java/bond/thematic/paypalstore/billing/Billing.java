package bond.thematic.paypalstore.billing;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** The subscription rules: periods, renewals and when a subscription lapses. No Minecraft and no network in here. */
public final class Billing {
    /** How long a subscription PayPal still calls active keeps its perks past the paid period, while a late payment clears. */
    public static final long GRACE_MILLIS = 3L * 24 * 60 * 60 * 1000;

    private Billing() {
    }

    /** DAY, WEEK, MONTH or YEAR. PayPal refuses a plan without one, so a missing or unknown interval is a month. */
    public static String interval(String raw) {
        String unit = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        return switch (unit) {
            case "DAY", "DAYS", "DAILY" -> "DAY";
            case "WEEK", "WEEKS", "WEEKLY" -> "WEEK";
            case "YEAR", "YEARS", "YEARLY", "ANNUAL" -> "YEAR";
            default -> "MONTH";
        };
    }

    public static int count(int raw) {
        return Math.max(1, raw);
    }

    /** "month", or "3 months". */
    public static String describe(String interval, int count) {
        String unit = interval(interval).toLowerCase(Locale.ROOT);
        return count(count) == 1 ? unit : count(count) + " " + unit + "s";
    }

    public static long addPeriod(long start, String interval, int count) {
        ZonedDateTime from = Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC);
        int n = count(count);
        return (switch (interval(interval)) {
            case "DAY" -> from.plusDays(n);
            case "WEEK" -> from.plusWeeks(n);
            case "YEAR" -> from.plusYears(n);
            default -> from.plusMonths(n);
        }).toInstant().toEpochMilli();
    }

    /** What a PayPal plan is fixed to. When it changes, the item needs a new plan; existing subscribers keep theirs. */
    public static String planKey(boolean sandbox, double price, String currency, String interval, int count) {
        return (sandbox ? "sandbox" : "live") + "|" + money(price) + "|" + currency + "|" + interval(interval) + "|" + count(count);
    }

    /** As above, for a plan that opens with an intro price. */
    public static String planKey(boolean sandbox, double price, String currency, String interval, int count, Intro intro) {
        String key = planKey(sandbox, price, currency, interval, count);
        return intro == null ? key
                : key + "|intro|" + money(intro.price) + "|" + interval(intro.interval) + "|" + count(intro.intervalCount);
    }

    /** "15.00 USD / month", or "30.00 USD for 3 months, then 15.00 USD / month". */
    public static String terms(double price, String currency, String interval, int count, Intro intro) {
        return money(intro == null ? price : intro.price) + " " + currency + after(price, currency, interval, count, intro);
    }

    /** What follows the first price: " / month", or " for 3 months, then 15.00 USD / month". */
    public static String after(double price, String currency, String interval, int count, Intro intro) {
        String period = " / " + describe(interval, count);
        if (intro == null) {
            return period;
        }
        String first = count(intro.intervalCount) == 1 ? "1 " + describe(intro.interval, 1)
                : describe(intro.interval, intro.intervalCount);
        return " for " + first + ", then " + money(price) + " " + currency + period;
    }

    /** The end of the first paid period, until PayPal says when it charges next. */
    public static long firstPeriodEnd(long start, String interval, int count, Intro intro) {
        return intro == null ? addPeriod(start, interval, count) : addPeriod(start, intro.interval, intro.intervalCount);
    }

    /** PayPal wants a dot whatever the server's language is. */
    public static String money(double amount) {
        return String.format(Locale.ROOT, "%.2f", amount);
    }

    /** Epoch millis of a PayPal time, or 0 when there is none or it does not read. */
    public static long millis(String iso) {
        if (iso == null || iso.isEmpty()) {
            return 0;
        }
        try {
            return ZonedDateTime.parse(iso).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    /** PayPal will never charge this subscription again. SUSPENDED is not final: it can be paid and resumed. */
    public static boolean isFinal(String status) {
        return "CANCELLED".equalsIgnoreCase(status) || "EXPIRED".equalsIgnoreCase(status);
    }

    /**
     * Takes in what PayPal says about a subscription.
     *
     * @return true when a renewal was paid, so the item's commands run again
     */
    public static boolean update(PlayerSubscription sub, String status, String lastPaymentTime, String nextBillingTime,
            String interval, int count, long now) {
        sub.status = status;
        long nextBilling = millis(nextBillingTime);
        boolean renewed = false;
        if (lastPaymentTime != null && !lastPaymentTime.equals(sub.lastPaymentTime)) {
            // PayPal can report a new subscription as active before its first payment shows; that one was rewarded on activation.
            boolean firstPayment = sub.lastPaymentTime == null
                    && millis(lastPaymentTime) < sub.startTime + (sub.expiryTime - sub.startTime) / 2;
            sub.lastPaymentTime = lastPaymentTime;
            if (!firstPayment) {
                renewed = true;
                sub.active = true;
                sub.expiryTime = nextBilling > now ? nextBilling
                        : addPeriod(Math.max(now, sub.expiryTime), interval, count);
            } else if (nextBilling > now) {
                sub.expiryTime = nextBilling;
            }
        }
        return renewed;
    }

    /** Whether the perks end now: the paid period is over and no payment is still expected. */
    public static boolean lapsed(PlayerSubscription sub, long now) {
        boolean paymentExpected = sub.status == null || "ACTIVE".equalsIgnoreCase(sub.status);
        return sub.active && now > sub.expiryTime + (paymentExpected ? GRACE_MILLIS : 0);
    }

    /** Whether PayPal may still have news about it: also once it lapsed, since a late payment brings the perks back. */
    public static boolean worthPolling(PlayerSubscription sub) {
        return sub.paypalSubscriptionId != null && !isFinal(sub.status);
    }

    /** Whether PayPal is still charging for it. A suspended one is not, so the player may subscribe afresh. */
    public static boolean willCharge(PlayerSubscription sub) {
        return worthPolling(sub) && !"SUSPENDED".equalsIgnoreCase(sub.status);
    }
}
