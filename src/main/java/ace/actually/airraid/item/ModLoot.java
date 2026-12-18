package ace.actually.airraid.item;

import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.loot.LootPool;
import net.minecraft.loot.LootTables;
import net.minecraft.loot.entry.EmptyEntry;
import net.minecraft.loot.entry.ItemEntry;
import net.minecraft.loot.provider.number.ConstantLootNumberProvider;

public final class ModLoot {
    private ModLoot() {}

    public static void register() {
        LootTableEvents.MODIFY.register((key, tableBuilder, source, registries) -> {
            if (!source.isBuiltin()) return;

            if (key.equals(LootTables.VILLAGE_WEAPONSMITH_CHEST)
                    || key.equals(LootTables.VILLAGE_ARMORER_CHEST)) {
                LootPool.Builder pool = LootPool.builder()
                        .rolls(ConstantLootNumberProvider.create(1.0f))
                        .with(ItemEntry.builder(ModItems.GUARD_AIR_SUPPORT_ORDER).weight(1))
                        .with(EmptyEntry.builder().weight(4));
                tableBuilder.pool(pool);
            }
        });
    }
}