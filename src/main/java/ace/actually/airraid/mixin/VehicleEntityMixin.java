package ace.actually.airraid.mixin;

import ace.actually.airraid.config.IAAddonConfig;
import ace.actually.airraid.util.FlightTickets;
import ace.actually.airraid.util.RaidSpawner;
import ace.actually.airraid.util.DevCombatTracker;
import immersive_aircraft.config.Config;
import immersive_aircraft.entity.*;
import immersive_aircraft.entity.inventory.VehicleInventoryDescription;
import immersive_aircraft.entity.weapon.BulletWeapon;
import immersive_aircraft.entity.weapon.HeavyCrossbow;
import immersive_aircraft.entity.weapon.RotaryCannon;
import immersive_aircraft.entity.weapon.Weapon;
import immersive_aircraft.entity.weapon.BombBay;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.RavagerEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.raid.RaiderEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.Instrument;
import net.minecraft.item.Instruments;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Mixin(VehicleEntity.class)
public abstract class VehicleEntityMixin {

    @Shadow(remap = false) @Final protected boolean canExplodeOnCrash;

    @Unique private int fireCooldown = 0;
    @Unique private int airAttackAgeTicks = 0;
    @Unique private int burstTicks = 0;
    @Unique private int burstCooldownTicks = 0;
    @Unique private int scrambleCheckCooldown = 0;
    @Unique private int peaceTicks = 0;
    @Unique private int lostSightTicks = 0;
    @Unique private int targetScanCooldown = 0;
    @Unique private boolean targetScanInitialized = false;
    @Unique private int targetLockTicks = 0;
    @Unique private boolean multipleVisibleAirTargets = false;
    @Unique private int fuelStarvedTicks = 0;
    @Unique private int forcedMissionTicks = 0;
    @Unique private boolean formationBroken = false;
    @Unique private int supportAgeTicks = 0;
    @Unique private int supportClearTicks = 0;
    @Unique private int supportExfilTicks = 0;
    @Unique private int supportRegroupStableTicks = 0;
    @Unique private int supportDepartTicks = 0;
    @Unique private boolean supportDepartureActive = false;
    @Unique private boolean supportEngaged = false;
    @Unique private boolean supportExfilActive = false;
    @Unique private int dogfightPhase = 0;
    @Unique private int dogfightPhaseTicks = 0;
    @Unique private int projectileScanTicks = 0;
    @Unique private int dodgeCooldownTicks = 0;
    @Unique private int dodgeTicks = 0;
    @Unique private Vec3d dodgePoint = Vec3d.ZERO;
    @Unique private int airEvasionTicks = 0;
    @Unique private int airEvasionCooldownTicks = 10;
    @Unique private Vec3d airEvasionPoint = Vec3d.ZERO;
    @Unique private int hitBreakTicks = 0;
    @Unique private int hitBreakCooldownTicks = 0;
    @Unique private Vec3d hitBreakPoint = Vec3d.ZERO;
    @Unique private long airDamageWindowStart = -1;
    @Unique private int airDamageHitsInWindow = 0;
    @Unique private int flyoverAgeTicks = 0;
    @Unique private boolean flyoverHornPlayed = false;
    @Unique private int groundPassPhase = 0;
    @Unique private int groundPassTicks = 0;
    @Unique private UUID groundPassTarget;
    @Unique private int combatPassCount = 0;
    @Unique private boolean highCombatPass = false;
    @Unique private Vec3d combatAnchor;

    @Inject(method = "applyDamage", at = @At("HEAD"), remap = false)
    private void retaliateFlyoverWhenHit(float amount, boolean explode, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        DevCombatTracker.damageCall((VehicleEntity) (Object) this, amount);
        if (self.getCommandTags().contains("hyperraid_flyover")) convertFlyoverSquad(self);
    }

    @Inject(method = "applyDamage", at = @At("HEAD"), remap = false)
    private void hyperraid$distantCrashExplosion(float amount, boolean explode, CallbackInfo ci) {
        VehicleEntity vehicle = (VehicleEntity) (Object) this;
        if (!(vehicle.getWorld() instanceof ServerWorld world) || vehicle.isRemoved()
                || vehicle.getHealth() <= 0 || amount < vehicle.getHealth()
                || !explode || !canExplodeOnCrash || !Config.getInstance().enableCrashExplosion)
            return;
        IAAddonConfig.AirAudioConfig cfg = IAAddonConfig.INSTANCE.airAudio;
        if (cfg == null || !cfg.enabled) return;
        double near = Math.min(Math.max(16, cfg.nearDistance), 16.0);
        double far = Math.max(near + 16, cfg.explosionFarDistance);
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player.hasVehicle()) continue;
            double distance = player.getEyePos().distanceTo(vehicle.getPos());
            if (distance <= near || distance >= far) continue;
            double fadeIn = Math.min(1.0, (distance - near) / 16.0);
            double fadeOut = Math.min(1.0, (far - distance) / 64.0);
            float audible = (float) (Math.max(0.0f, cfg.distantExplosionVolume) * fadeIn * fadeOut);
            if (audible < 0.02f) continue;
            // Same vanilla explosion event as the real IA crash; only distant
            // listeners get an extended, fading copy of that one-shot sound.
            // Vanilla explosion sounds use a 16-block attenuation distance;
            // client gain is capped at 1 before applying positional falloff.
            float packetVolume = (float) (distance / (16.0 * (1.0 - Math.min(0.85f, audible))));
            player.networkHandler.sendPacket(new PlaySoundS2CPacket(
                    SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS,
                    vehicle.getX(), vehicle.getY(), vehicle.getZ(), packetVolume,
                    1.0f, world.random.nextLong()));
        }
    }

    @Inject(method = "damage", at = @At("HEAD"))
    private void trackVehicleDamageSource(DamageSource source, float amount,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (amount <= 0.0f) return;
        DevCombatTracker.damageSource((VehicleEntity) (Object) this,
                source.getName(), source.getSource(), source.getAttacker());
        Entity self = (Entity) (Object) this;
        Entity pilot = self.getFirstPassenger();
        Entity attacker = source.getAttacker();
        Entity direct = source.getSource();
        if (direct == null || attacker == null || !(attacker.getVehicle() instanceof VehicleEntity)
                || hitBreakCooldownTicks > 0) return;
        boolean hostilePilots = isGuardVillager(pilot) && attacker instanceof RaiderEntity
                || pilot instanceof RaiderEntity && isGuardVillager(attacker);
        if (!hostilePilots) return;
        Identifier directId = Registries.ENTITY_TYPE.getId(direct.getType());
        boolean aircraftBullet = directId != null
                && directId.getNamespace().equals("immersive_aircraft")
                && directId.getPath().equals("bullet");
        if (!(direct instanceof ProjectileEntity) && !aircraftBullet) return;
        VehicleEntity vehicle = (VehicleEntity) (Object) this;
        Vec3d forward = horizontalUnit(self.getVelocity(), self.getRotationVector());
        Vec3d lateral = new Vec3d(-forward.z, 0.0, forward.x);
        int side = ((self.getUuid().hashCode() + (int) self.getWorld().getTime()) & 1) == 0 ? 1 : -1;
        hitBreakPoint = self.getPos().add(forward.multiply(18.0))
                .add(lateral.multiply(side * 14.0)).add(0.0, side * 4.0, 0.0);
        hitBreakTicks = vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity ? 14 : 10;
        hitBreakCooldownTicks = 75;
    }

    @ModifyVariable(method = "damage", at = @At("HEAD"), argsOnly = true, index = 2)
    private float reduceAiAirProjectileDamage(float amount, DamageSource source) {
        if (amount <= 0.0f || source.getSource() == null) return amount;
        Entity attacker = source.getAttacker();
        Entity pilot = ((Entity) (Object) this).getFirstPassenger();
        boolean guardAttacksRaider = isGuardVillager(attacker) && pilot instanceof RaiderEntity;
        boolean raiderAttacksGuard = attacker instanceof RaiderEntity && isGuardVillager(pilot);
        if (!guardAttacksRaider && !raiderAttacksGuard) return amount;

        Entity direct = source.getSource();
        Identifier directId = Registries.ENTITY_TYPE.getId(direct.getType());
        boolean aircraftBullet = directId != null
                && directId.getNamespace().equals("immersive_aircraft")
                && directId.getPath().equals("bullet");
        if (!(direct instanceof ProjectileEntity) && !aircraftBullet) return amount;

        VehicleEntity vehicle = (VehicleEntity) (Object) this;
        // Fragile dogfighters need time to make another pass; larger craft already endure longer.
        float multiplier = vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity
                ? 0.60f : 0.75f;
        if (attacker.getVehicle() instanceof VehicleEntity) {
            long now = vehicle.getWorld().getTime();
            if (airDamageWindowStart < 0 || now - airDamageWindowStart >= 30) {
                airDamageWindowStart = now;
                airDamageHitsInWindow = 0;
            }
            if (airDamageHitsInWindow == 1) multiplier *= 0.50f;
            else if (airDamageHitsInWindow >= 2) multiplier *= 0.20f;
            if (airDamageHitsInWindow > 0) DevCombatTracker.saturatedAirHit(vehicle);
            airDamageHitsInWindow++;
        }
        return amount * multiplier;
    }

    @Inject(method = "updatePassengerPosition", at = @At("TAIL"))
    private void correctGuardPassengerSeat(Entity passenger, Entity.PositionUpdater positionUpdater, CallbackInfo ci) {
        if (!isGuardVillager(passenger)) return;
        VehicleEntity vehicle = (VehicleEntity) (Object) this;
        double offset;
        if (vehicle instanceof BiplaneEntity) offset = -0.32;
        else if (vehicle instanceof GyrodyneEntity) offset = -0.24;
        else if (vehicle instanceof AirshipEntity || vehicle instanceof WarshipEntity) offset = -0.18;
        else if (vehicle instanceof QuadrocopterEntity) offset = -0.22;
        else offset = -0.24;
        passenger.setPosition(passenger.getX(), passenger.getY() + offset, passenger.getZ());
    }

    @Inject(method = "applyDamage", at = @At(value = "INVOKE", target = "Limmersive_aircraft/entity/VehicleEntity;discard()V"))
    private void forceDropForAiPilot(float amount, boolean explode, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        VehicleEntity vehicle = (VehicleEntity) (Object) this;
        DevCombatTracker.fatalDamage(vehicle, amount);
        if (self.getFirstPassenger() instanceof RaiderEntity || isGuardVillager(self.getFirstPassenger())) {
            vehicle.dropStack(new ItemStack(vehicle.asItem()));
        }
    }

    /**
     * Once a player has boarded, the vehicle is theirs and raiders must leave it alone.
     * Separate from allowMobPilot: the server skips updateVelocity() while a player is flying.
     */
    @Inject(method = "tick", at = @At("HEAD"))
    private void releaseToPlayer(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.getWorld().isClient || !self.getCommandTags().contains(RaidSpawner.MOD_VEHICLE_TAG)) return;
        for (Entity passenger : self.getPassengerList()) {
            if (passenger instanceof PlayerEntity) {
                self.removeCommandTag(RaidSpawner.MOD_VEHICLE_TAG);
                return;
            }
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Limmersive_aircraft/entity/VehicleEntity;updateVelocity()V"))
    private void allowMobPilot(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        VehicleEntity vehicle = (VehicleEntity) (Object) this;

        if (self.getWorld().isClient) return;

        Entity passenger = self.getFirstPassenger();

        if (passenger == null) {
            if (self.getCommandTags().contains("hyperraid_flyover")) {
                convertFlyoverSquad(self);
                self.discard();
                return;
            }
            DevCombatTracker.observe(vehicle, null, combatAnchor, 0, false, false, false,
                    "unpiloted", 0);
            peaceTicks = 0;
            lostSightTicks = 0;
            // Check for nearby scramble candidates when under threat
            if (self.isOnGround() && --scrambleCheckCooldown <= 0) {
                scrambleCheckCooldown = Math.max(1, IAAddonConfig.INSTANCE.combat.scrambleCheckIntervalTicks);
                tryScramblePilot(self, vehicle);
            }
            return;
        }

        if (self.age % FlightTickets.REFRESH_TICKS == 0 && passenger instanceof MobEntity && getSquadTag(self) != null) {
            FlightTickets.refresh((ServerWorld) self.getWorld(), self);
        }

        boolean isRaiderPilot = passenger instanceof RaiderEntity;
        boolean isGuardPilot = isGuardVillager(passenger);
        boolean isCalledSupport = isGuardPilot && isCalledSupport(self);
        if (isCalledSupport && self.getCommandTags().contains("hyperraid_support_depart")) {
            supportExfilActive = true;
            supportDepartureActive = true;
        }

        if (isRaiderPilot && self.getCommandTags().contains("hyperraid_flyover")
                && passenger instanceof MobEntity flyoverPilot) {
            for (Entity rider : self.getPassengerList()) {
                if (rider instanceof LivingEntity living && living.getHealth() < living.getMaxHealth()) {
                    convertFlyoverSquad(self);
                    break;
                }
            }
            if (self.getCommandTags().contains("hyperraid_flyover")) {
                flyoverAgeTicks++;
                flyoverPilot.setTarget(null);
                if (!flyoverPilot.isAiDisabled()) flyoverPilot.setAiDisabled(true);
                boolean warshipFlyover = vehicle instanceof WarshipEntity;
                int maxTicks = Math.max(5, IAAddonConfig.INSTANCE.patrol.flyoverDurationSeconds
                        + (warshipFlyover ? 15 : 0)) * 20;
                PlayerEntity nearby = self.getWorld().getClosestPlayer(self, 170.0);
                if (flyoverAgeTicks >= maxTicks || (flyoverAgeTicks > 100 && nearby == null)) {
                    discardVehicleAndCrew(self, "flyover_end");
                    return;
                }
                float terrainPitch = getTerrainAvoidancePitch(self);
                int groundY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING,
                        (int) self.getX(), (int) self.getZ());
                float targetPitch = self.getY() < groundY + 25 ? -10.0f : 0.0f;
                if (!Float.isNaN(terrainPitch)) targetPitch = Math.min(targetPitch, terrainPitch);
                if (warshipFlyover) {
                    vehicle.setInputs(0.0f, self.getY() < groundY + 35 ? 0.25f : 0.0f, 0.72f);
                } else {
                    vehicle.setInputs(0.0f, 0.0f, computeFixedWingElevator(self, targetPitch, 0.0f));
                }
                if (vehicle instanceof EngineVehicle engine && engine.getEngineTarget() < 0.9f)
                    engine.setEngineTarget(0.9f);
                if (self.getWorld() instanceof ServerWorld serverWorld) {
                    if (flyoverAgeTicks % 12 == 0)
                        serverWorld.spawnParticles(ParticleTypes.CLOUD, self.getX(), self.getY(), self.getZ(),
                                2, 0.4, 0.2, 0.4, 0.01);
                    if (!flyoverHornPlayed && self.getCommandTags().contains("formation_leader")
                            && nearby != null && nearby.squaredDistanceTo(self) < 120.0 * 120.0) {
                        Instrument instrument = Registries.INSTRUMENT.getEntry(warshipFlyover
                                ? Instruments.SEEK_GOAT_HORN : Instruments.CALL_GOAT_HORN)
                                .map(entry -> entry.value()).orElse(null);
                        if (instrument != null) {
                            serverWorld.playSound(null, self.getBlockPos(), instrument.soundEvent().value(),
                                    SoundCategory.HOSTILE, instrument.range() / 16.0f, 1.0f);
                            flyoverHornPlayed = true;
                        }
                    }
                }
                return;
            }
        }

        if ((isRaiderPilot || isGuardPilot) && passenger instanceof MobEntity mob) {
            if (isCalledSupport) supportAgeTicks++;
            float inputYaw = 0.0f;
            float inputPitch = 0.0f;
            float inputThrottle = 0.0f;
            float followPower = 1.0f;
            boolean wantToFire = false;
            boolean airTargetThisTick = false;

            LivingEntity target = mob.getTarget();
            boolean targetVisible = target == null || mob.canSee(target);
            if (isCalledSupport) {
                ServerPlayerEntity requester = getSupportRequester(self);
                if (requester != null && requester.getWorld() == self.getWorld())
                    combatAnchor = requester.getPos();
            }
            if (combatAnchor == null && target != null)
                combatAnchor = initialCombatAnchor(self, target);

            if (isCalledSupport && supportExfilActive && target != null) {
                target = null;
                targetVisible = false;
                mob.setTarget(null);
                lostSightTicks = 0;
            }

            // Validate existing target with Line of Sight (canSee)
            if (target != null) {
                if (!target.isAlive() || target.isSpectator()) {
                    target = null;
                    mob.setTarget(null);
                    lostSightTicks = 0;
                } else if (isGuardPilot && isFriendlyToGuards(target)) {
                    target = null;
                    mob.setTarget(null);
                    lostSightTicks = 0;
                } else if (isRaiderPilot && target instanceof RaiderEntity) {
                    target = null;
                    mob.setTarget(null);
                    lostSightTicks = 0;
                } else if (combatAnchor != null && horizontalDistance(target.getPos(), combatAnchor) > 100.0) {
                    target = null;
                    mob.setTarget(null);
                    lostSightTicks = 0;
                } else if (!targetVisible) {
                    // Line of sight blocked by wall, roof, or terrain
                    lostSightTicks++;
                    if (lostSightTicks > IAAddonConfig.INSTANCE.combat.lostSightMemoryTicks) {
                        target = null;
                        mob.setTarget(null);
                        lostSightTicks = 0;
                        targetVisible = false;
                    }
                } else {
                    lostSightTicks = 0;
                }
            }

            // 1. Tactical target acquisition. Re-scan periodically even while locked so
            // interceptors can switch from ground targets to hostile aircraft and raid
            // squadrons can break formation when Guard Villagers scramble.
            if (!targetScanInitialized) {
                int interval = Math.max(1, IAAddonConfig.INSTANCE.combat.targetScanIntervalTicks);
                targetScanCooldown = Math.floorMod(getFormationSlot(self) * 3, interval);
                targetScanInitialized = true;
            }
            if (target != null) targetLockTicks++;
            else targetLockTicks = 0;
            targetScanCooldown--;
            if (!supportExfilActive && targetScanCooldown <= 0) {
                targetScanCooldown = Math.max(1, IAAddonConfig.INSTANCE.combat.targetScanIntervalTicks);
                double range = IAAddonConfig.INSTANCE.targetAcquisitionRange;
                LivingEntity selected = findBestCombatTarget(self, mob, isGuardPilot,
                        range, target, targetLockTicks);
                if (selected != null && selected != target) {
                    target = selected;
                    mob.setTarget(target);
                    targetLockTicks = 0;
                    if (combatAnchor == null) combatAnchor = initialCombatAnchor(self, target);
                    lostSightTicks = 0;
                    targetVisible = true;
                }
            }

            if (target != null && isRaiderPilot && hasFormationRole(self)) {
                // Formation is an ingress/patrol state only. Once combat begins every
                // aircraft receives its own attack vector and target assignment.
                formationBroken = true;
            }

            // Track peace timer (duration without targets)
            if (target != null) {
                peaceTicks = 0;
                if (isCalledSupport) {
                    supportEngaged = true;
                    supportClearTicks = 0;
                    supportExfilTicks = 0;
                    supportRegroupStableTicks = 0;
                }
            } else {
                peaceTicks++;
                if (!isRaiderPilot && !isCalledSupport && peaceTicks > 200)
                    combatAnchor = null;
            }

            boolean isVtol = vehicle instanceof AirshipEntity || vehicle instanceof GyrodyneEntity || vehicle instanceof QuadrocopterEntity;

            // Weapon Capability & Type Detection
            boolean isWarship = vehicle instanceof WarshipEntity;
            boolean isRotary = false;
            boolean isCrossbow = isWarship;
            boolean hasBombBay = false;

            if (vehicle instanceof InventoryVehicleEntity invVehicle) {
                for (List<Weapon> list : invVehicle.getWeapons().values()) {
                    for (Weapon w : list) {
                        if (w instanceof RotaryCannon) isRotary = true;
                        if (w.getStack().toString().contains("crossbow")) isCrossbow = true;
                        if (w instanceof BombBay || w.getStack().toString().contains("bomb")) hasBombBay = true;
                    }
                }
            }

            boolean hasTurret = isWarship || isRotary;
            boolean hasUsableAmmo = true;
            if (vehicle instanceof InventoryVehicleEntity invVehicle) {
                hasUsableAmmo = hasUsableAmmo(invVehicle, isWarship);
            }

            boolean lowFuel = false;
            boolean outOfFuel = false;
            boolean hasFuelReserve = true;
            if (vehicle instanceof EngineVehicle engineVehicle) {
                lowFuel = engineVehicle.isFuelLow();
                hasFuelReserve = hasFuelItem(engineVehicle);
                if (lowFuel && !hasFuelReserve && engineVehicle.getEngineTarget() > 0.5f
                        && engineVehicle.getEnginePower() < 0.05f) {
                    fuelStarvedTicks++;
                } else if (!lowFuel || hasFuelReserve) {
                    fuelStarvedTicks = 0;
                }
                outOfFuel = fuelStarvedTicks >= Math.max(1,
                        IAAddonConfig.INSTANCE.resourceBehavior.fuelStarvationConfirmTicks);
            } else {
                fuelStarvedTicks = 0;
            }

            boolean outOfAmmoMissionEnd = !hasUsableAmmo
                    && ((isRaiderPilot && IAAddonConfig.INSTANCE.resourceBehavior.retreatWhenOutOfAmmo)
                    || (isGuardPilot && IAAddonConfig.INSTANCE.resourceBehavior.guardLandWhenOutOfAmmo));
            boolean lowFuelMissionEnd = lowFuel && !hasFuelReserve
                    && IAAddonConfig.INSTANCE.resourceBehavior.returnWhenLowFuel;
            boolean emergencyLanding = outOfFuel && IAAddonConfig.INSTANCE.resourceBehavior.emergencyLandWhenOutOfFuel;
            boolean forceMissionEnd = outOfAmmoMissionEnd || lowFuelMissionEnd || emergencyLanding;

            if (forceMissionEnd) {
                forcedMissionTicks++;
                target = null;
                targetVisible = false;
                mob.setTarget(null);
                wantToFire = false;
            } else {
                forcedMissionTicks = 0;
            }

            // 2. Combat Flight & Loiter/Landing Logic
            if (target != null) {
                // Collision Avoidance
                Vec3d selfPos = self.getPos();
                int targetGroundY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING, (int)target.getX(), (int)target.getZ());
                int groundY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING, (int)self.getX(), (int)self.getZ());
                // Attack swimmers from above the surface: following a diver down would sink the whole squad
                double targetBaseY = target.isTouchingWater()
                        ? Math.max(target.getY(), targetGroundY) : target.getY();
                boolean isAirTarget = target.getVehicle() instanceof VehicleEntity || target.getY() > targetGroundY + 10;
                airTargetThisTick = isAirTarget;

                double directDistance = target.getPos().distanceTo(selfPos);
                Vec3d targetPos = target.getPos();
                if (isAirTarget) {
                    // Lead pursuit: aim where the hostile aircraft is going instead of
                    // continuously chasing its current position.
                    double leadTicks = MathHelper.clamp(directDistance * 0.12, 2.0, 12.0);
                    Entity targetVehicleForLead = target.getVehicle();
                    Vec3d targetVelocity = targetVehicleForLead != null
                            ? targetVehicleForLead.getVelocity()
                            : target.getVelocity();
                    targetPos = targetPos.add(targetVelocity.multiply(leadTicks));
                }
                if (isRaiderPilot && formationBroken) {
                    targetPos = applyFormationAttackVector(self, targetPos, directDistance);
                }
                targetPos = applyTacticalCombatVector(self, vehicle, target, targetPos, directDistance, isAirTarget);
                if (isAirTarget) {
                    int terrainBase = Math.max(groundY, targetGroundY);
                    int bandTop = vehicle instanceof AirshipEntity ? 60
                            : vehicle instanceof WarshipEntity ? 68
                            : isVtol ? 42 : highCombatPass ? 72 : 52;
                    if (highCombatPass && !(vehicle instanceof AirshipEntity || vehicle instanceof WarshipEntity)
                            && target.getY() > terrainBase + bandTop) bandTop = 90;
                    double visibleCeiling = Math.max(terrainBase + 24,
                            Math.min(terrainBase + bandTop, IAAddonConfig.getMaxFlightHeight(self.getWorld())));
                    targetPos = new Vec3d(targetPos.x,
                            MathHelper.clamp(targetPos.y, terrainBase + 24, visibleCeiling), targetPos.z);
                }
                if (combatAnchor != null) targetPos = clampCombatPoint(targetPos, combatAnchor, 92.0);

                Vec3d toTarget = targetPos.subtract(selfPos);
                double realDist = toTarget.length();

                Vec3d avoidance = Vec3d.ZERO;
                double avoidanceRange = Math.max(5.0, IAAddonConfig.INSTANCE.combat.aircraftAvoidanceRange);
                List<Entity> nearbyVehicles = self.getWorld().getOtherEntities(
                        self, self.getBoundingBox().expand(avoidanceRange), e -> e instanceof VehicleEntity);
                Entity targetVehicle = target.getVehicle();

                for (Entity neighbor : nearbyVehicles) {
                    // Do not let separation steering push an interceptor away from the
                    // aircraft it is actively trying to attack.
                    if (neighbor == targetVehicle) continue;
                    Vec3d toSelf = selfPos.subtract(neighbor.getPos());
                    double distSq = toSelf.lengthSquared();
                    if (distSq < avoidanceRange * avoidanceRange && distSq > 0.01) {
                        double dist = Math.sqrt(distSq);
                        double force = (avoidanceRange - dist) / avoidanceRange;
                        avoidance = avoidance.add(toSelf.normalize().multiply(force * 1.6));
                    }
                }

                Vec3d cohesion = isAirTarget ? getCombatCohesion(self, vehicle) : Vec3d.ZERO;
                Vec3d desiredDir = toTarget.normalize().add(avoidance).add(cohesion).normalize();
                Vec3d virtualTargetPos = selfPos.add(desiredDir.multiply(realDist));

                double dx = virtualTargetPos.x - self.getX();
                double dy = virtualTargetPos.y - self.getY();
                double dz = virtualTargetPos.z - self.getZ();
                double hDist = Math.sqrt(dx*dx + dz*dz);

                // Flight Inputs
                int terrainClearance = Math.max(5, IAAddonConfig.INSTANCE.flight.terrainClearance);
                int effectiveMaxHeight = Math.max(IAAddonConfig.getMaxFlightHeight(self.getWorld()), groundY + terrainClearance);
                boolean unsafeLow = self.getY() < groundY + terrainClearance;
                boolean aboveCeiling = self.getY() >= effectiveMaxHeight;
                boolean aboveHardCeiling = self.getY() >= effectiveMaxHeight + IAAddonConfig.INSTANCE.flight.hardCeilingMargin;
                boolean nearCeiling = self.getY() >= effectiveMaxHeight - IAAddonConfig.INSTANCE.flight.nearCeilingMargin;

                float angleToTarget = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
                float yawDiff = MathHelper.wrapDegrees(angleToTarget - self.getYaw());

                if (isVtol) {
                    double desiredY = isAirTarget ? targetPos.y
                            : Math.max(targetBaseY + (hasBombBay ? 30 : 10), groundY + 8);
                    if (desiredY > effectiveMaxHeight) desiredY = effectiveMaxHeight;

                    if (aboveCeiling) {
                        inputPitch = -1.0f;
                        inputThrottle = hDist > 15 ? 0.6f : 0.0f;
                    } else if (self.getY() < desiredY - 5) { inputPitch = 1.0f; inputThrottle = 0.0f; }
                    else if (self.getY() < desiredY) { inputPitch = 1.0f; inputThrottle = hDist > 15 ? 0.6f : 0.0f; }
                    else if (self.getY() > desiredY + 10) { inputPitch = -1.0f; inputThrottle = hDist > 15 ? 0.6f : 0.0f; }
                    else { inputPitch = 0.15f; inputThrottle = hDist > 15 ? 0.6f : 0.0f; }

                    inputYaw = -MathHelper.clamp(yawDiff / 45.0f, -1.0f, 1.0f);
                } else {
                    inputThrottle = 1.0f;
                    float targetPitchDeg;

                    if (unsafeLow) {
                        targetPitchDeg = -30.0f;
                    } else if (aboveHardCeiling) {
                        targetPitchDeg = 15.0f;
                    } else if (hasBombBay) {
                        if (hDist > 20) targetPitchDeg = (self.getY() > target.getY() + 40) ? 5.0f : 0.0f;
                        else targetPitchDeg = 0.0f;
                    } else if (isAirTarget) {
                        double clampedDy = targetPos.y - self.getY();
                        float directPitch = (float) -Math.toDegrees(Math.atan2(clampedDy, Math.max(hDist, 5.0)));
                        targetPitchDeg = MathHelper.clamp(
                                directPitch,
                                -IAAddonConfig.INSTANCE.flight.maxCombatPitchUp,
                                IAAddonConfig.INSTANCE.flight.maxCombatPitchDown);

                        // Close-range merge protection. A fixed-wing aircraft that keeps
                        // pointing directly at a nearby target tends to dive/overshoot and
                        // never establishes another attack pass.
                        if (hDist < 28.0) {
                            float pullUp = (float)(-12.0 - (28.0 - hDist) * 0.55);
                            targetPitchDeg = Math.min(targetPitchDeg, pullUp);
                        }
                    } else {
                        if ((vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity)
                                && groundPassPhase == 0) {
                            double aboveTarget = self.getY() - targetBaseY;
                            int extraHeight = vehicle instanceof BambooHopperEntity ? 6 : 0;
                            int maxHeight = Math.max(20, IAAddonConfig.INSTANCE.combat.groundAttackMaxHeight) + extraHeight;
                            int minHeight = Math.max(8, IAAddonConfig.INSTANCE.combat.groundAttackMinHeight) + extraHeight;
                            if (aboveTarget < minHeight || hDist < 22) targetPitchDeg = -22.0f;
                            else if (aboveTarget > maxHeight) targetPitchDeg = 16.0f;
                            else targetPitchDeg = hDist > 40 ? 2.0f : -4.0f;
                        } else if (hDist > 50) {
                            float directPitch = (float) -Math.toDegrees(Math.atan2(dy, hDist));
                            targetPitchDeg = MathHelper.clamp(directPitch, -25, 10);
                        } else {
                            targetPitchDeg = -30.0f;
                        }
                    }

                    // The old hard clamp to 0 degrees at the combat ceiling prevented
                    // Guard biplanes from climbing after airborne raiders. Keep a soft
                    // ceiling during combat and reserve forced descent for the hard limit.
                    if (!unsafeLow && nearCeiling && !aboveHardCeiling && targetPitchDeg < -12.0f) {
                        targetPitchDeg = -12.0f;
                    }

                    inputYaw = -MathHelper.clamp(yawDiff / 60.0f, -0.8f, 0.8f);
                    float terrainPitch = getTerrainAvoidancePitch(self);
                    if (!Float.isNaN(terrainPitch)) {
                        targetPitchDeg = Math.min(targetPitchDeg, terrainPitch);
                    }
                    inputYaw = limitYawForAttitude(self, inputYaw);
                    inputPitch = computeFixedWingElevator(self, targetPitchDeg, inputYaw);
                }

                // --- FIRE TRIGGER ---
                int fireRange = Math.max(10, IAAddonConfig.INSTANCE.combat.fireRange);
                if (!targetVisible) {
                    wantToFire = false;
                } else if (hasBombBay) {
                    double realHDist = Math.sqrt(toTarget.x*toTarget.x + toTarget.z*toTarget.z);
                    if (!isAirTarget && realHDist < 6.0 && self.getY() > target.getY() + 12
                            && isSafeBombTarget(self, target, isGuardPilot)) wantToFire = true;
                } else if (hasTurret) {
                    if (realDist < fireRange) wantToFire = true;
                } else {
                    float tolerance = isVtol ? 35.0f : 25.0f;
                    if ((vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity) && !isAirTarget) {
                        double aboveTarget = self.getY() - targetBaseY;
                        int extraHeight = vehicle instanceof BambooHopperEntity ? 6 : 0;
                        int minHeight = Math.max(8, IAAddonConfig.INSTANCE.combat.groundAttackMinHeight) + extraHeight;
                        int maxHeight = Math.max(minHeight + 5, IAAddonConfig.INSTANCE.combat.groundAttackMaxHeight) + extraHeight;
                        if (Math.abs(yawDiff) < 18.0f && hDist > 18.0 && hDist < fireRange
                                && aboveTarget >= minHeight && aboveTarget <= maxHeight
                                && groundPassPhase == 0) wantToFire = true;
                    } else if (Math.abs(yawDiff) < tolerance && realDist < fireRange) wantToFire = true;
                }
                // Fixed-wing guns fire on the inbound pass. The turn, extension and
                // reposition legs give both sides time to evade before the next pass.
                if (isAirTarget && (vehicle instanceof BiplaneEntity
                        || vehicle instanceof BambooHopperEntity)
                        && (dogfightPhase == 2 || dogfightPhase == 3))
                    wantToFire = false;

                mob.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, target.getPos());
            } else {
                // No current target
                dogfightPhase = 0;
                dogfightPhaseTicks = 0;
                groundPassPhase = 0;
                groundPassTicks = 0;
                groundPassTarget = null;
                int groundY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING, (int)self.getX(), (int)self.getZ());
                int terrainClearance = Math.max(5, IAAddonConfig.INSTANCE.flight.terrainClearance);
                int effectiveMaxHeight = Math.max(IAAddonConfig.getMaxFlightHeight(self.getWorld()), groundY + terrainClearance);

                if (isCalledSupport) {
                    IAAddonConfig.AirSupportConfig supportCfg = IAAddonConfig.INSTANCE.airSupport;
                    int followTicks = Math.max(1, supportCfg.followRequesterSeconds * 20);
                    int engagedClearTicks = Math.max(45, supportCfg.clearAreaSeconds) * 20;
                    int idleClearTicks = Math.max(1, supportCfg.clearAreaSeconds) * 20;
                    if (supportEngaged) {
                        if (hasSquadActiveTarget(self)) supportClearTicks = 0;
                        else supportClearTicks++;
                    } else if (supportAgeTicks > followTicks) {
                        supportClearTicks++;
                    }

                    boolean resourceExfil = forceMissionEnd;
                    if (resourceExfil
                            || (supportEngaged && supportClearTicks > engagedClearTicks)
                            || (!supportEngaged && supportAgeTicks > followTicks + idleClearTicks)) {
                        supportExfilActive = true;
                    }

                    if (supportExfilActive) {
                        if (resourceExfil) supportDepartureActive = true;
                        ServerPlayerEntity requester = getSupportRequester(self);
                        if (!supportDepartureActive) {
                            supportExfilTicks++;
                            if (supportExfilTicks >= 100) {
                                if (isSupportFormationReady(self)) supportRegroupStableTicks++;
                                else supportRegroupStableTicks = 0;
                                if (supportRegroupStableTicks >= 20 || supportExfilTicks >= 400) {
                                    signalSupportDeparture(self, requester);
                                    supportDepartureActive = true;
                                }
                            }
                        }
                        if (!supportDepartureActive) {
                            Vec3d regroupPoint = getSupportCheckPoint(self, requester, supportCfg, isVtol);
                            float[] steering = steeringToPoint(self, isVtol, regroupPoint, 0.85f);
                            inputYaw = steering[0];
                            inputPitch = steering[1];
                            inputThrottle = steering[2];
                            followPower = 0.85f;
                        } else {
                            supportDepartTicks++;
                            Vec3d away = getSupportDepartureDirection(self, requester);
                            int withdrawY = self.getWorld().getSeaLevel()
                                    + IAAddonConfig.INSTANCE.flight.withdrawAltitudeAboveSea;
                            List<VehicleEntity> survivors = getSupportSurvivors(self);
                            int rank = survivors.indexOf(self);
                            Vec3d exfilPoint;
                            float desiredThrottle = 1.0f;
                            if (self.getCommandTags().contains("hyperraid_support_depart")
                                    && rank > 0) {
                                exfilPoint = getSupportFormationPoint(survivors.get(0), vehicle, rank);
                                double gap = horizontalDistance(self.getPos(), exfilPoint);
                                desiredThrottle = MathHelper.clamp((float)(0.78 + gap * 0.006), 0.78f, 1.0f);
                            } else {
                                exfilPoint = new Vec3d(
                                        self.getX() + away.x * 180.0,
                                        Math.max(self.getY(), withdrawY),
                                        self.getZ() + away.z * 180.0);
                            }
                            float[] steering = steeringToPoint(self, isVtol, exfilPoint, desiredThrottle);
                            inputYaw = steering[0];
                            inputPitch = steering[1];
                            inputThrottle = steering[2];

                            double despawnDistance = Math.max(80, supportCfg.despawnDistance);
                            boolean farEnough = isSupportSquadFarEnough(self, survivors,
                                    despawnDistance);
                            if (farEnough || isLeavingTickedArea(self) || supportDepartTicks > Math.max(1, supportCfg.exfilTimeoutSeconds * 20)) {
                                discardVehicleAndCrew(self, "support_exfil");
                                return;
                            }
                        }
                    } else if (!supportEngaged && supportAgeTicks <= followTicks) {
                        ServerPlayerEntity requester = getSupportRequester(self);
                        if (requester != null && requester.getWorld() == self.getWorld()) {
                            Vec3d followPoint = getSupportFollowPoint(self, requester, supportCfg);
                            float[] steering = steeringToPoint(self, isVtol, followPoint, 0.85f);
                            inputYaw = steering[0];
                            inputPitch = steering[1];
                            inputThrottle = steering[2];
                            double gap = self.getPos().distanceTo(followPoint);
                            if (!isVtol) followPower = MathHelper.clamp((float)(0.68 + gap * 0.008), 0.68f, 1.0f);
                        } else {
                            inputThrottle = isVtol ? 0.3f : 0.75f;
                            inputYaw = 0.05f;
                            inputPitch = isVtol ? 0.0f : computeFixedWingElevator(self, 0.0f, inputYaw);
                        }
                    } else {
                        // Search near the requester after combat, then regroup and depart.
                        ServerPlayerEntity requester = getSupportRequester(self);
                        Vec3d checkPoint = getSupportCheckPoint(self, requester, supportCfg, isVtol);
                        float[] steering = steeringToPoint(self, isVtol, checkPoint, 0.85f);
                        inputYaw = steering[0];
                        inputPitch = steering[1];
                        inputThrottle = steering[2];
                        followPower = 0.85f;
                    }
                } else {

                boolean guardMissionLanding = isGuardPilot
                        && (outOfAmmoMissionEnd || lowFuelMissionEnd
                        || peaceTicks > IAAddonConfig.INSTANCE.combat.guardLandingDelayTicks);
                boolean shouldLand = emergencyLanding || guardMissionLanding;

                if (shouldLand) {
                    BlockPos groundPos = new BlockPos((int)self.getX(), groundY, (int)self.getZ());
                    boolean isLiquid = self.getWorld().getBlockState(groundPos).isLiquid()
                            || self.getWorld().getFluidState(groundPos).isStill();

                    if (isLiquid) {
                        inputThrottle = isVtol ? 0.25f : (emergencyLanding ? 0.0f : 0.65f);
                        inputYaw = 0.08f;
                        if (isVtol) {
                            inputPitch = -0.15f;
                        } else {
                            inputYaw = limitYawForAttitude(self, inputYaw);
                            float terrainPitch = getTerrainAvoidancePitch(self);
                            float targetPitch = Float.isNaN(terrainPitch) ? 0.0f : terrainPitch;
                            inputPitch = computeFixedWingElevator(self, targetPitch, inputYaw);
                        }
                    } else {
                        double altitudeAboveGround = self.getY() - groundY;
                        boolean hasLanded = self.isOnGround()
                                || (altitudeAboveGround <= 1.5 && self.getVelocity().lengthSquared() < 0.1);

                        if (hasLanded) {
                            if (vehicle instanceof EngineVehicle engineVehicle) {
                                engineVehicle.setEngineTarget(0.0f);
                            }
                            vehicle.setInputs(0.0f, 0.0f, 0.0f);
                            mob.stopRiding();
                            peaceTicks = 0;
                            fuelStarvedTicks = 0;
                            return;
                        }

                        if (isVtol) {
                            inputYaw = 0.0f;
                            inputThrottle = emergencyLanding ? 0.0f : 0.15f;
                            inputPitch = altitudeAboveGround > 4.0 ? -0.5f : -0.2f;
                        } else {
                            inputThrottle = emergencyLanding ? 0.0f : 0.2f;
                            inputYaw = limitYawForAttitude(self, 0.12f);

                            float targetPitchDeg;
                            if (altitudeAboveGround > 8.0) targetPitchDeg = 8.0f;
                            else if (altitudeAboveGround > 2.0) targetPitchDeg = 1.0f;
                            else targetPitchDeg = -4.0f;

                            float terrainPitch = getTerrainAvoidancePitch(self);
                            if (!Float.isNaN(terrainPitch) && altitudeAboveGround > 6.0) {
                                targetPitchDeg = Math.min(targetPitchDeg, terrainPitch);
                            }
                            inputPitch = computeFixedWingElevator(self, targetPitchDeg, inputYaw);
                        }
                    }
                } else if (isGuardPilot) {
                    // Guard patrol while waiting to see if enemies reappear.
                    int patrolY = self.getWorld().getSeaLevel() + IAAddonConfig.INSTANCE.flight.patrolAltitudeAboveSea;
                    inputThrottle = isVtol ? 0.3f : 0.8f;
                    inputYaw = 0.05f;
                    if (isVtol) {
                        if (self.getY() > effectiveMaxHeight) inputPitch = -0.8f;
                        else if (self.getY() < patrolY) inputPitch = 0.3f;
                        else inputPitch = 0.0f;
                    } else {
                        float targetPitchDeg = self.getY() > effectiveMaxHeight ? 10.0f
                                : self.getY() < patrolY ? -8.0f : 0.0f;
                        float terrainPitch = getTerrainAvoidancePitch(self);
                        if (!Float.isNaN(terrainPitch)) targetPitchDeg = Math.min(targetPitchDeg, terrainPitch);
                        inputYaw = limitYawForAttitude(self, inputYaw);
                        inputPitch = computeFixedWingElevator(self, targetPitchDeg, inputYaw);
                    }
                } else if (isRaiderPilot) {
                    // Raider Pilot: Loiter / Search for searchDurationSeconds, then withdraw and despawn
                    int maxSearchTicks = IAAddonConfig.INSTANCE.searchDurationSeconds * 20;
                    boolean forceWithdraw = outOfAmmoMissionEnd || lowFuelMissionEnd;
                    boolean leavingTickedArea = isLeavingTickedArea(self);

                    if (!forceWithdraw && !leavingTickedArea && peaceTicks <= maxSearchTicks) {
                        // Loiter / Search circling area
                        inputThrottle = isVtol ? 0.3f : 0.75f;
                        inputYaw = 0.06f; // circling/searching
                        int patrolY = self.getWorld().getSeaLevel() + IAAddonConfig.INSTANCE.flight.patrolAltitudeAboveSea;
                        if (isVtol) {
                            if (self.getY() > effectiveMaxHeight) inputPitch = -0.8f;
                            else if (self.getY() < patrolY) inputPitch = 0.3f;
                            else inputPitch = 0.0f;
                        } else {
                            float targetPitchDeg = self.getY() > effectiveMaxHeight ? 10.0f
                                    : self.getY() < patrolY ? -8.0f : 0.0f;
                            float terrainPitch = getTerrainAvoidancePitch(self);
                            if (!Float.isNaN(terrainPitch)) targetPitchDeg = Math.min(targetPitchDeg, terrainPitch);
                            inputYaw = limitYawForAttitude(self, inputYaw);
                            inputPitch = computeFixedWingElevator(self, targetPitchDeg, inputYaw);
                        }
                    } else {
                        // Withdrawal / Fly-Away
                        inputThrottle = isVtol ? 0.5f : 1.0f; // full speed away
                        inputYaw = 0.0f;                      // straight flight
                        int withdrawY = self.getWorld().getSeaLevel() + IAAddonConfig.INSTANCE.flight.withdrawAltitudeAboveSea;
                        if (isVtol) {
                            inputPitch = self.getY() < withdrawY ? 0.2f : 0.0f;
                        } else {
                            float targetPitchDeg = self.getY() < withdrawY ? -8.0f : 0.0f;
                            float terrainPitch = getTerrainAvoidancePitch(self);
                            if (!Float.isNaN(terrainPitch)) targetPitchDeg = Math.min(targetPitchDeg, terrainPitch);
                            inputPitch = computeFixedWingElevator(self, targetPitchDeg, 0.0f);
                        }

                        // Check if far away from players to despawn
                        double playerScan = Math.max(1, IAAddonConfig.INSTANCE.combat.raiderPlayerScanDistance);
                        double despawnDistance = Math.max(1, IAAddonConfig.INSTANCE.combat.raiderDespawnDistance);
                        PlayerEntity nearestPlayer = self.getWorld().getClosestPlayer(self, playerScan);
                        boolean canDespawn = leavingTickedArea || nearestPlayer == null
                                || nearestPlayer.squaredDistanceTo(self) > despawnDistance * despawnDistance;
                        int withdrawTicks = forceWithdraw ? forcedMissionTicks
                                : Math.max(0, peaceTicks - maxSearchTicks);
                        if (canDespawn || withdrawTicks > IAAddonConfig.INSTANCE.combat.raiderWithdrawTimeoutTicks) {
                            for (Entity p : self.getPassengerList()) {
                                p.discard();
                            }
                            DevCombatTracker.plannedRemoval(vehicle, "raider_withdraw");
                            self.discard();
                            return;
                        }
                    }
                }
                }
            }

            // After targets disappear, surviving aircraft join the same moving
            // leader. Combat, emergency landing and resource withdrawal take priority.
            if (target == null && !forceMissionEnd && peaceTicks >= 25
                    && (isRaiderPilot || (isCalledSupport && supportExfilActive && !supportDepartureActive)
                    || (isGuardPilot && peaceTicks < IAAddonConfig.INSTANCE.combat.guardLandingDelayTicks))) {
                Vec3d regroupPoint = isCalledSupport ? getSupportRegroupPoint(self) : getRegroupPoint(self);
                if (regroupPoint != null) {
                    double gap = horizontalDistance(self.getPos(), regroupPoint);
                    float desiredThrottle = isVtol ? 0.55f
                            : MathHelper.clamp((float)(0.66 + gap * 0.005), 0.66f, 0.96f);
                    float[] steering = steeringToPoint(self, isVtol, regroupPoint, desiredThrottle);
                    inputYaw = steering[0];
                    inputPitch = steering[1];
                    inputThrottle = steering[2];
                }
            }

            if (dodgeCooldownTicks > 0) dodgeCooldownTicks--;
            if (--projectileScanTicks <= 0) {
                projectileScanTicks = Math.max(1, IAAddonConfig.INSTANCE.combat.projectileScanIntervalTicks);
                if (dodgeCooldownTicks <= 0) scanProjectileThreat(self, isGuardPilot);
            }
            boolean fightingAircraft = target != null && targetVisible && !forceMissionEnd
                    && target.getVehicle() instanceof VehicleEntity
                    && self.squaredDistanceTo(target) < 120.0 * 120.0;
            if (fightingAircraft) {
                if (airEvasionCooldownTicks > 0) airEvasionCooldownTicks--;
                if (airEvasionTicks <= 0 && airEvasionCooldownTicks <= 0 && dodgeTicks <= 0) {
                    startAirEvasion(self, vehicle);
                }
            } else {
                airEvasionTicks = 0;
                airEvasionCooldownTicks = Math.max(airEvasionCooldownTicks, 12);
            }
            if (airEvasionTicks > 0) {
                airEvasionTicks--;
                Vec3d point = combatAnchor == null ? airEvasionPoint
                        : clampCombatPoint(airEvasionPoint, combatAnchor, 92.0);
                float[] steering = steeringToPoint(self, isVtol, point, 1.0f);
                inputYaw = MathHelper.lerp(0.65f, inputYaw, steering[0]);
                inputPitch = MathHelper.lerp(0.65f, inputPitch, steering[1]);
                inputThrottle = Math.max(inputThrottle, steering[2]);
            }
            if (dodgeTicks > 0) {
                dodgeTicks--;
                Vec3d point = combatAnchor == null ? dodgePoint
                        : clampCombatPoint(dodgePoint, combatAnchor, 92.0);
                float[] steering = steeringToPoint(self, isVtol, point, 1.0f);
                inputYaw = steering[0];
                inputPitch = steering[1];
                inputThrottle = steering[2];
                followPower = 1.0f;
                wantToFire = false;
            }
            if (hitBreakCooldownTicks > 0) hitBreakCooldownTicks--;
            boolean hitBreaking = fightingAircraft && hitBreakTicks > 0;
            if (hitBreakTicks > 0) hitBreakTicks--;
            if (hitBreaking) {
                if (dodgeTicks <= 0) {
                    Vec3d point = combatAnchor == null ? hitBreakPoint
                            : clampCombatPoint(hitBreakPoint, combatAnchor, 92.0);
                    float[] steering = steeringToPoint(self, isVtol, point, 1.0f);
                    inputYaw = MathHelper.lerp(0.7f, inputYaw, steering[0]);
                    inputPitch = MathHelper.lerp(0.7f, inputPitch, steering[1]);
                    inputThrottle = Math.max(inputThrottle, steering[2]);
                }
                followPower = 1.0f;
                wantToFire = false;
            }
            boolean raiderSearching = isRaiderPilot && target == null && !forceMissionEnd
                    && peaceTicks <= IAAddonConfig.INSTANCE.searchDurationSeconds * 20;
            if ((target != null || raiderSearching) && combatAnchor != null) {
                double fromCenter = horizontalDistance(self.getPos(), combatAnchor);
                if (fromCenter > 92.0) {
                    Vec3d returnPoint = new Vec3d(combatAnchor.x, self.getY(), combatAnchor.z);
                    float[] steering = steeringToPoint(self, isVtol, returnPoint, 1.0f);
                    float weight = MathHelper.clamp((float)((fromCenter - 92.0) / 28.0), 0.0f, 1.0f);
                    inputYaw = MathHelper.lerp(weight, inputYaw, steering[0]);
                    inputPitch = MathHelper.lerp(weight, inputPitch, steering[1]);
                    inputThrottle = Math.max(inputThrottle, steering[2]);
                }
            }

            if (isVtol) vehicle.setInputs(inputYaw, inputPitch, inputThrottle);
            else vehicle.setInputs(inputYaw, 0.0f, inputPitch);

            // --- BURST FIRE LOGIC ---
            int burstDuration = 100;
            int burstRest = 200;
            int shotInterval = 10;
            boolean groundGunPass = groundPassTarget != null && groundPassPhase == 0
                    && (vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity);

            if (isRotary) {
                burstDuration = groundGunPass ? 16 : 40;
                burstRest = groundGunPass ? 55 : 100;
                shotInterval = 2;
            } else if (hasBombBay) {
                burstDuration = 10;
                burstRest = 40;
                shotInterval = 5;
            } else if (groundGunPass) {
                burstDuration = 24;
                burstRest = 50;
            }
            if (airTargetThisTick) {
                airAttackAgeTicks++;
                if (isRotary) {
                    burstDuration = 18;
                    burstRest = 40;
                    shotInterval = Math.max(shotInterval, isWarship ? 8 : 4);
                } else {
                    burstDuration = Math.min(burstDuration, 32);
                    burstRest = Math.max(75, Math.min(burstRest, 100));
                    if (isWarship) shotInterval = Math.max(shotInterval, 8);
                }
                // Heavy gun crews acquire airborne targets at slightly different times.
                if ((isWarship || isRotary)
                        && airAttackAgeTicks < 12 + (getFormationSlot(self) % 3) * 5)
                    wantToFire = false;
            } else {
                airAttackAgeTicks = 0;
            }

            if (airTargetThisTick && target != null && wantToFire
                    && burstCooldownTicks <= 0 && fireCooldown <= 0
                    && !hasAirFireSlot(self, target)) {
                DevCombatTracker.fireHeldForQuota(vehicle);
                wantToFire = false;
            }

            // Burst State Machine
            if (burstCooldownTicks > 0) {
                burstCooldownTicks--;
                wantToFire = false;
            } else if (wantToFire) {
                burstTicks++;
                if (burstTicks >= burstDuration) {
                    burstCooldownTicks = burstRest;
                    burstTicks = 0;
                    wantToFire = false;
                }
            } else {
                if (burstTicks > 0) burstTicks--;
            }

            // --- EXECUTE FIRE ---
            if (wantToFire && fireCooldown <= 0) {
                if (vehicle instanceof InventoryVehicleEntity invVehicle) {
                    boolean fired = false;
                    if (target != null && isWarship) {
                        Vec3d direction = target.getBoundingBox().getCenter().subtract(self.getEyePos()).normalize();
                        if (isSafeShot(self, self.getEyePos(), target, direction, 3.0,
                                isRaiderPilot, isGuardPilot)) {
                            ((WarshipEntity) vehicle).fireWeapon(-1, 0,
                                    new Vector3f((float) direction.x, (float) direction.y, (float) direction.z));
                            DevCombatTracker.fireCall(vehicle);
                            fired = true;
                        }
                    }
                    for (List<Weapon> weaponList : invVehicle.getWeapons().values()) {
                        if (weaponList == null) continue;
                        for (Weapon weapon : weaponList) {
                            if (target == null) continue;
                            if (weapon instanceof BulletWeapon bulletWeapon) {
                                Vec3d[] shot = solveShot(vehicle, bulletWeapon, target);
                                if (shot == null || !isSafeShot(self, shot[0], target,
                                        shot[1], projectileSpeed(bulletWeapon), isRaiderPilot, isGuardPilot)) continue;
                                weapon.fire(new Vector3f((float) shot[1].x,
                                        (float) shot[1].y, (float) shot[1].z));
                                DevCombatTracker.fireCall(vehicle);
                            } else {
                                Vec3d direction = target.getBoundingBox().getCenter()
                                        .subtract(self.getBoundingBox().getCenter()).normalize();
                                if (!(weapon instanceof BombBay) && !isSafeShot(self, self.getEyePos(), target,
                                        direction, 3.0, isRaiderPilot, isGuardPilot)) continue;
                                weapon.fire(new Vector3f((float) direction.x,
                                        (float) direction.y, (float) direction.z));
                                DevCombatTracker.fireCall(vehicle);
                            }
                            fired = true;
                        }
                    }
                    if (fired) fireCooldown = shotInterval;
                }
            }
            if (fireCooldown > 0) fireCooldown--;
            String supportPhase = !isCalledSupport ? "" : target != null ? "combat"
                    : supportExfilActive ? supportDepartureActive ? "depart" : "regroup"
                    : supportEngaged ? "area_check" : "follow";
            DevCombatTracker.observe(vehicle, target, combatAnchor, dogfightPhase,
                    dodgeTicks > 0, airEvasionTicks > 0, hitBreaking,
                    supportPhase, supportClearTicks);

            if (vehicle instanceof EngineVehicle engineVehicle) {
                boolean isLanding = target == null && (emergencyLanding
                        || (isGuardPilot && !isCalledSupport
                        && (outOfAmmoMissionEnd || lowFuelMissionEnd
                        || peaceTicks > IAAddonConfig.INSTANCE.combat.guardLandingDelayTicks)));
                if (!isLanding) {
                    if (Math.abs(engineVehicle.getEngineTarget() - followPower) > 0.02f)
                        engineVehicle.setEngineTarget(followPower);
                } else if (emergencyLanding) {
                    if (engineVehicle.getEngineTarget() > 0.0f) engineVehicle.setEngineTarget(0.0f);
                } else {
                    if (engineVehicle.getEngineTarget() > 0.2f) engineVehicle.setEngineTarget(0.2f);
                }
            }

            mob.setYaw(self.getYaw());
            mob.setHeadYaw(self.getYaw());
        }
    }

    @Unique
    private static boolean isGuardVillager(Entity entity) {
        if (entity == null) return false;
        Identifier id = Registries.ENTITY_TYPE.getId(entity.getType());
        if (id != null) {
            String path = id.getPath().toLowerCase();
            String namespace = id.getNamespace().toLowerCase();
            // "guardian" also contains "guard", but ocean monument guardians are not village guards
            return namespace.contains("guardvillager") || (path.contains("guard") && !path.contains("guardian"));
        }
        return false;
    }

    @Unique
    private static boolean isFriendlyToGuards(Entity entity) {
        if (entity == null) return false;
        if (entity instanceof PlayerEntity || entity instanceof VillagerEntity || entity instanceof IronGolemEntity) return true;
        return isGuardVillager(entity);
    }

    @Unique
    private LivingEntity findBestCombatTarget(Entity self, MobEntity observer, boolean isGuardPilot,
                                              double range, LivingEntity current, int lockTicks) {
        current = canonicalCombatTarget(current);
        List<LivingEntity> rawCandidates = self.getWorld().getEntitiesByClass(
                LivingEntity.class,
                self.getBoundingBox().expand(range),
                e -> e != observer
                        && e.isAlive()
                        && !e.isSpectator()
                        && combatTargetPriority(e, isGuardPilot) < 10_000
                        && (combatAnchor == null || horizontalDistance(e.getPos(), combatAnchor) <= 100.0)
                        && observer.canSee(e)
        );

        // Multiple hostile passengers can occupy the same aircraft. Treat the first
        // passenger/pilot as the canonical target so squad assignment distributes
        // across aircraft rather than across seats of the same aircraft.
        List<LivingEntity> candidates = new ArrayList<>();
        for (LivingEntity raw : rawCandidates) {
            LivingEntity canonical = canonicalCombatTarget(raw);
            if (canonical != null && !candidates.contains(canonical)) {
                candidates.add(canonical);
            }
        }

        String squadTag = getSquadTag(self);
        List<VehicleEntity> squadmates;
        if (squadTag == null) {
            squadmates = List.of();
        } else {
            squadmates = self.getWorld().getEntitiesByClass(
                    VehicleEntity.class,
                    self.getBoundingBox().expand(range),
                    e -> e != self && e.getCommandTags().contains(squadTag)
            );
        }

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        boolean multipleAirTargets = candidates.stream()
                .filter(candidate -> candidate.getVehicle() instanceof VehicleEntity).count() > 1;
        multipleVisibleAirTargets = multipleAirTargets;
        for (LivingEntity candidate : candidates) {
            double score = combatAssignmentScore(self, candidate, isGuardPilot,
                    range, squadmates, multipleAirTargets);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        if (best == null || current == null || best == current) return best;

        // Aircraft threats override a ground lock immediately. Otherwise a brief
        // hold prevents synchronized squads from swapping targets every scan.
        int currentPriority = combatTargetPriority(current, isGuardPilot);
        int bestPriority = combatTargetPriority(best, isGuardPilot);
        if (bestPriority + 100 <= currentPriority) return best;
        if (lockTicks < 30) return current;

        double currentScore = combatAssignmentScore(self, current, isGuardPilot,
                range, squadmates, multipleAirTargets);
        return bestScore + 8.0 < currentScore ? best : current;
    }

    @Unique
    private double combatAssignmentScore(Entity self, LivingEntity candidate,
                                         boolean isGuardPilot, double range,
                                         List<VehicleEntity> squadmates,
                                         boolean multipleAirTargets) {
        double score = combatTargetScore(self, candidate, isGuardPilot, range);
        if (score == Double.MAX_VALUE) return score;
        int assigned = 0;
        for (VehicleEntity squadmate : squadmates) {
            Entity pilot = squadmate.getFirstPassenger();
            if (pilot instanceof MobEntity squadMob
                    && canonicalCombatTarget(squadMob.getTarget()) == candidate)
                assigned++;
        }
        score += assigned * 65.0;
        // Allow two attackers on one aircraft; heavily discourage a third while
        // another visible hostile aircraft is available. One remaining target
        // receives the squad's full firepower.
        if (multipleAirTargets && candidate.getVehicle() instanceof VehicleEntity
                && assigned >= 2) score += 90.0;
        return score;
    }

    @Unique
    private boolean hasAirFireSlot(Entity self, LivingEntity target) {
        if (!multipleVisibleAirTargets || !(target.getVehicle() instanceof VehicleEntity)) return true;
        String squadTag = getSquadTag(self);
        if (squadTag == null) return true;
        Entity targetVehicle = target.getVehicle();
        List<VehicleEntity> assigned = new ArrayList<>(self.getWorld().getEntitiesByClass(
                VehicleEntity.class, self.getBoundingBox().expand(150.0),
                vehicle -> vehicle.isAlive() && canFireAtAircraft(vehicle)
                        && vehicle.getCommandTags().contains(squadTag)
                        && vehicle.getFirstPassenger() instanceof MobEntity pilot
                        && pilot.getTarget() != null
                        && pilot.getTarget().getVehicle() == targetVehicle));
        if (assigned.size() <= 2) return true;
        assigned.sort((a, b) -> {
            int bySlot = Integer.compare(getFormationSlot(a), getFormationSlot(b));
            return bySlot != 0 ? bySlot : a.getUuid().compareTo(b.getUuid());
        });
        int rank = assigned.indexOf(self);
        if (rank < 0) return true;
        int first = (int) Math.floorMod(self.getWorld().getTime() / 30L, assigned.size());
        return rank == first || rank == (first + 1) % assigned.size();
    }

    @Unique
    private boolean canFireAtAircraft(VehicleEntity vehicle) {
        if (!(vehicle instanceof InventoryVehicleEntity inventory)) return false;
        boolean hasGun = vehicle instanceof WarshipEntity;
        for (List<Weapon> weapons : inventory.getWeapons().values()) {
            for (Weapon weapon : weapons) {
                if (weapon instanceof BombBay) return false;
                hasGun = true;
            }
        }
        return hasGun;
    }

    @Unique
    private LivingEntity canonicalCombatTarget(LivingEntity candidate) {
        if (candidate == null) return null;
        Entity vehicle = candidate.getVehicle();
        if (vehicle instanceof VehicleEntity) {
            Entity pilot = vehicle.getFirstPassenger();
            if (pilot instanceof LivingEntity livingPilot) return livingPilot;
        }
        return candidate;
    }

    @Unique
    private double combatTargetScore(Entity self, LivingEntity candidate, boolean isGuardPilot, double range) {
        if (candidate == null || !candidate.isAlive() || candidate.isSpectator()) return Double.MAX_VALUE;
        double distance = Math.sqrt(candidate.squaredDistanceTo(self));
        if (distance > range) return Double.MAX_VALUE;
        return combatTargetPriority(candidate, isGuardPilot) + distance;
    }

    @Unique
    private int combatTargetPriority(LivingEntity candidate, boolean isGuardPilot) {
        if (isGuardPilot) {
            if (candidate instanceof RaiderEntity) {
                // Guard aircraft are interceptors first: airborne raiders always outrank
                // raiders on foot.
                return candidate.getVehicle() instanceof VehicleEntity ? 0 : 220;
            }
            return 10_000;
        }

        // Raider aircraft should stop strafing civilians when a real defender appears.
        if (isGuardVillager(candidate)) {
            return candidate.getVehicle() instanceof VehicleEntity ? 0 : 100;
        }
        if (candidate instanceof IronGolemEntity) return 200;
        if (candidate instanceof PlayerEntity player) return player.isCreative() ? 10_000 : 260;
        if (candidate instanceof VillagerEntity) return 360;
        return 10_000;
    }

    @Unique
    private boolean hasFormationRole(Entity self) {
        return self.getCommandTags().contains("formation_left")
                || self.getCommandTags().contains("formation_right")
                || self.getCommandTags().contains("formation_leader");
    }

    @Unique
    private String getSquadTag(Entity self) {
        for (String tag : self.getCommandTags()) {
            if (tag.startsWith("hyperraid_squad_")) return tag;
        }
        return null;
    }

    @Unique
    private int getFormationSlot(Entity self) {
        for (String tag : self.getCommandTags()) {
            if (!tag.startsWith("formation_slot_")) continue;
            try {
                return Integer.parseInt(tag.substring("formation_slot_".length()));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    @Unique
    private Vec3d applyFormationAttackVector(Entity self, Vec3d targetPos, double distance) {
        int side = self.getCommandTags().contains("formation_left") ? -1
                : self.getCommandTags().contains("formation_right") ? 1 : 0;
        if (side == 0) return targetPos;

        Vec3d toward = targetPos.subtract(self.getPos());
        double horizontal = Math.sqrt(toward.x * toward.x + toward.z * toward.z);
        if (horizontal < 1.0E-4) return targetPos;

        Vec3d perpendicular = new Vec3d(-toward.z / horizontal, 0.0, toward.x / horizontal);
        int slot = getFormationSlot(self);
        double spread = 8.0 + Math.min(slot, 4) * 3.0;
        double convergence = MathHelper.clamp(distance / 50.0, 0.25, 1.0);
        return targetPos.add(perpendicular.multiply(side * spread * convergence));
    }

    @Unique
    private Vec3d getCombatCohesion(Entity self, VehicleEntity vehicle) {
        if (!(vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity)) return Vec3d.ZERO;
        String squadTag = getSquadTag(self);
        if (squadTag == null) return Vec3d.ZERO;
        VehicleEntity closest = null;
        VehicleEntity heavy = null;
        double closestDistance = Double.MAX_VALUE;
        double heavyDistance = Double.MAX_VALUE;
        for (VehicleEntity ally : self.getWorld().getEntitiesByClass(VehicleEntity.class,
                self.getBoundingBox().expand(170.0),
                entity -> entity != self && entity.isAlive()
                        && entity.getCommandTags().contains(squadTag))) {
            double distance = horizontalDistance(self.getPos(), ally.getPos());
            if (distance < closestDistance) {
                closest = ally;
                closestDistance = distance;
            }
            if ((ally instanceof AirshipEntity || ally instanceof WarshipEntity)
                    && distance < heavyDistance) {
                heavy = ally;
                heavyDistance = distance;
            }
        }
        VehicleEntity reference = heavy == null ? closest : heavy;
        if (reference == null) return Vec3d.ZERO;
        double gap = heavy == null ? closestDistance : heavyDistance;
        double preferred = vehicle instanceof BambooHopperEntity ? 72.0 : 84.0;
        if (gap <= preferred) return Vec3d.ZERO;
        Vec3d toward = reference.getPos().subtract(self.getPos()).multiply(1.0, 0.0, 1.0);
        if (toward.lengthSquared() < 1.0E-4) return Vec3d.ZERO;
        double weight = MathHelper.clamp((gap - preferred) / 90.0, 0.0, 1.0) * 0.22;
        if (dogfightPhase == 2 || dogfightPhase == 3) weight *= 0.5;
        return toward.normalize().multiply(weight);
    }

    @Unique
    private Vec3d applyTacticalCombatVector(Entity self, VehicleEntity vehicle, LivingEntity target,
                                            Vec3d leadTarget, double distance, boolean isAirTarget) {
        if (!isAirTarget) {
            dogfightPhase = 0;
            dogfightPhaseTicks = 0;
            if (!(vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity))
                return leadTarget;

            if (!target.getUuid().equals(groundPassTarget)) {
                groundPassTarget = target.getUuid();
                groundPassPhase = 0;
                groundPassTicks = 0;
            }
            groundPassTicks++;
            double horizontalDistance = self.getPos().multiply(1.0, 0.0, 1.0)
                    .distanceTo(target.getPos().multiply(1.0, 0.0, 1.0));
            if (groundPassPhase == 0 && horizontalDistance < 24.0) {
                groundPassPhase = 1;
                groundPassTicks = 0;
            } else if (groundPassPhase == 1 && (groundPassTicks > 65
                    || (groundPassTicks > 25 && horizontalDistance > 65.0))) {
                groundPassPhase = 2;
                groundPassTicks = 0;
            } else if (groundPassPhase == 2 && (groundPassTicks > 75
                    || (groundPassTicks > 25 && horizontalDistance > 70.0))) {
                groundPassPhase = 0;
                groundPassTicks = 0;
            }
            Vec3d forward = horizontalUnit(self.getRotationVector(), target.getPos().subtract(self.getPos()));
            int side = ((self.getUuid().hashCode() ^ getFormationSlot(self)) & 1) == 0 ? 1 : -1;
            Vec3d lateral = new Vec3d(-forward.z, 0.0, forward.x);
            if (groundPassPhase == 1)
                return self.getPos().add(forward.multiply(90.0)).add(0.0, 14.0, 0.0);
            if (groundPassPhase == 2)
                return target.getPos().add(lateral.multiply(side * 48.0)).add(0.0, 34.0, 0.0);
            Vec3d movement = target.getVelocity();
            return target.getPos().add(movement.multiply(MathHelper.clamp(distance / 4.0, 0.0, 8.0)));
        }

        groundPassPhase = 0;
        groundPassTicks = 0;
        groundPassTarget = null;

        int slot = getFormationSlot(self);
        if (vehicle instanceof AirshipEntity) {
            double radius = Math.max(52, IAAddonConfig.INSTANCE.combat.standoffOrbitRadius * 1.1)
                    + (vehicle instanceof WarshipEntity ? 12 : 0);
            Vec3d radial = horizontalUnit(self.getPos().subtract(target.getPos()), self.getRotationVector());
            int side = ((self.getUuid().hashCode() ^ slot) & 1) == 0 ? 1 : -1;
            Vec3d tangent = new Vec3d(-radial.z, 0.0, radial.x).multiply(side);
            double extra = distance < radius * 0.65 ? 10.0 : 0.0;
            return target.getPos().add(radial.multiply(radius + extra))
                    .add(tangent.multiply(20.0)).add(0.0, 14.0, 0.0);
        }
        if (vehicle instanceof GyrodyneEntity || vehicle instanceof QuadrocopterEntity) {
            double radius = Math.max(30, IAAddonConfig.INSTANCE.combat.standoffOrbitRadius * 0.65);
            if (distance < radius * 2.5) {
                Vec3d radial = horizontalUnit(self.getPos().subtract(target.getPos()), self.getRotationVector());
                int side = ((self.getUuid().hashCode() ^ slot) & 1) == 0 ? 1 : -1;
                Vec3d tangent = new Vec3d(-radial.z, 0.0, radial.x).multiply(side);
                double extra = distance < radius * 0.65 ? 8.0 : 0.0;
                return target.getPos().add(radial.multiply(radius + extra))
                        .add(tangent.multiply(14.0)).add(0.0, 8.0, 0.0);
            }
            return leadTarget;
        }

        dogfightPhaseTicks++;
        int attackRange = Math.max(72, IAAddonConfig.INSTANCE.combat.dogfightAttackRange);
        int breakDistance = Math.max(vehicle instanceof BambooHopperEntity ? 40 : 36,
                (int) Math.round(IAAddonConfig.INSTANCE.combat.dogfightBreakDistance * 1.5));
        int resetDistance = Math.max(84, attackRange + 12);

        if (dogfightPhase == 0 && distance < attackRange) {
            dogfightPhase = 1;
            dogfightPhaseTicks = 0;
            highCombatPass = Math.floorMod(self.getUuid().hashCode() + combatPassCount++, 10) < 3;
        }
        Entity targetVehicle = target.getVehicle();
        Vec3d targetVelocity = targetVehicle == null ? target.getVelocity() : targetVehicle.getVelocity();
        Vec3d towardTarget = target.getPos().subtract(self.getPos());
        double closingSpeed = towardTarget.lengthSquared() < 0.01 ? 0.0
                : self.getVelocity().subtract(targetVelocity).dotProduct(towardTarget.normalize());
        if (dogfightPhase == 1 && (distance < 20.0
                || (distance < breakDistance && closingSpeed > 0.05))) {
            dogfightPhase = 2;
            dogfightPhaseTicks = 0;
        }

        Vec3d toTarget = target.getPos().subtract(self.getPos());
        Vec3d horizontal = horizontalUnit(toTarget, self.getRotationVector());
        Vec3d lateral = new Vec3d(-horizontal.z, 0.0, horizontal.x);
        int side = ((self.getUuid().hashCode() ^ slot) & 1) == 0 ? 1 : -1;

        if (dogfightPhase == 2) {
            if (dogfightPhaseTicks > Math.max(16,
                    (int) Math.round(IAAddonConfig.INSTANCE.combat.dogfightBreakTicks * 0.7))) {
                dogfightPhase = 3;
                dogfightPhaseTicks = 0;
            }
            Vec3d forward = horizontalUnit(self.getRotationVector(), horizontal);
            return self.getPos().add(forward.multiply(28.0))
                    .add(lateral.multiply(side * 42.0)).add(0.0, 8.0, 0.0);
        }
        if (dogfightPhase == 3) {
            if ((dogfightPhaseTicks > 12 && distance > resetDistance)
                    || dogfightPhaseTicks > Math.max(38, IAAddonConfig.INSTANCE.combat.dogfightExtendTicks)) {
                dogfightPhase = 4;
                dogfightPhaseTicks = 0;
            }
            Vec3d away = horizontal.multiply(-1.0);
            return self.getPos().add(away.multiply(78.0))
                    .add(lateral.multiply(side * 14.0)).add(0.0, 6.0, 0.0);
        }
        if (dogfightPhase == 4) {
            if ((dogfightPhaseTicks > 14 && distance > attackRange)
                    || dogfightPhaseTicks > Math.max(38, IAAddonConfig.INSTANCE.combat.dogfightRepositionTicks)) {
                dogfightPhase = 1;
                dogfightPhaseTicks = 0;
                highCombatPass = Math.floorMod(self.getUuid().hashCode() + combatPassCount++, 10) < 3;
            }
            return target.getPos().subtract(horizontal.multiply(attackRange * 0.3))
                    .add(lateral.multiply(side * 42.0)).add(0.0, 8.0, 0.0);
        }
        return leadTarget;
    }

    @Unique
    private Vec3d getSupportFollowPoint(Entity self, ServerPlayerEntity requester,
                                        IAAddonConfig.AirSupportConfig cfg) {
        Vec3d movement = requester.getVelocity();
        Vec3d horizontal = new Vec3d(movement.x, 0.0, movement.z);
        if (horizontal.lengthSquared() < 0.0025) {
            Vec3d look = requester.getRotationVector();
            horizontal = new Vec3d(look.x, 0.0, look.z);
        }
        horizontal = horizontalUnit(horizontal, new Vec3d(0.0, 0.0, 1.0));
        Vec3d lateral = new Vec3d(-horizontal.z, 0.0, horizontal.x);
        int forward = getFormationOffset(self, "hyperraid_formation_forward_");
        int lateralOffset = getFormationOffset(self, "hyperraid_formation_lateral_");
        double followDistance = Math.max(20, cfg.followDistance) - forward;
        Vec3d predicted = requester.getPos().add(requester.getVelocity().multiply(12.0));
        return predicted
                .subtract(horizontal.multiply(followDistance))
                .add(lateral.multiply(lateralOffset))
                .add(0.0, Math.max(16, cfg.followAltitude), 0.0);
    }

    @Unique
    private Vec3d getSupportCheckPoint(Entity self, ServerPlayerEntity requester,
                                       IAAddonConfig.AirSupportConfig cfg, boolean isVtol) {
        Vec3d center = requester != null && requester.getWorld() == self.getWorld()
                ? requester.getPos() : combatAnchor != null ? combatAnchor : self.getPos();
        int slot = getFormationSlot(self);
        double radius = isVtol ? 32.0 : 48.0;
        double angle = self.getWorld().getTime() * (isVtol ? 0.011 : 0.008) + slot * 0.85;
        double x = center.x + Math.cos(angle) * radius;
        double z = center.z + Math.sin(angle) * radius;
        int terrainY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING,
                (int) x, (int) z);
        double y = Math.max(terrainY + Math.max(24, IAAddonConfig.INSTANCE.flight.terrainClearance + 8),
                center.y + Math.max(20, cfg.followAltitude) + (slot % 3 - 1) * 4.0);
        return new Vec3d(x, y, z);
    }

    @Unique
    private boolean hasSquadActiveTarget(Entity self) {
        String squadTag = getSquadTag(self);
        if (squadTag == null) return false;
        for (VehicleEntity member : self.getWorld().getEntitiesByClass(VehicleEntity.class,
                self.getBoundingBox().expand(300.0),
                vehicle -> vehicle != self && vehicle.isAlive()
                        && vehicle.getCommandTags().contains(squadTag))) {
            if (member.getFirstPassenger() instanceof MobEntity pilot
                    && pilot.getTarget() != null && pilot.getTarget().isAlive()) return true;
        }
        return false;
    }

    @Unique
    private static void convertFlyoverSquad(Entity self) {
        String squad = null;
        for (String tag : self.getCommandTags()) {
            if (tag.startsWith("hyperraid_squad_")) {
                squad = tag;
                break;
            }
        }
        if (squad == null) return;
        String squadTag = squad;
        for (VehicleEntity member : self.getWorld().getEntitiesByClass(VehicleEntity.class,
                self.getBoundingBox().expand(250.0), e -> e.getCommandTags().contains(squadTag))) {
            member.removeCommandTag("hyperraid_flyover");
            for (Entity rider : member.getPassengerList()) {
                if (rider instanceof MobEntity mob) mob.setAiDisabled(false);
            }
        }
    }

    @Unique
    private int getFormationOffset(Entity self, String prefix) {
        for (String tag : self.getCommandTags()) {
            if (!tag.startsWith(prefix)) continue;
            try { return Integer.parseInt(tag.substring(prefix.length())); }
            catch (NumberFormatException ignored) { return 0; }
        }
        return 0;
    }

    @Unique
    private List<VehicleEntity> getSupportSurvivors(Entity self) {
        String squadTag = getSquadTag(self);
        if (squadTag == null) return List.of();
        List<VehicleEntity> survivors = new ArrayList<>(self.getWorld().getEntitiesByClass(
                VehicleEntity.class, self.getBoundingBox().expand(500.0),
                vehicle -> vehicle.isAlive() && vehicle.getCommandTags().contains(squadTag)
                        && vehicle.getFirstPassenger() instanceof MobEntity));
        survivors.sort((a, b) -> {
            int bySlot = Integer.compare(getFormationSlot(a), getFormationSlot(b));
            return bySlot != 0 ? bySlot : a.getUuid().compareTo(b.getUuid());
        });
        return survivors;
    }

    @Unique
    private Vec3d getSupportFormationPoint(VehicleEntity leader, VehicleEntity member, int rank) {
        Vec3d forward = horizontalUnit(leader.getVelocity(), leader.getRotationVector());
        Vec3d lateral = new Vec3d(-forward.z, 0.0, forward.x);
        int row = (rank + 1) / 2;
        int side = (rank & 1) == 1 ? -1 : 1;
        boolean fast = member instanceof BiplaneEntity;
        double behind = (fast ? 34.0 : 24.0) + row * (fast ? 10.0 : 8.0);
        double wing = (fast ? 23.0 : 17.0) + row * 6.0;
        return leader.getPos().add(leader.getVelocity().multiply(8.0))
                .subtract(forward.multiply(behind))
                .add(lateral.multiply(side * wing))
                .add(0.0, (rank % 3 - 1) * 4.0, 0.0);
    }

    @Unique
    private Vec3d getSupportRegroupPoint(Entity self) {
        List<VehicleEntity> survivors = getSupportSurvivors(self);
        int rank = survivors.indexOf(self);
        if (rank <= 0) return null;
        return getSupportFormationPoint(survivors.get(0), (VehicleEntity) self, rank);
    }

    @Unique
    private boolean isSupportFormationReady(Entity self) {
        List<VehicleEntity> survivors = getSupportSurvivors(self);
        if (survivors.size() < 2) return true;
        VehicleEntity leader = survivors.get(0);
        for (int rank = 1; rank < survivors.size(); rank++) {
            VehicleEntity member = survivors.get(rank);
            Vec3d point = getSupportFormationPoint(leader, member, rank);
            double horizontalError = horizontalDistance(member.getPos(), point);
            double tolerance = member instanceof BiplaneEntity ? 30.0 : 24.0;
            if (horizontalError > tolerance || Math.abs(member.getY() - point.y) > 18.0)
                return false;
        }
        return true;
    }

    @Unique
    private void signalSupportDeparture(Entity self, ServerPlayerEntity requester) {
        List<VehicleEntity> survivors = getSupportSurvivors(self);
        VehicleEntity leader = survivors.isEmpty() ? (VehicleEntity) self : survivors.get(0);
        Vec3d outward = requester != null && requester.getWorld() == self.getWorld()
                ? leader.getPos().subtract(requester.getPos()) : leader.getRotationVector();
        Vec3d heading = horizontalUnit(outward, leader.getRotationVector())
                .add(horizontalUnit(leader.getVelocity(), leader.getRotationVector()).multiply(0.3));
        heading = horizontalUnit(heading, leader.getRotationVector());
        int degrees = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(heading.z, heading.x))), 360);
        String directionTag = "hyperraid_support_depart_heading_" + degrees;
        String squadTag = getSquadTag(self);
        if (squadTag == null) {
            self.addCommandTag("hyperraid_support_depart");
            self.addCommandTag(directionTag);
            return;
        }
        for (VehicleEntity member : survivors) {
            member.addCommandTag("hyperraid_support_depart");
            member.addCommandTag(directionTag);
        }
    }

    @Unique
    private Vec3d getSupportDepartureDirection(Entity self, ServerPlayerEntity requester) {
        for (String tag : self.getCommandTags()) {
            if (!tag.startsWith("hyperraid_support_depart_heading_")) continue;
            try {
                double radians = Math.toRadians(Integer.parseInt(
                        tag.substring("hyperraid_support_depart_heading_".length())));
                return new Vec3d(Math.cos(radians), 0.0, Math.sin(radians));
            } catch (NumberFormatException ignored) {
                break;
            }
        }
        Vec3d outward = requester != null && requester.getWorld() == self.getWorld()
                ? self.getPos().subtract(requester.getPos()) : self.getRotationVector();
        return horizontalUnit(outward, self.getRotationVector());
    }

    @Unique
    private boolean isSupportSquadFarEnough(Entity self, List<VehicleEntity> survivors,
                                            double despawnDistance) {
        List<VehicleEntity> members = self.getCommandTags().contains("hyperraid_support_depart")
                && !survivors.isEmpty() ? survivors : List.of((VehicleEntity) self);
        for (VehicleEntity member : members) {
            PlayerEntity nearest = member.getWorld().getClosestPlayer(member, despawnDistance + 96.0);
            if (nearest != null && nearest.squaredDistanceTo(member)
                    <= despawnDistance * despawnDistance) return false;
        }
        return true;
    }

    @Unique
    private Vec3d getRegroupPoint(Entity self) {
        String squadTag = getSquadTag(self);
        if (squadTag == null) return null;
        List<VehicleEntity> survivors = new ArrayList<>(self.getWorld().getEntitiesByClass(
                VehicleEntity.class, self.getBoundingBox().expand(500.0),
                vehicle -> vehicle.isAlive() && vehicle.getCommandTags().contains(squadTag)
                        && vehicle.getFirstPassenger() instanceof MobEntity));
        if (survivors.stream().noneMatch(vehicle -> vehicle == self))
            survivors.add((VehicleEntity) (Object) this);
        if (survivors.size() < 2) return null;
        for (VehicleEntity member : survivors) {
            if (member.getFirstPassenger() instanceof MobEntity pilot && pilot.getTarget() != null)
                return null;
        }
        survivors.sort((a, b) -> {
            int bySlot = Integer.compare(getFormationSlot(a), getFormationSlot(b));
            return bySlot != 0 ? bySlot : a.getUuid().compareTo(b.getUuid());
        });
        VehicleEntity leader = survivors.get(0);
        int rank = survivors.indexOf(self);
        if (rank <= 0) return null;

        Vec3d forward = horizontalUnit(leader.getVelocity(), leader.getRotationVector());
        Vec3d lateral = new Vec3d(-forward.z, 0.0, forward.x);
        int row = (rank + 1) / 2;
        int side = (rank & 1) == 1 ? -1 : 1;
        return leader.getPos().add(leader.getVelocity().multiply(8.0))
                .subtract(forward.multiply(18.0 + row * 12.0))
                .add(lateral.multiply(side * (14.0 + row * 7.0)))
                .add(0.0, (rank % 3 - 1) * 4.0, 0.0);
    }

    @Unique
    private boolean isSafeBombTarget(Entity self, LivingEntity target, boolean guardPilot) {
        Box blastArea = target.getBoundingBox().expand(10.0, 5.0, 10.0);
        for (Entity nearby : self.getWorld().getOtherEntities(self, blastArea, Entity::isAlive)) {
            if (nearby == target || nearby.isConnectedThroughVehicle(target)) continue;
            if (guardPilot && (nearby instanceof PlayerEntity || nearby instanceof VillagerEntity
                    || isFriendlyToGuards(nearby) || hasFriendlyPassenger(nearby))) return false;
            if (!guardPilot && (nearby instanceof RaiderEntity || hasRaiderPassenger(nearby))) return false;
        }
        return true;
    }

    @Unique
    private void scanProjectileThreat(Entity self, boolean guardPilot) {
        Box scanArea = self.getBoundingBox().expand(55.0);
        List<Entity> projectiles = self.getWorld().getOtherEntities(self, scanArea,
                entity -> entity instanceof ProjectileEntity);
        double closestTime = Double.POSITIVE_INFINITY;
        for (Entity entity : projectiles) {
            ProjectileEntity projectile = (ProjectileEntity) entity;
            Entity owner = projectile.getOwner();
            if (owner == self || owner != null && owner.isConnectedThroughVehicle(self)) continue;
            Entity ownerPilot = owner instanceof VehicleEntity ? owner.getFirstPassenger() : owner;
            if (ownerPilot != null && (guardPilot ? isFriendlyToGuards(ownerPilot)
                    : ownerPilot instanceof RaiderEntity)) continue;

            Vec3d relativeVelocity = projectile.getVelocity().subtract(self.getVelocity());
            double speedSquared = relativeVelocity.lengthSquared();
            if (speedSquared < 0.01) continue;
            Vec3d separation = projectile.getPos().subtract(self.getPos());
            double time = -separation.dotProduct(relativeVelocity) / speedSquared;
            if (time < 0.0 || time > 14.0 || time >= closestTime) continue;
            double missDistance = separation.add(relativeVelocity.multiply(time)).length();
            if (missDistance > Math.max(5.0, self.getWidth() * 0.5 + 3.0)) continue;

            Vec3d travel = projectile.getVelocity();
            Vec3d sideways = new Vec3d(-travel.z, 0.0, travel.x);
            if (sideways.lengthSquared() < 0.01) continue;
            sideways = sideways.normalize();
            if (self.getPos().subtract(projectile.getPos()).dotProduct(sideways) < 0) sideways = sideways.negate();
            double agility = dodgeAgility((VehicleEntity) (Object) this);
            Vec3d forward = horizontalUnit(self.getVelocity(), self.getRotationVector());
            int groundY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING,
                    (int) self.getX(), (int) self.getZ());
            double dodgeY = Math.max(groundY + IAAddonConfig.INSTANCE.flight.terrainClearance + 5,
                    self.getY() + (self.getUuid().getLeastSignificantBits() % 2 == 0 ? 1 : -1)
                            * (3.0 + 4.0 * agility));
            dodgePoint = self.getPos().add(forward.multiply(16.0 + 12.0 * agility))
                    .add(sideways.multiply(10.0 + 20.0 * agility));
            dodgePoint = new Vec3d(dodgePoint.x, dodgeY, dodgePoint.z);
            closestTime = time;
        }
        if (closestTime < Double.POSITIVE_INFINITY) {
            double agility = dodgeAgility((VehicleEntity) (Object) this);
            dodgeTicks = Math.max(4, (int) Math.round(
                    IAAddonConfig.INSTANCE.combat.projectileDodgeTicks * (0.55 + 0.45 * agility)));
            dodgeCooldownTicks = Math.max(dodgeTicks, (int) Math.round(
                    IAAddonConfig.INSTANCE.combat.projectileDodgeCooldownTicks * (1.45 - 0.45 * agility)));
            airEvasionTicks = 0;
        }
    }

    @Unique
    private void startAirEvasion(Entity self, VehicleEntity vehicle) {
        double agility = dodgeAgility(vehicle);
        Vec3d forward = horizontalUnit(self.getVelocity(), self.getRotationVector());
        Vec3d side = new Vec3d(-forward.z, 0.0, forward.x);
        if (((self.getWorld().getTime() / 40 + self.getUuid().getLeastSignificantBits()) & 1L) == 0L)
            side = side.negate();
        Vec3d point = self.getPos().add(forward.multiply(25.0 + 12.0 * agility))
                .add(side.multiply(7.0 + 18.0 * agility));
        int terrainY = self.getWorld().getTopY(Heightmap.Type.MOTION_BLOCKING,
                (int) point.x, (int) point.z);
        double y = Math.max(terrainY + IAAddonConfig.INSTANCE.flight.terrainClearance + 5,
                self.getY() + (self.getUuid().getMostSignificantBits() % 2 == 0 ? 1 : -1)
                        * (2.0 + 5.0 * agility));
        airEvasionPoint = new Vec3d(point.x, y, point.z);
        airEvasionTicks = (int) Math.round(10.0 + 12.0 * agility);
        airEvasionCooldownTicks = (int) Math.round(85.0 - 35.0 * agility);
    }

    @Unique
    private static double dodgeAgility(VehicleEntity vehicle) {
        if (vehicle instanceof BiplaneEntity || vehicle instanceof BambooHopperEntity) return 1.0;
        if (vehicle instanceof QuadrocopterEntity || vehicle instanceof GyrodyneEntity) return 0.8;
        if (vehicle instanceof WarshipEntity) return 0.2;
        if (vehicle instanceof AirshipEntity) return 0.35;
        return 0.6;
    }

    @Unique
    private float[] steeringToPoint(Entity self, boolean isVtol, Vec3d point, float desiredThrottle) {
        double dx = point.x - self.getX();
        double dy = point.y - self.getY();
        double dz = point.z - self.getZ();
        double hDist = Math.sqrt(dx * dx + dz * dz);
        float angle = (float)Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float yawDiff = MathHelper.wrapDegrees(angle - self.getYaw());
        float yaw = -MathHelper.clamp(yawDiff / (isVtol ? 45.0f : 60.0f), -0.85f, 0.85f);

        if (isVtol) {
            float vertical = MathHelper.clamp((float)(dy / 12.0), -0.8f, 0.8f);
            float throttle = hDist > 10.0 ? Math.max(0.45f, desiredThrottle * 0.7f) : 0.2f;
            return new float[]{yaw, vertical, throttle};
        }

        yaw = limitYawForAttitude(self, yaw);
        float targetPitch = (float)-Math.toDegrees(Math.atan2(dy, Math.max(8.0, hDist)));
        targetPitch = MathHelper.clamp(targetPitch, -22.0f, 14.0f);
        float terrainPitch = getTerrainAvoidancePitch(self);
        if (!Float.isNaN(terrainPitch)) targetPitch = Math.min(targetPitch, terrainPitch);
        return new float[]{yaw, computeFixedWingElevator(self, targetPitch, yaw), desiredThrottle};
    }

    @Unique
    private static Vec3d horizontalUnit(Vec3d vector, Vec3d fallback) {
        Vec3d horizontal = new Vec3d(vector.x, 0.0, vector.z);
        if (horizontal.lengthSquared() < 1.0E-5) {
            horizontal = new Vec3d(fallback.x, 0.0, fallback.z);
        }
        if (horizontal.lengthSquared() < 1.0E-5) return new Vec3d(0.0, 0.0, 1.0);
        return horizontal.normalize();
    }

    @Unique
    private static double horizontalDistance(Vec3d a, Vec3d b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    @Unique
    private static Vec3d clampCombatPoint(Vec3d point, Vec3d anchor, double radius) {
        double dx = point.x - anchor.x;
        double dz = point.z - anchor.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance <= radius) return point;
        double scale = radius / distance;
        return new Vec3d(anchor.x + dx * scale, point.y, anchor.z + dz * scale);
    }

    @Unique
    private Vec3d initialCombatAnchor(Entity self, LivingEntity target) {
        Entity targetVehicle = target.getVehicle();
        if (targetVehicle instanceof VehicleEntity
                && targetVehicle.getCommandTags().contains("hyperraid_support")) {
            ServerPlayerEntity requester = getSupportRequester(targetVehicle);
            if (requester != null && requester.getWorld() == self.getWorld())
                return requester.getPos();
        }
        return target.getPos();
    }

    @Unique
    private static boolean isCalledSupport(Entity self) {
        return self.getCommandTags().contains("hyperraid_support");
    }

    @Unique
    private static ServerPlayerEntity getSupportRequester(Entity self) {
        if (!(self.getWorld() instanceof ServerWorld world)) return null;
        for (String tag : self.getCommandTags()) {
            if (!tag.startsWith("hyperraid_support_requester_")) continue;
            String compact = tag.substring("hyperraid_support_requester_".length());
            if (compact.length() != 32) continue;
            String value = compact.substring(0, 8) + "-" + compact.substring(8, 12) + "-"
                    + compact.substring(12, 16) + "-" + compact.substring(16, 20) + "-"
                    + compact.substring(20);
            try {
                return world.getServer().getPlayerManager().getPlayer(UUID.fromString(value));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    @Unique
    private static void discardVehicleAndCrew(Entity self, String reason) {
        if (self instanceof VehicleEntity vehicle) DevCombatTracker.plannedRemoval(vehicle, reason);
        for (Entity passenger : List.copyOf(self.getPassengerList())) passenger.discard();
        self.discard();
    }

    @Unique
    private static double projectileSpeed(BulletWeapon weapon) {
        if (weapon instanceof RotaryCannon rotary) return rotary.getVelocity();
        if (weapon instanceof HeavyCrossbow crossbow) return crossbow.getVelocity();
        return 3.0;
    }

    @Unique
    private static Vec3d[] solveShot(VehicleEntity vehicle, BulletWeapon weapon, LivingEntity target) {
        double speed = weapon instanceof RotaryCannon rotary ? rotary.getVelocity()
                : weapon instanceof HeavyCrossbow crossbow ? crossbow.getVelocity() : 0.0;
        if (speed <= 0.1) return null;
        Vector4f mount = new Vector4f(0.0f, 0.0f, 0.0f, 1.0f)
                .mul(weapon.getMount().transform()).mul(vehicle.getVehicleTransform());
        Vec3d base = new Vec3d(mount.x(), mount.y(), mount.z());
        Vec3d center = target.getBoundingBox().getCenter();
        Entity targetVehicle = target.getVehicle();
        Vec3d targetVelocity = targetVehicle == null ? target.getVelocity() : targetVehicle.getVelocity();
        Vec3d carrierVelocity = vehicle.getSpeedVector();
        double barrelLength = weapon instanceof HeavyCrossbow ? 1.25 : 1.0;
        double ticks = MathHelper.clamp(base.distanceTo(center) / speed, 1.0, 40.0);
        Vec3d desired = center.subtract(base).normalize();
        Vec3d muzzle = base;
        for (int i = 0; i < 4; i++) {
            muzzle = base.add(desired.multiply(barrelLength));
            Vec3d future = center.add(targetVelocity.multiply(ticks));
            double travelFactor = (1.0 - Math.pow(0.99, ticks)) / 0.01;
            double gravityDrop = 0.05 * (ticks - travelFactor) / 0.01;
            Vec3d correction = future.subtract(muzzle)
                    .subtract(carrierVelocity.multiply(travelFactor))
                    .add(0.0, gravityDrop, 0.0);
            if (correction.lengthSquared() < 0.001) return null;
            desired = correction.normalize();
            double closingSpeed = Math.max(0.5, speed + carrierVelocity.dotProduct(desired));
            ticks = MathHelper.clamp(muzzle.distanceTo(future) / closingSpeed
                    * ticks / travelFactor, 1.0, 40.0);
        }
        Vec3d fireDirection = weapon instanceof HeavyCrossbow
                ? desired.add(0.0, -0.1, 0.0).normalize() : desired;
        Vec3d actualDirection = weapon instanceof HeavyCrossbow
                ? fireDirection.add(0.0, 0.1, 0.0).normalize() : fireDirection;
        double travelFactor = (1.0 - Math.pow(0.99, ticks)) / 0.01;
        double gravityDrop = 0.05 * (ticks - travelFactor) / 0.01;
        Vec3d impact = muzzle.add(actualDirection.multiply(speed).add(carrierVelocity).multiply(travelFactor))
                .add(0.0, -gravityDrop, 0.0);
        Vec3d future = center.add(targetVelocity.multiply(ticks));
        if (impact.squaredDistanceTo(future) > 25.0) return null;
        return new Vec3d[]{muzzle, fireDirection};
    }

    @Unique
    private boolean isSafeShot(Entity self, Vec3d muzzle, LivingEntity target, Vec3d direction,
                               double projectileSpeed,
                               boolean raiderPilot, boolean guardPilot) {
        if (direction.lengthSquared() < 0.001) return false;
        Vec3d targetCenter = target.getBoundingBox().getCenter();
        BlockHitResult block = self.getWorld().raycast(new RaycastContext(
                muzzle, targetCenter, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, self));
        if (block.getType() != HitResult.Type.MISS
                && block.getPos().squaredDistanceTo(targetCenter) > 9.0) return false;

        double range = Math.min(Math.max(10, IAAddonConfig.INSTANCE.combat.weaponSafetyRayRange),
                muzzle.distanceTo(targetCenter) + 4.0);
        Vec3d end = muzzle.add(direction.normalize().multiply(range));
        EntityHitResult hit = ProjectileUtil.raycast(self, muzzle, end,
                new Box(muzzle, end).expand(1.0),
                e -> !e.isSpectator() && e.isAlive() && e != self && !e.isConnectedThroughVehicle(self),
                range * range);
        if (hit != null) {
            Entity entity = hit.getEntity();
            if (raiderPilot && (entity instanceof RaiderEntity || hasRaiderPassenger(entity))) return false;
            if (guardPilot && (isFriendlyToGuards(entity) || hasFriendlyPassenger(entity))) return false;
        }
        return !willCrossFriendlyAircraft(self, muzzle, targetCenter, direction,
                projectileSpeed, raiderPilot, guardPilot);
    }

    @Unique
    private boolean willCrossFriendlyAircraft(Entity self, Vec3d muzzle, Vec3d targetCenter,
                                              Vec3d direction, double projectileSpeed,
                                              boolean raiderPilot, boolean guardPilot) {
        if (projectileSpeed <= 0.1) return false;
        double flightTicks = MathHelper.clamp(muzzle.distanceTo(targetCenter) / projectileSpeed, 1.0, 32.0);
        Vec3d shotVelocity = direction.normalize().multiply(projectileSpeed).add(self.getVelocity());
        Vec3d end = muzzle.add(shotVelocity.multiply(flightTicks));
        Box corridor = new Box(muzzle, end).expand(18.0);
        for (VehicleEntity ally : self.getWorld().getEntitiesByClass(VehicleEntity.class,
                corridor, vehicle -> vehicle != self && vehicle.isAlive()
                        && (raiderPilot && hasRaiderPassenger(vehicle)
                        || guardPilot && hasFriendlyPassenger(vehicle)))) {
            Vec3d separation = muzzle.subtract(ally.getBoundingBox().getCenter());
            Vec3d relativeVelocity = shotVelocity.subtract(ally.getVelocity());
            double speedSquared = relativeVelocity.lengthSquared();
            if (speedSquared < 0.01) continue;
            double time = MathHelper.clamp(-separation.dotProduct(relativeVelocity) / speedSquared,
                    0.0, flightTicks);
            Vec3d projectile = muzzle.add(shotVelocity.multiply(time))
                    .add(0.0, -0.025 * time * time, 0.0);
            Vec3d allyCenter = ally.getBoundingBox().getCenter().add(ally.getVelocity().multiply(time));
            double horizontalGap = horizontalDistance(projectile, allyCenter);
            double verticalGap = Math.abs(projectile.y - allyCenter.y);
            if (horizontalGap < ally.getWidth() * 0.5 + 2.5
                    && verticalGap < ally.getHeight() * 0.5 + 2.5) return true;
        }
        return false;
    }

    @Unique
    private boolean hasRaiderPassenger(Entity vehicle) {
        if (vehicle == null) return false;
        for (Entity passenger : vehicle.getPassengerList()) {
            if (passenger instanceof RaiderEntity) return true;
        }
        return false;
    }

    @Unique
    private boolean hasFriendlyPassenger(Entity vehicle) {
        if (vehicle == null) return false;
        for (Entity passenger : vehicle.getPassengerList()) {
            if (isFriendlyToGuards(passenger)) return true;
        }
        return false;
    }

    @Unique
    private boolean hasFuelItem(EngineVehicle engineVehicle) {
        var desc = engineVehicle.getInventoryDescription();
        if (desc == null) return false;
        for (var slot : desc.getSlots(VehicleInventoryDescription.BOILER)) {
            if (!engineVehicle.getInventory().getStack(slot.index()).isEmpty()) return true;
        }
        return false;
    }

    @Unique
    private boolean hasUsableAmmo(InventoryVehicleEntity invVehicle, boolean isWarship) {
        boolean foundKnownProjectileWeapon = false;
        for (List<Weapon> list : invVehicle.getWeapons().values()) {
            if (list == null) continue;
            for (Weapon weapon : list) {
                if (!(weapon instanceof BulletWeapon bulletWeapon)) continue;
                if (bulletWeapon.getAmmo() > 0) return true;

                Identifier weaponId = Registries.ITEM.getId(weapon.getStack().getItem());
                String path = weaponId == null ? "" : weaponId.getPath().toLowerCase();
                net.minecraft.item.Item ammoItem;
                if (weapon instanceof BombBay || path.contains("bomb")) {
                    ammoItem = Items.TNT;
                } else if (weapon instanceof RotaryCannon || path.contains("rotary") || path.contains("cannon")) {
                    ammoItem = Items.GUNPOWDER;
                } else if (path.contains("crossbow") || path.contains("bow")) {
                    ammoItem = Items.ARROW;
                } else {
                    // Unknown addon weapon: do not force a false retreat just because
                    // HyperRaid does not know its ammunition contract.
                    return true;
                }

                foundKnownProjectileWeapon = true;
                for (int i = 0; i < invVehicle.getInventory().size(); i++) {
                    ItemStack stack = invVehicle.getInventory().getStack(i);
                    if (!stack.isEmpty() && stack.isOf(ammoItem)) return true;
                }
            }
        }

        // The Warship's built-in HeavyCrossbow turret is not exposed through the normal
        // weapon mount map. Treat arrows in its vehicle inventory as turret ammunition.
        if (isWarship) {
            foundKnownProjectileWeapon = true;
            for (int i = 0; i < invVehicle.getInventory().size(); i++) {
                if (invVehicle.getInventory().getStack(i).isOf(Items.ARROW)) return true;
            }
        }
        return !foundKnownProjectileWeapon;
    }

    /** Past this edge the server stops ticking entities, and an aircraft would hang in the air. */
    @Unique
    private static boolean isLeavingTickedArea(Entity self) {
        Vec3d ahead = self.getPos().add(horizontalUnit(self.getVelocity(), self.getRotationVector()).multiply(8.0));
        return self.getWorld() instanceof ServerWorld world && !world.shouldTickEntity(BlockPos.ofFloored(ahead));
    }

    @Unique
    private float getTerrainAvoidancePitch(Entity self) {
        int lookAhead = Math.max(12, IAAddonConfig.INSTANCE.flight.terrainLookAheadDistance);
        int clearance = Math.max(5, IAAddonConfig.INSTANCE.flight.terrainClearance);

        Vec3d velocity = self.getVelocity();
        Vec3d horizontal = new Vec3d(velocity.x, 0.0, velocity.z);
        if (horizontal.lengthSquared() < 0.01) {
            Vec3d look = self.getRotationVector();
            horizontal = new Vec3d(look.x, 0.0, look.z);
        }
        if (horizontal.lengthSquared() < 1.0E-5) return Float.NaN;
        horizontal = horizontal.normalize();

        double horizontalSpeed = Math.max(0.20, Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z));
        float requiredPitch = Float.NaN;
        double[] factors = {0.20, 0.40, 0.67, 1.0};
        for (double factor : factors) {
            double distance = Math.max(6.0, lookAhead * factor);
            double sampleX = self.getX() + horizontal.x * distance;
            double sampleZ = self.getZ() + horizontal.z * distance;
            int terrainY = self.getWorld().getTopY(
                    Heightmap.Type.MOTION_BLOCKING,
                    (int)Math.floor(sampleX),
                    (int)Math.floor(sampleZ));

            double travelTicks = distance / horizontalSpeed;
            double predictedY = self.getY() + velocity.y * travelTicks;
            double requiredY = terrainY + clearance;
            double deficit = requiredY - predictedY;
            if (deficit <= -2.0) continue;

            double climb = Math.max(2.0, requiredY - self.getY() + 2.0);
            float pitch = (float)-Math.toDegrees(Math.atan2(climb, Math.max(distance, 4.0)));
            pitch = MathHelper.clamp(pitch, -IAAddonConfig.INSTANCE.flight.maxCombatPitchUp, -6.0f);
            if (Float.isNaN(requiredPitch) || pitch < requiredPitch) requiredPitch = pitch;
        }
        return requiredPitch;
    }

    @Unique
    private float limitYawForAttitude(Entity self, float inputYaw) {
        float absPitch = Math.abs(self.getPitch());
        if (absPitch >= IAAddonConfig.INSTANCE.flight.emergencyPitch) return 0.0f;
        if (absPitch >= IAAddonConfig.INSTANCE.flight.recoveryPitch) {
            return inputYaw * IAAddonConfig.INSTANCE.flight.highPitchYawScale;
        }
        return inputYaw;
    }

    @Unique
    private float computeFixedWingElevator(Entity self, float targetPitchDeg, float inputYaw) {
        IAAddonConfig.FlightConfig cfg = IAAddonConfig.INSTANCE.flight;
        targetPitchDeg = MathHelper.clamp(targetPitchDeg, -cfg.maxCombatPitchUp, cfg.maxCombatPitchDown);

        float currentPitch = self.getPitch();
        float elevator = (targetPitchDeg - currentPitch) * cfg.pitchGain;

        // A small bank-support bias is useful during normal turns, but it must never be
        // allowed to defeat the recovery controller like the previous -0.15 hard bias did.
        if (Math.abs(inputYaw) > 0.2f && Math.abs(currentPitch) < cfg.recoveryPitch * 0.75f) {
            elevator -= cfg.turnPitchBias;
        }

        // Recovery runs last and therefore has final authority over combat/formation/
        // terrain steering. This prevents a smoothed pitch command from carrying an
        // aircraft through vertical into inverted flight.
        if (currentPitch <= -cfg.emergencyPitch) {
            elevator = Math.max(elevator, cfg.emergencyElevator);
        } else if (currentPitch >= cfg.emergencyPitch) {
            elevator = Math.min(elevator, -cfg.emergencyElevator);
        } else if (currentPitch <= -cfg.recoveryPitch) {
            elevator = Math.max(elevator, cfg.recoveryElevator);
        } else if (currentPitch >= cfg.recoveryPitch) {
            elevator = Math.min(elevator, -cfg.recoveryElevator);
        }

        return MathHelper.clamp(elevator, -0.8f, 0.8f);
    }

    @Unique
    private void tryScramblePilot(Entity self, VehicleEntity vehicle) {
        if (!(self.getWorld() instanceof ServerWorld world)) return;

        // Check fuel if engine vehicle
        if (vehicle instanceof EngineVehicle engineVehicle) {
            boolean hasFuel = false;
            var desc = engineVehicle.getInventoryDescription();
            if (desc != null) {
                var boilerSlots = desc.getSlots(VehicleInventoryDescription.BOILER);
                for (var slot : boilerSlots) {
                    if (!engineVehicle.getInventory().getStack(slot.index()).isEmpty()) {
                        hasFuel = true;
                        break;
                    }
                }
            }
            if (!hasFuel) return;
        }

        // Raiders despawn together with their vehicle, so never let them take a player's aircraft
        boolean raidersAllowed = self.getCommandTags().contains(RaidSpawner.MOD_VEHICLE_TAG);
        int scrambleRange = Math.max(4, IAAddonConfig.INSTANCE.combat.scramblePilotSearchRange);
        // Search for candidate mobs near the parked aircraft.
        List<MobEntity> nearby = world.getEntitiesByClass(
                MobEntity.class,
                self.getBoundingBox().expand(scrambleRange),
                m -> m.isAlive() && !m.hasVehicle() && (isGuardVillager(m)
                        || (raidersAllowed && m instanceof RaiderEntity && !(m instanceof RavagerEntity)))
        );

        MobEntity bestCandidate = null;
        double bestDistSq = Double.MAX_VALUE;

        for (MobEntity candidate : nearby) {
            boolean isGuard = isGuardVillager(candidate);
            boolean isRaider = candidate instanceof RaiderEntity;

            boolean underThreat = false;
            LivingEntity curTarget = candidate.getTarget();

            if (isGuard) {
                if (curTarget != null && curTarget.isAlive() && curTarget instanceof RaiderEntity) {
                    underThreat = true;
                } else {
                    boolean raiderNearby = !world.getEntitiesByClass(
                            RaiderEntity.class,
                            candidate.getBoundingBox().expand(30.0),
                            e -> e.isAlive() && !e.isSpectator()
                    ).isEmpty();
                    if (raiderNearby) underThreat = true;
                }
            } else if (isRaider) {
                if (curTarget != null && curTarget.isAlive() && (curTarget instanceof PlayerEntity || isGuardVillager(curTarget) || curTarget instanceof VillagerEntity)) {
                    underThreat = true;
                } else {
                    boolean playerNearby = !world.getPlayers(
                            p -> !p.isCreative() && !p.isSpectator() && p.squaredDistanceTo(candidate) < 30 * 30
                    ).isEmpty();
                    boolean guardNearby = !world.getEntitiesByClass(
                            MobEntity.class,
                            candidate.getBoundingBox().expand(30.0),
                            e -> e.isAlive() && isGuardVillager(e)
                    ).isEmpty();
                    if (playerNearby || guardNearby) underThreat = true;
                }
            }

            if (underThreat) {
                double distSq = candidate.squaredDistanceTo(self);
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestCandidate = candidate;
                }
            }
        }

        if (bestCandidate != null) {
            if (bestDistSq <= 9.0) {
                bestCandidate.startRiding(vehicle);
            } else {
                bestCandidate.getNavigation().startMovingTo(self, 1.3);
            }
        }
    }
}
