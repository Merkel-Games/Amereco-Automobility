package io.github.foundationgames.automobility;

import com.mojang.serialization.Codec;
import io.github.foundationgames.automobility.automobile.AutomobileEngine;
import io.github.foundationgames.automobility.automobile.AutomobileFrame;
import io.github.foundationgames.automobility.automobile.AutomobileWheel;
import io.github.foundationgames.automobility.block.AutomobilityBlocks;
import io.github.foundationgames.automobility.chassis.ChassisKind;
import io.github.foundationgames.automobility.command.AutomobilityCommand;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.debug.AutomobileDebug;
import io.github.foundationgames.automobility.entity.AutomobilityEntities;
import io.github.foundationgames.automobility.fuel.FuelPumps;
import io.github.foundationgames.automobility.item.AutomobilityItems;
import io.github.foundationgames.automobility.item.CreativeTabQueue;
import io.github.foundationgames.automobility.particle.AutomobilityParticles;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.radio.RadioStations;
import io.github.foundationgames.automobility.recipe.AutoMechanicTableRecipe;
import io.github.foundationgames.automobility.recipe.AutoMechanicTableRecipeSerializer;
import io.github.foundationgames.automobility.screen.AutoMechanicTableScreenHandler;
import io.github.foundationgames.automobility.screen.SingleSlotScreenHandler;
import io.github.foundationgames.automobility.sound.AutomobilitySounds;
import io.github.foundationgames.automobility.util.AUtils;
import io.github.foundationgames.automobility.util.AutomobilityClientResourceDumper;
import io.github.foundationgames.automobility.util.DefaultRegistrar;
import io.github.foundationgames.automobility.util.Eventual;
import io.github.foundationgames.automobility.util.InitlessConstants;
import io.github.foundationgames.automobility.util.RegistryQueue;
import io.github.foundationgames.automobility.util.network.CommonPackets;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.Block;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;

public class Automobility {
    public static final String MOD_ID = InitlessConstants.AUTOMOBILITY;
    public static final Logger LOG = LogManager.getLogger("Automobility");

    public static CreativeTabQueue TAB = new CreativeTabQueue(rl("automobility"));
    public static CreativeTabQueue PREFAB_TAB = new CreativeTabQueue(rl("automobility_prefabs"));

    public static final TagKey<Block> SLOPES = TagKey.create(Registries.BLOCK, rl("slopes"));
    public static final TagKey<Block> STEEP_SLOPES = TagKey.create(Registries.BLOCK, rl("steep_slopes"));
    public static final TagKey<Block> NON_STEEP_SLOPES = TagKey.create(Registries.BLOCK, rl("non_steep_slopes"));
    public static final TagKey<Block> STICKY_SLOPES = TagKey.create(Registries.BLOCK, rl("sticky_slopes"));

    public static final Eventual<MenuType<AutoMechanicTableScreenHandler>> AUTO_MECHANIC_SCREEN =
            RegistryQueue.register(BuiltInRegistries.MENU, Automobility.rl("auto_mechanic_table"), () -> Platform.get().menuType(AutoMechanicTableScreenHandler::new));
    public static final Eventual<MenuType<SingleSlotScreenHandler>> SINGLE_SLOT_SCREEN =
            RegistryQueue.register(BuiltInRegistries.MENU, Automobility.rl("single_slot"), () -> Platform.get().menuType(SingleSlotScreenHandler::new));

    public static void init() {
        // Конфиг читается первым: подсистемы ниже вправе спрашивать настройки прямо в своей init.
        AutomobilityConfig.load();
        // Станции читаются сразу за конфигом: список нужен и командам, и первому же вошедшему
        // игроку, а создание файла по умолчанию должно попасть в журнал поднятия сервера.
        RadioStations.load();
        Platform.get().registerPlayerJoinCallback(CommonPackets::sendRadioStationsPacket);
        AutomobilityCommand.init();
        AutomobileDebug.init();
        FuelPumps.init();

        AutomobilitySounds.init();
        AutomobilityBlocks.init();
        AutomobilityItems.init();
        AutomobilityEntities.init();
        AutomobilityParticles.init();
        initOther();

        CommonPackets.init();
    }

    public static void initOther() {
        RegistryQueue.register(BuiltInRegistries.RECIPE_TYPE, AutoMechanicTableRecipe.ID, () -> AutoMechanicTableRecipe.TYPE);
        RegistryQueue.register(BuiltInRegistries.RECIPE_SERIALIZER, AutoMechanicTableRecipe.ID, () -> AutoMechanicTableRecipeSerializer.INSTANCE);
        RegistryQueue.register(BuiltInRegistries.CREATIVE_MODE_TAB, TAB.location, () -> Platform.get().creativeTab(TAB.location, AUtils::createGroupIcon, TAB));
        RegistryQueue.register(BuiltInRegistries.CREATIVE_MODE_TAB, PREFAB_TAB.location, () -> Platform.get().creativeTab(PREFAB_TAB.location, AUtils::createPrefabsIcon, PREFAB_TAB));

        Platform.get().registerDataSerializer(AutomobileFrame.ID, AutomobileFrame.SERIALIZER);
        Platform.get().registerDataSerializer(AutomobileWheel.ID, AutomobileWheel.SERIALIZER);
        Platform.get().registerDataSerializer(AutomobileEngine.ID, AutomobileEngine.SERIALIZER);
    }

    public static void initDynamicRegistries(DynamicRegistryRegistrar handler) {
        // Шасси идёт первым: на него ссылаются рамы, и в журнале ошибок разбора удобнее видеть
        // сначала «профиль не разобрался», а потом уже «рама ссылается на несуществующий профиль».
        handler.accept(ChassisKind.REGISTRY, ChassisKind.DIRECT_CODEC, ChassisKind.BOOTSTRAP);
        handler.accept(AutomobileFrame.REGISTRY, AutomobileFrame.DIRECT_CODEC, AutomobileFrame.BOOTSTRAP);
        handler.accept(AutomobileWheel.REGISTRY, AutomobileWheel.DIRECT_CODEC, AutomobileWheel.BOOTSTRAP);
        handler.accept(AutomobileEngine.REGISTRY, AutomobileEngine.DIRECT_CODEC, AutomobileEngine.BOOTSTRAP);
    }

    /**
     * Реестры, битую запись которых надо пропускать, а не ронять ими загрузку мира.
     *
     * <p>Список стоит здесь, рядом с {@link #initDynamicRegistries}, а не в самом миксине: это одни
     * и те же реестры, и разъехаться они не должны. Пропускать чужие записи мы не беремся —
     * подробности у {@code RegistryDataLoaderMixin}.</p>
     */
    public static boolean isLenientRegistry(ResourceKey<?> entry) {
        var registry = entry.registry();
        return registry.equals(ChassisKind.REGISTRY.location())
                || registry.equals(AutomobileFrame.REGISTRY.location())
                || registry.equals(AutomobileWheel.REGISTRY.location())
                || registry.equals(AutomobileEngine.REGISTRY.location());
    }

    public static ResourceLocation rl(String path) {
        return new ResourceLocation(MOD_ID, path);
    }

    public static void dumpDynamicRegistries(HolderLookup.Provider registries) throws IOException {
        AutomobilityClientResourceDumper.dumpDynamicRegistry(registries, ChassisKind.REGISTRY, ChassisKind.DIRECT_CODEC);
        AutomobilityClientResourceDumper.dumpDynamicRegistry(registries, AutomobileFrame.REGISTRY, AutomobileFrame.DIRECT_CODEC);
        AutomobilityClientResourceDumper.dumpDynamicRegistry(registries, AutomobileWheel.REGISTRY, AutomobileWheel.DIRECT_CODEC);
        AutomobilityClientResourceDumper.dumpDynamicRegistry(registries, AutomobileEngine.REGISTRY, AutomobileEngine.DIRECT_CODEC);
    }

    public interface DynamicRegistryRegistrar {
        <T> void accept(ResourceKey<Registry<T>> key, Codec<T> codec, DefaultRegistrar<T> defaults);
    }
}
