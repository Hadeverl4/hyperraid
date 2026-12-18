package ace.actually.airraid.util;

import ace.actually.airraid.config.IAAddonConfig;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * Generates one persistent air station near a detected village or Raider structure.
 *
 * Persistence deliberately uses a marker block in the world rather than a separate
 * save file: after a restart the deterministic candidate search finds the marker
 * before evaluating terrain and reuses the existing station.
 */
public final class AirStationManager {
    static final int RUNWAY_OFFSET_X = 11;
    private static final Map<String, BlockPos> SESSION_CACHE = new HashMap<>();

    private AirStationManager() {}

    public static BlockPos ensureVillageStation(ServerWorld world, BlockPos structureCore) {
        return ensureStation(world, structureCore, true);
    }

    public static BlockPos ensureRaiderStation(ServerWorld world, BlockPos structureCore) {
        return ensureStation(world, structureCore, false);
    }

    /** The station already built for this structure, or null. */
    static BlockPos getStation(ServerWorld world, BlockPos core, boolean village) {
        BlockPos cached = SESSION_CACHE.get(key(world, core, village));
        return cached != null && hasMarker(world, cached, village) ? cached : null;
    }

    private static String key(ServerWorld world, BlockPos core, boolean village) {
        return world.getRegistryKey().getValue() + ":" + (village ? "village" : "raider") + ":"
                + (core.getX() >> 4) + ":" + (core.getZ() >> 4);
    }

    private static BlockPos ensureStation(ServerWorld world, BlockPos core, boolean village) {
        IAAddonConfig.AirStationConfig cfg = IAAddonConfig.INSTANCE.airStations;
        if (cfg == null || !cfg.enabled || core == null) return null;

        BlockPos existing = getStation(world, core, village);
        if (existing != null) return existing;

        BlockPos station = findCandidate(world, core, village, cfg);
        if (station == null) return null;
        if (!hasMarker(world, station, village)) {
            buildStation(world, station, village);
        }
        SESSION_CACHE.put(key(world, core, village), station);
        return station;
    }

    private static BlockPos findCandidate(ServerWorld world, BlockPos core, boolean village,
                                          IAAddonConfig.AirStationConfig cfg) {
        int minRadius = Math.max(18, cfg.minDistanceFromStructure);
        int maxRadius = Math.max(minRadius, cfg.maxDistanceFromStructure);
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (int radius = minRadius; radius <= maxRadius; radius += 8) {
            for (int i = 0; i < 12; i++) {
                double angle = i * (Math.PI * 2.0 / 12.0);
                int x = core.getX() + (int)Math.round(Math.cos(angle) * radius);
                int z = core.getZ() + (int)Math.round(Math.sin(angle) * radius);
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos candidate = new BlockPos(x, y, z);

                // Existing world marker survives restart. topY will be one block above
                // the marker surface, so also probe candidate.down().
                if (hasMarker(world, candidate, village)) return candidate;
                if (hasMarker(world, candidate.down(), village)) return candidate.down();

                double score = scoreTerrain(world, candidate, cfg.maxTerrainVariance);
                if (score < bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
        }
        return bestScore < Double.MAX_VALUE ? best : null;
    }

    private static double scoreTerrain(ServerWorld world, BlockPos center, int maxVariance) {
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;

        // Covers the combined 7x7 pad plus the nearby 5x9 runway.
        for (int dx = -4; dx <= 15; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos ground = new BlockPos(x, y - 1, z);
                BlockState state = world.getBlockState(ground);

                if (!isNaturalGround(state)) return Double.MAX_VALUE;

                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }

        int variance = maxY - minY;
        if (variance > Math.max(1, maxVariance)) return Double.MAX_VALUE;

        return variance * 20.0 + Math.abs(center.getY() - ((minY + maxY) * 0.5));
    }

    /** Untouched terrain only: building on anything else could destroy houses, farms or player builds. */
    static boolean isNaturalGround(BlockState state) {
        return state.isIn(BlockTags.DIRT) || state.isIn(BlockTags.SAND) || state.isIn(BlockTags.SNOW)
                || state.isIn(BlockTags.BASE_STONE_OVERWORLD) || state.isOf(Blocks.GRAVEL);
    }

    private static void buildStation(ServerWorld world, BlockPos center, boolean village) {
        int helipadY = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ());
        BlockPos helipad = new BlockPos(center.getX(), helipadY, center.getZ());
        int runwayX = center.getX() + RUNWAY_OFFSET_X;
        int runwayZ = center.getZ();
        int runwayY = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, runwayX, runwayZ);

        if (village) {
            RaidSpawner.buildVillageHelipad(world, helipad.getX(), helipad.getY(), helipad.getZ());
            RaidSpawner.buildVillageRunway(world, runwayX, runwayY, runwayZ);
            world.setBlockState(helipad, Blocks.CHISELED_STONE_BRICKS.getDefaultState());
        } else {
            RaidSpawner.buildPillagerHelipad(world, helipad.getX(), helipad.getY(), helipad.getZ());
            RaidSpawner.buildPillagerRunway(world, runwayX, runwayY, runwayZ);
            world.setBlockState(helipad, Blocks.CHISELED_DEEPSLATE.getDefaultState());
        }
    }

    private static boolean hasMarker(ServerWorld world, BlockPos pos, boolean village) {
        if (pos == null) return false;
        return village
                ? world.getBlockState(pos).isOf(Blocks.CHISELED_STONE_BRICKS)
                : world.getBlockState(pos).isOf(Blocks.CHISELED_DEEPSLATE);
    }
}