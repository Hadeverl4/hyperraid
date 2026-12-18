package ace.actually.airraid.mixin;

import ace.actually.airraid.config.IAAddonConfig;
import immersive_aircraft.entity.VehicleEntity;
import immersive_aircraft.entity.weapon.BulletWeapon;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BulletWeapon.class)
public abstract class BulletWeaponMixin {
    @Unique private long hyperraid$lastDistantShot = Long.MIN_VALUE / 2;

    @Inject(method = "fire", at = @At("TAIL"), remap = false)
    private void hyperraid$distantGunfire(Vector3f direction, CallbackInfo ci) {
        IAAddonConfig.AirAudioConfig cfg = IAAddonConfig.INSTANCE.airAudio;
        if (cfg == null || !cfg.enabled) return;
        BulletWeapon weapon = (BulletWeapon) (Object) this;
        VehicleEntity vehicle = weapon.getEntity();
        if (!(vehicle.getWorld() instanceof ServerWorld world)) return;
        long tick = world.getTime();
        if (tick - hyperraid$lastDistantShot < Math.max(1, cfg.gunMinIntervalTicks)) return;
        hyperraid$lastDistantShot = tick;

        var sound = Registries.SOUND_EVENT.getEntry(weapon.getSound());
        Identifier soundId = Registries.SOUND_EVENT.getId(weapon.getSound());
        double attenuation = soundId.equals(Identifier.of("immersive_aircraft", "cannon")) ? 24.0 : 16.0;
        double near = Math.min(Math.max(16, cfg.nearDistance), attenuation);
        double far = Math.max(near + 16, cfg.farDistance);
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player.hasVehicle()) continue;
            double distance = player.getEyePos().distanceTo(vehicle.getPos());
            if (distance <= near || distance >= far) continue;
            double fadeIn = Math.min(1.0, (distance - near) / 12.0);
            double fadeOut = Math.min(1.0, (far - distance) / 44.0);
            float audible = (float) (Math.max(0.0f, cfg.distantGunVolume) * fadeIn * fadeOut);
            if (audible < 0.02f) continue;
            // Minecraft clamps source gain to 1 before positional attenuation.
            // Set its audible radius so the final listener gain matches our fade.
            float packetVolume = (float) (distance / (attenuation * (1.0 - Math.min(0.85f, audible))));
            player.networkHandler.sendPacket(new PlaySoundS2CPacket(sound, vehicle.getSoundCategory(),
                    vehicle.getX(), vehicle.getY(), vehicle.getZ(), packetVolume, 1.0f,
                    world.random.nextLong()));
        }
    }
}
