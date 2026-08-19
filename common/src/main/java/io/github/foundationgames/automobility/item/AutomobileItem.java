package io.github.foundationgames.automobility.item;

import io.github.foundationgames.automobility.automobile.AutomobileData;
import io.github.foundationgames.automobility.automobile.VehicleState;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.entity.AutomobilityEntities;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AutomobileItem extends Item implements CustomCreativeOutput {
    public static final List<AutomobileData> PREFABS = new ArrayList<>();

    public AutomobileItem(Properties settings) {
        super(settings);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!context.getLevel().isClientSide()) {
            var stack = context.getItemInHand();
            var data = AutomobileData.read(stack);
            var e = new AutomobileEntity(AutomobilityEntities.AUTOMOBILE.require(), context.getLevel());
            var pos = context.getClickLocation();
            e.moveTo(pos.x, pos.y, pos.z, context.getHorizontalDirection().toYRot(), 0);

            data.ifPresent(d -> {
                e.setComponents(d.frame(), d.wheel(), d.engine());

                // Номер переносится вместе с предметом: снаружи мода машину привязывают к
                // парковочному месту, и эта привязка не должна рваться от того, что машину
                // подняли в инвентарь и поставили обратно. Заготовки из творческой вкладки
                // состояния не несут — такая машина получит номер как новая.
                d.state().filter(VehicleState::hasPlate).ifPresent(s -> e.setPlate(s.plate()));

                // Топливо переносится отдельно от номера: у заготовки из творческой вкладки номера
                // нет, а бак у поставленной машины должен появиться полным — этим займётся сама
                // машина в первом тике, если здесь ей ничего не сказали.
                d.state().flatMap(VehicleState::fuel).ifPresent(e::setFuel);
            });

            context.getLevel().addFreshEntity(e);
            stack.shrink(1);
            return InteractionResult.PASS;
        }
        return InteractionResult.SUCCESS;
    }

    public static void addPrefabs(AutomobileData ... prefabs) {
        PREFABS.addAll(Arrays.asList(prefabs));
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level world, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        AutomobileData.read(stack).ifPresent(data ->
                data.addToTooltip(world != null ? world.registryAccess() : null, tooltipComponents::add));

        super.appendHoverText(stack, world, tooltipComponents, tooltipFlag);
    }

    @Override
    public void provideCreativeOutput(CreativeModeTab.Output output, HolderLookup.Provider registries) {
        for (var prefab : PREFABS) {
            output.accept(prefab.asStack());
        }
    }
}
