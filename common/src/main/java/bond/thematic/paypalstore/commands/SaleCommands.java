package bond.thematic.paypalstore.commands;

import bond.thematic.paypalstore.config.StoreConfig;
import bond.thematic.paypalstore.sale.Price;
import bond.thematic.paypalstore.sale.Sale;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

/** {@code /buy sale}: start, list and stop limited-time discounts without editing the config. */
final class SaleCommands {
    private static final String WHOLE_STORE = "all";

    private SaleCommands() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> sale() {
        return Commands.literal("sale")
                .requires(source -> source.hasPermission(4))
                .then(Commands.literal("start")
                        .then(Commands.argument("percent", DoubleArgumentType.doubleArg(0.1, 99))
                                .then(Commands.argument("duration", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider
                                                .suggest(List.of("12h", "2d", "7d"), builder))
                                        .then(Commands.argument("item", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        java.util.stream.Stream.concat(java.util.stream.Stream.of(WHOLE_STORE),
                                                                StoreConfig.get().items.stream().map(item -> item.id)), builder))
                                                .executes(context -> start(context, "Sale"))
                                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                                        .executes(context -> start(context,
                                                                StringArgumentType.getString(context, "name"))))))))
                .then(Commands.literal("list").executes(SaleCommands::list))
                .then(Commands.literal("stop").executes(SaleCommands::stop));
    }

    private static int start(CommandContext<CommandSourceStack> context, String name) {
        long duration = Sale.parseDuration(StringArgumentType.getString(context, "duration"));
        if (duration < 0) {
            context.getSource().sendFailure(Component.literal("Write the duration like 2d, 12h or 3d12h, at most a year."));
            return 0;
        }
        String itemId = StringArgumentType.getString(context, "item");
        boolean wholeStore = WHOLE_STORE.equals(itemId);
        StoreConfig.StoreItem item = StoreConfig.get().items.stream().filter(i -> i.id.equals(itemId)).findFirst().orElse(null);
        if (!wholeStore && item == null) {
            context.getSource().sendFailure(Component.literal("Item not found: " + itemId));
            return 0;
        }
        if (item != null && (item.isSubscription || (item.paymentUrl != null && !item.paymentUrl.isEmpty()))) {
            context.getSource().sendFailure(Component.literal(itemId + " has its price set at PayPal, so it cannot go on sale."));
            return 0;
        }
        long now = System.currentTimeMillis();
        StoreConfig.get().sales.removeIf(old -> old.isOver(now));
        StoreConfig.get().sales.add(Sale.lasting(name, DoubleArgumentType.getDouble(context, "percent"), now, duration,
                wholeStore ? List.of() : List.of(itemId)));
        StoreConfig.save();
        context.getSource().sendSuccess(() -> Component.literal("Sale started: " + line(
                StoreConfig.get().sales.get(StoreConfig.get().sales.size() - 1), now)).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        long now = System.currentTimeMillis();
        List<Sale> sales = StoreConfig.get().sales.stream().filter(sale -> !sale.isOver(now)).toList();
        if (sales.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal("No sales."), false);
        }
        for (Sale sale : sales) {
            context.getSource().sendSuccess(() -> Component.literal(line(sale, now)), false);
        }
        return sales.size();
    }

    /** Ends the running sales; ones that start later stay. */
    private static int stop(CommandContext<CommandSourceStack> context) {
        long now = System.currentTimeMillis();
        int before = StoreConfig.get().sales.size();
        StoreConfig.get().sales.removeIf(sale -> sale.runsAt(now));
        int stopped = before - StoreConfig.get().sales.size();
        StoreConfig.save();
        context.getSource().sendSuccess(() -> Component.literal("Stopped " + stopped + " sale(s)."), true);
        return stopped;
    }

    private static String line(Sale sale, long now) {
        String on = sale.items == null || sale.items.isEmpty() ? "the whole store" : String.join(", ", sale.items);
        if (sale.problem() != null) {
            return sale.name + ": ignored, " + sale.problem();
        }
        String percent = new Price(0, 0, sale).percent();
        String when = sale.runsAt(now) ? "ends in " + Sale.describe(sale.endMillis() - now)
                : "starts in " + Sale.describe(sale.startMillis() - now);
        return sale.name + ": " + percent + "% off " + on + ", " + when;
    }
}
