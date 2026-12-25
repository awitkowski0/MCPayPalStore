package bond.thematic.paypalstore.config;

import bond.thematic.paypalstore.billing.Billing;
import bond.thematic.paypalstore.billing.Intro;
import bond.thematic.paypalstore.sale.Price;
import bond.thematic.paypalstore.sale.Sale;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.architectury.platform.Platform;

import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class StoreConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ConfigData instance;

    private static Path path() {
        return Platform.getConfigFolder().resolve("paypal_store.json");
    }

    /** Uses {@code data} without reading or writing the file; for tests. */
    public static void use(ConfigData data) {
        instance = data;
    }

    public static void load() {
        if (Files.exists(path())) {
            try (FileReader reader = new FileReader(path().toFile())) {
                instance = GSON.fromJson(reader, ConfigData.class);

                // Sanity check for null lists (GSON can leave them null if explicit null in
                // JSON)
                if (instance != null && instance.items != null) {
                    for (StoreItem item : instance.items) {
                        if (item.previewItems == null)
                            item.previewItems = new ArrayList<>();
                        if (item.description == null)
                            item.description = new ArrayList<>();
                        if (item.commands == null)
                            item.commands = new ArrayList<>();
                        if (item.kits == null)
                            item.kits = new ArrayList<>();
                        if (item.expiryCommands == null)
                            item.expiryCommands = new ArrayList<>();
                        if (item.isSubscription) {
                            item.interval = Billing.interval(item.interval);
                            item.intervalCount = Billing.count(item.intervalCount);
                            if (item.expiryCommands.isEmpty()) {
                                System.err.println("[PayPalStore] Subscription " + item.id
                                        + " has no expiryCommands: players keep its perks after they stop paying");
                            }
                        }
                        if (item.intro != null && !(item.isSubscription && item.intro.price > 0)) {
                            System.err.println("[PayPalStore] The intro of " + item.id
                                    + " is ignored: it needs a price above 0 and a subscription");
                            item.intro = null;
                        }
                        if (item.offerEnds() < 0) {
                            System.err.println("[PayPalStore] " + item.id
                                    + " is not for sale: write availableUntil like 2026-12-26T18:00");
                        }
                        // Migration: If 'kit' is set but 'kits' is empty, add it
                        if (item.kit != null && !item.kit.isEmpty() && item.kits.isEmpty()) {
                            item.kits.add(item.kit);
                        }
                    }
                }
                if (instance != null) {
                    if (instance.sales == null)
                        instance.sales = new ArrayList<>();
                    instance.sales.removeIf(java.util.Objects::isNull);
                    for (Sale sale : instance.sales) {
                        if (sale.problem() != null) {
                            System.err.println("[PayPalStore] Sale \"" + sale.name + "\" is ignored: " + sale.problem());
                        }
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        if (instance == null) {
            instance = new ConfigData();
        }

        // Save to ensure any new fields are written to disk
        save();
    }

    public static void save() {
        try (FileWriter writer = new FileWriter(path().toFile())) {
            GSON.toJson(instance, writer);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static ConfigData get() {
        return instance;
    }

    /** What {@code item} costs now. Subscriptions and fixed payment links have their price set at PayPal, so no sale applies. */
    public static Price price(StoreItem item) {
        boolean fixed = item.isSubscription || (item.paymentUrl != null && !item.paymentUrl.isEmpty());
        return Price.of(item.id, item.price, fixed ? List.of() : instance.sales, System.currentTimeMillis());
    }

    /** Whether two items give the same thing, so a player needs only one of them. */
    public static boolean samePerks(String itemId, String otherId) {
        return perks(itemId).equals(perks(otherId));
    }

    private static String perks(String itemId) {
        return instance.items.stream().filter(i -> i.id.equals(itemId) && i.perks != null && !i.perks.isBlank())
                .map(i -> i.perks).findFirst().orElse(itemId);
    }

    public static class ConfigData {
        public String clientId = "YOUR_CLIENT_ID";
        public String clientSecret = "YOUR_CLIENT_SECRET";
        public boolean sandbox = true;
        public boolean debug = false;

        // Global Customization
        public String brandName = "Thematic Store";
        public String softDescriptor = "PAYPAL *THEMATIC";
        public String landingPage = "BILLING"; // BILLING or LOGIN
        public boolean disablePayLater = false;
        public boolean disableVenmo = false;
        public boolean noWebsiteRedirect = false;

        public List<StoreItem> items = new ArrayList<>();
        public List<Sale> sales = new ArrayList<>();
        public Messages messages = new Messages();

        public ConfigData() {
            // Default item for example
            List<String> desc = new ArrayList<>();
            desc.add("&7Unlock the &6VIP &7rank.");
            desc.add("&7Includes:");
            desc.add("&e- &fFlight");
            desc.add("&e- &fKit");

            // Default icon: Nether Star
            items.add(new StoreItem("vip_rank", "VIP Rank", 10.00, "USD", List.of("lp user %player% parent add vip"),
                    "vip_kit_id", "", desc, null, new ArrayList<>(), "", "minecraft:nether_star", 0));
        }
    }

    public static class Messages {
        public String orderCreated = "&bOrder #%id% created! &a[CLICK TO PAY]";
        public String pollingWait = "&7Waiting for payment... (Checks every 5s)";
        public String paymentSuccess = "&aPayment Successful! Processing rewards...";
        public String paymentFailed = "&cError processing payment: %error%";
        public String priceFormat = "Price: %price% %currency%";
        public String salePriceFormat = "&6Price: &8&m%regular%&r &a%price% %currency% &e(%percent%% off)";
        public String saleEnds = "&e%sale% &7ends in &f%time%";
        public String offerEnds = "&eOffer ends in &f%time%";
        public String clickToPreview = "Right-Click to Preview";
        public String clickToBuy = "Left-Click to Buy";
        public String buyButton = "Buy for %price% %currency%";
        public String backToShopButton = "Back to Shop";
    }

    public static class StoreItem {
        public String id;
        public String name;
        public double price;
        public String currency;
        public List<String> commands;
        @Deprecated
        public String kit;
        public List<String> kits = new ArrayList<>();
        public String paymentUrl;
        // New Fields
        public List<String> description = new ArrayList<>();
        public String expiry; // e.g. "30 Days"
        public List<String> previewItems = new ArrayList<>(); // e.g. "minecraft:diamond"
        public String requiredPermission;
        public String itemIcon; // e.g. "minecraft:emerald"
        public int customModelData;

        public StoreItem(String id, String name, double price, String currency, List<String> commands, String kit,
                String paymentUrl, List<String> description, String expiry, List<String> previewItems,
                String requiredPermission, String itemIcon, int customModelData) {
            this.id = id;
            this.name = name;
            this.price = price;
            this.currency = currency;
            this.commands = commands;
            this.kit = kit;
            this.paymentUrl = paymentUrl;
            this.description = description != null ? description : new ArrayList<>();
            this.expiry = expiry;
            this.previewItems = previewItems != null ? previewItems : new ArrayList<>();
            this.requiredPermission = requiredPermission;
            this.itemIcon = itemIcon;
            this.customModelData = customModelData;
        }

        // Subscription Fields
        public boolean isSubscription = false;
        public String interval = "MONTH"; // DAY, WEEK, MONTH, YEAR
        public int intervalCount = 1;
        public List<String> expiryCommands = new ArrayList<>();
        public Intro intro; // the price of the first period, once per player
        public String perks; // items with the same word here give the same perks: a player pays for only one

        /** Not sold from this time on; written like a sale's dates. Players who have it keep it. */
        public String availableUntil;

        /** When it leaves the store: Long.MAX_VALUE when it stays, -1 when the date does not read. */
        public long offerEnds() {
            if (availableUntil == null || availableUntil.isBlank()) {
                return Long.MAX_VALUE;
            }
            try {
                return Sale.millis(availableUntil);
            } catch (java.time.DateTimeException e) {
                return -1;
            }
        }

        public boolean offeredAt(long now) {
            return now < offerEnds();
        }

        // Runtime Cache (Not saved to config usually, but helpful if we save config
        // after creation)
        public String cachedPlanId;
        public String cachedPlanKey; // the price and period the plan was made for
        public String cachedProductId;
        public String cachedProductMode; // sandbox or live
    }
}
