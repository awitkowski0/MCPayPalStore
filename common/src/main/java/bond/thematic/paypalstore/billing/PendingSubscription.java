package bond.thematic.paypalstore.billing;

/** A subscription a player was sent a link for and has not approved yet. Saved, so a restart does not lose it. */
public class PendingSubscription {
    /** Checked every few seconds while the player is likely still on PayPal's page, then rarely. */
    private static final long FAST_WINDOW_MILLIS = 25L * 60 * 1000;
    public static final long GIVE_UP_MILLIS = 72L * 60 * 60 * 1000;

    public String playerUuid;
    public String itemId;
    public long created;

    public PendingSubscription() {
    }

    public PendingSubscription(String playerUuid, String itemId, long created) {
        this.playerUuid = playerUuid;
        this.itemId = itemId;
        this.created = created;
    }

    public long secondsToNextCheck(long now) {
        return now - created < FAST_WINDOW_MILLIS ? 5 : 600;
    }

    /** Whether to stop asking, given PayPal's answer that it is not active. */
    public boolean abandoned(String status, long now) {
        return Billing.isFinal(status) || now - created > GIVE_UP_MILLIS;
    }
}
