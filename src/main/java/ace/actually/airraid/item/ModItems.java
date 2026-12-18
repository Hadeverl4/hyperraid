package ace.actually.airraid.item;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Instruments;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class ModItems {
    public static final Item GUARD_AIR_SUPPORT_ORDER = register(
            "guard_air_support_order",
            new Item(new Item.Settings().maxCount(16)));
    public static final Item GUARD_SIGNAL_HORN = register(
            "guard_signal_horn",
            new GuardSupportHornItem("tier1", Instruments.PONDER_GOAT_HORN, new Item.Settings().maxCount(1)));
    public static final Item GUARD_SUPPORT_HORN = register(
            "guard_support_horn",
            new GuardSupportHornItem("tier2", Instruments.SEEK_GOAT_HORN, new Item.Settings().maxCount(1)));
    public static final Item GUARD_HEAVY_HORN = register(
            "guard_heavy_horn",
            new GuardSupportHornItem("tier3", Instruments.CALL_GOAT_HORN, new Item.Settings().maxCount(1)));
    public static final Item GUARD_COMMAND_HORN = register(
            "guard_command_horn",
            new GuardSupportHornItem("tier4", Instruments.DREAM_GOAT_HORN, new Item.Settings().maxCount(1)));
    public static final Item GUARD_WAR_HORN = register(
            "guard_war_horn",
            new GuardSupportHornItem("tier5", Instruments.ADMIRE_GOAT_HORN, new Item.Settings().maxCount(1)));

    private ModItems() {}

    private static Item register(String path, Item item) {
        return Registry.register(Registries.ITEM, Identifier.of("hyperraid", path), item);
    }

    public static void register() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.COMBAT).register(entries -> {
            entries.add(GUARD_AIR_SUPPORT_ORDER);
            entries.add(GUARD_SIGNAL_HORN);
            entries.add(GUARD_SUPPORT_HORN);
            entries.add(GUARD_HEAVY_HORN);
            entries.add(GUARD_COMMAND_HORN);
            entries.add(GUARD_WAR_HORN);
        });
        ModLoot.register();
    }
}
