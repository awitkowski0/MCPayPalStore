package bond.thematic.paypalstore.integration;

import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.minecraft.server.level.ServerPlayer;

/** Only loaded when LuckPerms is installed. */
final class LuckPermsCheck {
    private LuckPermsCheck() {
    }

    static boolean check(ServerPlayer player, String node) {
        // By id: the player adapter fails while the player is still being placed in the world.
        User user = LuckPermsProvider.get().getUserManager().getUser(player.getUUID());
        return user != null && user.getCachedData().getPermissionData().checkPermission(node).asBoolean();
    }
}
