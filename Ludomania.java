package com.ludomania;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;

public class Ludomania implements ModInitializer {
    public static final String MOD_ID = "ludomania";

    public static Item CASINO_CHIP;
    public static Block SLOT_MACHINE;
    public static Item SLOT_MACHINE_ITEM;

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        // Фишка казино
        RegistryKey<Item> chipKey = RegistryKey.of(RegistryKeys.ITEM, id("casino_chip"));
        CASINO_CHIP = Registry.register(Registries.ITEM, chipKey,
                new Item(new Item.Settings().registryKey(chipKey)));

        // Игровой автомат (блок + предмет)
        RegistryKey<Block> blockKey = RegistryKey.of(RegistryKeys.BLOCK, id("slot_machine"));
        SLOT_MACHINE = Registry.register(Registries.BLOCK, blockKey,
                new SlotMachineBlock(AbstractBlock.Settings.create()
                        .registryKey(blockKey)
                        .mapColor(MapColor.RED)
                        .strength(3.0f, 6.0f)
                        .requiresTool()
                        .sounds(BlockSoundGroup.METAL)));

        RegistryKey<Item> machineItemKey = RegistryKey.of(RegistryKeys.ITEM, id("slot_machine"));
        SLOT_MACHINE_ITEM = Registry.register(Registries.ITEM, machineItemKey,
                new BlockItem(SLOT_MACHINE, new Item.Settings()
                        .registryKey(machineItemKey)
                        .useBlockPrefixedTranslationKey()));

        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(entries -> {
            entries.add(CASINO_CHIP);
            entries.add(SLOT_MACHINE_ITEM);
        });
    }
}
