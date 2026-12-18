package ace.actually.airraid.util;

import ace.actually.airraid.config.IAAddonConfig;
import immersive_aircraft.entity.VehicleEntity;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.poi.PointOfInterestStorage;
import net.minecraft.world.poi.PointOfInterestTypes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class WorldTickHandler implements ServerTickEvents.EndTick {
    private static final int STRUCTURE_RANGE = 100;

    private int ticks = 0;
    private final Map<UUID, Long> lastFlyover = new HashMap<>();
    private final Map<String, Map<UUID, Long>> lastFlyoverByType = new HashMap<>();
    private final Map<UUID, Long> lastAttackPatrol = new HashMap<>();

    @Override
    public void onEndTick(MinecraftServer server) {
        ticks++;
        if (ticks < IAAddonConfig.INSTANCE.checkIntervalTicks) return;
        ticks = 0;

        for (ServerWorld world : server.getWorlds()) {
            if (world.getRegistryKey() != net.minecraft.world.World.OVERWORLD) continue;
            for (ServerPlayerEntity player : world.getPlayers()) {
                if (player.isSpectator()) continue;
                boolean gameplayEligible = !player.isCreative();

                // A & B: Faction checks (Ambush & Outpost/Mansion Parked Vehicles)
                for (IAAddonConfig.Faction faction : IAAddonConfig.INSTANCE.factions) {
                    IAAddonConfig.PatrolConfig patrol = IAAddonConfig.INSTANCE.patrol;
                    long now = world.getTime();
                    if (gameplayEligible && patrol.enabled && trySpawnFlyover(world, player, faction, patrol, now)) {
                        continue;
                    }
                    if (gameplayEligible && patrol.enabled && faction.ambushChance > 0
                            && cooldownReady(lastAttackPatrol, player.getUuid(), now, patrol.attackCooldownSeconds)
                            && world.random.nextFloat() < faction.ambushChance) {
                        spawnAttackPatrol(world, player, faction, false);
                        lastAttackPatrol.put(player.getUuid(), now);
                        continue;
                    }

                    if (!faction.structures.isEmpty()) {
                        BlockPos structurePos = getNearestStructurePos(world, player.getBlockPos(), faction.structures);
                        if (structurePos != null) {
                            AirStationManager.ensureRaiderStation(world, structurePos);
                            if (gameplayEligible && patrol.enabled && faction.structureSpawnChance > 0
                                    && cooldownReady(lastAttackPatrol, player.getUuid(), now, patrol.attackCooldownSeconds)
                                    && world.random.nextFloat() < faction.structureSpawnChance) {
                                spawnAttackPatrol(world, player, faction, true);
                                lastAttackPatrol.put(player.getUuid(), now);
                            }

                            if (gameplayEligible && faction.parkedVehicleChance > 0 && faction.maxParkedVehicles > 0) {
                                if (world.random.nextFloat() < faction.parkedVehicleChance) {
                                    if (canSpawnParked(world, structurePos, 50, faction.maxParkedVehicles)) {
                                        RaidSpawner.spawnParkedAt(world, structurePos, faction);
                                    }
                                }
                            }
                        }
                    }
                }

                // C: Village Defense Vehicle Check (with Bell / POI Meeting detection)
                if (IAAddonConfig.INSTANCE.villageConfig != null && IAAddonConfig.INSTANCE.villageConfig.enabled) {
                    var vCfg = IAAddonConfig.INSTANCE.villageConfig;
                    BlockPos villageCenter = getNearestVillageCore(world, player.getBlockPos(), vCfg);
                    if (villageCenter != null) {
                        AirStationManager.ensureVillageStation(world, villageCenter);
                        if (gameplayEligible && vCfg.patrolSquadChance > 0 && world.random.nextFloat() < vCfg.patrolSquadChance) {
                            Vec3d villageTarget = new Vec3d(
                                    villageCenter.getX() + 0.5,
                                    villageCenter.getY() + 0.5,
                                    villageCenter.getZ() + 0.5);
                            RaidSpawner.spawnVillageDefenseSquadron(world, villageTarget, vCfg);
                            System.out.println("[HyperRaid] Village guard patrol spawned near core at " + villageCenter);
                        }

                        if (gameplayEligible && vCfg.parkedVehicleChance > 0 && vCfg.maxParkedVehicles > 0) {
                            if (world.random.nextFloat() < vCfg.parkedVehicleChance
                                    && canSpawnParked(world, villageCenter, 60, vCfg.maxParkedVehicles)) {
                                RaidSpawner.spawnVillageDefenseVehicle(world, villageCenter, vCfg);
                                System.out.println("[HyperRaid] Village airbase spawned near core at " + villageCenter);
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean cooldownReady(Map<UUID, Long> last, UUID player, long now, int seconds) {
        Long previous = last.get(player);
        return previous == null || now - previous >= Math.max(0, seconds) * 20L;
    }

    private boolean trySpawnFlyover(ServerWorld world, ServerPlayerEntity player,
                                    IAAddonConfig.Faction faction, IAAddonConfig.PatrolConfig cfg,
                                    long now) {
        if (cfg.flyoverChance <= 0 || !cooldownReady(lastFlyover, player.getUuid(), now,
                cfg.flyoverMinGapSeconds)) return false;
        String[] types = {"biplane", "bamboo_hopper", "warship"};
        int[] weights = {Math.max(0, cfg.biplaneFlyoverWeight),
                Math.max(0, cfg.bambooFlyoverWeight), Math.max(0, cfg.warshipFlyoverWeight)};
        int total = weights[0] + weights[1] + weights[2];
        if (total <= 0) return false;
        int first = world.random.nextInt(types.length);
        for (int i = 0; i < types.length; i++) {
            int index = (first + i) % types.length;
            String type = types[index];
            Map<UUID, Long> lastType = lastFlyoverByType.computeIfAbsent(type, ignored -> new HashMap<>());
            if (!cooldownReady(lastType, player.getUuid(), now, cfg.flyoverCooldownSeconds)
                    || world.random.nextFloat() >= cfg.flyoverChance * weights[index] / total) continue;
            int size = switch (type) {
                case "warship" -> Math.max(1, Math.min(3, cfg.warshipFlyoverSize));
                case "bamboo_hopper" -> Math.max(1, Math.min(7, cfg.bambooFlyoverSize));
                default -> Math.max(1, Math.min(7, cfg.flyoverSize));
            };
            RaidSpawner.spawnPatrol(world, player.getPos(), faction,
                    java.util.Collections.nCopies(size, "immersive_aircraft:" + type), true);
            lastType.put(player.getUuid(), now);
            lastFlyover.put(player.getUuid(), now);
            return true;
        }
        return false;
    }

    private static void spawnAttackPatrol(ServerWorld world, ServerPlayerEntity player,
                                          IAAddonConfig.Faction faction, boolean nearStructure) {
        IAAddonConfig.PatrolConfig cfg = IAAddonConfig.INSTANCE.patrol;
        long day = world.getTimeOfDay() / 24000L;
        int maxTier = 2;
        if (day >= cfg.tier3UnlockDay) maxTier = 3;
        if (day >= cfg.tier4UnlockDay) maxTier = 4;
        if (nearStructure && day >= cfg.tier5UnlockDay) maxTier = 5;
        int[] weights = {40, 30, 18, 9, 3};
        int available = Math.min(Math.min(maxTier, weights.length), cfg.attackTiers.size());
        if (available <= 0) return;
        int sum = 0;
        for (int i = 0; i < available; i++) sum += weights[i];
        int roll = world.random.nextInt(sum);
        for (int i = 0; i < available; i++) {
            roll -= weights[i];
            if (roll < 0) {
                List<String> formation = cfg.attackTiers.get(i);
                RaidSpawner.spawnPatrol(world, player.getPos(), faction, formation, false,
                        "tier" + (i + 1));
                return;
            }
        }
    }

    private BlockPos getNearestVillageCore(ServerWorld world, BlockPos pos, IAAddonConfig.VillageConfig vCfg) {
        // 1. First priority: Check for Village Bell (POI Meeting) within 80 blocks
        var optBell = world.getPointOfInterestStorage().getNearestPosition(
                entry -> entry.matchesKey(PointOfInterestTypes.MEETING),
                pos,
                80,
                PointOfInterestStorage.OccupationStatus.ANY
        );
        if (optBell.isPresent()) {
            return optBell.get();
        }

        // 2. Second priority: the village structure itself (universal tag first, then configured IDs)
        List<String> villageStructures = new ArrayList<>(vCfg.structures);
        villageStructures.add("#minecraft:village");
        BlockPos found = getNearestStructurePos(world, pos, villageStructures);
        if (found == null) return null;

        // Once structure located, re-check for bell near structure center
        return world.getPointOfInterestStorage().getNearestPosition(
                entry -> entry.matchesKey(PointOfInterestTypes.MEETING),
                found,
                64,
                PointOfInterestStorage.OccupationStatus.ANY
        ).orElse(found);
    }

    /**
     * Finds the closest matching structure within STRUCTURE_RANGE blocks (horizontally), at ground level.
     * Only looks at chunks that are already loaded, so it never triggers world generation.
     * Entries may be structure IDs (minecraft:village_plains) or structure tags (#minecraft:village).
     */
    private static BlockPos getNearestStructurePos(ServerWorld world, BlockPos pos, List<String> structureIds) {
        Registry<Structure> registry = world.getRegistryManager().get(RegistryKeys.STRUCTURE);
        int chunkX = ChunkSectionPos.getSectionCoord(pos.getX());
        int chunkZ = ChunkSectionPos.getSectionCoord(pos.getZ());
        int chunkRadius = ChunkSectionPos.getSectionCoord(STRUCTURE_RANGE) + 1;

        ChunkPos nearest = null;
        double nearestDistSq = (double) STRUCTURE_RANGE * STRUCTURE_RANGE;

        for (int cx = chunkX - chunkRadius; cx <= chunkX + chunkRadius; cx++) {
            for (int cz = chunkZ - chunkRadius; cz <= chunkZ + chunkRadius; cz++) {
                WorldChunk chunk = world.getChunkManager().getWorldChunk(cx, cz);
                if (chunk == null) continue;

                for (StructureStart start : chunk.getStructureStarts().values()) {
                    if (!start.hasChildren() || !matches(registry, start.getStructure(), structureIds)) continue;

                    double dx = start.getPos().getCenterX() - pos.getX();
                    double dz = start.getPos().getCenterZ() - pos.getZ();
                    double distSq = dx * dx + dz * dz;
                    if (distSq < nearestDistSq) {
                        nearestDistSq = distSq;
                        nearest = start.getPos();
                    }
                }
            }
        }
        if (nearest == null) return null;
        int x = nearest.getCenterX();
        int z = nearest.getCenterZ();
        return new BlockPos(x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private static boolean matches(Registry<Structure> registry, Structure structure, List<String> structureIds) {
        RegistryEntry<Structure> entry = registry.getEntry(structure);
        for (String structureId : structureIds) {
            boolean tagOnly = structureId.startsWith("#");
            Identifier id = Identifier.tryParse(tagOnly ? structureId.substring(1) : structureId);
            if (id == null) continue;
            if (!tagOnly && entry.matchesId(id)) return true;
            if (entry.isIn(TagKey.of(RegistryKeys.STRUCTURE, id))) return true;
        }
        return false;
    }

    /**
     * True if fewer than max vehicles exist around center, at any height.
     * Returns false while entities in the area are still loading, as they could not be counted yet.
     */
    private static boolean canSpawnParked(ServerWorld world, BlockPos center, int radius, int max) {
        int minX = center.getX() - radius;
        int maxX = center.getX() + radius;
        int minZ = center.getZ() - radius;
        int maxZ = center.getZ() + radius;

        for (int cx = ChunkSectionPos.getSectionCoord(minX); cx <= ChunkSectionPos.getSectionCoord(maxX); cx++) {
            for (int cz = ChunkSectionPos.getSectionCoord(minZ); cz <= ChunkSectionPos.getSectionCoord(maxZ); cz++) {
                if (world.getChunkManager().getWorldChunk(cx, cz) == null
                        || !world.isChunkLoaded(ChunkPos.toLong(cx, cz))) return false;
            }
        }

        Box area = new Box(minX, world.getBottomY(), minZ, maxX + 1, world.getTopY(), maxZ + 1);
        return world.getEntitiesByClass(VehicleEntity.class, area, e -> true).size() < max;
    }
}
