package io.github.foundationgames.automobility.fabric;

import io.github.foundationgames.automobility.AutomobilityClient;
import io.github.foundationgames.automobility.block.AutomobilityBlocks;
import io.github.foundationgames.automobility.block.model.SlopeBakedModel;
import io.github.foundationgames.automobility.block.model.SlopeUnbakedModel;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.fabric.block.render.FabricSlopeBakedModel;
import io.github.foundationgames.automobility.fabric.resource.FabricAutomobileModels;
import io.github.foundationgames.automobility.fabric.resource.FabricObjLoader;
import io.github.foundationgames.automobility.particle.AutomobilityParticles;
import io.github.foundationgames.automobility.particle.DriftSmokeParticle;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.radio.ClientRadio;
import io.github.foundationgames.automobility.radio.RadioAudio;
import io.github.foundationgames.automobility.screen.AutomobileHud;
import io.github.foundationgames.automobility.screen.MenuScreenRegistrar;
import io.github.foundationgames.automobility.util.Eventual;
import io.github.foundationgames.automobility.util.TriFunc;
import io.github.foundationgames.automobility.util.network.ClientPackets;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

public class AutomobilityClientFabric implements ClientModInitializer {
    private static boolean wasRidingAutomobile = false;

    @Override
    public void onInitializeClient() {
        FabricPlatform.init();

        AutomobilityClient.init();

        AutomobilityClient.initMenuScreens(new MenuScreenRegistrar() {
            @Override
            public <T extends AbstractContainerMenu, U extends Screen & MenuAccess<T>> void accept(
                    Eventual<MenuType<T>> type, TriFunc<T, Inventory, Component, U> factory) {
                MenuScreens.register(type.require(), factory::apply);
            }
        });

        ClientPackets.CLIENTBOUND_HANDLERS.forEach((id, handler) ->
                ClientPlayNetworking.registerGlobalReceiver(id, (client, netHandler, buf, responseSender) ->
                        handler.accept(client, buf)));

        // Выход из мира обязателен: источники OpenAL и потоки декодеров держит проигрыватель, а
        // не сущности, и без этой строки радио продолжало бы играть на экране выбора миров.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            RadioAudio.shutdown();
            ClientRadio.clear();
        });

        ParticleFactoryRegistry.getInstance().register(AutomobilityParticles.DRIFT_SMOKE.require(), DriftSmokeParticle.Factory::new);
        HudRenderCallback.EVENT.register((pose, tickDelta) -> {
            var player = Minecraft.getInstance().player;
            if (player != null && player.getVehicle() instanceof AutomobileEntity auto) {
                AutomobileHud.render(pose, player, auto, tickDelta);
            }

            // Отдельным вызовом, а не внутри render: отладку смотрят и снаружи машины — на удар
            // удобнее всего глядеть со стороны, а не из-за руля.
            AutomobileHud.renderDebug(pose);
        });

        ColorProviderRegistry.BLOCK.register(AutomobilityClient.GRASS_COLOR, AutomobilityBlocks.GRASS_OFF_ROAD.require());
        ColorProviderRegistry.ITEM.register(AutomobilityClient.GRASS_ITEM_COLOR, AutomobilityBlocks.GRASS_OFF_ROAD.require());

        SlopeBakedModel.impl = FabricSlopeBakedModel::new;

        ModelLoadingPlugin.register(ctx -> ctx.resolveModel().register(
                c -> SlopeUnbakedModel.DEFAULT_MODELS.getOrDefault(c.id(), () -> null).get()
        ));

        // Радио сводится раз в тик мира, а не только внутри тика машины: последняя машина могла
        // выгрузиться, и тогда гасить её поток было бы уже некому.
        ClientTickEvents.START_WORLD_TICK.register(world -> RadioAudio.clientTick());

        ClientTickEvents.START_WORLD_TICK.register(world -> {
            boolean isRidingAutomobile = Minecraft.getInstance().player != null &&
                    Minecraft.getInstance().player.getVehicle() instanceof AutomobileEntity;

            if (wasRidingAutomobile && !isRidingAutomobile) {
                var con = Platform.get().controller();

                con.updateMaxChargeRumbleState(false);
                con.updateOffRoadRumbleState(false);
                con.updateBoostingRumbleState(false, 0);
            }

            wasRidingAutomobile = isRidingAutomobile;
        });

        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.LAUNCH_GEL.require(), RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.AUTOMOBILE_ASSEMBLER.require(), RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.AUTOMOBILE_PRESSURE_PLATE.require(), RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.SLOPE.require(), RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.STEEP_SLOPE.require(), RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.SLOPE_WITH_DASH_PANEL.require(), RenderType.translucent());
        BlockRenderLayerMap.INSTANCE.putBlock(AutomobilityBlocks.STEEP_SLOPE_WITH_DASH_PANEL.require(), RenderType.translucent());

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(FabricAutomobileModels.INSTANCE);
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(FabricObjLoader.INSTANCE);
    }
}
