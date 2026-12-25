package bond.thematic.paypalstore.sale;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A limited-time discount, as written under {@code sales} in the config. */
public class Sale {
    private static final Pattern DURATION_PART = Pattern.compile("(\\d{1,5})([dhm])");
    private static final long MAX_DURATION_MILLIS = 366L * 24 * 60 * 60 * 1000;

    public String name = "Sale";
    /** 25 takes a quarter off. More than 0 and less than 100. */
    public double percentOff;
    /** {@code 2026-12-26T18:00} in the server's time zone, or with an offset: {@code 2026-12-26T18:00-05:00}. Empty: now. */
    public String starts;
    /** As {@link #starts}, but required: a sale always ends. */
    public String ends;
    /** The item ids on sale; empty for the whole store. */
    public List<String> items = new ArrayList<>();

    public static Sale lasting(String name, double percentOff, long now, long durationMillis, List<String> items) {
        Sale sale = new Sale();
        sale.name = name;
        sale.percentOff = percentOff;
        sale.starts = write(now);
        sale.ends = write(now + durationMillis);
        sale.items = new ArrayList<>(items);
        return sale;
    }

    private static String write(long millis) {
        return java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toOffsetDateTime()
                .truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /** What is wrong with it, or null. A sale with a problem never applies. */
    public String problem() {
        if (!(percentOff > 0 && percentOff < 100)) {
            return "percentOff must be more than 0 and less than 100";
        }
        if (ends == null || ends.isBlank()) {
            return "it has no end";
        }
        try {
            if (millis(ends) <= startMillis()) {
                return "it ends before it starts";
            }
        } catch (DateTimeException e) {
            return "a date does not read, write it like 2026-12-26T18:00";
        }
        return null;
    }

    public boolean runsAt(long now) {
        return problem() == null && now >= startMillis() && now < endMillis();
    }

    public boolean isOver(long now) {
        return problem() == null && now >= endMillis();
    }

    public boolean covers(String itemId) {
        return items == null || items.isEmpty() || items.contains(itemId);
    }

    public long startMillis() {
        return starts == null || starts.isBlank() ? 0 : millis(starts);
    }

    public long endMillis() {
        return millis(ends);
    }

    /** Epoch millis of a date in the config; throws DateTimeException when it does not read. */
    public static long millis(String date) {
        String text = date.trim();
        try {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
    }

    /** Reads {@code 3d12h}, {@code 90m}; -1 when it does not read, is zero or is over a year. */
    public static long parseDuration(String text) {
        Matcher part = DURATION_PART.matcher(text);
        long total = 0;
        int end = 0;
        while (part.find() && part.start() == end) {
            long minutes = switch (part.group(2)) {
                case "d" -> 24 * 60;
                case "h" -> 60;
                default -> 1;
            };
            total += Long.parseLong(part.group(1)) * minutes * 60_000;
            end = part.end();
        }
        return end == text.length() && total > 0 && total <= MAX_DURATION_MILLIS ? total : -1;
    }

    /** "2d 4h", "35m": the two largest parts, rounded up to a minute. */
    public static String describe(long millis) {
        long minutes = Math.max(1, (millis + 59_999) / 60_000);
        long days = minutes / 1440;
        long hours = minutes / 60 % 24;
        long rest = minutes % 60;
        if (days > 0) {
            return hours > 0 ? days + "d " + hours + "h" : days + "d";
        }
        if (hours > 0) {
            return rest > 0 ? hours + "h " + rest + "m" : hours + "h";
        }
        return rest + "m";
    }
}
