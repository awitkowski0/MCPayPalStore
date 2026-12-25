package bond.thematic.paypalstore.ui;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.function.Consumer;

/** Names, lore and data on menu stacks, and stored stacks in either item format. */
public final class Stacks {
    /** 1.20.1's data version: kit files and preview strings from before item components. */
    private static final int LEGACY_VERSION = 3465;

    private Stacks() {
    }

    public static void name(ItemStack stack, Component name) {
        stack.set(DataComponents.CUSTOM_NAME, name);
    }

    public static void lore(ItemStack stack, List<Component> lines) {
        stack.set(DataComponents.LORE, new ItemLore(List.copyOf(lines)));
    }

    /** A copy of the stack's own data. */
    public static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    public static void edit(ItemStack stack, Consumer<CompoundTag> change) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, change);
    }

    /** Reads a stored stack: this version's {count, components}, or 1.20.1's {Count, tag}. */
    public static ItemStack decode(HolderLookup.Provider registries, CompoundTag stored) {
        CompoundTag current = stored.copy();
        if (stored.contains("Count") || stored.contains("tag")) {
            current = (CompoundTag) DataFixers.getDataFixer().update(References.ITEM_STACK,
                    new Dynamic<>(NbtOps.INSTANCE, current), LEGACY_VERSION,
                    SharedConstants.getCurrentVersion().getDataVersion().getVersion()).getValue();
        }
        return ItemStack.parseOptional(registries, current);
    }

    /** A stack from a 1.20.1 item tag, as preview strings in the config write it. */
    public static ItemStack fromLegacyTag(HolderLookup.Provider registries, Item item, int count, CompoundTag tag) {
        CompoundTag stored = new CompoundTag();
        stored.putString("id", BuiltInRegistries.ITEM.getKey(item).toString());
        stored.putByte("Count", (byte) 1);
        stored.put("tag", tag);
        ItemStack stack = decode(registries, stored);
        stack.setCount(count);
        return stack;
    }
}
