package ace.actually.airraid;

import ace.actually.airraid.config.IAAddonConfig;
import ace.actually.airraid.item.ModItems;
import ace.actually.airraid.support.AirSupportManager;
import ace.actually.airraid.util.DevCombatTracker;
import ace.actually.airraid.util.WorldTickHandler;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public class AirRaidMod implements ModInitializer {
    @Override
    public void onInitialize() {
        // Load Config
        IAAddonConfig.load();
        ModItems.register();

        // Register Command
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            AirRaidCommand.register(dispatcher);
        });

        // Register Tick Handler for Natural Spawning
        ServerTickEvents.END_SERVER_TICK.register(new WorldTickHandler());
        ServerTickEvents.END_SERVER_TICK.register(new AirSupportManager());
        if (BuildMode.isDev()) {
            ServerTickEvents.END_SERVER_TICK.register(new DevCombatTracker());
            ServerLifecycleEvents.SERVER_STOPPING.register(server -> DevCombatTracker.closeAll("server_stop"));
        }
    }
}
