package io.github.foundationgames.automobility.item;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.key.CarKeys;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Ключ от машины: привязывает её к себе, запирает и отпирает.
 *
 * <p><b>Почему через {@link AutomobileInteractable}, а не своей веткой в
 * {@code handleInteraction}.</b> Это штатная точка расширения мода «предмет действует на машину»,
 * через неё уже работают навесное оборудование и канистра. Своя ветка была бы очередной правкой
 * класса апстрима, который придётся переносить на новые версии игры.</p>
 *
 * <p><b>Одна кнопка на два действия.</b> Первый щелчок заготовкой по ничьей машине привязывает её;
 * дальше тот же щелчок тем же ключом переключает замок. Разводить это по разным жестам не за чем:
 * привязка случается ровно один раз за жизнь машины, и спутать её с запиранием нельзя — машина уже
 * привязана либо ещё нет.</p>
 *
 * <p><b>Запереть изнутри ключом нельзя, и это не недоделка.</b> Сидящий в машине игрок по машине
 * попасть щелчком не может — он внутри её же хитбокса. Для запирания на ходу есть меню водителя.</p>
 */
public class CarKeyItem extends Item implements AutomobileInteractable {

    public CarKeyItem(Properties settings) {
        super(settings);
    }

    @Override
    public InteractionResult interactAutomobile(ItemStack stack, Player player, InteractionHand hand,
                                                AutomobileEntity automobile) {
        // Решает сервер: привязка и замок — его состояние, а клиент о чужом ключе знает только то,
        // что ему прислали. Ответ SUCCESS даёт руке взмахнуть, чтобы щелчок не выглядел провалившимся.
        if (automobile.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        if (automobile.getKeyId() == null) {
            return bind(stack, player, automobile);
        }

        if (!CarKeys.opens(stack, automobile)) {
            say(player, "dialog.automobility.key.wrongCar", automobile.getPlate());
            return InteractionResult.CONSUME;
        }

        boolean locked = !automobile.isLocked();
        automobile.setLocked(locked);
        automobile.level().playSound(null, automobile.blockPosition(),
                locked ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.IRON_DOOR_OPEN,
                SoundSource.PLAYERS, 0.5f, locked ? 1.6f : 1.4f);
        say(player, locked ? "dialog.automobility.key.locked" : "dialog.automobility.key.unlocked",
                automobile.getPlate());
        return InteractionResult.CONSUME;
    }

    /**
     * Привязка ничьей машины к заготовке.
     *
     * <p>Чужим ключом привязать нельзя: иначе одна связка открывала бы весь автопарк, а сама связка
     * росла бы сама собой при каждом случайном щелчке по чужой машине.</p>
     */
    private static InteractionResult bind(ItemStack stack, Player player, AutomobileEntity automobile) {
        if (!CarKeys.isBlank(stack)) {
            say(player, "dialog.automobility.key.notBlank", CarKeys.plateOf(stack));
            return InteractionResult.CONSUME;
        }

        var id = UUID.randomUUID();
        automobile.setKeyId(id);
        CarKeys.bind(stack, id, automobile.getPlate());

        automobile.level().playSound(null, automobile.blockPosition(), SoundEvents.ANVIL_USE,
                SoundSource.PLAYERS, 0.4f, 1.8f);
        say(player, "dialog.automobility.key.bound", automobile.getPlate());
        return InteractionResult.CONSUME;
    }

    private static void say(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(ChatFormatting.GOLD), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);

        // Номер стоит и в имени предмета, и здесь. Имя видно в связке ключей, подсказка — тому, кто
        // уже навёл курсор и хочет убедиться, что это не переименованная на наковальне подделка.
        if (CarKeys.isBlank(stack)) {
            tooltip.add(Component.translatable("tooltip.automobility.key.blank").withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("tooltip.automobility.key.plateLabel").withStyle(ChatFormatting.BLUE)
                    .append(Component.literal(CarKeys.plateOf(stack)).withStyle(ChatFormatting.DARK_GREEN)));
        }
    }
}
