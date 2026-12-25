package bond.thematic.paypalstore;

import bond.thematic.paypalstore.billing.Billing;
import bond.thematic.paypalstore.billing.PendingSubscription;
import bond.thematic.paypalstore.config.StoreConfig;
import bond.thematic.paypalstore.paypal.PayPalService;
import bond.thematic.paypalstore.storage.SubscriptionStorage;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class SubscriptionManager {

    private static final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "PayPal subscription checks");
        thread.setDaemon(true); // must not keep a stopped server running
        return thread;
    });

    public static void initiateSubscription(ServerPlayer player, StoreConfig.StoreItem item) {
        if (SubscriptionStorage.isSubscribed(player.getUUID(), item.id)) {
            player.sendSystemMessage(Component.literal("You already have this subscription. You can manage it on PayPal.")
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (item.intro != null && SubscriptionStorage.hasHad(player.getUUID(), item.id)) {
            player.sendSystemMessage(Component.literal("You have already used this offer. It is once per player.")
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }
        player.sendSystemMessage(
                Component.literal("Processing subscription details...").withStyle(ChatFormatting.GRAY));

        MinecraftServer server = player.getServer();
        ensureProduct(item)
                .thenCompose(productId -> ensurePlan(item, productId))
                .thenCompose(planId -> PayPalService.createSubscription(item, planId, player.getStringUUID()))
                .thenAccept(response -> server.execute(() -> sendLink(server, player, item, response)))
                .exceptionally(e -> {
                    // PayPal's answer is for the console; the player cannot act on it.
                    System.err.println("Could not create a subscription to " + item.id + " for " + player.getStringUUID()
                            + ": " + e.getMessage());
                    player.sendSystemMessage(Component
                            .literal("PayPal could not start the subscription. You were not charged. Please tell the staff.")
                            .withStyle(ChatFormatting.RED));
                    return null;
                });
    }

    private static void sendLink(MinecraftServer server, ServerPlayer player, StoreConfig.StoreItem item,
            PayPalService.OrderResponse response) {
        SubscriptionStorage.addPending(response.id,
                new PendingSubscription(player.getStringUUID(), item.id, System.currentTimeMillis()));
        schedulePoll(response.id, server, 5);

        Component link = Component.literal(" [CLICK TO SUBSCRIBE] ")
                .setStyle(Style.EMPTY
                        .withColor(ChatFormatting.GOLD)
                        .withBold(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, response.approveLink)));
        player.sendSystemMessage(Component.literal("Subscription created! Click to approve:")
                .withStyle(ChatFormatting.GREEN).append(link));
        player.sendSystemMessage(Component.literal("After approving, you may need to wait a moment for activation.")
                .withStyle(ChatFormatting.GRAY));
    }

    /** Picks up the links that were still open when the server stopped. */
    public static void resumePending(MinecraftServer server) {
        for (String subscriptionId : SubscriptionStorage.pendingIds()) {
            schedulePoll(subscriptionId, server, 5);
        }
    }

    private static void schedulePoll(String subscriptionId, MinecraftServer server, long seconds) {
        scheduler.schedule(() -> {
            PendingSubscription pending = SubscriptionStorage.pending(subscriptionId);
            if (pending == null || !server.isRunning()) {
                return;
            }
            PayPalService.getSubscriptionDetails(subscriptionId).whenComplete((details, error) -> {
                long now = System.currentTimeMillis();
                if (error == null && "ACTIVE".equalsIgnoreCase(details.status)) {
                    server.execute(() -> activate(server, subscriptionId, details));
                } else if (error == null && pending.abandoned(details.status, now)) {
                    server.execute(() -> SubscriptionStorage.removePending(subscriptionId));
                } else {
                    schedulePoll(subscriptionId, server, pending.secondsToNextCheck(now));
                }
            });
        }, seconds, TimeUnit.SECONDS);
    }

    private static CompletableFuture<String> ensureProduct(StoreConfig.StoreItem item) {
        String mode = StoreConfig.get().sandbox ? "sandbox" : "live";
        if (item.cachedProductId != null && !item.cachedProductId.isEmpty() && mode.equals(item.cachedProductMode)) {
            return CompletableFuture.completedFuture(item.cachedProductId);
        }
        return PayPalService.createProduct(item).thenApply(id -> {
            item.cachedProductId = id;
            item.cachedProductMode = mode;
            StoreConfig.save(); // Cache it
            return id;
        });
    }

    private static CompletableFuture<String> ensurePlan(StoreConfig.StoreItem item, String productId) {
        String key = productId + "|" + Billing.planKey(StoreConfig.get().sandbox, item.price, item.currency, item.interval,
                item.intervalCount, item.intro);
        if (item.cachedPlanId != null && !item.cachedPlanId.isEmpty() && key.equals(item.cachedPlanKey)) {
            return CompletableFuture.completedFuture(item.cachedPlanId);
        }
        return PayPalService.createPlan(item, productId).thenApply(id -> {
            item.cachedPlanId = id;
            item.cachedPlanKey = key;
            StoreConfig.save(); // Cache it
            return id;
        });
    }

    private static void activate(MinecraftServer server, String subscriptionId,
            PayPalService.SubscriptionDetails details) {
        PendingSubscription pending = SubscriptionStorage.pending(subscriptionId);
        if (pending == null) {
            return; // already done
        }
        StoreConfig.StoreItem item = StoreConfig.get().items.stream()
                .filter(i -> i.id.equals(pending.itemId))
                .findFirst()
                .orElse(null);
        if (item == null) {
            // Paid for, so it is kept: putting the item back delivers it.
            System.err.println("Subscription " + subscriptionId + " is paid, but the store has no item " + pending.itemId
                    + "; put it back to deliver it");
            schedulePoll(subscriptionId, server, 600);
            return;
        }

        UUID uuid = UUID.fromString(pending.playerUuid);
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        String name = player != null ? player.getGameProfile().getName()
                : server.getProfileCache().get(uuid).map(p -> p.getName()).orElse(uuid.toString());

        SubscriptionStorage.addSubscription(uuid, name, item, subscriptionId, details);
        SubscriptionStorage.removePending(subscriptionId);
        System.out.println("Activating subscription for " + uuid + " (" + name + ") item " + item.id);
        for (String cmd : item.commands) {
            SubscriptionStorage.processCommand(server, uuid, cmd); // queued when offline
        }
        if (player != null) {
            player.sendSystemMessage(Component.literal("Subscription Activated!").withStyle(ChatFormatting.GREEN));
        }
    }
}
