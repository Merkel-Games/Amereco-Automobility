package io.github.foundationgames.automobility.automobile;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.foundationgames.automobility.item.AutomobilityItems;
import io.github.foundationgames.automobility.util.AUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.Consumer;

public record AutomobileData(Optional<ResourceLocation> prefabName,
                             ResourceKey<AutomobileFrame> frame,
                             ResourceKey<AutomobileWheel> wheel,
                             ResourceKey<AutomobileEngine> engine,
                             Optional<VehicleState> state) {
    public static final String NBT_KEY = "Automobile";

    public static final Codec<AutomobileData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            ResourceLocation.CODEC.optionalFieldOf("prefab_id").forGetter(AutomobileData::prefabName),
            AutomobileFrame.CODEC.fieldOf("frame").forGetter(AutomobileData::frame),
            AutomobileWheel.CODEC.fieldOf("wheels").forGetter(AutomobileData::wheel),
            AutomobileEngine.CODEC.fieldOf("engine").forGetter(AutomobileData::engine),
            VehicleState.CODEC.optionalFieldOf("state").forGetter(AutomobileData::state)
    ).apply(inst, AutomobileData::new));

    private static final AutomobileStats stats = new AutomobileStats();

    /**
     * Заготовка из творческой вкладки: состава достаточно, состояния у неё быть не может —
     * это ещё не машина, а её описание.
     */
    public static AutomobileData prefab(ResourceLocation prefabName,
                                        ResourceKey<AutomobileFrame> frame,
                                        ResourceKey<AutomobileWheel> wheel,
                                        ResourceKey<AutomobileEngine> engine) {
        return new AutomobileData(Optional.of(prefabName), frame, wheel, engine, Optional.empty());
    }

    public static AutomobileData of(ResourceKey<AutomobileFrame> frame,
                                    ResourceKey<AutomobileWheel> wheel,
                                    ResourceKey<AutomobileEngine> engine) {
        return new AutomobileData(Optional.empty(), frame, wheel, engine, Optional.empty());
    }

    public ItemStack asStack() {
        var stack = AutomobilityItems.AUTOMOBILE.require().getDefaultInstance();
        this.write(stack);

        if (this.prefabName().isPresent()) {
            var name = this.prefabName().get();
            stack.setHoverName(Component.translatable(String.format(
                    "prefab.%s.%s", name.getNamespace(), name.getPath()
            )).withStyle(style -> style.withItalic(false)));
        }

        return stack;
    }

    public void write(ItemStack stack) {
        CODEC.encodeStart(NbtOps.INSTANCE, this).result()
                .ifPresent(tag -> stack.getOrCreateTag().put(NBT_KEY, tag));
    }

    public static Optional<AutomobileData> read(ItemStack stack) {
        var nbt = stack.getTag();
        if (nbt == null || !nbt.contains(NBT_KEY)) {
            return Optional.empty();
        }

        return CODEC.parse(NbtOps.INSTANCE, nbt.get(NBT_KEY)).result();
    }

    public void addToTooltip(@Nullable HolderLookup.Provider registries, Consumer<Component> tooltip) {
        if (Screen.hasShiftDown() && registries != null) {
            var frame = registries.lookupOrThrow(AutomobileFrame.REGISTRY).get(frame());
            var wheel = registries.lookupOrThrow(AutomobileWheel.REGISTRY).get(wheel());
            var engine = registries.lookupOrThrow(AutomobileEngine.REGISTRY).get(engine());

            stats.from(
                    frame.map(Holder.Reference::value).orElse(AutomobileFrame.EMPTY),
                    wheel.map(Holder.Reference::value).orElse(AutomobileWheel.EMPTY),
                    engine.map(Holder.Reference::value).orElse(AutomobileEngine.EMPTY)
            );
            stats.appendTexts(tooltip, stats);
        } else {
            if (prefabName().isEmpty()) {
                tooltip.accept(
                        Component.translatable("tooltip.automobility.frameLabel").withStyle(ChatFormatting.BLUE)
                                .append(Component.translatable(AutomobileFrame.getTranslationKey(frame().location())).withStyle(ChatFormatting.DARK_GREEN))
                );
                tooltip.accept(
                        Component.translatable("tooltip.automobility.wheelLabel").withStyle(ChatFormatting.BLUE)
                                .append(Component.translatable(AutomobileWheel.getTranslationKey(wheel().location())).withStyle(ChatFormatting.DARK_GREEN))
                );
                tooltip.accept(
                        Component.translatable("tooltip.automobility.engineLabel").withStyle(ChatFormatting.BLUE)
                                .append(Component.translatable(AutomobileEngine.getTranslationKey(engine().location())).withStyle(ChatFormatting.DARK_GREEN))
                );
                appendFuel(registries, tooltip);
            }
            tooltip.accept(Component.translatable("tooltip.automobility.shiftForStats").withStyle(ChatFormatting.GOLD));
        }
    }

    /**
     * Строка про бак в подсказке предмета.
     *
     * <p>Показывает остаток и ёмкость, а не одну ёмкость: свёрнутая ломом машина — это конкретная
     * машина с конкретным недоливом, и игрок, который её ставит, должен видеть, доедет ли он до
     * колонки. Остатка нет только у заготовок и у предметов, сделанных до появления баков; там
     * честнее показать одну ёмкость, чем выдумать за машину полный бак.</p>
     *
     * <p>Ёмкость лежит в динамическом реестре, а он приходит с сервера. Без {@code registries}
     * (подсказка нарисована вне мира) строки не будет вовсе — соврать хуже, чем промолчать.</p>
     */
    private void appendFuel(@Nullable HolderLookup.Provider registries, Consumer<Component> tooltip) {
        if (registries == null) {
            return;
        }

        float capacity = registries.lookupOrThrow(AutomobileFrame.REGISTRY).get(frame())
                .map(Holder.Reference::value).orElse(AutomobileFrame.EMPTY).fuelCapacity();
        if (!(capacity > 0)) {
            return;
        }

        var remaining = state().flatMap(VehicleState::fuel);
        var readout = remaining
                .map(fuel -> Component.translatable("tooltip.automobility.fuelReadout",
                        AUtils.DEC_ONE_PLACE.format(fuel), AUtils.DEC_ONE_PLACE.format(capacity)))
                .orElseGet(() -> Component.translatable("tooltip.automobility.fuelCapacityReadout",
                        AUtils.DEC_ONE_PLACE.format(capacity)));

        tooltip.accept(Component.translatable("tooltip.automobility.fuelLabel").withStyle(ChatFormatting.BLUE)
                .append(readout.withStyle(ChatFormatting.DARK_GREEN)));
    }
}
