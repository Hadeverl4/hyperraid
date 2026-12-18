package ace.actually.airraid;

import ace.actually.airraid.config.IAAddonConfig;
import ace.actually.airraid.support.AirSupportManager;
import ace.actually.airraid.util.RaidSpawner;
import ace.actually.airraid.util.DevCombatTracker;
import immersive_aircraft.entity.EngineVehicle;
import immersive_aircraft.entity.VehicleEntity;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.Heightmap;

import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

public class AirRaidCommand {

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        LiteralArgumentBuilder<ServerCommandSource> hyperRaidNode = CommandManager.literal("hyperraid")
                .requires(source -> source.hasPermissionLevel(2))

                .then(CommandManager.literal("reload")
                        .executes(ctx -> {
                            if (!IAAddonConfig.load()) {
                                ctx.getSource().sendError(Text.literal("HyperRaid config could not be read, keeping the previous settings. See the server log."));
                                return 0;
                            }
                            ctx.getSource().sendFeedback(() -> Text.literal("HyperRaid config reloaded!"), true);
                            return 1;
                        })
                )

                .then(CommandManager.literal("status")
                        .executes(AirRaidCommand::executeStatus)
                );

        if (BuildMode.isDev()) {
            hyperRaidNode.then(CommandManager.literal("debug")
                    .then(CommandManager.literal("track")
                            .then(CommandManager.literal("air")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests(SUGGEST_SUPPORT_TIER)
                                            .executes(ctx -> executeTrackScenario(ctx, "air"))))
                            .then(CommandManager.literal("guard-ground")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests(SUGGEST_SUPPORT_TIER)
                                            .executes(ctx -> executeTrackScenario(ctx, "guard-ground"))))
                            .then(CommandManager.literal("pillager-ground")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests(SUGGEST_PATROL_TIER)
                                            .executes(ctx -> executeTrackScenario(ctx, "pillager-ground"))))
                            .then(CommandManager.literal("status").executes(AirRaidCommand::executeTrackStatus))
                            .then(CommandManager.literal("stop").executes(AirRaidCommand::executeTrackStop)))
                    .then(CommandManager.literal("guard")
                            .then(CommandManager.argument("tier", StringArgumentType.word())
                                    .suggests(SUGGEST_SUPPORT_TIER)
                                    .executes(AirRaidCommand::executeDebugGuard)))
                    .then(CommandManager.literal("raid")
                            .executes(AirRaidCommand::executeRaid)
                    )
                    .then(CommandManager.literal("patrol")
                            .then(CommandManager.literal("flyover")
                                    .executes(ctx -> executeDebugFlyover(ctx, "biplane"))
                                    .then(CommandManager.literal("biplane")
                                            .executes(ctx -> executeDebugFlyover(ctx, "biplane")))
                                    .then(CommandManager.literal("bamboo_hopper")
                                            .executes(ctx -> executeDebugFlyover(ctx, "bamboo_hopper")))
                                    .then(CommandManager.literal("warship")
                                            .executes(ctx -> executeDebugFlyover(ctx, "warship"))))
                            .then(CommandManager.literal("attack")
                                    .then(CommandManager.argument("tier", StringArgumentType.word())
                                            .suggests(SUGGEST_PATROL_TIER)
                                            .executes(AirRaidCommand::executeDebugAttackPatrol))))
                    .then(CommandManager.literal("base")
                        .then(CommandManager.literal("village")
                                .executes(ctx -> {
                                    ServerCommandSource src = ctx.getSource();
                                    RaidSpawner.spawnVillageDefenseVehicle(src.getWorld(), src.getPlayerOrThrow().getBlockPos(), IAAddonConfig.INSTANCE.villageConfig);
                                    src.sendFeedback(() -> Text.literal("[HyperRaid Debug] Spawned village-style airbase near operator."), true);
                                    return 1;
                                })
                        )
                        .then(CommandManager.literal("outpost")
                                .executes(ctx -> {
                                    ServerCommandSource src = ctx.getSource();
                                    if (!IAAddonConfig.INSTANCE.factions.isEmpty()) {
                                        RaidSpawner.spawnParkedAt(src.getWorld(), src.getPlayerOrThrow().getBlockPos(), IAAddonConfig.INSTANCE.factions.get(0));
                                        src.sendFeedback(() -> Text.literal("[HyperRaid Debug] Spawned Pillager airbase/aircraft near operator."), true);
                                    }
                                    return 1;
                                })
                        )
                    )
                    .then(CommandManager.literal("spawn")
                        .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 20))
                                .executes(ctx -> executeSpawn(ctx, IntegerArgumentType.getInteger(ctx, "count"), null, null))
                                .then(CommandManager.argument("vehicle", IdentifierArgumentType.identifier()).suggests(SUGGEST_AIRCRAFT)
                                        .executes(ctx -> executeSpawn(ctx, IntegerArgumentType.getInteger(ctx, "count"), IdentifierArgumentType.getIdentifier(ctx, "vehicle"), null))
                                        .then(CommandManager.argument("weapon", IdentifierArgumentType.identifier()).suggests(SUGGEST_WEAPON)
                                                .executes(ctx -> executeSpawn(ctx, IntegerArgumentType.getInteger(ctx, "count"), IdentifierArgumentType.getIdentifier(ctx, "vehicle"), IdentifierArgumentType.getIdentifier(ctx, "weapon")))
                                        )
                                )
                        )
                    )
            );
        }

        dispatcher.register(hyperRaidNode);
    }

    private static int executeStatus(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        ServerCommandSource src = context.getSource();
        ServerWorld world = src.getWorld();
        BlockPos p = src.getPlayerOrThrow().getBlockPos();

        var optBell = world.getPointOfInterestStorage().getNearestPosition(
                entry -> entry.matchesKey(net.minecraft.world.poi.PointOfInterestTypes.MEETING),
                p,
                80,
                net.minecraft.world.poi.PointOfInterestStorage.OccupationStatus.ANY
        );

        var aircraft = world.getEntitiesByClass(
                VehicleEntity.class,
                new Box(p).expand(120.0),
                e -> true
        );

        int groundY = world.getTopY(Heightmap.Type.MOTION_BLOCKING, p.getX(), p.getZ());
        int ceiling = IAAddonConfig.getMaxFlightHeight(world);
        src.sendFeedback(() -> Text.literal("§6[HyperRaid Status]"), false);
        src.sendFeedback(() -> Text.literal("§7Dimension: §f" + world.getRegistryKey().getValue()
                + " §7| Terrain Y: §f" + groundY + " §7| Adaptive ceiling: §f" + ceiling), false);
        if (optBell.isPresent()) {
            BlockPos b = optBell.get();
            double dist = Math.sqrt(b.getSquaredDistance(p));
            src.sendFeedback(() -> Text.literal(String.format(
                    "§aVillage Bell: [%d, %d, %d] (%.1fm)", b.getX(), b.getY(), b.getZ(), dist)), false);
        } else {
            src.sendFeedback(() -> Text.literal("§eVillage Bell: none within 80m"), false);
        }
        src.sendFeedback(() -> Text.literal("§bAircraft within 120m: " + aircraft.size()), false);

        if (!aircraft.isEmpty()) {
            VehicleEntity nearest = aircraft.stream()
                    .min((a, b) -> Double.compare(a.squaredDistanceTo(p.getX(), p.getY(), p.getZ()),
                            b.squaredDistanceTo(p.getX(), p.getY(), p.getZ())))
                    .orElse(null);
            if (nearest != null) {
                Identifier id = Registries.ENTITY_TYPE.getId(nearest.getType());
                String pilot = nearest.getFirstPassenger() == null
                        ? "none"
                        : Registries.ENTITY_TYPE.getId(nearest.getFirstPassenger().getType()).toString();
                String resource = nearest instanceof EngineVehicle engine
                        ? " | fuelLow=" + engine.isFuelLow()
                        : "";
                src.sendFeedback(() -> Text.literal("§7Nearest: §f" + id
                        + " §7| pilot=§f" + pilot + resource), false);
            }
        }
        src.sendFeedback(() -> Text.literal("§7Build: §f"
                + (BuildMode.isDev() ? "DEV" : "RELEASE")
                + " §7| Debug commands: §f" + (BuildMode.isDev() ? "enabled" : "disabled")), false);
        return 1;
    }

    private static int executeRaid(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        IAAddonConfig.RaidConfig config = IAAddonConfig.INSTANCE.raidConfig;

        IAAddonConfig.Faction raidFaction = new IAAddonConfig.Faction();
        raidFaction.vehicles = config.vehicles;
        raidFaction.mobs = config.mobs;
        raidFaction.weaponAmmoCounts = config.weaponAmmoCounts;
        raidFaction.enableCrossbows = config.enableCrossbows;
        raidFaction.enableRotaryCannons = config.enableRotaryCannons;
        raidFaction.enableBombBay = config.enableBombBay;
        raidFaction.minSquadSize = config.squadSize;
        raidFaction.maxSquadSize = config.squadSize;
        raidFaction.fuelItem = config.fuelItem;

        double x = source.getPosition().x;
        double z = source.getPosition().z;
        double y = RaidSpawner.getTerrainRelativeSpawnY(
                source.getWorld(),
                x,
                z,
                IAAddonConfig.INSTANCE.spawnHeight);
        float yaw = source.getWorld().random.nextFloat() * 360.0f;

        RaidSpawner.spawnSquadronAt(source.getWorld(), x, y, z, yaw, raidFaction);
        source.sendFeedback(() -> Text.literal(
                "[HyperRaid Dev] Spawned raid air squad (" + config.squadSize + " aircraft)."), false);
        return config.squadSize;
    }

    private static int executeDebugGuard(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        String tier = StringArgumentType.getString(context, "tier");
        AirSupportManager.RequestResult result = AirSupportManager.spawnDebugSupport(source.getPlayerOrThrow(), tier);
        if (result != AirSupportManager.RequestResult.ACCEPTED) {
            source.sendError(Text.literal("[HyperRaid Dev] Guard support not spawned: " + result));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("[HyperRaid Dev] Spawned Guard support " + tier
                + " immediately (horn cooldown unchanged)."), false);
        return 1;
    }

    private static int executeTrackScenario(CommandContext<ServerCommandSource> context, String kind)
            throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        String tier = StringArgumentType.getString(context, "tier");
        String runId = RaidSpawner.spawnTrackedScenario(source.getPlayerOrThrow(), kind, tier);
        if (runId == null) {
            source.sendError(Text.literal("[HyperRaid Track] Invalid or unconfigured tier: " + tier));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("[HyperRaid Track] Started " + runId
                + ". Results: hyperraid-tracking/scenario-summary.csv"), false);
        return 1;
    }

    private static int executeTrackStatus(CommandContext<ServerCommandSource> context)
            throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        List<String> runs = DevCombatTracker.activeScenarios(source.getWorld(), source.getPlayerOrThrow().getPos());
        if (runs.isEmpty()) source.sendFeedback(() -> Text.literal("[HyperRaid Track] No active scenario nearby."), false);
        else for (String run : runs) source.sendFeedback(() -> Text.literal("[HyperRaid Track] " + run), false);
        return runs.size();
    }

    private static int executeTrackStop(CommandContext<ServerCommandSource> context)
            throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        int count = DevCombatTracker.stopScenarios(source.getWorld(), source.getPlayerOrThrow().getPos());
        source.sendFeedback(() -> Text.literal("[HyperRaid Track] Stopped tracking " + count
                + " nearby scenario(s). Spawned entities remain in the world."), false);
        return count;
    }

    private static int executeDebugFlyover(CommandContext<ServerCommandSource> context,
                                           String type) throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        source.getPlayerOrThrow();
        if (IAAddonConfig.INSTANCE.factions == null || IAAddonConfig.INSTANCE.factions.isEmpty()) {
            source.sendError(Text.literal("[HyperRaid Dev] No Pillager faction is configured."));
            return 0;
        }
        IAAddonConfig.PatrolConfig cfg = IAAddonConfig.INSTANCE.patrol;
        int count = switch (type) {
            case "warship" -> Math.max(1, Math.min(3, cfg.warshipFlyoverSize));
            case "bamboo_hopper" -> Math.max(1, Math.min(7, cfg.bambooFlyoverSize));
            default -> Math.max(1, Math.min(7, cfg.flyoverSize));
        };
        RaidSpawner.spawnPatrol(source.getWorld(), source.getPosition(),
                IAAddonConfig.INSTANCE.factions.get(0),
                Collections.nCopies(count, "immersive_aircraft:" + type), true);
        source.sendFeedback(() -> Text.literal("[HyperRaid Dev] Spawned " + count
                + " " + type + " flyover. Chance, cooldown and day gates bypassed."), false);
        return count;
    }

    private static int executeDebugAttackPatrol(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();
        source.getPlayerOrThrow();
        if (IAAddonConfig.INSTANCE.factions == null || IAAddonConfig.INSTANCE.factions.isEmpty()) {
            source.sendError(Text.literal("[HyperRaid Dev] No Pillager faction is configured."));
            return 0;
        }
        String tierId = StringArgumentType.getString(context, "tier");
        int tier;
        try {
            if (!tierId.startsWith("tier")) throw new NumberFormatException();
            tier = Integer.parseInt(tierId.substring(4));
        } catch (NumberFormatException e) {
            source.sendError(Text.literal("[HyperRaid Dev] Use tier1 through tier5."));
            return 0;
        }
        List<List<String>> tiers = IAAddonConfig.INSTANCE.patrol.attackTiers;
        if (tiers == null || tier < 1 || tier > 5 || tier > tiers.size() || tiers.get(tier - 1) == null
                || tiers.get(tier - 1).isEmpty()) {
            source.sendError(Text.literal("[HyperRaid Dev] Patrol tier is not configured: " + tierId));
            return 0;
        }
        List<String> formation = tiers.get(tier - 1);
        RaidSpawner.spawnPatrol(source.getWorld(), source.getPosition(),
                IAAddonConfig.INSTANCE.factions.get(0), formation, false, tierId);
        source.sendFeedback(() -> Text.literal("[HyperRaid Dev] Spawned attacking Pillager "
                + tierId + " (" + formation.size() + " aircraft). Chance, cooldown and day gates bypassed."
                + (source.getPlayer().isCreative() ? " Use Survival to test attacks against yourself." : "")), false);
        return formation.size();
    }

    private static int executeSpawn(CommandContext<ServerCommandSource> context, int count, Identifier vehicleId, Identifier weaponId) throws CommandSyntaxException {
        ServerCommandSource source = context.getSource();

        // Create a temporary "Manual" faction config for this command
        IAAddonConfig.Faction manualFaction = new IAAddonConfig.Faction();
        manualFaction.minSquadSize = count;
        manualFaction.maxSquadSize = count;

        // Override vehicle weights if specified
        if (vehicleId != null) {
            manualFaction.vehicles.clear();
            manualFaction.vehicles.put(vehicleId.toString(), 100);
        }

        // Override weapon booleans based on specific input
        if (weaponId != null) {
            manualFaction.enableBombBay = weaponId.toString().contains("bomb");
            manualFaction.enableRotaryCannons = weaponId.toString().contains("rotary");
            manualFaction.enableCrossbows = weaponId.toString().contains("bow");
        }

        float yaw = source.getWorld().random.nextFloat() * 360.0f;

        double spawnY = RaidSpawner.getTerrainRelativeSpawnY(
                source.getWorld(),
                source.getPosition().x,
                source.getPosition().z,
                IAAddonConfig.INSTANCE.spawnHeight);

        RaidSpawner.spawnSquadronAt(
                source.getWorld(),
                source.getPosition().x,
                spawnY,
                source.getPosition().z,
                yaw,
                manualFaction
        );

        return count;
    }

    public static final SuggestionProvider<ServerCommandSource> SUGGEST_AIRCRAFT = (context, builder) -> {
        return CommandSource.suggestIdentifiers(
                Registries.ENTITY_TYPE.getIds().stream()
                        .filter(id -> id.getNamespace().equals("immersive_aircraft") && !id.getPath().contains("bullet") && !id.getPath().contains("tnt")),
                builder
        );
    };

    public static final SuggestionProvider<ServerCommandSource> SUGGEST_SUPPORT_TIER = (context, builder) ->
            CommandSource.suggestMatching(IAAddonConfig.INSTANCE.airSupport.tiers.stream()
                    .filter(tier -> tier != null && tier.id != null)
                    .map(tier -> tier.id), builder);

    public static final SuggestionProvider<ServerCommandSource> SUGGEST_PATROL_TIER = (context, builder) ->
            CommandSource.suggestMatching(IntStream.rangeClosed(1,
                            Math.min(5, IAAddonConfig.INSTANCE.patrol.attackTiers.size()))
                    .mapToObj(i -> "tier" + i), builder);

    public static final SuggestionProvider<ServerCommandSource> SUGGEST_WEAPON = (context, builder) -> {
        return CommandSource.suggestIdentifiers(
                Registries.ITEM.getIds().stream()
                        .filter(id -> id.getNamespace().equals("immersive_aircraft") &&
                                (id.getPath().contains("cannon") || id.getPath().contains("bow") || id.getPath().contains("bomb"))),
                builder
        );
    };
}
