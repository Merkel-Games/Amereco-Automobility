package io.github.foundationgames.automobility.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.debug.DebugSubscriptions;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.entity.VehiclePlate;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import io.github.foundationgames.automobility.fuel.FuelTank;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.util.network.CommonPackets;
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
                .then(Commands.literal("set")
                        .then(Commands.argument("plate", StringArgumentType.word())
                                .then(Commands.literal("fuel")
                                        .then(Commands.argument("litres", FloatArgumentType.floatArg(0))
                                                .executes(ctx -> guard(ctx, () -> setFuel(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        FloatArgumentType.getFloat(ctx, "litres"))))))))
                .then(Commands.literal("reload")
                        .executes(ctx -> guard(ctx, () -> reload(ctx.getSource()))))
                .then(Commands.literal("debug")
                        .executes(ctx -> guard(ctx, () -> debugStatus(ctx.getSource())))
                        .then(Commands.literal("off")
                                .executes(ctx -> guard(ctx, () -> debugOff(ctx.getSource()))))
                        .then(Commands.literal("hud")
                                .executes(ctx -> guard(ctx, () -> debugChannels(ctx.getSource(),
                                        DebugSubscriptions.HUD))))
                        .then(Commands.literal("world")
                                .executes(ctx -> guard(ctx, () -> debugChannels(ctx.getSource(),
                                        DebugSubscriptions.WORLD))))
                        .then(Commands.literal("all")
                                .executes(ctx -> guard(ctx, () -> debugChannels(ctx.getSource(),
                                        DebugSubscriptions.ALL))))
                        .then(Commands.literal("follow")
                                // Литерал стоит рядом с аргументом, а не вместо него: Brigadier
                                // разбирает литералы раньше аргументов, поэтому «follow off» никогда
                                // не будет принято за номер машины «OFF».
                                .then(Commands.literal("off")
                                        .executes(ctx -> guard(ctx, () -> debugFollow(ctx.getSource(), null))))
                                .then(Commands.argument("plate", StringArgumentType.word())
                                        .executes(ctx -> guard(ctx, () -> debugFollow(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "plate")))))));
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
        line(source, "command.automobility.info.fuel", String.format(Locale.ROOT, "%.1f/%.1f",
                found.getFuel(), FuelTank.capacityOf(found)));

        line(source, "command.automobility.info.grip", String.format(Locale.ROOT, "%.3f", found.getGrip()));
        line(source, "command.automobility.info.ground",
                found.automobileOnGround() ? "+" : "−");
        line(source, "command.automobility.info.wall", found.isTouchingWall() ? "+" : "−");
        line(source, "command.automobility.info.addedVelocity", String.format(Locale.ROOT,
                "%.4f %.4f %.4f", found.getAddedVelocity().x(), found.getAddedVelocity().y(),
                found.getAddedVelocity().z()));

        var driver = found.getControllingPassenger();
        line(source, "command.automobility.info.driver", driver == null
                ? "—" : driver.getName().getString());
        line(source, "command.automobility.info.passengers",
                Integer.toString(Math.max(0, found.getPassengers().size() - (driver == null ? 0 : 1))));

        // Последний удар печатается здесь, а не отдельной подкомандой: на выделенном сервере это
        // единственный способ увидеть числа удара глазами, не имея ни клиента, ни включённого
        // журнала. По ним и выбираются пороги урона.
        var last = found.getLastCollision();
        if (last == null) {
            line(source, "command.automobility.info.lastHit", "—");
        } else {
            var hit = last.context();
            line(source, "command.automobility.info.lastHit", hit.kind().toString());
            line(source, "command.automobility.info.hitAge", Integer.toString(found.ticksSinceCollision()));
            line(source, "command.automobility.info.hitSpeed", String.format(Locale.ROOT, "%.4f", hit.speed()));
            line(source, "command.automobility.info.hitDepth", String.format(Locale.ROOT,
                    "x=%.4f z=%.4f |d|=%.4f", hit.depth().x(), hit.depth().z(), hit.depth().length()));
            line(source, "command.automobility.info.hitVelocity", String.format(Locale.ROOT,
                    "%.4f %.4f %.4f |v|=%.4f", hit.velocity().x(), hit.velocity().y(),
                    hit.velocity().z(), hit.velocity().length()));
            line(source, "command.automobility.info.hitInertia", String.format(Locale.ROOT, "%.3f", hit.inertia()));
            line(source, "command.automobility.info.hitPos", String.format(Locale.ROOT, "%.2f %.2f %.2f",
                    hit.pos().x(), hit.pos().y(), hit.pos().z()));
        }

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

    /**
     * Заливает в бак заданное число литров.
     *
     * <p>Подкоманда появилась раньше бензоколонок нарочно: без неё проверить, что двигатель глохнет
     * на нуле, можно только выкатав полный бак — то есть десятью минутами реального времени на один
     * прогон. Она же останется и после колонок: администратору нужен способ вернуть машину на ход,
     * не строя рядом заправку.</p>
     */
    private static int setFuel(CommandSourceStack source, String rawPlate, float litres) {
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

        // Машина сама подрежет значение по ёмкости рамы, поэтому отвечаем тем, что получилось,
        // а не тем, что просили: «залил 500, вижу 40» — вопрос, а не ответ.
        found.setFuel(litres);
        float actual = found.getFuel();
        source.sendSuccess(() -> Component.translatable("command.automobility.fuelSet", plate,
                String.format(Locale.ROOT, "%.1f", actual),
                String.format(Locale.ROOT, "%.1f", FuelTank.capacityOf(found))), true);
        return 1;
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

    // ── отладка ─────────────────────────────────────────────────────────────

    /**
     * Показывает, что сейчас включено. Единственная подкоманда отладки, работающая из консоли:
     * каналы и подписка привязаны к игроку, а вот «сколько всего подписчиков и сколько ушло снимков»
     * — вопрос к серверу, и задают его как раз с консоли, когда отладка почему-то молчит.
     */
    private static int debugStatus(CommandSourceStack source) {
        var config = AutomobilityConfig.get();

        source.sendSuccess(() -> Component.translatable("command.automobility.debug.header")
                .withStyle(ChatFormatting.GOLD), false);

        var player = source.getPlayer();
        if (player == null) {
            line(source, "command.automobility.debug.channels", "—");
            line(source, "command.automobility.debug.following", "—");
        } else {
            var subscription = DebugSubscriptions.get(player);
            line(source, "command.automobility.debug.channels", describeChannels(subscription.channels()));
            line(source, "command.automobility.debug.following",
                    subscription.following() ? subscription.plate() : "—");
        }

        line(source, "command.automobility.debug.subscribers",
                Integer.toString(DebugSubscriptions.count(source.getServer())));
        line(source, "command.automobility.debug.snapshots",
                Long.toString(DebugSubscriptions.snapshotsSent()));
        line(source, "command.automobility.debug.period", Integer.toString(config.debugSnapshotTicks));
        line(source, "command.automobility.debug.logging",
                Boolean.toString(config.debugLogCollisions));

        return 1;
    }

    private static int debugChannels(CommandSourceStack source, int channels) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("command.automobility.playerOnly"));
            return 0;
        }

        var subscription = DebugSubscriptions.setChannels(player, channels);
        CommonPackets.sendDebugChannelsPacket(player, subscription.channels(), subscription.plate());

        source.sendSuccess(() -> Component.translatable("command.automobility.debug.set",
                describeChannels(channels)), false);
        return 1;
    }

    private static int debugOff(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("command.automobility.playerOnly"));
            return 0;
        }

        DebugSubscriptions.clear(player);
        CommonPackets.sendDebugChannelsPacket(player, 0, "");

        source.sendSuccess(() -> Component.translatable("command.automobility.debug.cleared"), false);
        return 1;
    }

    /** @param rawPlate номер машины либо {@code null}, если подписку снимают */
    private static int debugFollow(CommandSourceStack source, String rawPlate) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("command.automobility.playerOnly"));
            return 0;
        }

        if (rawPlate == null) {
            var subscription = DebugSubscriptions.follow(player, "");
            CommonPackets.sendDebugChannelsPacket(player, subscription.channels(), subscription.plate());
            source.sendSuccess(() -> Component.translatable("command.automobility.debug.unfollowed"), false);
            return 1;
        }

        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return 0;
        }

        // Машину ищем сразу, чтобы не подписаться молча на несуществующий номер и потом гадать,
        // почему снимки не идут. Но подписка от найденности не зависит: машину могли выгрузить
        // вместе с чанком, а вернувшись, она будет той же самой.
        if (findByPlate(source, plate) == null) {
            source.sendFailure(Component.translatable("command.automobility.notFound", plate));
            return 0;
        }

        var subscription = DebugSubscriptions.follow(player, plate);
        CommonPackets.sendDebugChannelsPacket(player, subscription.channels(), subscription.plate());

        source.sendSuccess(() -> Component.translatable("command.automobility.debug.following.set", plate), false);
        return 1;
    }

    private static String describeChannels(int channels) {
        if (channels == 0) {
            return "off";
        }
        if (channels == DebugSubscriptions.ALL) {
            return "all";
        }
        return (channels & DebugSubscriptions.HUD) != 0 ? "hud" : "world";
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
