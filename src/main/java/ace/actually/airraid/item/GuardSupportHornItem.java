package ace.actually.airraid.item;

import ace.actually.airraid.support.AirSupportManager;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FireworkExplosionComponent;
import net.minecraft.component.type.FireworksComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.Instrument;
import net.minecraft.item.Instruments;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.UseAction;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

public class GuardSupportHornItem extends Item {
    private final String tierId;
    private final RegistryKey<Instrument> supportInstrument;

    public GuardSupportHornItem(String tierId, RegistryKey<Instrument> supportInstrument, Settings settings) {
        super(settings);
        this.tierId = tierId;
        this.supportInstrument = supportInstrument;
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);

        // Sneak + use is a pure vanilla-horn playback path. It never calls support and
        // plays the original instrument inherited from the Goat Horn used for smithing.
        if (user.isSneaking()) {
            RegistryEntry<Instrument> inherited = stack.get(DataComponentTypes.INSTRUMENT);
            if (inherited == null) {
                return TypedActionResult.fail(stack);
            }
            user.setCurrentHand(hand);
            playInstrument(world, user, inherited.value());
            user.getItemCooldownManager().set(this, inherited.value().useDuration());
            return TypedActionResult.consume(stack);
        }

        if (world.isClient) {
            user.setCurrentHand(hand);
            return TypedActionResult.success(stack, true);
        }
        if (!(user instanceof ServerPlayerEntity serverPlayer)) {
            return TypedActionResult.fail(stack);
        }

        AirSupportManager.RequestOutcome outcome = AirSupportManager.request(serverPlayer, tierId);
        switch (outcome.result()) {
            case ACCEPTED -> {
                RegistryEntry<Instrument> tierInstrument = resolveInstrument(supportInstrument);
                if (tierInstrument != null) {
                    serverPlayer.setCurrentHand(hand);
                    playSupportInstrument((ServerWorld) world, serverPlayer, tierInstrument.value());
                    serverPlayer.getItemCooldownManager().set(this, tierInstrument.value().useDuration());
                }
                spawnSignalFirework((ServerWorld) world, serverPlayer);
                return TypedActionResult.consume(stack);
            }
            case COOLDOWN -> serverPlayer.sendMessage(
                    Text.translatable("message.hyperraid.support_cooldown", outcome.remainingSeconds()), true);
            case WRONG_DIMENSION -> serverPlayer.sendMessage(
                    Text.translatable("message.hyperraid.support_wrong_dimension"), true);
            case DISABLED -> serverPlayer.sendMessage(
                    Text.translatable("message.hyperraid.support_disabled"), true);
            case INVALID_TIER -> serverPlayer.sendMessage(
                    Text.translatable("message.hyperraid.support_invalid"), true);
        }
        return TypedActionResult.fail(stack);
    }

    private RegistryEntry<Instrument> resolveInstrument(RegistryKey<Instrument> key) {
        return Registries.INSTRUMENT.getEntry(key).orElse(null);
    }

    private static void playInstrument(World world, PlayerEntity player, Instrument instrument) {
        float volume = instrument.range() / 16.0f;
        world.playSoundFromEntity(
                player,
                player,
                instrument.soundEvent().value(),
                net.minecraft.sound.SoundCategory.RECORDS,
                volume,
                1.0f
        );
        world.emitGameEvent(GameEvent.INSTRUMENT_PLAY, player.getPos(), GameEvent.Emitter.of(player));
    }

    private static void playSupportInstrument(ServerWorld world, ServerPlayerEntity player, Instrument instrument) {
        float volume = instrument.range() / 16.0f;
        // Server-only path: null means nobody is excluded, including the player who
        // blew the horn. The previous code excluded that player and therefore made
        // the support call appear silent to them.
        world.playSoundFromEntity(
                null,
                player,
                instrument.soundEvent().value(),
                net.minecraft.sound.SoundCategory.RECORDS,
                volume,
                1.0f
        );
        world.emitGameEvent(GameEvent.INSTRUMENT_PLAY, player.getPos(), GameEvent.Emitter.of(player));
    }

    private static void spawnSignalFirework(ServerWorld world, ServerPlayerEntity player) {
        ItemStack rocket = new ItemStack(Items.FIREWORK_ROCKET);

        FireworkExplosionComponent explosion = new FireworkExplosionComponent(
                FireworkExplosionComponent.Type.LARGE_BALL,
                new IntArrayList(new int[]{0xFF0000}),
                new IntArrayList(new int[]{0x8B0000}),
                true,
                false
        );
        rocket.set(DataComponentTypes.FIREWORKS, new FireworksComponent(3, java.util.List.of(explosion)));

        FireworkRocketEntity entity = new FireworkRocketEntity(
                world,
                player.getX(),
                player.getY() + 0.25,
                player.getZ(),
                rocket
        );
        world.spawnEntity(entity);
    }

    @Override
    public int getMaxUseTime(ItemStack stack, net.minecraft.entity.LivingEntity user) {
        RegistryEntry<Instrument> inherited = stack.get(DataComponentTypes.INSTRUMENT);
        if (user.isSneaking() && inherited != null) {
            return inherited.value().useDuration();
        }
        RegistryEntry<Instrument> support = resolveInstrument(supportInstrument);
        return support != null ? support.value().useDuration() : 140;
    }

    @Override
    public UseAction getUseAction(ItemStack stack) {
        return UseAction.TOOT_HORN;
    }
}