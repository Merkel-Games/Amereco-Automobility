package io.github.foundationgames.automobility.item;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.fuel.FuelPumps;
import io.github.foundationgames.automobility.fuel.FuelTank;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Канистра — основной способ носить топливо в руках.
 *
 * <p><b>Почему она реализует {@link AutomobileInteractable}, а не заводит свою ветку в
 * {@code handleInteraction}.</b> Этот интерфейс — штатная точка расширения мода «предмет действует
 * на машину»: через неё уже работает установка навесного оборудования. Отдельная ветка в
 * {@code AutomobileEntity} была бы четвёртым способом сделать то же самое в классе апстрима,
 * который придётся переносить на новые версии.</p>
 *
 * <p><b>Наливает всегда, независимо от колонок и разрешений.</b> Канистру наполняют у колонки, и
 * именно там решается, вправе ли человек получить топливо. Заставлять её спрашивать разрешение
 * второй раз, уже вдали от заправки, значило бы, что в машину, заглохшую посреди дороги, не
 * залить принесённое ведро.</p>
 */
public class FuelCanisterItem extends Item implements AutomobileInteractable {

    /** Сколько литров держит канистра. Двадцать пять баков стандартной машины — это канистра, а не бочка. */
    public static final float CAPACITY = 1000f;

    private static final String FUEL = "fuel";

    public FuelCanisterItem(Properties settings) {
        super(settings);
    }

    public static float fuelOf(ItemStack stack) {
        var tag = stack.getTag();
        if (tag == null) {
            return 0;
        }
        float fuel = tag.getFloat(FUEL);
        return Float.isFinite(fuel) ? Mth.clamp(fuel, 0, CAPACITY) : 0;
    }

    public static void setFuel(ItemStack stack, float litres) {
        stack.getOrCreateTag().putFloat(FUEL, Mth.clamp(Float.isFinite(litres) ? litres : 0, 0, CAPACITY));
    }

    public static float room(ItemStack stack) {
        return CAPACITY - fuelOf(stack);
    }

    @Override
    public InteractionResult interactAutomobile(ItemStack stack, Player player, InteractionHand hand,
                                                AutomobileEntity automobile) {
        // Клиент видит содержимое канистры (стак синхронизирован), но бак машины подрезает сервер —
        // и только он вправе решить, сколько на самом деле влилось.
        if (automobile.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        float have = fuelOf(stack);
        if (have <= 0) {
            say(player, "dialog.automobility.canister.empty");
            return InteractionResult.CONSUME;
        }

        float poured = FuelPumps.pour(automobile, have);
        if (poured <= 0) {
            say(player, "dialog.automobility.canister.full", automobile.getPlate());
            return InteractionResult.CONSUME;
        }

        setFuel(stack, have - poured);
        automobile.level().playSound(null, automobile.blockPosition(), SoundEvents.BUCKET_EMPTY,
                SoundSource.PLAYERS, 0.8f, 1.2f);
        say(player, "dialog.automobility.canister.poured", automobile.getPlate(),
                String.format(Locale.ROOT, "%.1f", poured),
                String.format(Locale.ROOT, "%.1f", automobile.getFuel()),
                String.format(Locale.ROOT, "%.1f", FuelTank.capacityOf(automobile)));
        return InteractionResult.CONSUME;
    }

    private static void say(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(ChatFormatting.GOLD), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.automobility.fuelLabel").withStyle(ChatFormatting.GRAY)
                .append(Component.translatable("tooltip.automobility.fuelReadout",
                        String.format(Locale.ROOT, "%.0f", fuelOf(stack)),
                        String.format(Locale.ROOT, "%.0f", CAPACITY)).withStyle(ChatFormatting.WHITE)));
    }

    // Полоска под значком — единственный способ увидеть остаток, не наводя курсор. Для канистры это
    // важнее, чем для инструмента: пустая и полная канистры выглядят одинаково.

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return fuelOf(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13 * fuelOf(stack) / CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0xE8A33D;
    }
}
