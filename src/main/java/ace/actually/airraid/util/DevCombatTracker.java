package ace.actually.airraid.util;

import ace.actually.airraid.BuildMode;
import ace.actually.airraid.config.IAAddonConfig;
import immersive_aircraft.entity.EngineVehicle;
import immersive_aircraft.entity.VehicleEntity;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DEV-only, automatic telemetry for spawned Guard and Pillager tier squads. */
public final class DevCombatTracker implements ServerTickEvents.EndTick {
    private static final int SAMPLE_TICKS = 10;
    private static final Map<String, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Member> MEMBERS = new HashMap<>();
    private static final Map<String, ScenarioRun> SCENARIOS = new HashMap<>();
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static Path outputDirectory;

    private static final class Session {
        final ServerWorld world;
        final String squadTag;
        final String faction;
        final String tier;
        final String scenarioId;
        final Vec3d center;
        final long started;
        final Path path;
        final BufferedWriter writer;
        final Path pairPath;
        final BufferedWriter pairWriter;
        final List<Member> members = new ArrayList<>();
        final Map<String, PairStats> pairStats = new HashMap<>();
        long lastCombat;
        boolean engaged;

        Session(ServerWorld world, String squadTag, String faction, String tier,
                String scenarioId, Vec3d center, Path path, BufferedWriter writer,
                Path pairPath, BufferedWriter pairWriter) {
            this.world = world;
            this.squadTag = squadTag;
            this.faction = faction;
            this.tier = tier;
            this.scenarioId = scenarioId;
            this.center = center;
            this.started = world.getTime();
            this.lastCombat = started;
            this.path = path;
            this.writer = writer;
            this.pairPath = pairPath;
            this.pairWriter = pairWriter;
        }
    }

    private static final class PairStats {
        final Member a;
        final Member b;
        final String combatState;
        long samples;
        double meanHorizontal;
        double horizontalM2;
        double minHorizontal = Double.POSITIVE_INFINITY;
        double maxHorizontal;
        double verticalSum;
        double speedDeltaSum;

        PairStats(Member a, Member b, String combatState) {
            this.a = a;
            this.b = b;
            this.combatState = combatState;
        }

        void add(double horizontal, double vertical, double speedDelta) {
            samples++;
            double delta = horizontal - meanHorizontal;
            meanHorizontal += delta / samples;
            horizontalM2 += delta * (horizontal - meanHorizontal);
            minHorizontal = Math.min(minHorizontal, horizontal);
            maxHorizontal = Math.max(maxHorizontal, horizontal);
            verticalSum += vertical;
            speedDeltaSum += speedDelta;
        }
    }

    private static final class ScenarioRun {
        final String id;
        final String kind;
        final String tier;
        final ServerWorld world;
        final Vec3d center;
        final long started;
        final List<Session> sessions = new ArrayList<>();
        final List<LivingEntity> groundTargets = new ArrayList<>();
        boolean sealed;
        String result = "completed";

        ScenarioRun(String id, String kind, String tier, ServerWorld world, Vec3d center) {
            this.id = id;
            this.kind = kind;
            this.tier = tier;
            this.world = world;
            this.center = center;
            this.started = world.getTime();
        }
    }

    private static final class Member {
        final Session session;
        final VehicleEntity vehicle;
        final String type;
        final int slot;
        long fireCalls;
        long airFireHeldForQuota;
        long saturatedAirHits;
        long damageCalls;
        double damageAmount;
        long targetSamples;
        long outsideSamples;
        double targetDistanceSum;
        double maxAnchorDistance;
        int projectileDodges;
        int weaveManeuvers;
        int breakTurns;
        boolean lastDodge;
        boolean lastWeave;
        int lastPhase;
        String lastTarget = "";
        UUID lastObservedTarget;
        int targetSwitches;
        boolean lastTargetAirborne;
        double latestTargetDistance;
        long firstAirLockTick = -1;
        long lastAirLockTick = -1;
        long airLockTicks;
        String lastDamageSource = "";
        String lastDirectType = "";
        String lastAttackerType = "";
        long lastDamageTick = -1;
        long fatalTick = -1;
        float fatalAmount;
        float healthBeforeFatal = -1.0f;
        float lastHealthBeforeDamage = -1.0f;
        String plannedRemoval = "";
        long plannedRemovalTick = -1;
        long firstRemovedTick = -1;

        Member(Session session, VehicleEntity vehicle, int slot) {
            this.session = session;
            this.vehicle = vehicle;
            this.type = Registries.ENTITY_TYPE.getId(vehicle.getType()).toString();
            this.slot = slot;
        }
    }

    public DevCombatTracker() {}

    public static void begin(ServerWorld world, String squadTag, String faction,
                             String tier, Vec3d center) {
        begin(world, squadTag, faction, tier, center, null);
    }

    public static void begin(ServerWorld world, String squadTag, String faction,
                             String tier, Vec3d center, String scenarioId) {
        if (!BuildMode.isDev() || squadTag == null || SESSIONS.containsKey(squadTag)) return;
        try {
            if (outputDirectory == null)
                outputDirectory = FabricLoader.getInstance().getGameDir().resolve("hyperraid-tracking");
            Files.createDirectories(outputDirectory);
            String stamp = ZonedDateTime.now().format(FILE_TIME);
            String name = (scenarioId == null ? stamp : scenarioId) + "-" + faction
                    + "-" + tier + "-" + squadTag.substring(Math.max(0, squadTag.length() - 8)) + ".csv";
            Path path = outputDirectory.resolve(name);
            Path pairPath = outputDirectory.resolve(name.substring(0, name.length() - 4) + "-pairs.csv");
            BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            BufferedWriter pairWriter;
            try {
                pairWriter = Files.newBufferedWriter(pairPath, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            } catch (IOException exception) {
                writer.close();
                throw exception;
            }
            writer.write("tick,elapsed_ticks,faction,tier,squad,slot,aircraft_uuid,aircraft_type,"
                    + "x,y,z,speed,vehicle_health,target_uuid,target_type,target_distance,anchor_distance,"
                    + "dogfight_phase,projectile_dodge,air_weave,fire_calls_total,"
                    + "vehicle_damage_calls_total,vehicle_damage_amount_total,"
                    + "leader_horizontal_distance,nearest_ally_horizontal_distance,"
                    + "same_target_allies,target_switches_total,"
                    + "first_passenger_type,support_tag,engine_target,"
                    + "air_fire_held_quota_total,hit_break,"
                    + "saturated_air_hits_total,support_phase,support_clear_ticks\n");
            pairWriter.write("tick,elapsed_ticks,run_id,faction,tier,squad,combat_state,slot_a,type_a,uuid_a,"
                    + "slot_b,type_b,uuid_b,horizontal_distance,vertical_distance,"
                    + "speed_delta,longitudinal_from_a,lateral_from_a,phase_a,phase_b\n");
            Session session = new Session(world, squadTag, faction, tier, scenarioId,
                    center, path, writer, pairPath, pairWriter);
            SESSIONS.put(squadTag, session);
            ScenarioRun run = SCENARIOS.get(scenarioId);
            if (run != null) run.sessions.add(session);
            System.out.println("[HyperRaid Track] Started " + faction + " " + tier + " -> " + path);
        } catch (IOException exception) {
            System.err.println("[HyperRaid Track] Could not start " + faction + " " + tier
                    + ": " + exception.getMessage());
        }
    }

    public static String beginScenario(ServerWorld world, String kind, String tier, Vec3d center) {
        if (!BuildMode.isDev()) return null;
        try {
            if (outputDirectory == null)
                outputDirectory = FabricLoader.getInstance().getGameDir().resolve("hyperraid-tracking");
            Files.createDirectories(outputDirectory);
        } catch (IOException exception) {
            System.err.println("[HyperRaid Track] Could not create scenario directory: "
                    + exception.getMessage());
            return null;
        }
        String id = kind + "-" + tier + "-" + ZonedDateTime.now().format(FILE_TIME)
                + "-" + UUID.randomUUID().toString().substring(0, 6);
        SCENARIOS.put(id, new ScenarioRun(id, kind, tier, world, center));
        return id;
    }

    public static void addGroundTarget(String scenarioId, LivingEntity target) {
        ScenarioRun run = SCENARIOS.get(scenarioId);
        if (run != null) run.groundTargets.add(target);
    }

    public static void sealScenario(String scenarioId) {
        ScenarioRun run = SCENARIOS.get(scenarioId);
        if (run == null) return;
        run.sealed = true;
        if (run.sessions.isEmpty()) run.result = "no_aircraft_spawned";
        maybeFinishScenario(run);
    }

    public static List<String> activeScenarios(ServerWorld world, Vec3d center) {
        List<String> status = new ArrayList<>();
        for (ScenarioRun run : SCENARIOS.values()) {
            if (run.world != world || horizontalDistance(run.center, center) > 250.0) continue;
            int loaded = 0;
            long fire = 0;
            for (Session session : run.sessions) {
                for (Member member : session.members) {
                    if (!member.vehicle.isRemoved()) loaded++;
                    fire += member.fireCalls;
                }
            }
            status.add(run.id + " | " + loaded + " aircraft loaded | fire " + fire
                    + " | " + (run.world.getTime() - run.started) / 20 + "s");
        }
        return status;
    }

    public static int stopScenarios(ServerWorld world, Vec3d center) {
        int stopped = 0;
        for (ScenarioRun run : List.copyOf(SCENARIOS.values())) {
            if (run.world != world || horizontalDistance(run.center, center) > 250.0) continue;
            run.result = "manual_stop";
            for (Session session : List.copyOf(run.sessions)) finish(session, "manual_stop");
            maybeFinishScenario(run);
            stopped++;
        }
        return stopped;
    }

    public static void addVehicle(String squadTag, VehicleEntity vehicle, int slot) {
        if (!BuildMode.isDev()) return;
        Session session = SESSIONS.get(squadTag);
        if (session == null) return;
        Member member = new Member(session, vehicle, slot);
        session.members.add(member);
        MEMBERS.put(vehicle.getUuid(), member);
    }

    /** Counts fire calls issued by HyperRaid AI; IA may still reject an empty weapon. */
    public static void fireCall(VehicleEntity vehicle) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member != null) member.fireCalls++;
    }

    public static void fireHeldForQuota(VehicleEntity vehicle) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member != null) member.airFireHeldForQuota++;
    }

    public static void saturatedAirHit(VehicleEntity vehicle) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member != null) member.saturatedAirHits++;
    }

    /** Damage callback count is not a bullet hit rate and includes other damage sources. */
    public static void damageCall(VehicleEntity vehicle, float amount) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member != null && amount > 0.0f) {
            member.lastHealthBeforeDamage = vehicle.getHealth();
            member.damageCalls++;
            member.damageAmount += amount;
        }
    }

    public static void damageSource(VehicleEntity vehicle, String source,
                                    Entity direct, Entity attacker) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member == null) return;
        member.lastDamageSource = source == null ? "unknown" : source;
        member.lastDirectType = direct == null ? ""
                : Registries.ENTITY_TYPE.getId(direct.getType()).toString();
        member.lastAttackerType = attacker == null ? ""
                : Registries.ENTITY_TYPE.getId(attacker.getType()).toString();
        member.lastDamageTick = member.session.world.getTime();
    }

    public static void fatalDamage(VehicleEntity vehicle, float amount) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member == null) return;
        member.fatalTick = member.session.world.getTime();
        member.fatalAmount = amount;
        member.healthBeforeFatal = member.lastHealthBeforeDamage;
    }

    public static void plannedRemoval(VehicleEntity vehicle, String reason) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member == null) return;
        member.plannedRemoval = reason;
        member.plannedRemovalTick = member.session.world.getTime();
    }

    public static void observe(VehicleEntity vehicle, LivingEntity target, Vec3d anchor,
                               int phase, boolean projectileDodge, boolean airWeave,
                               boolean hitBreak, String supportPhase, int supportClearTicks) {
        Member member = MEMBERS.get(vehicle.getUuid());
        if (member == null) return;
        Session session = member.session;
        long now = session.world.getTime();
        UUID targetId = target == null ? null : target.getUuid();
        if (targetId != null && member.lastObservedTarget != null
                && !targetId.equals(member.lastObservedTarget)) member.targetSwitches++;
        member.lastObservedTarget = targetId;
        if (target != null) {
            session.engaged = true;
            session.lastCombat = now;
            if (target.getVehicle() instanceof VehicleEntity) {
                if (member.firstAirLockTick < 0) member.firstAirLockTick = now;
                member.lastAirLockTick = now;
                member.airLockTicks++;
            }
        }
        if (projectileDodge && !member.lastDodge) member.projectileDodges++;
        if (airWeave && !member.lastWeave) member.weaveManeuvers++;
        if (phase == 2 && member.lastPhase != 2) member.breakTurns++;
        member.lastDodge = projectileDodge;
        member.lastWeave = airWeave;
        member.lastPhase = phase;
        if (now % SAMPLE_TICKS != 0) return;

        Vec3d pos = vehicle.getPos();
        double leaderDistance = -1.0;
        double nearestAllyDistance = -1.0;
        int sameTargetAllies = 0;
        for (Member other : session.members) {
            if (other == member || other.vehicle.isRemoved()) continue;
            double separation = horizontalDistance(pos, other.vehicle.getPos());
            if (other.slot == 0) leaderDistance = separation;
            if (nearestAllyDistance < 0.0 || separation < nearestAllyDistance)
                nearestAllyDistance = separation;
            if (target != null && other.vehicle.getFirstPassenger() instanceof MobEntity pilot) {
                LivingEntity otherTarget = pilot.getTarget();
                if (otherTarget == target || otherTarget != null
                        && target.getVehicle() != null
                        && otherTarget.getVehicle() == target.getVehicle()) sameTargetAllies++;
            }
        }
        if (member.slot == 0) leaderDistance = 0.0;
        double targetDistance = target == null ? -1.0 : pos.distanceTo(target.getPos());
        double anchorDistance = anchor == null ? -1.0 : horizontalDistance(pos, anchor);
        member.lastTarget = target == null ? "" : target.getUuidAsString();
        member.lastTargetAirborne = target != null && target.getVehicle() instanceof VehicleEntity;
        member.latestTargetDistance = targetDistance;
        if (target != null) {
            member.targetSamples++;
            member.targetDistanceSum += targetDistance;
        }
        if (anchorDistance >= 0) {
            member.maxAnchorDistance = Math.max(member.maxAnchorDistance, anchorDistance);
            if (anchorDistance > 120.0) member.outsideSamples++;
        }
        String targetType = target == null ? "" : Registries.ENTITY_TYPE.getId(target.getType()).toString();
        Entity passenger = vehicle.getFirstPassenger();
        String passengerType = passenger == null ? ""
                : Registries.ENTITY_TYPE.getId(passenger.getType()).toString();
        boolean supportTag = vehicle.getCommandTags().contains("hyperraid_support");
        float engineTarget = vehicle instanceof EngineVehicle engine ? engine.getEngineTarget() : -1.0f;
        try {
            session.writer.write(now + "," + (now - session.started) + "," + session.faction + ","
                    + session.tier + "," + session.squadTag + "," + member.slot + ","
                    + vehicle.getUuidAsString() + "," + member.type + ","
                    + pos.x + "," + pos.y + "," + pos.z + "," + vehicle.getVelocity().length() + ","
                    + vehicle.getHealth() + ","
                    + member.lastTarget + "," + targetType + "," + targetDistance + ","
                    + anchorDistance + "," + phase + "," + projectileDodge + ","
                    + airWeave + "," + member.fireCalls + "," + member.damageCalls
                    + "," + member.damageAmount + "," + leaderDistance + ","
                    + nearestAllyDistance + "," + sameTargetAllies + ","
                    + member.targetSwitches + "," + passengerType + ","
                    + supportTag + "," + engineTarget + ","
                    + member.airFireHeldForQuota + "," + hitBreak + ","
                    + member.saturatedAirHits + "," + supportPhase + ","
                    + supportClearTicks + "\n");
            session.writer.flush();
        } catch (IOException exception) {
            System.err.println("[HyperRaid Track] Write failed for " + session.path
                    + ": " + exception.getMessage());
            finish(session, "write_error");
        }
    }

    @Override
    public void onEndTick(MinecraftServer server) {
        if (SESSIONS.isEmpty()) return;
        long now;
        for (Session session : List.copyOf(SESSIONS.values())) {
            now = session.world.getTime();
            if (now % SAMPLE_TICKS == 0) samplePairs(session, now);
            for (Member member : session.members) {
                if (member.firstRemovedTick < 0 && member.vehicle.isRemoved())
                    member.firstRemovedTick = now;
            }
            boolean allGone = session.members.isEmpty()
                    || session.members.stream().allMatch(member -> member.vehicle.isRemoved());
            if (allGone && now - session.started > 20) finish(session, "all_aircraft_removed_or_unloaded");
            else if (session.engaged && now - session.lastCombat > quietLimitTicks(session))
                finish(session, "combat_quiet_after_support_check");
            else if (now - session.started > 12000) finish(session, "ten_minute_limit");
        }
        if (server.getTicks() % 100 == 0) showLiveSummary();
    }

    private static int quietLimitTicks(Session session) {
        if (session.scenarioId == null || !session.faction.equals("guard")) return 600;
        IAAddonConfig.AirSupportConfig cfg = IAAddonConfig.INSTANCE.airSupport;
        return Math.max(600, (Math.max(45, cfg.clearAreaSeconds)
                + 20 + Math.max(1, cfg.exfilTimeoutSeconds) + 5) * 20);
    }

    private static void samplePairs(Session session, long now) {
        try {
            for (int i = 0; i < session.members.size(); i++) {
                Member a = session.members.get(i);
                if (a.vehicle.isRemoved()) continue;
                for (int j = i + 1; j < session.members.size(); j++) {
                    Member b = session.members.get(j);
                    if (b.vehicle.isRemoved()) continue;
                    Vec3d delta = b.vehicle.getPos().subtract(a.vehicle.getPos());
                    double horizontal = horizontalDistance(a.vehicle.getPos(), b.vehicle.getPos());
                    double vertical = Math.abs(delta.y);
                    double speedDelta = Math.abs(a.vehicle.getVelocity().length()
                            - b.vehicle.getVelocity().length());
                    Vec3d facing = a.vehicle.getRotationVector();
                    double headingLength = Math.hypot(facing.x, facing.z);
                    double forwardX = headingLength < 1.0E-4 ? 0.0 : facing.x / headingLength;
                    double forwardZ = headingLength < 1.0E-4 ? 1.0 : facing.z / headingLength;
                    double longitudinal = delta.x * forwardX + delta.z * forwardZ;
                    double lateral = delta.x * -forwardZ + delta.z * forwardX;
                    String combatState = a.lastTargetAirborne || b.lastTargetAirborne ? "air_combat"
                            : !a.lastTarget.isEmpty() || !b.lastTarget.isEmpty() ? "ground_combat"
                            : "search_or_withdraw";
                    session.pairWriter.write(now + "," + (now - session.started) + ","
                            + (session.scenarioId == null ? "" : session.scenarioId) + ","
                            + session.faction + "," + session.tier + "," + session.squadTag + ","
                            + combatState + ","
                            + a.slot + "," + a.type + "," + a.vehicle.getUuidAsString() + ","
                            + b.slot + "," + b.type + "," + b.vehicle.getUuidAsString() + ","
                            + horizontal + "," + vertical + "," + speedDelta + ","
                            + longitudinal + "," + lateral + "," + a.lastPhase + ","
                            + b.lastPhase + "\n");
                    String key = a.slot + ":" + b.slot + ":" + combatState;
                    session.pairStats.computeIfAbsent(key, ignored -> new PairStats(a, b, combatState))
                            .add(horizontal, vertical, speedDelta);
                }
            }
            session.pairWriter.flush();
        } catch (IOException exception) {
            System.err.println("[HyperRaid Track] Pair write failed for " + session.pairPath
                    + ": " + exception.getMessage());
            finish(session, "pair_write_error");
        }
    }

    public static void closeAll(String reason) {
        for (ScenarioRun run : SCENARIOS.values()) run.result = reason;
        for (Session session : List.copyOf(SESSIONS.values())) finish(session, reason);
        for (ScenarioRun run : List.copyOf(SCENARIOS.values())) {
            run.sealed = true;
            maybeFinishScenario(run);
        }
    }

    private static void showLiveSummary() {
        Map<ServerPlayerEntity, List<String>> messages = new HashMap<>();
        for (Session session : SESSIONS.values()) {
            int alive = 0;
            int engaged = 0;
            long shots = 0;
            double maxRadius = 0.0;
            double targetDistance = 0.0;
            double minGap = Double.POSITIVE_INFINITY;
            double maxGap = 0.0;
            for (Member member : session.members) {
                if (!member.vehicle.isRemoved()) alive++;
                if (!member.lastTarget.isEmpty() && !member.vehicle.isRemoved()) {
                    engaged++;
                    targetDistance += member.latestTargetDistance;
                }
                shots += member.fireCalls;
                maxRadius = Math.max(maxRadius, member.maxAnchorDistance);
            }
            for (int i = 0; i < session.members.size(); i++) {
                Member a = session.members.get(i);
                if (a.vehicle.isRemoved()) continue;
                for (int j = i + 1; j < session.members.size(); j++) {
                    Member b = session.members.get(j);
                    if (b.vehicle.isRemoved()) continue;
                    double gap = horizontalDistance(a.vehicle.getPos(), b.vehicle.getPos());
                    minGap = Math.min(minGap, gap);
                    maxGap = Math.max(maxGap, gap);
                }
            }
            String side = session.faction.equals("guard") ? "G" : "P";
            ScenarioRun run = SCENARIOS.get(session.scenarioId);
            String prefix = run == null ? "" : run.kind + " ";
            String line = prefix + side + session.tier.replace("tier", "") + " " + alive + "/"
                    + session.members.size() + " lock" + engaged
                    + " d" + (engaged == 0 ? "-" : (int) (targetDistance / engaged))
                    + " r" + (int) maxRadius + " gap"
                    + (minGap == Double.POSITIVE_INFINITY ? "-" : (int) minGap + "-" + (int) maxGap)
                    + " fire" + shots;
            for (ServerPlayerEntity player : session.world.getPlayers()) {
                if (horizontalDistance(player.getPos(), session.center) < 220.0)
                    messages.computeIfAbsent(player, ignored -> new ArrayList<>()).add(line);
            }
        }
        for (Map.Entry<ServerPlayerEntity, List<String>> entry : messages.entrySet()) {
            entry.getKey().sendMessage(Text.literal("[HR Track] " + String.join(" | ", entry.getValue())), true);
        }
    }

    private static void finish(Session session, String reason) {
        if (SESSIONS.remove(session.squadTag) == null) return;
        for (Member member : session.members) MEMBERS.remove(member.vehicle.getUuid());
        try {
            session.writer.close();
            session.pairWriter.close();
            try {
                appendPairSummary(session, reason);
            } catch (IOException exception) {
                System.err.println("[HyperRaid Track] Could not write pair summary for "
                        + session.squadTag + ": " + exception.getMessage());
            }
            try {
                appendOutcomes(session);
            } catch (IOException exception) {
                System.err.println("[HyperRaid Track] Could not write aircraft outcomes for "
                        + session.squadTag + ": " + exception.getMessage());
            }
            Path summary = outputDirectory.resolve("tier-summary.csv");
            boolean newFile = !Files.exists(summary);
            try (BufferedWriter writer = Files.newBufferedWriter(summary, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                if (newFile) writer.write("faction,tier,squad,result,duration_ticks,spawned,loaded_at_end,"
                        + "fire_calls,vehicle_damage_calls,vehicle_damage_amount,"
                        + "projectile_dodges,air_weaves,break_turns,"
                        + "mean_target_distance,max_anchor_distance,outside_120_samples,trace_file\n");
                long fireCalls = 0, damageCalls = 0;
                double damageAmount = 0.0;
                int dodges = 0, weaves = 0, breaks = 0, remaining = 0;
                long targetSamples = 0, outsideSamples = 0;
                double targetDistanceSum = 0.0, maxRadius = 0.0;
                for (Member member : session.members) {
                    if (!member.vehicle.isRemoved()) remaining++;
                    fireCalls += member.fireCalls;
                    damageCalls += member.damageCalls;
                    damageAmount += member.damageAmount;
                    dodges += member.projectileDodges;
                    weaves += member.weaveManeuvers;
                    breaks += member.breakTurns;
                    targetSamples += member.targetSamples;
                    targetDistanceSum += member.targetDistanceSum;
                    outsideSamples += member.outsideSamples;
                    maxRadius = Math.max(maxRadius, member.maxAnchorDistance);
                }
                double meanDistance = targetSamples == 0 ? -1.0 : targetDistanceSum / targetSamples;
                writer.write(session.faction + "," + session.tier + "," + session.squadTag + ","
                        + reason + "," + (session.world.getTime() - session.started) + ","
                        + session.members.size() + "," + remaining + "," + fireCalls + ","
                        + damageCalls + "," + damageAmount + ","
                        + dodges + "," + weaves + "," + breaks + "," + meanDistance + ","
                        + maxRadius + "," + outsideSamples + "," + session.path.getFileName() + "\n");
            }
            System.out.println("[HyperRaid Track] Finished " + session.faction + " " + session.tier
                    + " (" + reason + ") -> " + summary);
        } catch (IOException exception) {
            System.err.println("[HyperRaid Track] Could not finish " + session.path
                    + ": " + exception.getMessage());
        }
        maybeFinishScenario(SCENARIOS.get(session.scenarioId));
    }

    private static void appendOutcomes(Session session) throws IOException {
        Path path = outputDirectory.resolve("aircraft-outcomes.csv");
        boolean newFile = !Files.exists(path);
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            if (newFile) writer.write("run_id,faction,tier,squad,slot,aircraft_type,aircraft_uuid,"
                    + "outcome,event_elapsed_ticks,last_damage_source,last_direct_type,"
                    + "last_attacker_type,last_damage_elapsed_ticks,fatal_amount_normalized,"
                    + "health_before_fatal,final_health,first_air_lock_elapsed,"
                    + "last_air_lock_elapsed,air_lock_ticks,x,y,z\n");
            for (Member member : session.members) {
                String outcome = member.fatalTick >= 0 ? "health_depleted"
                        : !member.plannedRemoval.isEmpty() ? member.plannedRemoval
                        : member.vehicle.isRemoved() ? "removed_unknown" : "still_loaded";
                long eventTick = member.fatalTick >= 0 ? member.fatalTick
                        : member.plannedRemovalTick >= 0 ? member.plannedRemovalTick
                        : member.firstRemovedTick >= 0 ? member.firstRemovedTick : session.world.getTime();
                boolean damageAtFatal = member.fatalTick >= 0
                        && Math.abs(member.fatalTick - member.lastDamageTick) <= 1;
                Vec3d pos = member.vehicle.getPos();
                writer.write((session.scenarioId == null ? "" : session.scenarioId) + ","
                        + session.faction + "," + session.tier + "," + session.squadTag + ","
                        + member.slot + "," + member.type + "," + member.vehicle.getUuidAsString() + ","
                        + outcome + "," + (eventTick - session.started) + ","
                        + (damageAtFatal ? member.lastDamageSource : "") + ","
                        + (damageAtFatal ? member.lastDirectType : "") + ","
                        + (damageAtFatal ? member.lastAttackerType : "") + ","
                        + (member.lastDamageTick < 0 ? -1 : member.lastDamageTick - session.started) + ","
                        + member.fatalAmount + "," + member.healthBeforeFatal + ","
                        + member.vehicle.getHealth() + ","
                        + (member.firstAirLockTick < 0 ? -1 : member.firstAirLockTick - session.started) + ","
                        + (member.lastAirLockTick < 0 ? -1 : member.lastAirLockTick - session.started) + ","
                        + member.airLockTicks + "," + pos.x + "," + pos.y + "," + pos.z + "\n");
            }
        }
    }

    private static void appendPairSummary(Session session, String reason) throws IOException {
        Path path = outputDirectory.resolve("formation-pair-summary-v2.csv");
        boolean newFile = !Files.exists(path);
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            if (newFile) writer.write("run_id,faction,tier,squad,result,combat_state,slot_a,type_a,slot_b,type_b,"
                    + "samples,mean_horizontal,stddev_horizontal,min_horizontal,max_horizontal,"
                    + "mean_vertical_gap,mean_speed_delta,pair_trace_file\n");
            for (PairStats stats : session.pairStats.values()) {
                double variance = stats.samples < 2 ? 0.0 : stats.horizontalM2 / (stats.samples - 1);
                writer.write((session.scenarioId == null ? "" : session.scenarioId) + ","
                        + session.faction + "," + session.tier + "," + session.squadTag + ","
                        + reason + "," + stats.combatState + ","
                        + stats.a.slot + "," + stats.a.type + ","
                        + stats.b.slot + "," + stats.b.type + "," + stats.samples + ","
                        + stats.meanHorizontal + "," + Math.sqrt(variance) + ","
                        + stats.minHorizontal + "," + stats.maxHorizontal + ","
                        + (stats.verticalSum / stats.samples) + ","
                        + (stats.speedDeltaSum / stats.samples) + ","
                        + session.pairPath.getFileName() + "\n");
            }
        }
    }

    private static void maybeFinishScenario(ScenarioRun run) {
        if (run == null || !run.sealed || SCENARIOS.get(run.id) != run) return;
        for (Session session : run.sessions) {
            if (SESSIONS.containsKey(session.squadTag)) return;
        }
        SCENARIOS.remove(run.id);
        try {
            Path summary = outputDirectory.resolve("scenario-summary.csv");
            boolean newFile = !Files.exists(summary);
            try (BufferedWriter writer = Files.newBufferedWriter(summary, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                if (newFile) writer.write("run_id,scenario,tier,result,duration_ticks,guard_spawned,"
                        + "pillager_spawned,guard_loaded_end,pillager_loaded_end,ground_spawned,"
                        + "ground_alive_end,guard_fire_calls,pillager_fire_calls,guard_damage_calls,"
                        + "pillager_damage_calls,guard_max_anchor,pillager_max_anchor,trace_files\n");
                int guardSpawned = 0, pillagerSpawned = 0, guardLoaded = 0, pillagerLoaded = 0;
                long guardFire = 0, pillagerFire = 0, guardDamage = 0, pillagerDamage = 0;
                double guardRadius = 0.0, pillagerRadius = 0.0;
                List<String> traces = new ArrayList<>();
                for (Session session : run.sessions) {
                    traces.add(session.path.getFileName().toString());
                    boolean guard = session.faction.equals("guard");
                    for (Member member : session.members) {
                        if (guard) {
                            guardSpawned++;
                            if (!member.vehicle.isRemoved()) guardLoaded++;
                            guardFire += member.fireCalls;
                            guardDamage += member.damageCalls;
                            guardRadius = Math.max(guardRadius, member.maxAnchorDistance);
                        } else {
                            pillagerSpawned++;
                            if (!member.vehicle.isRemoved()) pillagerLoaded++;
                            pillagerFire += member.fireCalls;
                            pillagerDamage += member.damageCalls;
                            pillagerRadius = Math.max(pillagerRadius, member.maxAnchorDistance);
                        }
                    }
                }
                long groundAlive = run.groundTargets.stream().filter(LivingEntity::isAlive).count();
                writer.write(run.id + "," + run.kind + "," + run.tier + "," + run.result + ","
                        + (run.world.getTime() - run.started) + "," + guardSpawned + ","
                        + pillagerSpawned + "," + guardLoaded + "," + pillagerLoaded + ","
                        + run.groundTargets.size() + "," + groundAlive + "," + guardFire + ","
                        + pillagerFire + "," + guardDamage + "," + pillagerDamage + ","
                        + guardRadius + "," + pillagerRadius + "," + String.join(";", traces) + "\n");
            }
            System.out.println("[HyperRaid Track] Scenario " + run.id + " -> " + summary);
        } catch (IOException exception) {
            System.err.println("[HyperRaid Track] Could not write scenario " + run.id
                    + ": " + exception.getMessage());
        }
    }

    private static double horizontalDistance(Vec3d a, Vec3d b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }
}
