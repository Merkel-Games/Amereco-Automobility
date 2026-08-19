package io.github.foundationgames.automobility.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.entity.VehiclePlate;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import io.github.foundationgames.automobility.platform.Platform;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Серверные команды мода — {@code /automobility}.
 *
 * <p>До этого класса у мода не было ни одной серверной команды, а значит и способа проверить
 * что-либо на выделенном сервере, кроме как посмотреть глазами из клиента. Поэтому первыми сделаны
 * не самые эффектные подкоманды, а те, на которые обопрётся проверка всего остального:
 * {@code info}, {@code list}, {@code remove}, {@code reload}.</p>
 *
 * <p><b>Почему полное имя {@code /automobility}, а не {@code /car}.</b> Мод публичный и живёт рядом
 * с чужими плагинами; короткое имя почти наверняка с чем-нибудь столкнётся. Клиентская
 * {@code /automobilityc} из апстрима остаётся отдельно и не трогается.</p>
 *
 * <p><b>Две ловушки, заложенные в устройство с самого начала.</b> Первая: команды на живом сервере
 * подают через RCON, а у консольного источника {@code getLevel()} может не быть осмысленного мира —
 * поэтому машину ищем по всем измерениям сервера, а не в «текущем». Вторая: Brigadier проглатывает
 * исключение обработчика и печатает безликое «An unexpected error occurred» без стека — поэтому тела
 * подкоманд обёрнуты в {@link #guard}, который пишет причину в лог.</p>
 */
public final class AutomobilityCommand {

    /** Ниже этого игрок не увидит подкоманду вовсе. Второй уровень — обычный оператор. */
    private static final int OP_LEVEL = 2;

    private AutomobilityCommand() {
    }

    public static void init() {
        Platform.get().registerServerCommand((dispatcher, buildContext) ->
                dispatcher.register(build()));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("automobility")
                .requires(source -> source.hasPermission(OP_LEVEL))
                .then(Commands.literal("info")
                        .then(Commands.argument("plate", StringArgumentType.word())
                                .executes(ctx -> guard(ctx, () -> info(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "plate"))))))
                .then(Commands.literal("list")
                        .executes(ctx -> guard(ctx, () -> list(ctx.getSource(), -1)))
                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(0))
                                .executes(ctx -> guard(ctx, () -> list(ctx.getSource(),
                                        DoubleArgumentType.getDouble(ctx, "radius"))))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("plate", StringArgumentType.word())
                                .executes(ctx -> guard(ctx, () -> remove(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "plate"))))))
                .then(Commands.literal("reload")
                        .executes(ctx -> guard(ctx, () -> reload(ctx.getSource()))));
    }

    // ── подкоманды ──────────────────────────────────────────────────────────

    private static int info(CommandSourceStack source, String rawPlate) {
        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return 0;
        }

        var found = findByPlate(source, plate);
        if (found == null) {
            source.sendFailure(Component.translatable("command.automobility.notFound", plate));
            return 0;
        }

        source.sendSuccess(() -> Component.translatable("command.automobility.info.header", plate)
                .withStyle(ChatFormatting.GOLD), false);
        line(source, "command.automobility.info.frame", found.getFrameKey().location().toString());
        line(source, "command.automobility.info.wheels", found.getWheelKey().location().toString());
        line(source, "command.automobility.info.engine", found.getEngineKey().location().toString());
        line(source, "command.automobility.info.world", found.level().dimension().location().toString());
        line(source, "command.automobility.info.pos", String.format(Locale.ROOT, "%.1f %.1f %.1f",
                found.getX(), found.getY(), found.getZ()));
        line(source, "command.automobility.info.speed", String.format(Locale.ROOT, "%.3f", found.getHSpeed()));

        var driver = found.getControllingPassenger();
        line(source, "command.automobility.info.driver", driver == null
                ? "—" : driver.getName().getString());
        line(source, "command.automobility.info.passengers",
                Integer.toString(Math.max(0, found.getPassengers().size() - (driver == null ? 0 : 1))));

        return 1;
    }

    private static int list(CommandSourceStack source, double radius) {
        var found = new ArrayList<AutomobileEntity>();

        if (radius >= 0) {
            // Радиус имеет смысл только там, где есть точка отсчёта. У консольного источника
            // позиция — это ноль координат мира по умолчанию, и молча искать вокруг неё было бы
            // враньём: команда честно требует радиус применять из мира.
            var level = source.getLevel();
            var at = source.getPosition();
            found.addAll(level.getEntitiesOfClass(AutomobileEntity.class,
                    new AABB(at.subtract(radius, radius, radius), at.add(radius, radius, radius))));
            found.sort(Comparator.comparingDouble(e -> e.distanceToSqr(at)));
        } else {
            for (var level : source.getServer().getAllLevels()) {
                for (var entity : level.getAllEntities()) {
                    if (entity instanceof AutomobileEntity automobile) {
                        found.add(automobile);
                    }
                }
            }
        }

        if (found.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.automobility.list.empty"), false);
            return 0;
        }

        source.sendSuccess(() -> Component.translatable("command.automobility.list.header", found.size())
                .withStyle(ChatFormatting.GOLD), false);
        for (var automobile : found) {
            var text = String.format(Locale.ROOT, "%s  %s  %.0f %.0f %.0f",
                    plateOrPending(automobile),
                    automobile.level().dimension().location(),
                    automobile.getX(), automobile.getY(), automobile.getZ());
            source.sendSuccess(() -> Component.literal("  " + text), false);
        }

        return found.size();
    }

    private static int remove(CommandSourceStack source, String rawPlate) {
        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return 0;
        }

        var found = findByPlate(source, plate);
        if (found == null) {
            source.sendFailure(Component.translatable("command.automobility.notFound", plate));
            return 0;
        }

        // Убрать командой — не то же самое, что разбить: детали не сыплются. Слушатели при этом
        // всё равно узнают о судьбе машины, иначе снаружи останется запись о машине, которой нет.
        found.destroyAutomobile(false, Entity.RemovalReason.DISCARDED, AutomobilityEvents.Cause.COMMAND);
        source.sendSuccess(() -> Component.translatable("command.automobility.removed", plate), true);
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        boolean ok = AutomobilityConfig.load();
        if (ok) {
            source.sendSuccess(() -> Component.translatable("command.automobility.reloaded"), true);
            return 1;
        }

        source.sendFailure(Component.translatable("command.automobility.reloadFailed"));
        return 0;
    }

    // ── вспомогательное ─────────────────────────────────────────────────────

    /**
     * Ищет машину по номеру во всех измерениях сервера.
     *
     * <p>Именно во всех, а не в мире источника: команду подают из консоли и по RCON, где «текущего
     * мира» нет, а машина, которую ищут, может стоять в любом измерении. Перебор дешёвый — машин на
     * сервере десятки, а не тысячи, и обход идёт только по загруженным сущностям.</p>
     */
    private static AutomobileEntity findByPlate(CommandSourceStack source, String plate) {
        for (ServerLevel level : source.getServer().getAllLevels()) {
            for (var entity : level.getAllEntities()) {
                if (entity instanceof AutomobileEntity automobile && plate.equals(automobile.getPlate())) {
                    return automobile;
                }
            }
        }
        return null;
    }

    private static String plateOrPending(AutomobileEntity automobile) {
        var plate = automobile.getPlate();
        return plate.isEmpty() ? "???-???" : plate;
    }

    private static void line(CommandSourceStack source, String key, String value) {
        source.sendSuccess(() -> Component.translatable(key)
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(value).withStyle(ChatFormatting.WHITE)), false);
    }

    /**
     * Обёртка вокруг тела подкоманды.
     *
     * <p>Brigadier ловит исключение обработчика и показывает игроку «An unexpected error occurred»
     * вообще без стека — отладить по такому сообщению нельзя ничего. Здесь причина уходит в лог,
     * а игрок получает внятный отказ.</p>
     */
    private static int guard(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx,
                             Body body) {
        try {
            return body.run();
        } catch (Throwable t) {
            Automobility.LOG.error("Команда /{} упала", ctx.getInput(), t);
            ctx.getSource().sendFailure(Component.translatable("command.automobility.crashed"));
            return 0;
        }
    }

    @FunctionalInterface
    private interface Body {
        int run() throws Exception;
    }
}
