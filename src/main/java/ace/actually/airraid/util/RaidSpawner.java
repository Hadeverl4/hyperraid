package ace.actually.airraid.util;

import ace.actually.airraid.config.IAAddonConfig;
import immersive_aircraft.entity.EngineVehicle;
import immersive_aircraft.entity.VehicleEntity;
import immersive_aircraft.entity.inventory.VehicleInventoryDescription;
import immersive_aircraft.entity.inventory.slots.SlotDescription;
import net.minecraft.block.Blocks;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;

import java.util.*;

public class RaidSpawner {

    /** Marks vehicles spawned by this mod. Raiders may only steal these; removed once a player boards. */
    public static final String MOD_VEHICLE_TAG = "hyperraid_vehicle";

    // --- Ambush Spawning ---
    public static void spawnAmbush(ServerWorld world, Vec3d targetPos, IAAddonConfig.Faction faction) {
        double angle = world.random.nextDouble() * 2 * Math.PI;
        double distance = IAAddonConfig.INSTANCE.minSpawnDistance;

        double spawnX = targetPos.x + Math.sin(angle) * distance;
        double spawnZ = targetPos.z + Math.cos(angle) * distance;
        double spawnY = getTerrainRelativeSpawnY(world, spawnX, spawnZ, IAAddonConfig.INSTANCE.spawnHeight);

        double dx = targetPos.x - spawnX;
        double dz = targetPos.z - spawnZ;
        float yaw = (float)(Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);

        spawnSquadronAt(world, spawnX, spawnY, spawnZ, yaw, faction);
    }

    public static void spawnPatrol(ServerWorld world, Vec3d targetPos, IAAddonConfig.Faction faction,
                                   List<String> vehicleIds, boolean flyover) {
        spawnPatrol(world, targetPos, faction, vehicleIds, flyover, "unranked");
    }

    public static void spawnPatrol(ServerWorld world, Vec3d targetPos, IAAddonConfig.Faction faction,
                                   List<String> vehicleIds, boolean flyover, String tierId) {
        if (vehicleIds == null || vehicleIds.isEmpty()) return;
        double angle = world.random.nextDouble() * Math.PI * 2.0;
        double distance = Math.max(60, IAAddonConfig.INSTANCE.minSpawnDistance);
        double x = targetPos.x + Math.sin(angle) * distance;
        double z = targetPos.z + Math.cos(angle) * distance;
        double y = getTerrainRelativeSpawnY(world, x, z, IAAddonConfig.INSTANCE.spawnHeight + (flyover ? 20 : 0));
        float yaw = (float) (Math.toDegrees(Math.atan2(targetPos.z - z, targetPos.x - x)) - 90.0);
        String squadTag = "hyperraid_squad_" + UUID.randomUUID().toString().replace("-", "");
        if (!flyover) DevCombatTracker.begin(world, squadTag, "pillager", tierId, targetPos);
        Map<String, Integer> typeCounts = new HashMap<>();
        for (String id : vehicleIds) if (id != null) typeCounts.merge(id, 1, Integer::sum);
        Map<String, Integer> seenTypes = new HashMap<>();
        boolean hasHeavy = vehicleIds.stream().anyMatch(RaidSpawner::isHeavyAircraft);
        int heavyRank = 0;
        for (int i = 0; i < vehicleIds.size(); i++) {
            String vehicleId = vehicleIds.get(i);
            if (vehicleId == null || vehicleId.isBlank()) continue;
            IAAddonConfig.Faction fixed = new IAAddonConfig.Faction();
            fixed.vehicles = Map.of(vehicleId, 1);
            // A RaiderEntity must occupy the pilot seat for the aircraft AI to run.
            fixed.mobs = List.of("minecraft:pillager");
            fixed.fuelItem = faction.fuelItem;
            fixed.weaponAmmoCounts = faction.weaponAmmoCounts;
            fixed.enableCrossbows = faction.enableCrossbows;
            fixed.enableRotaryCannons = faction.enableRotaryCannons;
            fixed.enableBombBay = false;
            int side = i == 0 ? 0 : (i % 2 == 1 ? 1 : -1) * ((i + 1) / 2);
            FormationOffset offset = null;
            if (flyover) {
                offset = flyoverOffset(vehicleId, i);
            } else {
                int occurrence = seenTypes.merge(vehicleId, 1, Integer::sum) - 1;
                offset = patrolOffset(vehicleId, occurrence,
                        typeCounts.getOrDefault(vehicleId, 1), heavyRank, hasHeavy);
                if (isHeavyAircraft(vehicleId)) heavyRank++;
            }
            spawnVehicle(world, x, y, z, side, yaw, fixed, false, squadTag, i,
                    null, null, 0, offset, flyover);
        }
    }

    // --- Village Defense Squadron Spawning ---
    public static void spawnVillageDefenseSquadron(ServerWorld world, Vec3d targetPos, IAAddonConfig.VillageConfig cfg) {
        double angle = world.random.nextDouble() * 2 * Math.PI;
        double distance = 40;

        double spawnX = targetPos.x + Math.sin(angle) * distance;
        double spawnZ = targetPos.z + Math.cos(angle) * distance;
        double spawnY = getTerrainRelativeSpawnY(world, spawnX, spawnZ, IAAddonConfig.INSTANCE.spawnHeight);

        double dx = targetPos.x - spawnX;
        double dz = targetPos.z - spawnZ;
        float yaw = (float)(Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);

        int minSize = Math.max(1, cfg.minSquadSize);
        int maxSize = Math.max(minSize, cfg.maxSquadSize);
        int size = minSize + world.random.nextInt(maxSize - minSize + 1);

        IAAddonConfig.Faction tempFaction = createGuardFaction(cfg);

        String squadTag = "hyperraid_squad_" + UUID.randomUUID().toString().replace("-", "");
        spawnVehicle(world, spawnX, spawnY, spawnZ, 0, yaw, tempFaction, false, squadTag, 0);
        for (int i = 1; i < size; i++) {
            int row = (i + 1) / 2;
            int side = (i % 2 == 1) ? 1 : -1;
            spawnVehicle(world, spawnX, spawnY, spawnZ, side * row, yaw, tempFaction, false, squadTag, i);
        }
    }

    public static void spawnGuardSupportSquadron(ServerWorld world, Vec3d targetPos,
                                                  List<String> vehicleIds,
                                                  String tierId,
                                                  IAAddonConfig.VillageConfig cfg,
                                                  int spawnDistance,
                                                  int terrainAltitude,
                                                  UUID requester,
                                                  UUID missionId) {
        if (vehicleIds == null || vehicleIds.isEmpty()) return;

        double angle = world.random.nextDouble() * 2 * Math.PI;
        double spawnX = targetPos.x + Math.sin(angle) * spawnDistance;
        double spawnZ = targetPos.z + Math.cos(angle) * spawnDistance;
        double spawnY = getTerrainRelativeSpawnY(world, spawnX, spawnZ, terrainAltitude);

        double dx = targetPos.x - spawnX;
        double dz = targetPos.z - spawnZ;
        float yaw = (float)(Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);
        String squadTag = "hyperraid_squad_" + UUID.randomUUID().toString().replace("-", "");
        DevCombatTracker.begin(world, squadTag, "guard", tierId, targetPos);

        int supportTier = switch (tierId == null ? "" : tierId) {
            case "tier2" -> 2;
            case "tier3" -> 3;
            case "tier4" -> 4;
            case "tier5" -> 5;
            default -> 1;
        };
        Map<String, Integer> typeCounts = new HashMap<>();
        for (String id : vehicleIds) typeCounts.merge(id, 1, Integer::sum);
        Map<String, Integer> seenTypes = new HashMap<>();
        boolean hasHeavy = vehicleIds.stream().anyMatch(RaidSpawner::isHeavyAircraft);
        for (int i = 0; i < vehicleIds.size(); i++) {
            String vehicleId = vehicleIds.get(i);
            if (vehicleId == null || vehicleId.isBlank()) continue;

            IAAddonConfig.Faction faction = createGuardFaction(cfg);
            faction.vehicles = new HashMap<>();
            faction.vehicles.put(vehicleId, 100);

            int occurrence = seenTypes.merge(vehicleId, 1, Integer::sum) - 1;
            FormationOffset offset = supportOffset(vehicleId, occurrence,
                    typeCounts.getOrDefault(vehicleId, 1), hasHeavy);
            spawnVehicle(world, spawnX, spawnY, spawnZ, offset.lateral(), yaw, faction, false,
                    squadTag, i, requester, missionId, supportTier, offset);
        }
    }

    /** DEV scenarios use the configured tier aircraft and fixed positions around the operator. */
    public static String spawnTrackedScenario(ServerPlayerEntity player, String kind, String tierId) {
        IAAddonConfig config = IAAddonConfig.INSTANCE;
        int tier;
        try {
            if (!tierId.matches("tier[1-5]")) return null;
            tier = Integer.parseInt(tierId.substring(4));
        } catch (NumberFormatException exception) {
            return null;
        }
        if (!kind.equals("air") && !kind.equals("guard-ground") && !kind.equals("pillager-ground")) return null;
        IAAddonConfig.AirSupportTier guardTier = config.airSupport.tiers.stream()
                .filter(entry -> entry != null && tierId.equals(entry.id)).findFirst().orElse(null);
        List<List<String>> patrolTiers = config.patrol.attackTiers;
        List<String> guards = guardTier == null ? null : guardTier.vehicles;
        List<String> pillagers = patrolTiers == null || patrolTiers.size() < tier ? null : patrolTiers.get(tier - 1);
        if ((kind.equals("air") || kind.equals("guard-ground")) && (guards == null || guards.isEmpty())) return null;
        if ((kind.equals("air") || kind.equals("pillager-ground"))
                && (pillagers == null || pillagers.isEmpty() || config.factions == null || config.factions.isEmpty())) return null;

        ServerWorld world = player.getServerWorld();
        Vec3d center = player.getPos();
        double angle = Math.toRadians(player.getYaw());
        Vec3d forward = new Vec3d(-Math.sin(angle), 0, Math.cos(angle));
        Vec3d right = new Vec3d(forward.z, 0, -forward.x);
        Vec3d guardOrigin = center.add(forward.multiply(38)).add(right.multiply(-48));
        Vec3d pillagerOrigin = center.add(forward.multiply(38)).add(right.multiply(48));
        Vec3d groundOrigin = center.add(forward.multiply(40));
        String runId = DevCombatTracker.beginScenario(world, kind, tierId, center);
        if (runId == null) return null;
        if (!kind.equals("pillager-ground")) {
            spawnScenarioSquad(world, guardOrigin, kind.equals("air") ? pillagerOrigin : groundOrigin,
                    guards, "guard", tierId, runId, player.getUuid(), tier, null);
        }
        if (!kind.equals("guard-ground")) {
            spawnScenarioSquad(world, pillagerOrigin, kind.equals("air") ? guardOrigin : groundOrigin,
                    pillagers, "pillager", tierId, runId, null, 0, config.factions.get(0));
        }
        if (!kind.equals("air")) {
            EntityType<?> type = kind.equals("guard-ground") ? EntityType.PILLAGER : EntityType.IRON_GOLEM;
            for (int i = 0; i < 3; i++) {
                Vec3d position = groundOrigin.add(right.multiply((i - 1) * 9.0));
                Entity entity = type.create(world);
                if (!(entity instanceof MobEntity target)) continue;
                int groundY = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                        (int) Math.floor(position.x), (int) Math.floor(position.z));
                target.refreshPositionAndAngles(position.x, groundY + 1.0, position.z, 0, 0);
                target.setAiDisabled(true);
                target.setPersistent();
                target.addCommandTag("hyperraid_track_" + runId);
                if (world.spawnEntity(target)) DevCombatTracker.addGroundTarget(runId, target);
            }
        }
        DevCombatTracker.sealScenario(runId);
        return runId;
    }

    private static void spawnScenarioSquad(ServerWorld world, Vec3d origin, Vec3d target,
                                           List<String> vehicleIds, String side, String tierId,
                                           String runId, UUID requester, int supportTier,
                                           IAAddonConfig.Faction patrolFaction) {
        String squadTag = "hyperraid_squad_" + UUID.randomUUID().toString().replace("-", "");
        DevCombatTracker.begin(world, squadTag, side, tierId, target, runId);
        double y = getTerrainRelativeSpawnY(world, origin.x, origin.z,
                IAAddonConfig.INSTANCE.airSupport.terrainAltitude);
        float yaw = (float) (Math.toDegrees(Math.atan2(target.z - origin.z, target.x - origin.x)) - 90.0);
        Map<String, Integer> counts = new HashMap<>();
        for (String id : vehicleIds) if (id != null) counts.merge(id, 1, Integer::sum);
        Map<String, Integer> seen = new HashMap<>();
        boolean hasHeavy = vehicleIds.stream().anyMatch(RaidSpawner::isHeavyAircraft);
        int heavyRank = 0;
        UUID missionId = requester == null ? null : UUID.randomUUID();
        for (int i = 0; i < vehicleIds.size(); i++) {
            String id = vehicleIds.get(i);
            if (id == null || id.isBlank()) continue;
            IAAddonConfig.Faction faction;
            FormationOffset offset = null;
            int sideIndex = i == 0 ? 0 : (i % 2 == 1 ? 1 : -1) * ((i + 1) / 2);
            if (requester != null) {
                faction = createGuardFaction(IAAddonConfig.INSTANCE.villageConfig);
                int occurrence = seen.merge(id, 1, Integer::sum) - 1;
                offset = supportOffset(id, occurrence, counts.getOrDefault(id, 1), hasHeavy);
                sideIndex = offset.lateral();
            } else {
                faction = new IAAddonConfig.Faction();
                faction.mobs = List.of("minecraft:pillager");
                faction.fuelItem = patrolFaction.fuelItem;
                faction.weaponAmmoCounts = patrolFaction.weaponAmmoCounts;
                faction.enableCrossbows = patrolFaction.enableCrossbows;
                faction.enableRotaryCannons = patrolFaction.enableRotaryCannons;
                faction.enableBombBay = false;
                int occurrence = seen.merge(id, 1, Integer::sum) - 1;
                offset = patrolOffset(id, occurrence, counts.getOrDefault(id, 1), heavyRank, hasHeavy);
                if (isHeavyAircraft(id)) heavyRank++;
            }
            faction.vehicles = Map.of(id, 100);
            spawnVehicle(world, origin.x, y, origin.z, sideIndex, yaw, faction, false,
                    squadTag, i, requester, missionId, supportTier, offset);
        }
    }

    private record FormationOffset(int forward, int lateral) {}

    private static FormationOffset flyoverOffset(String vehicleId, int slot) {
        if (slot == 0) return new FormationOffset(0, 0);
        int row = (slot + 1) / 2;
        int side = slot % 2 == 1 ? 1 : -1;
        if (vehicleId.contains("warship"))
            return new FormationOffset(-26 * row, side * 48 * row);
        if (vehicleId.contains("bamboo_hopper"))
            return new FormationOffset(-14 * row, side * (22 + 16 * (row - 1)));
        return new FormationOffset(-12 * row, side * (20 + 15 * (row - 1)));
    }

    private static FormationOffset supportOffset(String vehicleId, int occurrence, int count, boolean hasHeavy) {
        String path = Identifier.of(vehicleId).getPath();
        if (path.contains("airship") || path.contains("warship"))
            return new FormationOffset(-occurrence * 42, occurrence == 0 ? 0 : (occurrence % 2 == 0 ? -20 : 20));
        if (path.contains("biplane"))
            return new FormationOffset(hasHeavy ? 32 : 12,
                    count == 1 ? 0 : (occurrence % 2 == 0 ? -22 : 22));
        if (path.contains("quadrocopter") || path.contains("gyrodyne"))
            return new FormationOffset(-8 - occurrence * 12, occurrence % 2 == 0 ? 28 : -28);
        if (path.contains("bamboo_hopper"))
            return new FormationOffset(-30 - occurrence * 12, occurrence % 2 == 0 ? -12 : 12);
        return new FormationOffset(-12 - occurrence * 12, occurrence % 2 == 0 ? -18 : 18);
    }

    private static boolean isHeavyAircraft(String vehicleId) {
        return vehicleId != null && (vehicleId.contains("airship") || vehicleId.contains("warship"));
    }

    private static FormationOffset patrolOffset(String vehicleId, int occurrence, int count,
                                                int heavyRank, boolean hasHeavy) {
        String path = Identifier.of(vehicleId).getPath();
        if (isHeavyAircraft(vehicleId)) return new FormationOffset(-42 * heavyRank, 0);
        int side = count == 1 ? 0 : (occurrence % 2 == 0 ? -1 : 1);
        if (path.contains("biplane")) return new FormationOffset(hasHeavy ? 32 : 18, side * 22);
        if (path.contains("bamboo_hopper"))
            return new FormationOffset(-24 - occurrence / 2 * 12, side * 26);
        if (path.contains("gyrodyne")) return new FormationOffset(-8, side * 25);
        if (path.contains("quadrocopter")) return new FormationOffset(12, side * 28);
        return new FormationOffset(-12 - occurrence * 12, side * 22);
    }

    public static double getTerrainRelativeSpawnY(ServerWorld world, double x, double z, int altitudeAboveTerrain) {
        int groundY = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, (int)Math.floor(x), (int)Math.floor(z));
        double spawnY = groundY + Math.max(10, altitudeAboveTerrain);
        int maxHeight = IAAddonConfig.getMaxFlightHeight(world);
        if (maxHeight > 0 && spawnY > maxHeight) {
            spawnY = Math.max(groundY + 10, maxHeight - 5);
        }
        int worldTop = world.getBottomY() + world.getHeight();
        return Math.min(spawnY, worldTop - 10);
    }

    private static IAAddonConfig.Faction createGuardFaction(IAAddonConfig.VillageConfig cfg) {
        IAAddonConfig.Faction tempFaction = new IAAddonConfig.Faction();
        tempFaction.vehicles = new HashMap<>(cfg.vehicles);
        tempFaction.mobs = new ArrayList<>(cfg.mobs);
        tempFaction.fuelItem = cfg.fuelItem;
        tempFaction.weaponAmmoCounts = new HashMap<>();
        tempFaction.weaponAmmoCounts.put(cfg.weaponItem, cfg.ammoCount);
        tempFaction.weaponAmmoCounts.putIfAbsent("immersive_aircraft:heavy_crossbow", cfg.ammoCount);
        tempFaction.weaponAmmoCounts.putIfAbsent("immersive_aircraft:rotary_cannon", cfg.ammoCount);
        tempFaction.enableCrossbows = true;
        tempFaction.enableRotaryCannons = true;
        tempFaction.enableBombBay = false;
        return tempFaction;
    }

    // --- Village Defense Vehicle Spawning ---
    public static void spawnVillageDefenseVehicle(ServerWorld world, BlockPos center, IAAddonConfig.VillageConfig cfg) {
        Random random = world.random;

        Identifier vehicleId = pickWeighted(cfg.vehicles, random);
        if (vehicleId == null) return;

        EntityType<?> type = Registries.ENTITY_TYPE.get(vehicleId);
        Entity entity = type.create(world);
        if (!(entity instanceof VehicleEntity vehicle)) return;

        float yaw = random.nextFloat() * 360.0f;

        boolean isVtol = vehicleId.getPath().contains("gyrodyne")
                || vehicleId.getPath().contains("airship")
                || vehicleId.getPath().contains("quadrocopter");

        BlockPos spot = findParkingSpot(world, center, isVtol, true);
        if (spot == null) return;
        int x = spot.getX();
        int y = spot.getY();
        int z = spot.getZ();

        vehicle.refreshPositionAndAngles(x + 0.5, y, z + 0.5, yaw, 0.0f);
        vehicle.addCommandTag("airbase_" + x + "_" + y + "_" + z);
        vehicle.addCommandTag(MOD_VEHICLE_TAG);

        if (vehicle instanceof EngineVehicle engineVehicle) {
            Inventory inv = engineVehicle.getInventory();
            Set<Integer> protectedSlots = new HashSet<>();

            Item fuelItem = Registries.ITEM.get(Identifier.of(cfg.fuelItem));
            if (fuelItem == Items.AIR) fuelItem = Items.COAL;

            List<SlotDescription> boilerSlots = engineVehicle.getInventoryDescription()
                    .getSlots(VehicleInventoryDescription.BOILER);
            for (SlotDescription slot : boilerSlots) {
                protectedSlots.add(slot.index());
                int fuelCount = Math.max(1, IAAddonConfig.INSTANCE.resourceBehavior.initialFuelCount);
                inv.setStack(slot.index(), new ItemStack(fuelItem, fuelCount));
            }

            Item weaponItem = Registries.ITEM.get(Identifier.of(cfg.weaponItem));
            if (weaponItem != Items.AIR) {
                List<SlotDescription> weaponSlots = engineVehicle.getInventoryDescription()
                        .getSlots(VehicleInventoryDescription.WEAPON);
                if (!weaponSlots.isEmpty()) {
                    int weaponIndex = weaponSlots.get(0).index();
                    inv.setStack(weaponIndex, new ItemStack(weaponItem));
                    protectedSlots.add(weaponIndex);
                }

                Item ammoItem = Items.ARROW;
                int ammoNeeded = cfg.ammoCount;
                for (int i = 0; i < inv.size(); i++) {
                    if (protectedSlots.contains(i)) continue;
                    if (!inv.getStack(i).isEmpty()) continue;
                    if (ammoNeeded <= 0) break;
                    int toAdd = Math.min(ammoNeeded, ammoItem.getMaxCount());
                    inv.setStack(i, new ItemStack(ammoItem, toAdd));
                    ammoNeeded -= toAdd;
                }
            }

            engineVehicle.setEngineTarget(0.0f);
        }

        world.spawnEntity(vehicle);
    }

    /**
     * Where to park an aircraft around a structure: on its air station if there is a free place,
     * otherwise on a new pad on open natural ground. Never builds over houses, roads or farms.
     *
     * @return the block the aircraft stands in, or null if there is no suitable place
     */
    private static BlockPos findParkingSpot(ServerWorld world, BlockPos center, boolean vtol, boolean village) {
        BlockPos station = AirStationManager.getStation(world, center, village);
        if (station != null) {
            BlockPos spot = surface(world, vtol ? station.getX() : station.getX() + AirStationManager.RUNWAY_OFFSET_X, station.getZ());
            if (world.getEntitiesByClass(VehicleEntity.class, new Box(spot).expand(4.0), e -> true).isEmpty()) return spot;
        }

        for (int attempt = 0; attempt < 32; attempt++) {
            double angle = world.random.nextDouble() * 2 * Math.PI;
            double dist = 15 + world.random.nextDouble() * 25; // 15 to 40 blocks away
            BlockPos site = surface(world, center.getX() + (int) (Math.sin(angle) * dist),
                    center.getZ() + (int) (Math.cos(angle) * dist));
            if (!isOpenGround(world, site)) continue;

            if (village && vtol) buildVillageHelipad(world, site.getX(), site.getY(), site.getZ());
            else if (village) buildVillageRunway(world, site.getX(), site.getY(), site.getZ());
            else if (vtol) buildPillagerHelipad(world, site.getX(), site.getY(), site.getZ());
            else buildPillagerRunway(world, site.getX(), site.getY(), site.getZ());
            return site.up();
        }
        return null;
    }

    private static BlockPos surface(ServerWorld world, int x, int z) {
        return new BlockPos(x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    /** True if a pad or runway centered here, plus a block of margin, only touches fairly flat natural ground. */
    private static boolean isOpenGround(ServerWorld world, BlockPos site) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                BlockPos top = surface(world, site.getX() + dx, site.getZ() + dz);
                if (Math.abs(top.getY() - site.getY()) > 2
                        || !AirStationManager.isNaturalGround(world.getBlockState(top.down()))) return false;
            }
        }
        return true;
    }

    public static void buildVillageHelipad(ServerWorld world, int cx, int cy, int cz) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                BlockPos padPos = new BlockPos(cx + dx, cy, cz + dz);

                // Solid foundation underneath
                BlockPos underPos = padPos.down();
                if (world.getBlockState(underPos).isAir() || world.getBlockState(underPos).isLiquid()) {
                    world.setBlockState(underPos, Blocks.COBBLESTONE.getDefaultState());
                }

                // Clear airspace above pad (up to 4 blocks)
                for (int dy = 1; dy <= 4; dy++) {
                    boolean isCornerPost = (dx == -3 || dx == 3) && (dz == -3 || dz == 3) && (dy == 1 || dy == 2);
                    if (!isCornerPost) {
                        world.setBlockState(padPos.up(dy), Blocks.AIR.getDefaultState());
                    }
                }

                // 4 Corner lantern markers
                if ((dx == -3 || dx == 3) && (dz == -3 || dz == 3)) {
                    world.setBlockState(padPos, Blocks.COBBLESTONE.getDefaultState());
                    world.setBlockState(padPos.up(1), Blocks.OAK_FENCE.getDefaultState());
                    world.setBlockState(padPos.up(2), Blocks.LANTERN.getDefaultState());
                    continue;
                }

                // Outer 7x7 border
                if (dx == -3 || dx == 3 || dz == -3 || dz == 3) {
                    BlockState borderBlock = (world.random.nextFloat() < 0.25f)
                            ? Blocks.MOSSY_COBBLESTONE.getDefaultState()
                            : Blocks.COBBLESTONE.getDefaultState();
                    world.setBlockState(padPos, borderBlock);
                    continue;
                }

                // Center 5x5: Letter 'H' design using Smooth Stone
                boolean isLetterH = (dx == -1 && dz >= -2 && dz <= 2)
                        || (dx == 1 && dz >= -2 && dz <= 2)
                        || (dz == 0 && dx >= -1 && dx <= 1);

                if (isLetterH) {
                    world.setBlockState(padPos, Blocks.SMOOTH_STONE.getDefaultState());
                } else {
                    world.setBlockState(padPos, Blocks.STONE_BRICKS.getDefaultState());
                }
            }
        }
    }

    public static void buildVillageRunway(ServerWorld world, int cx, int cy, int cz) {
        // Clear a wide open 9x5 runway strip for Biplanes
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos groundPos = new BlockPos(cx + dx, cy, cz + dz);

                // Ensure foundation
                if (world.getBlockState(groundPos.down()).isAir() || world.getBlockState(groundPos.down()).isLiquid()) {
                    world.setBlockState(groundPos.down(), Blocks.DIRT.getDefaultState());
                }

                // Clear runway airspace
                for (int dy = 1; dy <= 3; dy++) {
                    world.setBlockState(groundPos.up(dy), Blocks.AIR.getDefaultState());
                }

                // Rustic village dirt path strip
                if (world.random.nextFloat() < 0.7f && !world.getBlockState(groundPos).isOf(Blocks.DIRT_PATH)) {
                    world.setBlockState(groundPos, Blocks.DIRT_PATH.getDefaultState());
                }
            }
        }

        // 2 Runway edge lanterns
        BlockPos m1 = new BlockPos(cx - 3, cy, cz - 4);
        world.setBlockState(m1.up(1), Blocks.OAK_FENCE.getDefaultState());
        world.setBlockState(m1.up(2), Blocks.LANTERN.getDefaultState());

        BlockPos m2 = new BlockPos(cx + 3, cy, cz + 4);
        world.setBlockState(m2.up(1), Blocks.OAK_FENCE.getDefaultState());
        world.setBlockState(m2.up(2), Blocks.LANTERN.getDefaultState());
    }

        public static void buildPillagerHelipad(ServerWorld world, int cx, int cy, int cz) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                BlockPos padPos = new BlockPos(cx + dx, cy, cz + dz);

                // Solid foundation underneath
                BlockPos underPos = padPos.down();
                if (world.getBlockState(underPos).isAir() || world.getBlockState(underPos).isLiquid()) {
                    world.setBlockState(underPos, Blocks.COBBLESTONE.getDefaultState());
                }

                // Clear airspace above pad (up to 4 blocks)
                for (int dy = 1; dy <= 4; dy++) {
                    boolean isCornerPost = (dx == -3 || dx == 3) && (dz == -3 || dz == 3) && (dy == 1 || dy == 2);
                    if (!isCornerPost) {
                        world.setBlockState(padPos.up(dy), Blocks.AIR.getDefaultState());
                    }
                }

                // 4 Corner lantern markers with Dark Oak Fence
                if ((dx == -3 || dx == 3) && (dz == -3 || dz == 3)) {
                    world.setBlockState(padPos, Blocks.COBBLESTONE.getDefaultState());
                    world.setBlockState(padPos.up(1), Blocks.DARK_OAK_FENCE.getDefaultState());
                    world.setBlockState(padPos.up(2), Blocks.LANTERN.getDefaultState());
                    continue;
                }

                // Outer 7x7 border: Cobblestone & Mossy Cobblestone
                if (dx == -3 || dx == 3 || dz == -3 || dz == 3) {
                    BlockState borderBlock = (world.random.nextFloat() < 0.25f)
                            ? Blocks.MOSSY_COBBLESTONE.getDefaultState()
                            : Blocks.COBBLESTONE.getDefaultState();
                    world.setBlockState(padPos, borderBlock);
                    continue;
                }

                // Center 5x5: Ominous Letter 'H' design using Red Terracotta on Dark Oak Planks
                boolean isLetterH = (dx == -1 && dz >= -2 && dz <= 2)
                        || (dx == 1 && dz >= -2 && dz <= 2)
                        || (dz == 0 && dx >= -1 && dx <= 1);

                if (isLetterH) {
                    world.setBlockState(padPos, Blocks.RED_TERRACOTTA.getDefaultState());
                } else {
                    world.setBlockState(padPos, Blocks.DARK_OAK_PLANKS.getDefaultState());
                }
            }
        }
    }

    public static void buildPillagerRunway(ServerWorld world, int cx, int cy, int cz) {
        // Clear a wide open 9x5 runway strip for Pillager Biplanes
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos groundPos = new BlockPos(cx + dx, cy, cz + dz);

                // Ensure foundation
                if (world.getBlockState(groundPos.down()).isAir() || world.getBlockState(groundPos.down()).isLiquid()) {
                    world.setBlockState(groundPos.down(), Blocks.DIRT.getDefaultState());
                }

                // Clear runway airspace
                for (int dy = 1; dy <= 3; dy++) {
                    world.setBlockState(groundPos.up(dy), Blocks.AIR.getDefaultState());
                }

                // Rugged Outpost runway: mix of Coarse Dirt, Gravel, and Dirt Path
                float r = world.random.nextFloat();
                if (r < 0.45f) {
                    world.setBlockState(groundPos, Blocks.COARSE_DIRT.getDefaultState());
                } else if (r < 0.75f) {
                    world.setBlockState(groundPos, Blocks.DIRT_PATH.getDefaultState());
                } else {
                    world.setBlockState(groundPos, Blocks.GRAVEL.getDefaultState());
                }
            }
        }

        // 2 Runway edge lanterns with Dark Oak Fence
        BlockPos m1 = new BlockPos(cx - 3, cy, cz - 4);
        world.setBlockState(m1.up(1), Blocks.DARK_OAK_FENCE.getDefaultState());
        world.setBlockState(m1.up(2), Blocks.LANTERN.getDefaultState());

        BlockPos m2 = new BlockPos(cx + 3, cy, cz + 4);
        world.setBlockState(m2.up(1), Blocks.DARK_OAK_FENCE.getDefaultState());
        world.setBlockState(m2.up(2), Blocks.LANTERN.getDefaultState());
    }

public static void spawnParkedAt(ServerWorld world, BlockPos center, IAAddonConfig.Faction faction) {
        float yaw = world.random.nextFloat() * 360.0f;
        spawnVehicle(world, center.getX(), center.getY(), center.getZ(), 0, yaw, faction, true);
    }

    // --- Squadron Logic ---
    public static void spawnSquadronAt(ServerWorld world, double x, double y, double z, float yaw, IAAddonConfig.Faction faction) {
        int minSize = Math.max(1, faction.minSquadSize);
        int maxSize = Math.max(minSize, faction.maxSquadSize);
        int size = minSize + world.random.nextInt(maxSize - minSize + 1);
        String squadTag = "hyperraid_squad_" + UUID.randomUUID().toString().replace("-", "");

        spawnVehicle(world, x, y, z, 0, yaw, faction, false, squadTag, 0);

        for (int i = 1; i < size; i++) {
            int row = (i + 1) / 2;
            int side = (i % 2 == 1) ? 1 : -1;
            spawnVehicle(world, x, y, z, side * row, yaw, faction, false, squadTag, i);
        }
    }

    // --- Core Spawner ---
    private static void spawnVehicle(ServerWorld world, double originX, double originY, double originZ, int formationIndex, float yaw, IAAddonConfig.Faction faction, boolean isParked) {
        spawnVehicle(world, originX, originY, originZ, formationIndex, yaw, faction, isParked, null, Math.abs(formationIndex));
    }

    private static void spawnVehicle(ServerWorld world, double originX, double originY, double originZ, int formationIndex, float yaw,
                                     IAAddonConfig.Faction faction, boolean isParked, String squadTag, int formationSlot) {
        spawnVehicle(world, originX, originY, originZ, formationIndex, yaw, faction, isParked,
                squadTag, formationSlot, null, null, 0, null);
    }

    private static void spawnVehicle(ServerWorld world, double originX, double originY, double originZ, int formationIndex, float yaw,
                                     IAAddonConfig.Faction faction, boolean isParked, String squadTag, int formationSlot,
                                     UUID supportRequester, UUID supportMissionId, int supportTier, FormationOffset supportOffset) {
        spawnVehicle(world, originX, originY, originZ, formationIndex, yaw, faction, isParked,
                squadTag, formationSlot, supportRequester, supportMissionId, supportTier, supportOffset, false);
    }

    private static void spawnVehicle(ServerWorld world, double originX, double originY, double originZ, int formationIndex, float yaw,
                                     IAAddonConfig.Faction faction, boolean isParked, String squadTag, int formationSlot,
                                     UUID supportRequester, UUID supportMissionId, int supportTier, FormationOffset supportOffset,
                                     boolean flyover) {
        Identifier vehicleId = pickWeighted(faction.vehicles, world.random);
        if (vehicleId == null) return;

        EntityType<?> type = Registries.ENTITY_TYPE.get(vehicleId);
        Entity vehicle = type.create(world);
        if (vehicle == null) return;

        double x = originX;
        double z = originZ;

        // Only apply formation offset if flying
        if (!isParked && supportOffset != null) {
            double rads = Math.toRadians(yaw);
            x += -Math.sin(rads) * supportOffset.forward() + Math.cos(rads) * supportOffset.lateral();
            z += Math.cos(rads) * supportOffset.forward() + Math.sin(rads) * supportOffset.lateral();
        } else if (!isParked && formationIndex != 0) {
            double offsetDist = 15.0;
            double rowDepth = 12.0;
            double rads = Math.toRadians(yaw);
            double perpRads = Math.toRadians(yaw + 90);
            double row = Math.abs(formationIndex);

            x += Math.sin(rads) * (row * rowDepth);
            z -= Math.cos(rads) * (row * rowDepth);
            x += Math.sin(perpRads) * (offsetDist * formationIndex);
            z -= Math.cos(perpRads) * (offsetDist * formationIndex);
        }

        int maxHeight = IAAddonConfig.getMaxFlightHeight(world);
        if (maxHeight > 0 && originY > maxHeight) originY = maxHeight - 5;
        int worldTop = world.getBottomY() + world.getHeight();
        if (originY > worldTop) originY = worldTop - 10;

        if (isParked) {
            boolean isVtol = vehicleId.getPath().contains("gyrodyne")
                    || vehicleId.getPath().contains("airship")
                    || vehicleId.getPath().contains("quadrocopter")
                    || vehicleId.getPath().contains("warship");
            BlockPos spot = findParkingSpot(world, BlockPos.ofFloored(originX, originY, originZ), isVtol, false);
            if (spot == null) return;
            x = spot.getX() + 0.5;
            originY = spot.getY();
            z = spot.getZ() + 0.5;
        }

        vehicle.refreshPositionAndAngles(x, originY, z, yaw, 0.0f);
        vehicle.addCommandTag(MOD_VEHICLE_TAG);

        // Tags allow Mixin to identify AI roles
        if (!isParked) {
            if (formationIndex < 0) vehicle.addCommandTag("formation_left");
            else if (formationIndex > 0) vehicle.addCommandTag("formation_right");
            else vehicle.addCommandTag("formation_leader");
            vehicle.addCommandTag("formation_slot_" + formationSlot);
            if (supportOffset != null) {
                vehicle.addCommandTag("hyperraid_formation_forward_" + supportOffset.forward());
                vehicle.addCommandTag("hyperraid_formation_lateral_" + supportOffset.lateral());
            }
            if (squadTag != null) vehicle.addCommandTag(squadTag);
            if (flyover) vehicle.addCommandTag("hyperraid_flyover");
            if (supportRequester != null && supportMissionId != null) {
                vehicle.addCommandTag("hyperraid_support");
                vehicle.addCommandTag("hyperraid_support_requester_" + supportRequester.toString().replace("-", ""));
                vehicle.addCommandTag("hyperraid_support_mission_" + supportMissionId.toString().replace("-", ""));
            }
        }

        // --- INVENTORY SETUP ---
        if (vehicle instanceof EngineVehicle engineVehicle) {
            Inventory inv = engineVehicle.getInventory();
            Set<Integer> protectedSlots = new HashSet<>();

            List<SlotDescription> upgradeSlots = engineVehicle.getInventoryDescription()
                    .getSlots(VehicleInventoryDescription.UPGRADE);
            if (!upgradeSlots.isEmpty()) {
                Item boiler = Registries.ITEM.get(Identifier.of("immersive_aircraft:steel_boiler"));
                if (boiler != Items.AIR) {
                    int index = upgradeSlots.get(0).index();
                    inv.setStack(index, new ItemStack(boiler));
                    protectedSlots.add(index);
                }
            }

            // 1. Fuel
            Item fuelItem = Registries.ITEM.get(Identifier.of(faction.fuelItem));
            if (fuelItem == Items.AIR) fuelItem = Items.COAL;

            List<SlotDescription> boilerSlots = engineVehicle.getInventoryDescription()
                    .getSlots(VehicleInventoryDescription.BOILER);
            for (SlotDescription slot : boilerSlots) {
                protectedSlots.add(slot.index());
                int fuelCount = Math.max(1, IAAddonConfig.INSTANCE.resourceBehavior.initialFuelCount);
                inv.setStack(slot.index(), new ItemStack(fuelItem, fuelCount));
            }

            // 2. Weapon & Ammo
            String weaponId = vehicleId.getPath().contains("airship")
                    && (supportTier > 0 || faction.enableBombBay)
                    ? "immersive_aircraft:bomb_bay" : pickWeapon(faction, world.random);
            if (!vehicleId.getPath().contains("airship") && weaponId.contains("bomb")) {
                weaponId = faction.enableRotaryCannons ? "immersive_aircraft:rotary_cannon"
                        : "immersive_aircraft:heavy_crossbow";
            }
            Item weaponItem = Registries.ITEM.get(Identifier.of(weaponId));

            Item ammoItem = Items.ARROW;
            if (weaponId.contains("rotary")) ammoItem = Items.GUNPOWDER;
            else if (weaponId.contains("bomb")) ammoItem = Items.TNT;

            if (weaponItem != Items.AIR) {
                List<SlotDescription> weaponSlots = engineVehicle.getInventoryDescription()
                        .getSlots(VehicleInventoryDescription.WEAPON);

                if (!weaponSlots.isEmpty()) {
                    int weaponIndex = weaponSlots.get(0).index();
                    inv.setStack(weaponIndex, new ItemStack(weaponItem));
                    protectedSlots.add(weaponIndex);
                }

                // Place Specific Amount of Ammo
                int totalAmmoNeeded = weaponId.contains("bomb") && supportTier > 0 ? 6
                        : faction.weaponAmmoCounts.getOrDefault(weaponId, 64);
                int maxStack = ammoItem.getMaxCount();

                for (int i = 0; i < inv.size(); i++) {
                    if (protectedSlots.contains(i)) continue;
                    if (!inv.getStack(i).isEmpty()) continue;

                    if (totalAmmoNeeded <= 0) break;

                    int amountToAdd = Math.min(totalAmmoNeeded, maxStack);
                    inv.setStack(i, new ItemStack(ammoItem, amountToAdd));

                    totalAmmoNeeded -= amountToAdd;
                }
            }

            // Only start engine if flying
            if (!isParked) {
                engineVehicle.setEngineTarget(1.0f);
            } else {
                engineVehicle.setEngineTarget(0.0f);
            }
        }

        // Launch velocity (only if flying)
        if (!isParked) {
            float yawRads = (float) Math.toRadians(yaw);
            double startSpeed = 0.8;
            vehicle.setVelocity(-Math.sin(yawRads) * startSpeed, 0.0, Math.cos(yawRads) * startSpeed);
            vehicle.velocityModified = true;
        }

        if (!world.spawnEntity(vehicle)) return;
        if (!isParked) FlightTickets.refresh(world, vehicle);

        // Add Crew (only if flying)
        if (!isParked) {
            boolean seatAvailable = true;
            int safetyLimit = 0;
            while (seatAvailable && safetyLimit < 10) {
                if (!addFactionRaider(world, vehicle, x, originY, z, yaw, faction)) {
                    seatAvailable = false;
                }
                safetyLimit++;
            }
            if (flyover) {
                for (Entity rider : vehicle.getPassengerList()) {
                    if (rider instanceof MobEntity mob) mob.setAiDisabled(true);
                }
            }
            if (squadTag != null && vehicle instanceof VehicleEntity trackedVehicle)
                DevCombatTracker.addVehicle(squadTag, trackedVehicle, formationSlot);
        }
    }

    private static boolean addFactionRaider(ServerWorld world, Entity vehicle, double x, double y, double z, float yaw, IAAddonConfig.Faction faction) {
        if (faction.mobs.isEmpty()) return false;

        String mobId = faction.mobs.get(world.random.nextInt(faction.mobs.size()));
        EntityType<?> type = Registries.ENTITY_TYPE.get(Identifier.of(mobId));
        Entity raider = type.create(world);

        if (!(raider instanceof MobEntity mobRaider)) return false;

        if (mobId.contains("pillager")) {
            mobRaider.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, new ItemStack(Items.CROSSBOW));
        } else if (mobId.contains("vindicator")) {
            mobRaider.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        }

        mobRaider.refreshPositionAndAngles(x, y, z, yaw, 0.0f);
        mobRaider.setPersistent();

        boolean success = mobRaider.startRiding(vehicle);
        if (success) {
            world.spawnEntity(mobRaider);
            return true;
        } else {
            mobRaider.discard();
            return false;
        }
    }

    private static Identifier pickWeighted(Map<String, Integer> weights, Random random) {
        if (weights.isEmpty()) return null;
        int totalWeight = weights.values().stream().mapToInt(Integer::intValue).sum();
        if (totalWeight <= 0) return null;
        int r = random.nextInt(totalWeight);
        int count = 0;
        for (Map.Entry<String, Integer> entry : weights.entrySet()) {
            count += entry.getValue();
            if (r < count) return Identifier.of(entry.getKey());
        }
        return Identifier.of(weights.keySet().iterator().next());
    }

    private static String pickWeapon(IAAddonConfig.Faction faction, Random random) {
        List<String> allowed = new ArrayList<>();
        if (faction.enableCrossbows) allowed.add("immersive_aircraft:heavy_crossbow");
        if (faction.enableRotaryCannons) allowed.add("immersive_aircraft:rotary_cannon");
        if (faction.enableBombBay) allowed.add("immersive_aircraft:bomb_bay");

        if (allowed.isEmpty()) return "minecraft:air";
        return allowed.get(random.nextInt(allowed.size()));
    }
}
