package ace.actually.airraid.mixin;

import ace.actually.airraid.config.IAAddonConfig;
import immersive_aircraft.entity.EngineVehicle;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EngineVehicle.class)
public abstract class EngineVehicleSoundMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;playSound(DDDLnet/minecraft/sound/SoundEvent;Lnet/minecraft/sound/SoundCategory;FFZ)V"))
    private void hyperraid$engineSoundDistance(World world, double x, double y, double z,
                                                SoundEvent event, SoundCategory category,
                                                float volume, float pitch, boolean useDistance) {
        MinecraftClient client = MinecraftClient.getInstance();
        IAAddonConfig.AirAudioConfig cfg = IAAddonConfig.INSTANCE == null
                ? null : IAAddonConfig.INSTANCE.airAudio;
        EngineVehicle aircraft = (EngineVehicle) (Object) this;
        if (client.player == null || cfg == null || !cfg.enabled
                || client.player.hasVehicle()) {
            world.playSound(x, y, z, event, category, volume, pitch, useDistance);
            return;
        }

        double near = Math.max(16.0, cfg.nearDistance);
        double far = Math.max(near + 16.0, cfg.farDistance);
        double distance = client.player.getEyePos().distanceTo(aircraft.getPos());
        double transition = near / 3.0;
        if (distance <= transition) {
            world.playSound(x, y, z, event, category, volume, pitch, useDistance);
            return;
        }
        if (distance >= far) return;

        // Each IA engine pulse retains its original sound event and pitch. Only
        // its distance envelope changes, without a second loop or an altitude gate.
        double nativeGain = Math.max(0.0, 1.0 - distance / near);
        double distantGain = Math.max(0.0f, cfg.distantEngineVolume)
                * smoothstep((far - distance) / (far - near));
        double blend = smoothstep((distance - transition) / (near - transition));
        float adjustedVolume = (float) (volume * (nativeGain * (1.0 - blend)
                + distantGain * blend));
        if (adjustedVolume < 0.001f) return;
        client.getSoundManager().play(new PositionedSoundInstance(
                Registries.SOUND_EVENT.getId(event), category, adjustedVolume, pitch,
                Random.create(), false, 0, SoundInstance.AttenuationType.NONE,
                x, y, z, false));
    }

    private static double smoothstep(double value) {
        double t = Math.max(0.0, Math.min(1.0, value));
        return t * t * (3.0 - 2.0 * t);
    }
}
