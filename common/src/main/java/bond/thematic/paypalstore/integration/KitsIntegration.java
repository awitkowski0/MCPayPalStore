package bond.thematic.paypalstore.integration;

import bond.thematic.paypalstore.ui.Stacks;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.List;

public class KitsIntegration {
    public static class KitDetails {
        public String id;
        public long cooldown; // In milliseconds or ticks? Usually mod dependent. assuming seconds or ticks.
        // The Kits mod typically uses seconds for cooldown in config/commands.
        public List<ItemStack> items;

        public KitDetails(String id, long cooldown, List<ItemStack> items) {
            this.id = id;
            this.cooldown = cooldown;
            this.items = items;
        }
    }

    public static boolean isLoaded() {
        return FabricLoader.getInstance().isModLoaded("kits");
    }

    public static KitDetails getKitDetails(HolderLookup.Provider registries, String kitId) {
        try {
            java.nio.file.Path kitPath = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                    .resolve("kits/" + kitId + ".nbt");

            if (java.nio.file.Files.exists(kitPath)) {
                net.minecraft.nbt.CompoundTag tag;
                try {
                    tag = net.minecraft.nbt.NbtIo.readCompressed(kitPath, NbtAccounter.unlimitedHeap());
                } catch (java.util.zip.ZipException | java.io.UTFDataFormatException e) {
                    tag = net.minecraft.nbt.NbtIo.read(kitPath);
                }

                long cooldown = 0;
                if (tag.contains("cooldown")) {
                    cooldown = tag.getLong("cooldown");
                }

                if (tag.contains("inventory")) {
                    net.minecraft.nbt.ListTag inventoryTag = tag.getList("inventory", 10);
                    List<ItemStack> items = new java.util.ArrayList<>();

                    for (int i = 0; i < inventoryTag.size(); i++) {
                        net.minecraft.nbt.CompoundTag itemTag = inventoryTag.getCompound(i);
                        items.add(Stacks.decode(registries, itemTag));
                    }
                    return new KitDetails(kitId, cooldown, items);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new KitDetails(kitId, 0, Collections.emptyList());
    }

    public static List<ItemStack> getKitItems(HolderLookup.Provider registries, String kitId) {
        return getKitDetails(registries, kitId).items;
    }

    public static List<KitDetails> getAllKitDetails(HolderLookup.Provider registries, List<String> kitIds) {
        if (kitIds == null || kitIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<KitDetails> details = new java.util.ArrayList<>();
        for (String kitId : kitIds) {
            details.add(getKitDetails(registries, kitId));
        }
        return details;
    }

    public static List<ItemStack> getAllKitItems(HolderLookup.Provider registries, List<String> kitIds) {
        if (kitIds == null || kitIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<ItemStack> allItems = new java.util.ArrayList<>();
        for (String kitId : kitIds) {
            allItems.addAll(getKitItems(registries, kitId));
        }
        return allItems;
    }
}
