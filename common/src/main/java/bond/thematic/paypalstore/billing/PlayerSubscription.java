package bond.thematic.paypalstore.billing;

import java.util.ArrayList;
import java.util.List;

/** One player's subscription, as saved in {@code subscription_data.json}. */
public class PlayerSubscription {
    public String itemId;
    public long startTime;
    /** The end of the paid period. */
    public long expiryTime;
    public String paypalSubscriptionId;
    /** Whether the player has the perks now. */
    public boolean active;
    public String lastPaymentTime;
    public String username;
    /** What PayPal last said: ACTIVE, SUSPENDED, CANCELLED or EXPIRED. */
    public String status;
    /** The item's expiry commands when it was bought, for when the item has left the store since. */
    public List<String> expiryCommands = new ArrayList<>();
}
