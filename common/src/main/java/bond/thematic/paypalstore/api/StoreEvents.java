package bond.thematic.paypalstore.api;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.level.ServerPlayer;

public class StoreEvents {
    // Fired when an order is created (link generated)
    // Callback: (player, orderId, amount, currency) -> void
    public static final Event<OrderCreated> ORDER_CREATED = EventFactory.createArrayBacked(OrderCreated.class,
            listeners -> (player, orderId, amount, currency) -> {
                for (OrderCreated listener : listeners) listener.onCreate(player, orderId, amount, currency);
            });

    // Fired when a payment is completed/verified
    // Callback: (player (nullable), orderId) -> void
    public static final Event<PaymentCompleted> PAYMENT_COMPLETED = EventFactory.createArrayBacked(PaymentCompleted.class,
            listeners -> (player, orderId) -> {
                for (PaymentCompleted listener : listeners) listener.onComplete(player, orderId);
            });

    public interface OrderCreated {
        void onCreate(ServerPlayer player, String orderId, double amount, String currency);
    }

    public interface PaymentCompleted {
        void onComplete(ServerPlayer player, String orderId);
    }
}
