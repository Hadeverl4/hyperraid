package ace.actually.airraid.support;

import ace.actually.airraid.config.IAAddonConfig;
import ace.actually.airraid.util.RaidSpawner;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AirSupportManager implements ServerTickEvents.EndTick {
    private static final List<PendingSupport> PENDING = new ArrayList<>();
    private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();
    private static long serverTicks = 0;

    public enum RequestResult {
        ACCEPTED,
        DISABLED,
        INVALID_TIER,
        WRONG_DIMENSION,
        COOLDOWN
    }

    public record RequestOutcome(RequestResult result, long remainingSeconds) {}

    private record PendingSupport(
            RegistryKey<World> worldKey,
            Vec3d target,
            UUID requester,
            UUID missionId,
            String tierId,
            long executeAtTick
    ) {}

    public static RequestOutcome request(ServerPlayerEntity player, String tierId) {
        IAAddonConfig.AirSupportConfig config = IAAddonConfig.INSTANCE.airSupport;
        if (config == null || !config.enabled) {
            return new RequestOutcome(RequestResult.DISABLED, 0);
        }
        if (config.overworldOnly && player.getWorld().getRegistryKey() != World.OVERWORLD) {
            return new RequestOutcome(RequestResult.WRONG_DIMENSION, 0);
        }

        IAAddonConfig.AirSupportTier tier = findTier(tierId);
        if (tier == null || tier.vehicles == null || tier.vehicles.isEmpty()) {
            return new RequestOutcome(RequestResult.INVALID_TIER, 0);
        }

        long cooldownUntil = COOLDOWNS.getOrDefault(player.getUuid(), 0L);
        if (serverTicks < cooldownUntil) {
            long remaining = Math.max(1L, (cooldownUntil - serverTicks + 19L) / 20L);
            return new RequestOutcome(RequestResult.COOLDOWN, remaining);
        }

        long delayTicks = Math.max(0, tier.arrivalDelaySeconds) * 20L;
        long cooldownTicks = Math.max(0, tier.cooldownSeconds) * 20L;
        PENDING.add(new PendingSupport(
                player.getWorld().getRegistryKey(),
                player.getPos(),
                player.getUuid(),
                UUID.randomUUID(),
                tier.id,
                serverTicks + delayTicks));
        COOLDOWNS.put(player.getUuid(), serverTicks + cooldownTicks);

        player.sendMessage(Text.translatable(
                "message.hyperraid.support_requested",
                Math.max(0, tier.arrivalDelaySeconds)), true);
        return new RequestOutcome(RequestResult.ACCEPTED, 0);
    }

    /** Spawn a normal temporary support mission immediately for a DEV command. */
    public static RequestResult spawnDebugSupport(ServerPlayerEntity player, String tierId) {
        IAAddonConfig.AirSupportConfig config = IAAddonConfig.INSTANCE.airSupport;
        if (config == null || !config.enabled) return RequestResult.DISABLED;
        if (config.overworldOnly && player.getWorld().getRegistryKey() != World.OVERWORLD)
            return RequestResult.WRONG_DIMENSION;
        IAAddonConfig.AirSupportTier tier = findTier(tierId);
        if (tier == null || tier.vehicles == null || tier.vehicles.isEmpty())
            return RequestResult.INVALID_TIER;
        spawnSupport(player.getServerWorld(), player.getPos(), player.getUuid(), UUID.randomUUID(), tier, config);
        return RequestResult.ACCEPTED;
    }

    private static void spawnSupport(ServerWorld world, Vec3d target, UUID requester, UUID missionId,
                                     IAAddonConfig.AirSupportTier tier, IAAddonConfig.AirSupportConfig config) {
        RaidSpawner.spawnGuardSupportSquadron(
                world, target, tier.vehicles, tier.id, IAAddonConfig.INSTANCE.villageConfig,
                Math.max(40, config.spawnDistance), Math.max(15, config.terrainAltitude),
                requester, missionId);
    }

    private static IAAddonConfig.AirSupportTier findTier(String id) {
        if (id == null || IAAddonConfig.INSTANCE.airSupport == null
                || IAAddonConfig.INSTANCE.airSupport.tiers == null) return null;
        for (IAAddonConfig.AirSupportTier tier : IAAddonConfig.INSTANCE.airSupport.tiers) {
            if (tier != null && id.equalsIgnoreCase(tier.id)) return tier;
        }
        return null;
    }

    @Override
    public void onEndTick(MinecraftServer server) {
        serverTicks++;
        Iterator<PendingSupport> iterator = PENDING.iterator();
        while (iterator.hasNext()) {
            PendingSupport pending = iterator.next();
            if (pending.executeAtTick > serverTicks) continue;
            iterator.remove();

            ServerWorld world = server.getWorld(pending.worldKey);
            IAAddonConfig.AirSupportTier tier = findTier(pending.tierId);
            if (world == null || tier == null || tier.vehicles == null || tier.vehicles.isEmpty()) continue;

            IAAddonConfig.AirSupportConfig cfg = IAAddonConfig.INSTANCE.airSupport;
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(pending.requester);
            Vec3d arrivalTarget = pending.target;
            if (player != null && player.getWorld().getRegistryKey() == pending.worldKey) {
                arrivalTarget = player.getPos();
            }
            spawnSupport(world, arrivalTarget, pending.requester, pending.missionId, tier, cfg);

            if (player != null) {
                player.sendMessage(Text.translatable("message.hyperraid.support_approaching"), true);
            }
        }
    }
}
