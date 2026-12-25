package bond.thematic.paypalstore.storage;

import bond.thematic.paypalstore.billing.Billing;
import bond.thematic.paypalstore.billing.PendingSubscription;
import bond.thematic.paypalstore.billing.PlayerSubscription;
import bond.thematic.paypalstore.config.StoreConfig;
import bond.thematic.paypalstore.paypal.PayPalService;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.architectury.platform.Platform;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SubscriptionStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_PATH = Platform.getConfigFolder().resolve("subscription_data.json");
    // Map<PlayerUUID, List<Subscription>>
    private static Map<UUID, List<PlayerSubscription>> subscriptions = new ConcurrentHashMap<>();

    // Map<PlayerUUID, List<String>> pendingCommands
    private static Map<UUID, List<String>> pendingCommands = new ConcurrentHashMap<>();

    // PayPal subscription id -> who it is for, until the player approves it
    private static Map<String, PendingSubscription> pendingSubscriptions = new ConcurrentHashMap<>();

    public static void load() {
        if (Files.exists(DATA_PATH)) {
            try (FileReader reader = new FileReader(DATA_PATH.toFile())) {
                StorageData data = GSON.fromJson(reader, StorageData.class);
                if (data != null) {
                    if (data.subscriptions != null)
                        subscriptions = new ConcurrentHashMap<>(data.subscriptions);
                    if (data.pendingCommands != null)
                        pendingCommands = new ConcurrentHashMap<>(data.pendingCommands);
                    if (data.pendingSubscriptions != null)
                        pendingSubscriptions = new ConcurrentHashMap<>(data.pendingSubscriptions);
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    /** Written beside the file and moved over it, so a crash halfway leaves the old records. */
    public static synchronized void save() {
        Path written = DATA_PATH.resolveSibling(DATA_PATH.getFileName() + ".tmp");
        try {
            try (FileWriter writer = new FileWriter(written.toFile())) {
                StorageData data = new StorageData();
                data.subscriptions = subscriptions;
                data.pendingCommands = pendingCommands;
                data.pendingSubscriptions = pendingSubscriptions;
                GSON.toJson(data, writer);
            }
            Files.move(written, DATA_PATH, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void addPending(String paypalSubscriptionId, PendingSubscription pending) {
        pendingSubscriptions.put(paypalSubscriptionId, pending);
        save();
    }

    public static PendingSubscription pending(String paypalSubscriptionId) {
        return pendingSubscriptions.get(paypalSubscriptionId);
    }

    public static PendingSubscription removePending(String paypalSubscriptionId) {
        PendingSubscription pending = pendingSubscriptions.remove(paypalSubscriptionId);
        if (pending != null) {
            save();
        }
        return pending;
    }

    public static Set<String> pendingIds() {
        return Set.copyOf(pendingSubscriptions.keySet());
    }

    /** Whether the player ever subscribed to this item. */
    public static boolean hasHad(UUID playerUUID, String itemId) {
        return subscriptions.getOrDefault(playerUUID, List.of()).stream().anyMatch(sub -> sub.itemId.equals(itemId));
    }

    /** Whether the player already pays for this item or one with the same perks, so a second subscription would charge them twice. */
    public static boolean isSubscribed(UUID playerUUID, String itemId) {
        return subscriptions.getOrDefault(playerUUID, List.of()).stream()
                .anyMatch(sub -> StoreConfig.samePerks(sub.itemId, itemId) && Billing.willCharge(sub));
    }

    public static void addSubscription(UUID playerUUID, String username, StoreConfig.StoreItem item,
            String paypalSubscriptionId, PayPalService.SubscriptionDetails details) {
        long now = System.currentTimeMillis();
        PlayerSubscription sub = new PlayerSubscription();
        sub.itemId = item.id;
        sub.startTime = now;
        sub.expiryTime = Billing.firstPeriodEnd(now, item.interval, item.intervalCount, item.intro);
        sub.paypalSubscriptionId = paypalSubscriptionId;
        sub.active = true;
        sub.username = username;
        sub.expiryCommands = new ArrayList<>(item.expiryCommands);
        Billing.update(sub, details.status, details.lastPaymentTime, details.nextBillingTime, item.interval,
                item.intervalCount, now);

        subscriptions.computeIfAbsent(playerUUID, k -> new ArrayList<>()).add(sub);
        save();
    }

    public static void processCommand(MinecraftServer server, UUID uuid, String command) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        if (player != null) {
            // Online - execute immediately
            server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack(),
                    command.replace("%player%", player.getGameProfile().getName()));
        } else {
            // Offline - queue it
            System.out.println("Player " + uuid + " is offline. Queuing command: " + command);
            pendingCommands.computeIfAbsent(uuid, k -> new ArrayList<>()).add(command);
            save(); // Save immediately so we don't lose it
        }
    }

    public static void executePendingCommands(ServerPlayer player) {
        UUID uuid = player.getUUID();
        if (pendingCommands.containsKey(uuid)) {
            List<String> commands = pendingCommands.remove(uuid);
            if (commands != null && !commands.isEmpty()) {
                System.out.println(
                        "Propagating " + commands.size() + " pending commands for " + player.getName().getString());
                for (String cmd : commands) {
                    player.getServer().getCommands().performPrefixedCommand(
                            player.getServer().createCommandSourceStack(),
                            cmd.replace("%player%", player.getGameProfile().getName()));
                }
                save();
            }
        }
    }

    private static StoreConfig.StoreItem item(String itemId) {
        return StoreConfig.get().items.stream().filter(i -> i.id.equals(itemId)).findFirst().orElse(null);
    }

    /** Ends the perks of every subscription whose paid period is over. */
    public static void checkExpiry(MinecraftServer server) {
        long now = System.currentTimeMillis();
        boolean changed = false;

        for (Map.Entry<UUID, List<PlayerSubscription>> entry : subscriptions.entrySet()) {
            UUID uuid = entry.getKey();
            for (PlayerSubscription sub : entry.getValue()) {
                if (!Billing.lapsed(sub, now)) {
                    continue;
                }
                sub.active = false;
                changed = true;
                boolean replaced = entry.getValue().stream()
                        .anyMatch(other -> other != sub && other.active && StoreConfig.samePerks(other.itemId, sub.itemId));
                if (replaced) {
                    // Subscribed again, or to an item with the same perks, before the old period ran out: the perks stay.
                    continue;
                }
                System.out.println("Subscription " + sub.paypalSubscriptionId + " expired for " + uuid + " item " + sub.itemId);
                StoreConfig.StoreItem item = item(sub.itemId);
                List<String> commands = item != null ? item.expiryCommands : sub.expiryCommands;
                if (commands == null || commands.isEmpty()) {
                    System.err.println("Item " + sub.itemId + " has no expiryCommands, so " + uuid + " keeps its perks");
                    continue;
                }
                for (String cmd : commands) {
                    processCommand(server, uuid, cmd);
                }
            }
        }

        if (changed) {
            save();
        }
    }

    /** Asks PayPal about every subscription that may still change: renewals, cancellations, late payments. */
    public static void checkRenewals(MinecraftServer server) {
        for (Map.Entry<UUID, List<PlayerSubscription>> entry : subscriptions.entrySet()) {
            UUID uuid = entry.getKey();
            for (PlayerSubscription sub : entry.getValue()) {
                if (!Billing.worthPolling(sub)) {
                    continue;
                }
                PayPalService.getSubscriptionDetails(sub.paypalSubscriptionId)
                        .thenAccept(details -> server.execute(() -> applyDetails(server, uuid, sub, details)))
                        .exceptionally(e -> {
                            System.err.println(
                                    "Failed to poll subscription " + sub.paypalSubscriptionId + ": " + e.getMessage());
                            return null;
                        });
            }
        }
    }

    private static void applyDetails(MinecraftServer server, UUID uuid, PlayerSubscription sub,
            PayPalService.SubscriptionDetails details) {
        StoreConfig.StoreItem item = item(sub.itemId);
        String before = sub.status;
        String paidBefore = sub.lastPaymentTime;
        boolean renewed = Billing.update(sub, details.status, details.lastPaymentTime, details.nextBillingTime,
                item == null ? null : item.interval, item == null ? 1 : item.intervalCount, System.currentTimeMillis());
        if (renewed) {
            System.out.println("Renewal paid for subscription " + sub.paypalSubscriptionId);
            if (item != null) {
                for (String cmd : item.commands) {
                    processCommand(server, uuid, cmd);
                }
            }
        }
        if (renewed || !Objects.equals(before, sub.status) || !Objects.equals(paidBefore, sub.lastPaymentTime)) {
            save();
        }
    }

    private static class StorageData {
        public Map<UUID, List<PlayerSubscription>> subscriptions = new HashMap<>();
        public Map<UUID, List<String>> pendingCommands = new HashMap<>();
        public Map<String, PendingSubscription> pendingSubscriptions = new HashMap<>();
    }
}
