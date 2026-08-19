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
import java.util.UUID;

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

                // Прочность переносится по тем же правилам, что и бензин: помятую машину нельзя
                // чинить, свернув её и поставив заново. Груза в предмете нет — навесное в состав
                // машины не входит и сворачивается отдельным предметом; груз из снимка состояния
                // забирает тот, кто отменил дроп, и восстанавливает его сам.
                d.state().flatMap(VehicleState::integrity).ifPresent(e::setIntegrity);

                // Привязка и замок переносятся вместе с предметом, иначе замок обходился бы ломом:
                // разобрал запертую машину, поставил обратно — и она уже ничья и отперта.
                d.state().flatMap(VehicleState::keyId).map(AutomobileItem::parseKeyId)
                        .ifPresent(e::setKeyId);
                d.state().flatMap(VehicleState::locked).ifPresent(e::setLocked);

                // Настройка приёмника переносится вместе с машиной: свёрнутая и поставленная
                // заново машина — та же самая, и заново настраивать в ней радио игрок не должен.
                d.state().flatMap(VehicleState::radioStation).ifPresent(e::setRadioStation);
                d.state().flatMap(VehicleState::radioUrl).ifPresent(e::setRadioUrl);
                d.state().flatMap(VehicleState::radioVolume).ifPresent(e::setRadioVolume);
            });

            context.getLevel().addFreshEntity(e);
            stack.shrink(1);
            return InteractionResult.PASS;
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * Привязка из предмета. Мусор даёт {@code null}, а не исключение: предмет-машина лежит в чужих
     * сундуках и приезжает с чужих серверов, и одна испорченная запись не должна мешать поставить
     * машину — она просто окажется ничьей.
     */
    private static @Nullable UUID parseKeyId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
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
