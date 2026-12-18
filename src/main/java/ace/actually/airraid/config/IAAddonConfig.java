package ace.actually.airraid.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IAAddonConfig {
    private static final File CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("ia_pillager_addon.json").toFile();
    private static final Logger LOGGER = LoggerFactory.getLogger("hyperraid");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static IAAddonConfig INSTANCE;

    public List<Faction> factions = new ArrayList<>();

    // --- Vanilla Raid Configuration ---
    public RaidConfig raidConfig = new RaidConfig();
    // ----------------------------------

    // --- Village Defense Configuration ---
    public VillageConfig villageConfig = new VillageConfig();
    // -------------------------------------

    public int checkIntervalTicks = 200;
    public int minSpawnDistance = 60;
    public int spawnHeight = 40;
    public int targetAcquisitionRange = 100;
    public int maxFlightHeight = -1;
    public int searchDurationSeconds = 45;
    public FlightConfig flight = new FlightConfig();
    public CombatConfig combat = new CombatConfig();
    public ResourceBehaviorConfig resourceBehavior = new ResourceBehaviorConfig();
    public AirSupportConfig airSupport = new AirSupportConfig();
    public AirStationConfig airStations = new AirStationConfig();
    public PatrolConfig patrol = new PatrolConfig();
    public AirAudioConfig airAudio = new AirAudioConfig();
    public CommandConfig commands = new CommandConfig();

    public static int getMaxFlightHeight(World world) {
        if (INSTANCE != null && INSTANCE.maxFlightHeight > 0) {
            return INSTANCE.maxFlightHeight;
        }
        int worldMaxY = world.getBottomY() + world.getHeight();
        int seaLevel = world.getSeaLevel();
        int availableSky = Math.max(worldMaxY - seaLevel, 60);
        float ratio = INSTANCE != null && INSTANCE.flight != null
                ? INSTANCE.flight.adaptiveCeilingRatio : 0.40f;
        return seaLevel + (int) (availableSky * Math.max(0.10f, Math.min(ratio, 0.95f)));
    }

    public static class AirAudioConfig {
        public boolean enabled = true;
        public int nearDistance = 24;
        public int farDistance = 128;
        public float distantEngineVolume = 0.32f;
        public float distantGunVolume = 0.45f;
        public int gunMinIntervalTicks = 5;
        public int explosionFarDistance = 160;
        public float distantExplosionVolume = 0.70f;
    }

    public static class FlightConfig {
        public int terrainClearance = 15;
        public int terrainLookAheadDistance = 60;
        public int patrolAltitudeAboveSea = 40;
        public int withdrawAltitudeAboveSea = 60;
        public int hardCeilingMargin = 24;
        public int nearCeilingMargin = 8;
        public float adaptiveCeilingRatio = 0.40f;

        public float maxCombatPitchUp = 35.0f;
        public float maxCombatPitchDown = 30.0f;
        public float recoveryPitch = 55.0f;
        public float emergencyPitch = 70.0f;
        public float recoveryElevator = 0.45f;
        public float emergencyElevator = 0.8f;
        public float pitchGain = 0.04f;
        public float turnPitchBias = 0.08f;
        public float highPitchYawScale = 0.30f;
    }

    public static class CombatConfig {
        public int lostSightMemoryTicks = 100;
        public int targetScanIntervalTicks = 10;
        public int fireRange = 120;
        public int weaponSafetyRayRange = 100;
        public int aircraftAvoidanceRange = 25;
        public int guardLandingDelayTicks = 300;
        public int raiderWithdrawTimeoutTicks = 400;
        public int raiderDespawnDistance = 120;
        public int raiderPlayerScanDistance = 200;
        public int scrambleCheckIntervalTicks = 20;
        public int scramblePilotSearchRange = 24;
        public int dogfightBreakTicks = 30;
        public int dogfightExtendTicks = 45;
        public int dogfightRepositionTicks = 35;
        public int dogfightBreakDistance = 24;
        public int dogfightAttackRange = 70;
        public int standoffOrbitRadius = 50;
        public int groundAttackMaxHeight = 32;
        public int groundAttackMinHeight = 16;
        public int projectileScanIntervalTicks = 4;
        public int projectileDodgeCooldownTicks = 50;
        public int projectileDodgeTicks = 18;
    }

    public static class ResourceBehaviorConfig {
        public boolean retreatWhenOutOfAmmo = true;
        public boolean guardLandWhenOutOfAmmo = true;
        public boolean returnWhenLowFuel = true;
        public boolean emergencyLandWhenOutOfFuel = true;
        public int fuelStarvationConfirmTicks = 40;
        public int initialFuelCount = 64;
    }

    public static class AirSupportConfig {
        public boolean enabled = true;
        public boolean overworldOnly = true;
        public int spawnDistance = 120;
        public int terrainAltitude = 45;
        public int followRequesterSeconds = 30;
        public int followDistance = 36;
        public int followAltitude = 28;
        public int clearAreaSeconds = 12;
        public int exfilTimeoutSeconds = 20;
        public int despawnDistance = 150;
        public List<AirSupportTier> tiers = new ArrayList<>();

        public AirSupportConfig() {
            tiers.add(new AirSupportTier("tier1", 8, 60,
                    List.of(
                            "immersive_aircraft:airship",
                            "immersive_aircraft:gyrodyne",
                            "immersive_aircraft:gyrodyne")));
            tiers.add(new AirSupportTier("tier2", 12, 90,
                    List.of(
                            "immersive_aircraft:airship",
                            "immersive_aircraft:airship",
                            "immersive_aircraft:gyrodyne",
                            "immersive_aircraft:gyrodyne")));
            tiers.add(new AirSupportTier("tier3", 18, 150,
                    List.of(
                            "immersive_aircraft:biplane",
                            "immersive_aircraft:biplane",
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:bamboo_hopper")));
            tiers.add(new AirSupportTier("tier4", 25, 300,
                    List.of(
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:bamboo_hopper")));
            tiers.add(new AirSupportTier("tier5", 35, 420,
                    List.of(
                            "immersive_aircraft:warship",
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:bamboo_hopper",
                            "immersive_aircraft:biplane",
                            "immersive_aircraft:biplane")));
        }
    }

    public static class AirStationConfig {
        public boolean enabled = true;
        public int minDistanceFromStructure = 24;
        public int maxDistanceFromStructure = 48;
        public int maxTerrainVariance = 3;
    }

    public static class AirSupportTier {
        public String id;
        public int arrivalDelaySeconds;
        public int cooldownSeconds;
        public List<String> vehicles = new ArrayList<>();

        public AirSupportTier() {}

        public AirSupportTier(String id, int arrivalDelaySeconds, int cooldownSeconds, List<String> vehicles) {
            this.id = id;
            this.arrivalDelaySeconds = arrivalDelaySeconds;
            this.cooldownSeconds = cooldownSeconds;
            this.vehicles = new ArrayList<>(vehicles);
        }
    }

    public static class CommandConfig {
        public boolean enableDebugCommands = false;
    }

    public static class PatrolConfig {
        public boolean enabled = true;
        public float flyoverChance = 0.02f;
        public int flyoverCooldownSeconds = 300;
        public int attackCooldownSeconds = 240;
        public int flyoverSize = 7;
        public int bambooFlyoverSize = 7;
        public int warshipFlyoverSize = 3;
        public int biplaneFlyoverWeight = 45;
        public int bambooFlyoverWeight = 40;
        public int warshipFlyoverWeight = 15;
        public int flyoverMinGapSeconds = 120;
        public int flyoverDurationSeconds = 35;
        public int tier3UnlockDay = 5;
        public int tier4UnlockDay = 15;
        public int tier5UnlockDay = 30;
        public List<List<String>> attackTiers = new ArrayList<>();

        public PatrolConfig() {
            attackTiers.add(List.of("immersive_aircraft:quadrocopter", "immersive_aircraft:quadrocopter", "immersive_aircraft:gyrodyne"));
            attackTiers.add(List.of("immersive_aircraft:gyrodyne", "immersive_aircraft:gyrodyne", "immersive_aircraft:airship"));
            attackTiers.add(List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:airship"));
            attackTiers.add(List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:bamboo_hopper", "immersive_aircraft:bamboo_hopper"));
            attackTiers.add(List.of("immersive_aircraft:warship", "immersive_aircraft:bamboo_hopper", "immersive_aircraft:bamboo_hopper", "immersive_aircraft:airship"));
        }
    }

    public static class VillageConfig {
        public boolean enabled = true;
        public float parkedVehicleChance = 0.3f;
        public int maxParkedVehicles = 1;
        public List<String> structures = new ArrayList<>(List.of(
                "#minecraft:village",
                "minecraft:village_plains",
                "minecraft:village_desert",
                "minecraft:village_savanna",
                "minecraft:village_snowy",
                "minecraft:village_taiga"
        ));
        public Map<String, Integer> vehicles = new HashMap<>();
        public String fuelItem = "minecraft:coal";
        public String weaponItem = "immersive_aircraft:heavy_crossbow";
        public int ammoCount = 64;

        public float patrolSquadChance = 0.05f;
        public int minSquadSize = 2;
        public int maxSquadSize = 3;
        public List<String> mobs = new ArrayList<>(List.of("guardvillagers:guard"));

        public VillageConfig() {
            vehicles.put("immersive_aircraft:biplane", 60);
            vehicles.put("immersive_aircraft:gyrodyne", 40);
        }
    }

    public static class RaidConfig {
        public boolean enabled = true;
        public float spawnChancePerWave = 0.4f; // 40% chance per wave to spawn air support
        public int startWave = 3; // Only spawn from wave 3 onwards
        public int squadSize = 2;

        public Map<String, Integer> vehicles = new HashMap<>();
        public List<String> mobs = new ArrayList<>(List.of(
                "minecraft:pillager",
                "minecraft:vindicator"
        ));

        // Weapons for Raids
        public boolean enableCrossbows = true;
        public boolean enableRotaryCannons = true;
        public boolean enableBombBay = true; // Raids are destructive by nature

        public String fuelItem = "minecraft:coal";
        public Map<String, Integer> weaponAmmoCounts = new HashMap<>();

        public RaidConfig() {
            vehicles.put("immersive_aircraft:biplane", 60);
            vehicles.put("immersive_aircraft:gyrodyne", 40);
            vehicles.put("immersive_aircraft:airship", 20);

            weaponAmmoCounts.put("immersive_aircraft:rotary_cannon", 300);
            weaponAmmoCounts.put("immersive_aircraft:heavy_crossbow", 600);
            weaponAmmoCounts.put("immersive_aircraft:bomb_bay", 15);
        }
    }

    public static class Faction {
        public String name = "Default Raiders";
        public float ambushChance = 0.01f;
        public float structureSpawnChance = 0.10f;

        public float parkedVehicleChance = 0.05f;
        public int maxParkedVehicles = 2;

        public List<String> structures = new ArrayList<>(List.of("minecraft:pillager_outpost", "minecraft:mansion"));

        public List<String> mobs = new ArrayList<>(List.of(
                "minecraft:pillager",
                "minecraft:vindicator",
                "minecraft:witch"
        ));

        public Map<String, Integer> vehicles = new HashMap<>();
        public int minSquadSize = 2;
        public int maxSquadSize = 4;

        public boolean enableCrossbows = true;
        public boolean enableRotaryCannons = true;
        public boolean enableBombBay = false;

        public String fuelItem = "minecraft:coal";
        public Map<String, Integer> weaponAmmoCounts = new HashMap<>();

        public Faction() {
            vehicles.put("immersive_aircraft:biplane", 50);
            vehicles.put("immersive_aircraft:airship", 30);
            vehicles.put("immersive_aircraft:gyrodyne", 10);
            vehicles.put("immersive_aircraft:quadrocopter", 5);

            weaponAmmoCounts.put("immersive_aircraft:rotary_cannon", 300);
            weaponAmmoCounts.put("immersive_aircraft:heavy_crossbow", 600);
            weaponAmmoCounts.put("immersive_aircraft:bomb_bay", 10);
        }
    }

    /**
     * Loads the config file, creating it if missing. An unreadable file is left untouched:
     * the previous settings (or the defaults on startup) stay active.
     *
     * @return false if the file exists but could not be read
     */
    public static boolean load() {
        if (CONFIG_FILE.exists()) {
            IAAddonConfig loaded = null;
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                loaded = GSON.fromJson(reader, IAAddonConfig.class); // null if the file is empty
                if (loaded == null) LOGGER.error("Config file {} is empty", CONFIG_FILE);
            } catch (IOException | JsonParseException e) {
                LOGGER.error("Could not read config file {}", CONFIG_FILE, e);
            }
            if (loaded == null) {
                // Return before the migration below, whose save() would overwrite the user's file
                if (INSTANCE == null) INSTANCE = createDefault();
                return false;
            }
            INSTANCE = loaded;
        } else {
            INSTANCE = createDefault();
            save();
        }
        if (INSTANCE.factions == null) INSTANCE.factions = new ArrayList<>();
        INSTANCE.factions.removeIf(Objects::isNull);
        if (INSTANCE.raidConfig == null) INSTANCE.raidConfig = new RaidConfig();
        if (INSTANCE.targetAcquisitionRange <= 0) INSTANCE.targetAcquisitionRange = 100;
        if (INSTANCE.searchDurationSeconds <= 0) INSTANCE.searchDurationSeconds = 45;
        if (INSTANCE.villageConfig == null) INSTANCE.villageConfig = new VillageConfig();
        if (INSTANCE.raidConfig != null && INSTANCE.raidConfig.vehicles != null
                && INSTANCE.raidConfig.vehicles.size() == 2
                && Integer.valueOf(60).equals(INSTANCE.raidConfig.vehicles.get("immersive_aircraft:biplane"))
                && Integer.valueOf(40).equals(INSTANCE.raidConfig.vehicles.get("immersive_aircraft:gyrodyne"))) {
            INSTANCE.raidConfig.vehicles.put("immersive_aircraft:airship", 20);
        }
        if (INSTANCE.flight == null) INSTANCE.flight = new FlightConfig();
        if (INSTANCE.combat == null) INSTANCE.combat = new CombatConfig();
        if (INSTANCE.resourceBehavior == null) INSTANCE.resourceBehavior = new ResourceBehaviorConfig();
        if (INSTANCE.airSupport == null) INSTANCE.airSupport = new AirSupportConfig();
        if (INSTANCE.airStations == null) INSTANCE.airStations = new AirStationConfig();
        if (INSTANCE.patrol == null) INSTANCE.patrol = new PatrolConfig();
        if (INSTANCE.patrol.attackTiers == null || INSTANCE.patrol.attackTiers.isEmpty())
            INSTANCE.patrol.attackTiers = new PatrolConfig().attackTiers;
        if (INSTANCE.airSupport.tiers == null || INSTANCE.airSupport.tiers.isEmpty()) {
            INSTANCE.airSupport.tiers = new AirSupportConfig().tiers;
        }
        // Update only known stock formations; preserve custom tier lists.
        List<AirSupportTier> defaults = new AirSupportConfig().tiers;
        List<List<String>> older = List.of(
                Collections.nCopies(5, "immersive_aircraft:biplane"),
                List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:gyrodyne", "immersive_aircraft:gyrodyne"),
                List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:gyrodyne", "immersive_aircraft:gyrodyne", "immersive_aircraft:airship"),
                List.of("immersive_aircraft:warship", "immersive_aircraft:gyrodyne", "immersive_aircraft:gyrodyne", "immersive_aircraft:biplane", "immersive_aircraft:biplane"));
        List<List<String>> previousStock = List.of(
                List.of("immersive_aircraft:biplane", "immersive_aircraft:quadrocopter"),
                List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:bamboo_hopper", "immersive_aircraft:quadrocopter"),
                List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:airship", "immersive_aircraft:bamboo_hopper", "immersive_aircraft:quadrocopter"),
                List.of("immersive_aircraft:biplane", "immersive_aircraft:biplane", "immersive_aircraft:airship", "immersive_aircraft:airship", "immersive_aircraft:bamboo_hopper", "immersive_aircraft:quadrocopter"));
        for (int i = 0; i < Math.min(4, INSTANCE.airSupport.tiers.size()); i++) {
            AirSupportTier tier = INSTANCE.airSupport.tiers.get(i);
            if (tier != null && ("tier" + (i + 1)).equals(tier.id)
                    && (older.get(i).equals(tier.vehicles) || previousStock.get(i).equals(tier.vehicles))) {
                tier.vehicles = new ArrayList<>(defaults.get(i).vehicles);
            }
        }
        if (INSTANCE.airSupport.tiers.stream().noneMatch(tier -> tier != null && "tier5".equals(tier.id))) {
            INSTANCE.airSupport.tiers.add(defaults.get(4));
        }
        if (INSTANCE.commands == null) INSTANCE.commands = new CommandConfig();
        // Persist newly introduced default sections/fields so older configs migrate
        // forward without losing any of their existing user-specified values.
        save();
        return true;
    }

    private static IAAddonConfig createDefault() {
        IAAddonConfig config = new IAAddonConfig();
        config.factions.add(new Faction());
        return config;
    }

    public static void save() {
        try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
            GSON.toJson(INSTANCE, writer);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
