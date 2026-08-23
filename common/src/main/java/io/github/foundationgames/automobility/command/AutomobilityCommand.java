package io.github.foundationgames.automobility.command;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.automobile.AutomobileEngine;
import io.github.foundationgames.automobility.automobile.AutomobileFrame;
import io.github.foundationgames.automobility.automobile.AutomobileWheel;
import io.github.foundationgames.automobility.block.entity.FuelPumpBlockEntity;
import io.github.foundationgames.automobility.chassis.Chassis;
import io.github.foundationgames.automobility.damage.Integrity;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.debug.DebugSubscriptions;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.entity.AutomobilityEntities;
import io.github.foundationgames.automobility.entity.VehiclePlate;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import io.github.foundationgames.automobility.fuel.FuelPumps;
import io.github.foundationgames.automobility.fuel.FuelTank;
import io.github.foundationgames.automobility.fuel.PumpAuthorizations;
import io.github.foundationgames.automobility.key.CarKeys;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.radio.CarRadio;
import io.github.foundationgames.automobility.radio.RadioStations;
import io.github.foundationgames.automobility.seat.Seats;
import io.github.foundationgames.automobility.util.network.CommonPackets;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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
        Platform.get().registerServerCommand((dispatcher, buildContext) -> {
            dispatcher.register(build());
            // Регистрация команд — самая ранняя точка, где реестры блоков и предметов уже заполнены,
            // а конфиг уже прочитан. Списки колонок и топлива разбираются здесь ради одного: чтобы
            // опечатка в них попала в журнал при поднятии сервера, а не при первой заправке.
            FuelPumps.warmUp();
        });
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
                                                        FloatArgumentType.getFloat(ctx, "litres"))))))
                                .then(Commands.literal("integrity")
                                        .then(Commands.argument("points", FloatArgumentType.floatArg(0))
                                                .executes(ctx -> guard(ctx, () -> setIntegrity(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        FloatArgumentType.getFloat(ctx, "points"))))))
                                .then(Commands.literal("locked")
                                        .then(Commands.argument("locked", BoolArgumentType.bool())
                                                .executes(ctx -> guard(ctx, () -> setLocked(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        BoolArgumentType.getBool(ctx, "locked"))))))
                                // greedyString, а не word: в адресе есть «:» и «/», которых в
                                // наборе символов word нет вовсе — станция бы включалась, а адрес
                                // не разбирался, и выглядело бы это как избирательная поломка.
                                .then(Commands.literal("radio")
                                        .then(Commands.argument("station", StringArgumentType.greedyString())
                                                .suggests(RADIO_SUGGESTIONS)
                                                .executes(ctx -> guard(ctx, () -> setRadio(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        StringArgumentType.getString(ctx, "station"))))))))
                .then(Commands.literal("seat")
                        .then(Commands.argument("plate", StringArgumentType.word())
                                .then(Commands.argument("seat", IntegerArgumentType.integer(0))
                                        .then(Commands.argument("target", EntityArgument.entity())
                                                .executes(ctx -> guard(ctx, () -> seat(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        IntegerArgumentType.getInteger(ctx, "seat"),
                                                        EntityArgument.getEntity(ctx, "target"))))))))
                .then(Commands.literal("repair")
                        .then(Commands.argument("plate", StringArgumentType.word())
                                .executes(ctx -> guard(ctx, () -> repair(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "plate"), -1)))
                                .then(Commands.argument("points", FloatArgumentType.floatArg(0))
                                        .executes(ctx -> guard(ctx, () -> repair(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "plate"),
                                                FloatArgumentType.getFloat(ctx, "points")))))))
                .then(Commands.literal("key")
                        .then(Commands.literal("give")
                                .then(Commands.argument("plate", StringArgumentType.word())
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(ctx -> guard(ctx, () -> keyGive(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        EntityArgument.getPlayer(ctx, "player")))))))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("plate", StringArgumentType.word())
                                        .executes(ctx -> guard(ctx, () -> keyReset(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "plate")))))))
                .then(spawn())
                .then(Commands.literal("pump")
                        // Колонка адресуется координатой, а не своим номером: она неподвижна,
                        // координата у неё уже есть и её видно в игре по F3. Второй вид номеров
                        // рядом с номерами машин пришлось бы где-то хранить и кому-то показывать.
                        .then(Commands.literal("scan")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> guard(ctx, () -> pumpScan(ctx.getSource(),
                                                pumpPos(ctx), -1)))
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(0))
                                                .executes(ctx -> guard(ctx, () -> pumpScan(ctx.getSource(),
                                                        pumpPos(ctx),
                                                        DoubleArgumentType.getDouble(ctx, "radius")))))))
                        .then(Commands.literal("grant")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .then(Commands.argument("plate", StringArgumentType.word())
                                                .executes(ctx -> guard(ctx, () -> pumpGrant(ctx.getSource(),
                                                        pumpPos(ctx),
                                                        StringArgumentType.getString(ctx, "plate"),
                                                        PumpAuthorizations.UNLIMITED)))
                                                .then(Commands.argument("litres", FloatArgumentType.floatArg(0))
                                                        .executes(ctx -> guard(ctx, () -> pumpGrant(ctx.getSource(),
                                                                pumpPos(ctx),
                                                                StringArgumentType.getString(ctx, "plate"),
                                                                FloatArgumentType.getFloat(ctx, "litres"))))))))
                        .then(Commands.literal("revoke")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .then(Commands.argument("plate", StringArgumentType.word())
                                                .executes(ctx -> guard(ctx, () -> pumpRevoke(ctx.getSource(),
                                                        pumpPos(ctx),
                                                        StringArgumentType.getString(ctx, "plate")))))))
                        .then(Commands.literal("fill")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .then(Commands.argument("plate", StringArgumentType.word())
                                                .then(Commands.argument("litres", FloatArgumentType.floatArg(0))
                                                        .executes(ctx -> guard(ctx, () -> pumpFill(ctx.getSource(),
                                                                pumpPos(ctx),
                                                                StringArgumentType.getString(ctx, "plate"),
                                                                FloatArgumentType.getFloat(ctx, "litres")))))))))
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

    /**
     * {@code /automobility spawn <рама> <колёса> <двигатель> [где] [измерение] [key <игрок>]}.
     *
     * <p>Создать машину и тут же выдать на неё ключ названному игроку — то, ради чего подкоманда и
     * появилась: снаружи мода машину выдают за деньги, и выдача без ключа означала бы, что
     * купленную машину заводит кто угодно.</p>
     *
     * <p><b>Про типы аргументов.</b> Идентификаторы частей берутся
     * {@link ResourceLocationArgument}, а не строкой: в наборе символов
     * {@code StringArgumentType.word()} нет ни двоеточия, ни косой черты, и
     * {@code automobility:standard_red} такой аргумент просто не разберёт.</p>
     *
     * <p><b>Про необязательные хвосты.</b> Brigadier не знает необязательных аргументов, поэтому
     * каждый допустимый хвост — своя ветка со своим {@code executes}. Ветка {@code key} подвешена
     * ко всем трём длинам, чтобы ключ можно было выдать независимо от того, указали координаты и
     * измерение или положились на источник.</p>
     */
    private static LiteralArgumentBuilder<CommandSourceStack> spawn() {
        return Commands.literal("spawn")
                .then(Commands.argument("frame", ResourceLocationArgument.id())
                        .suggests(suggestions(AutomobileFrame.REGISTRY))
                        .then(Commands.argument("wheel", ResourceLocationArgument.id())
                                .suggests(suggestions(AutomobileWheel.REGISTRY))
                                .then(Commands.argument("engine", ResourceLocationArgument.id())
                                        .suggests(suggestions(AutomobileEngine.REGISTRY))
                                        .executes(ctx -> guard(ctx, () -> spawn(ctx)))
                                        .then(keyBranch())
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(ctx -> guard(ctx, () -> spawn(ctx)))
                                                .then(keyBranch())
                                                .then(Commands.argument("dimension", DimensionArgument.dimension())
                                                        .executes(ctx -> guard(ctx, () -> spawn(ctx)))
                                                        .then(keyBranch()))))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> keyBranch() {
        return Commands.literal("key")
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> guard(ctx, () -> spawn(ctx))));
    }

    /**
     * Подсказки по содержимому динамического реестра.
     *
     * <p>Реестр берётся у источника команды, а не из статики: рамы, колёса и двигатели приезжают
     * датапаком и у каждого мира свои. Список, собранный один раз при запуске, врал бы после
     * {@code /reload} и на втором мире того же сервера.</p>
     */
    private static <T> SuggestionProvider<CommandSourceStack> suggestions(ResourceKey<Registry<T>> registry) {
        return (ctx, builder) -> SharedSuggestionProvider.suggestResource(
                ctx.getSource().registryAccess().registryOrThrow(registry).keySet(), builder);
    }

    // ── подкоманды ──────────────────────────────────────────────────────────

    /**
     * Подсказки к {@code set … radio}: «off» и станции конфига. Адрес не подсказывается — его
     * набирают целиком, и подсказать тут нечего.
     */
    private static final SuggestionProvider<CommandSourceStack> RADIO_SUGGESTIONS = (ctx, builder) -> {
        var options = new ArrayList<String>();
        options.add("off");
        RadioStations.all().forEach(station -> options.add(station.id()));
        return SharedSuggestionProvider.suggest(options, builder);
    };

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

        // Профиль печатается двумя строками: сперва имя рода техники, потом разобранные флаги.
        // Одного имени мало — по нему не видно, что именно оно значит в этом мире: профиль приезжает
        // датапаком, и «automobility:bicycle» у соседа может быть переопределён до неузнаваемости.
        // Наклон печатается уже разрешённым: у профиля он бывает «как раньше», то есть по числу
        // колёс, и вопрос «наклонится ли вот эта машина» иначе не имеет ответа.
        var chassis = found.getChassis();
        line(source, "command.automobility.info.chassis", found.getFrame().chassis().location().toString());
        line(source, "command.automobility.info.chassisProfile", Component.translatable(
                "command.automobility.info.chassisProfile.value",
                mark(chassis.powered()), mark(chassis.consumesFuel()),
                mark(Chassis.leans(chassis, found.getFrame())), mark(chassis.driftAllowed()),
                mark(chassis.pushToStart()), String.format(Locale.ROOT, "%.2f", Chassis.speedScale(chassis)),
                mark(chassis.silent()),
                String.format(Locale.ROOT, "%.2f", Chassis.jumpStrength(found))));

        // Спокойная скорость — единственное число, по которому видно действие max_speed_scale, и
        // печатается она в блоках в секунду: тиковая дробь в ответе команды нечитаема.
        line(source, "command.automobility.info.topSpeed", String.format(Locale.ROOT, "%.2f",
                found.getStats().getComfortableSpeed() * 20));
        line(source, "command.automobility.info.world", found.level().dimension().location().toString());
        line(source, "command.automobility.info.pos", String.format(Locale.ROOT, "%.1f %.1f %.1f",
                found.getX(), found.getY(), found.getZ()));
        line(source, "command.automobility.info.speed", String.format(Locale.ROOT, "%.3f", found.getHSpeed()));
        line(source, "command.automobility.info.fuel", String.format(Locale.ROOT, "%.1f/%.1f",
                found.getFuel(), FuelTank.capacityOf(found)));

        // Прочность печатается и числом, и стадией. Число нужно тому, кто крутит пороги урона;
        // стадия — тому, кто разбирается, почему машина не заводится: «15 из 100» и «заглохла»
        // это одно и то же, но второе не требует помнить, где именно проходит порог.
        if (Integrity.tracked(found)) {
            line(source, "command.automobility.info.integrity", String.format(Locale.ROOT,
                    "%.1f/%.1f (%.0f%%)", found.getIntegrity(), Integrity.maxOf(found),
                    Integrity.level(found) * 100));
            line(source, "command.automobility.info.condition", Component.translatable(
                    Integrity.stalled(found) ? "command.automobility.info.condition.stalled"
                            : Integrity.smoking(found) ? "command.automobility.info.condition.smoking"
                            : "command.automobility.info.condition.intact"));
        } else {
            line(source, "command.automobility.info.integrity", "—");
        }

        // Замок и привязка — рядом, потому что смотрят на них вместе: «не заводится» это либо
        // «нет ключа», либо «заперта», и различить их иначе неоткуда. Сам UUID не печатается: это
        // секрет, а его владелец узнаётся по номеру, который на ключе и написан.
        line(source, "command.automobility.info.lock", Component.translatable(found.isLocked()
                ? "command.automobility.info.lock.locked"
                : "command.automobility.info.lock.unlocked"));
        line(source, "command.automobility.info.key",
                found.getKeyId() == null ? "—" : found.getPlate());

        // Приёмник печатается двумя строками — что играет и как громко. Адрес показан целиком:
        // его задал оператор, и увидеть, что именно он задал, — единственный способ понять,
        // почему из машины ничего не слышно.
        line(source, "command.automobility.info.radio", CarRadio.describe(found));
        line(source, "command.automobility.info.radioVolume", String.format(Locale.ROOT, "%.0f%%",
                found.getRadioVolume() * 100));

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

        // Раскладка печатается целиком, а не одним числом занятых мест: выбор места проверяется
        // именно вопросом «кто на каком», и без ответа на него отличить «сел на пятое» от «сел на
        // первое» на выделенном сервере нечем.
        int seats = Seats.count(found);
        line(source, "command.automobility.info.seats", String.format(Locale.ROOT, "%d/%d",
                found.getPassengers().size(), seats));
        for (int seat = 0; seat < seats; seat++) {
            var occupant = Seats.occupant(found, seat);
            final int number = seat;

            // У занятого места печатаются ещё и его координаты в мире. Это не украшение: спросить
            // о положении пассажира иначе нечем. Ванильное `/data get entity <кто> Pos` про
            // сидящего врёт по построению — Entity.saveWithoutId пишет пассажиру X и Z его
            // машины, — и по нему выходит, что все пассажиры сидят в одной точке.
            final String where;
            if (occupant == null) {
                where = "—";
            } else {
                var at = Seats.worldPos(found, seat);
                where = String.format(Locale.ROOT, "%s  %.3f %.3f %.3f",
                        occupant.getName().getString(), at.x(), at.y(), at.z());
            }

            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "  %2d ", number))
                    .withStyle(ChatFormatting.GRAY)
                    .append(Seats.name(found, number).copy().withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal("  " + where).withStyle(ChatFormatting.WHITE)), false);
        }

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
            var level = levelOf(source);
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

    /**
     * Ставит прочность в заданное число очков — в том числе вверх.
     *
     * <p>Отдельно от {@code repair} нарочно: ремонт прибавляет, а эта подкоманда задаёт. Проверять
     * стадии («ниже пятнадцати процентов машина глохнет») нужно уметь, ставя ровно то значение, у
     * которого стадия меняется, а не подбирая его прибавками.</p>
     */
    private static int setIntegrity(CommandSourceStack source, String rawPlate, float points) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        if (!Integrity.tracked(found)) {
            source.sendFailure(Component.translatable("command.automobility.noIntegrity",
                    found.getPlate()));
            return 0;
        }

        // Машина подрежет значение по полной прочности рамы, поэтому отвечаем тем, что вышло.
        found.setIntegrity(points);
        source.sendSuccess(() -> Component.translatable("command.automobility.integritySet",
                found.getPlate(), String.format(Locale.ROOT, "%.1f", found.getIntegrity()),
                String.format(Locale.ROOT, "%.1f", Integrity.maxOf(found))), true);
        return 1;
    }

    /**
     * Чинит машину: без аргумента до полной прочности, с аргументом — на столько очков.
     *
     * <p>Это примитив, а не игровая механика ремонта. Он не спрашивает, где стоит машина, кто её
     * чинит, есть ли рядом мастерская и по какому праву: экономика ремонта — работа ядра снаружи
     * мода, и мод про неё ничего не знает и знать не должен.</p>
     */
    private static int repair(CommandSourceStack source, String rawPlate, float points) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        if (!Integrity.tracked(found)) {
            source.sendFailure(Component.translatable("command.automobility.noIntegrity",
                    found.getPlate()));
            return 0;
        }

        float added = Integrity.repair(found, points >= 0 ? points : Integrity.maxOf(found));
        if (added <= 0) {
            source.sendFailure(Component.translatable("command.automobility.repair.intact",
                    found.getPlate()));
            return 0;
        }

        source.sendSuccess(() -> Component.translatable("command.automobility.repaired",
                found.getPlate(), String.format(Locale.ROOT, "%.1f", added),
                String.format(Locale.ROOT, "%.1f", found.getIntegrity()),
                String.format(Locale.ROOT, "%.1f", Integrity.maxOf(found))), true);
        return 1;
    }

    /**
     * Сажает или пересаживает кого-нибудь на названное место.
     *
     * <p>Появилась не ради удобства администратора, а ради проверки: выбор места — клиентская
     * механика, и без этой подкоманды доказать, что раскладка хранится, переживает перезагрузку и
     * не пускает мимо замка, можно было бы только глазами из клиента. Она — тот же самый вход, что
     * и щелчок по сиденью, и проходит те же самые проверки.</p>
     *
     * <p><b>Замок она не обходит нарочно.</b> Подкоманда, которая сажает в запертую машину кого
     * угодно, — это не инструмент проверки замка, а дыра в нём, доступная всякому, кому дали второй
     * уровень прав. Администратору, которому надо посадить игрока в чужую машину, доступен честный
     * путь: {@code set <номер> locked false}.</p>
     */
    private static int seat(CommandSourceStack source, String rawPlate, int seat, Entity target) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        if (!Seats.exists(found, seat)) {
            source.sendFailure(Component.translatable("command.automobility.seat.noSuchSeat",
                    seat, Seats.count(found) - 1));
            return 0;
        }

        var occupant = Seats.occupant(found, seat);
        if (occupant != null && occupant != target) {
            source.sendFailure(Component.translatable("command.automobility.seat.taken",
                    seat, occupant.getName().getString()));
            return 0;
        }

        if (!Seats.mayTake(found, target, seat)) {
            source.sendFailure(Component.translatable("command.automobility.seat.locked",
                    found.getPlate(), target.getName().getString()));
            return 0;
        }

        if (target.getVehicle() == found) {
            if (!found.moveSeat(target, seat)) {
                source.sendFailure(Component.translatable("command.automobility.seat.failed",
                        target.getName().getString(), seat));
                return 0;
            }
        } else {
            // Заявка кладётся до посадки — тем же путём, каким её кладёт щелчок по сиденью, — и
            // тратится внутри startRiding. Сажать и потом пересаживать нельзя: между двумя шагами
            // пассажир на мгновение оказался бы не на своём месте, и вытеснение моба с руля
            // сработало бы не по тому месту, которое просили.
            found.requestSeat(target, seat);
            if (!target.startRiding(found)) {
                found.clearSeatRequest(target);
                source.sendFailure(Component.translatable("command.automobility.seat.failed",
                        target.getName().getString(), seat));
                return 0;
            }
        }

        source.sendSuccess(() -> Component.translatable("command.automobility.seat.done",
                target.getName().getString(), found.getPlate(), Seats.name(found, seat)), true);
        return 1;
    }

    /**
     * Настраивает приёмник: {@code off}, идентификатор станции из конфига либо адрес
     * {@code http(s)}.
     *
     * <p><b>Почему тут нет проверки прав, хотя адрес — привилегия.</b> Вся команда
     * {@code /automobility} и так требует второго уровня, то есть ровно того же, что и адрес в
     * экране радио. Проверять его здесь второй раз значило бы держать два места, которые обязаны
     * разъехаться при первой же правке.</p>
     */
    private static int setRadio(CommandSourceStack source, String rawPlate, String value) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        String wanted = value.trim();
        if (wanted.isEmpty() || wanted.equalsIgnoreCase("off")) {
            CarRadio.tune(found, "");
            source.sendSuccess(() -> Component.translatable("command.automobility.radioSet",
                    found.getPlate(), CarRadio.describe(found)), true);
            return 1;
        }

        // Строка с «://» — это попытка задать адрес, и отвечать на неё «нет такой станции» было
        // бы враньём про причину: отвергнут не он сам, а его схема.
        if (wanted.contains("://")) {
            if (!CarRadio.tuneUrl(found, wanted)) {
                source.sendFailure(Component.translatable("command.automobility.radioBadUrl", wanted));
                return 0;
            }
            source.sendSuccess(() -> Component.translatable("command.automobility.radioSet",
                    found.getPlate(), CarRadio.describe(found)), true);
            return 1;
        }

        if (!CarRadio.tune(found, wanted)) {
            source.sendFailure(Component.translatable("command.automobility.radioUnknown", wanted));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("command.automobility.radioSet",
                found.getPlate(), CarRadio.describe(found)), true);
        return 1;
    }

    private static int setLocked(CommandSourceStack source, String rawPlate, boolean locked) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        found.setLocked(locked);
        source.sendSuccess(() -> Component.translatable(locked
                ? "command.automobility.lockedSet" : "command.automobility.unlockedSet",
                found.getPlate()), true);
        return 1;
    }

    /**
     * Выдаёт игроку ключ от машины.
     *
     * <p>Ничью машину подкоманда заодно привязывает: администратору, выдающему машину с ключом,
     * незачем знать, что привязка — отдельный шаг, который иначе пришлось бы делать щелчком
     * заготовки. Второй вызов на ту же машину выдаёт копию — это и есть штатный способ восстановить
     * потерянный ключ.</p>
     */
    private static int keyGive(CommandSourceStack source, String rawPlate, ServerPlayer target) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        giveKey(found, target);
        source.sendSuccess(() -> Component.translatable("command.automobility.key.given",
                found.getPlate(), target.getName().getString()), true);
        return 1;
    }

    /**
     * Отвязывает машину от всех ключей и отпирает её.
     *
     * <p>Отпирает обязательно: запертая машина без действующего ключа — кирпич, который нельзя ни
     * завести, ни разобрать, ни открыть. Перепривязка — это возврат машины в состояние «ничья»,
     * а ничья машина заперта быть не может.</p>
     */
    private static int keyReset(CommandSourceStack source, String rawPlate) {
        var found = require(source, rawPlate);
        if (found == null) {
            return 0;
        }

        found.setKeyId(null);
        found.setLocked(false);
        source.sendSuccess(() -> Component.translatable("command.automobility.key.reset",
                found.getPlate()), true);
        return 1;
    }

    /**
     * Создаёт машину заданного состава.
     *
     * <p>Координаты и измерение необязательны, но у источника без тела их брать неоткуда:
     * у консоли и RCON положение — это ноль координат мира, и молча поставить туда машину значило
     * бы соврать. Поэтому такой источник обязан назвать место сам.</p>
     */
    private static int spawn(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();

        var frame = resolve(source, ctx, "frame", AutomobileFrame.REGISTRY);
        var wheel = resolve(source, ctx, "wheel", AutomobileWheel.REGISTRY);
        var engine = resolve(source, ctx, "engine", AutomobileEngine.REGISTRY);
        if (frame == null || wheel == null || engine == null) {
            return 0;
        }

        var level = given(ctx, "dimension")
                ? DimensionArgument.getDimension(ctx, "dimension") : levelOf(source);

        Vec3 at;
        if (given(ctx, "pos")) {
            var pos = BlockPosArgument.getBlockPos(ctx, "pos");
            at = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        } else if (source.getEntity() == null) {
            source.sendFailure(Component.translatable("command.automobility.spawn.needPos"));
            return 0;
        } else {
            at = source.getPosition();
        }

        var automobile = new AutomobileEntity(AutomobilityEntities.AUTOMOBILE.require(), level);
        automobile.moveTo(at.x(), at.y(), at.z(), source.getRotation().y, 0);
        automobile.setComponents(frame, wheel, engine);

        ServerPlayer keyTo = given(ctx, "player") ? EntityArgument.getPlayer(ctx, "player") : null;
        if (keyTo != null) {
            // Ключ делается до появления машины в мире: номер у неё есть с конструктора, а лишней
            // рассылки изменённого состояния так не будет вовсе.
            giveKey(automobile, keyTo);
        }

        level.addFreshEntity(automobile);

        var plate = automobile.getPlate();
        source.sendSuccess(() -> Component.translatable("command.automobility.spawn.done", plate,
                level.dimension().location().toString(),
                String.format(Locale.ROOT, "%.1f %.1f %.1f", at.x(), at.y(), at.z())), true);
        if (keyTo != null) {
            source.sendSuccess(() -> Component.translatable("command.automobility.key.given", plate,
                    keyTo.getName().getString()), true);
        }
        return 1;
    }

    /** Кладёт ключ в инвентарь, а если места нет — под ноги: потерять выданный ключ нельзя. */
    private static void giveKey(AutomobileEntity automobile, ServerPlayer target) {
        var stack = CarKeys.createFor(automobile);
        if (!target.getInventory().add(stack)) {
            target.drop(stack, false);
        }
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

    // ── бензоколонки ────────────────────────────────────────────────────────

    /**
     * Всё, что колонка знает о себе и о том, кто рядом стоит.
     *
     * <p>Это единственная команда, по которой видно, почему тычок в колонку не сработал: она
     * печатает и расстояние до каждой машины, и её скорость, и выданные разрешения. Без неё
     * «не наливает» неотличимо от «не колонка», «слишком далеко» и «машина катится».</p>
     */
    private static int pumpScan(CommandSourceStack source, BlockPos pos, double radius) {
        var level = levelOf(source);
        var state = level.getBlockState(pos);
        double range = radius >= 0 ? radius : FuelPumps.radius();

        source.sendSuccess(() -> Component.translatable("command.automobility.pump.header",
                pos.getX() + " " + pos.getY() + " " + pos.getZ()).withStyle(ChatFormatting.GOLD), false);
        line(source, "command.automobility.pump.block",
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        line(source, "command.automobility.pump.isPump", FuelPumps.isPump(state) ? "+" : "−");
        line(source, "command.automobility.pump.radius", String.format(Locale.ROOT, "%.1f", range));

        if (level.getBlockEntity(pos) instanceof FuelPumpBlockEntity pump) {
            line(source, "command.automobility.pump.buffer", String.format(Locale.ROOT, "%.1f/%.1f",
                    pump.getFuel(), FuelPumpBlockEntity.CAPACITY));
        }

        var authorizations = PumpAuthorizations.get(level);
        // Уборка идёт здесь же: тот, кто смотрит на колонку, должен видеть действующие разрешения,
        // а не те, что остались от снесённого блока по этой же координате.
        authorizations.sweep();
        line(source, "command.automobility.pump.authRequired",
                AutomobilityConfig.get().pumpRequiresAuthorization ? "+" : "−");

        var grants = authorizations.at(pos);
        if (grants.isEmpty()) {
            line(source, "command.automobility.pump.grants", "—");
        } else {
            line(source, "command.automobility.pump.grants", Integer.toString(grants.size()));
            for (var grant : grants.entrySet()) {
                var text = String.format(Locale.ROOT, "  %s  %s", grant.getKey(),
                        grant.getValue() == PumpAuthorizations.UNLIMITED
                                ? "∞" : String.format(Locale.ROOT, "%.1f", grant.getValue()));
                source.sendSuccess(() -> Component.literal(text), false);
            }
        }

        var cars = FuelPumps.nearby(level, pos, range);
        if (cars.isEmpty()) {
            line(source, "command.automobility.pump.automobiles", "—");
            return 0;
        }

        line(source, "command.automobility.pump.automobiles", Integer.toString(cars.size()));
        for (var car : cars) {
            var head = String.format(Locale.ROOT, "  %s  %.2f  %.1f/%.1f  ",
                    plateOrPending(car), FuelPumps.distance(pos, car),
                    car.getFuel(), FuelTank.capacityOf(car));
            var tail = String.format(Locale.ROOT, "  %.4f", car.getHSpeed());
            var standing = FuelPumps.stopped(car);
            source.sendSuccess(() -> Component.literal(head)
                    .append(Component.translatable(standing
                            ? "command.automobility.pump.standing"
                            : "command.automobility.pump.moving"))
                    .append(Component.literal(tail)), false);
        }

        return cars.size();
    }

    /**
     * Разрешает колонке налить конкретной машине.
     *
     * <p>Объём необязателен: без него разрешение бессрочное, «наливать этой машине, пока не
     * отзовут». Так удобнее служебной машине и абонементу, а касса, берущая деньги за литры,
     * объём укажет.</p>
     */
    private static int pumpGrant(CommandSourceStack source, BlockPos pos, String rawPlate, float litres) {
        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return 0;
        }

        var level = levelOf(source);
        if (!FuelPumps.isPump(level, pos)) {
            source.sendFailure(Component.translatable("command.automobility.pump.notAPump",
                    pos.getX() + " " + pos.getY() + " " + pos.getZ()));
            return 0;
        }

        PumpAuthorizations.get(level).grant(pos, plate, litres);
        source.sendSuccess(() -> Component.translatable("command.automobility.pump.granted", plate,
                litres == PumpAuthorizations.UNLIMITED ? "∞" : String.format(Locale.ROOT, "%.1f", litres),
                pos.getX() + " " + pos.getY() + " " + pos.getZ()), true);
        return 1;
    }

    private static int pumpRevoke(CommandSourceStack source, BlockPos pos, String rawPlate) {
        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return 0;
        }

        // Отзыв не спрашивает, колонка ли ещё по этой координате: отозвать надо уметь и у блока,
        // который только что перестал быть колонкой, иначе разрешение не убрать вовсе.
        if (!PumpAuthorizations.get(levelOf(source)).revoke(pos, plate)) {
            source.sendFailure(Component.translatable("command.automobility.pump.noGrant", plate,
                    pos.getX() + " " + pos.getY() + " " + pos.getZ()));
            return 0;
        }

        source.sendSuccess(() -> Component.translatable("command.automobility.pump.revoked", plate,
                pos.getX() + " " + pos.getY() + " " + pos.getZ()), true);
        return 1;
    }

    /**
     * Наливает немедленно, не дожидаясь тычка в колонку.
     *
     * <p>Это примитив для того, кто снаружи уже всё решил: разрешения он не спрашивает и не тратит,
     * стоит машина или катится — не смотрит. Физику он всё же соблюдает: колонкой должен быть блок
     * по указанной координате, машина — быть в её радиусе, а топливо — взяться из буфера, если
     * буфер у этой колонки есть. Иначе «налить» перестало бы значить «с этой колонки».</p>
     */
    private static int pumpFill(CommandSourceStack source, BlockPos pos, String rawPlate, float litres) {
        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return 0;
        }

        var level = levelOf(source);
        var state = level.getBlockState(pos);
        if (!FuelPumps.isPump(state)) {
            source.sendFailure(Component.translatable("command.automobility.pump.notAPump",
                    pos.getX() + " " + pos.getY() + " " + pos.getZ()));
            return 0;
        }

        AutomobileEntity found = null;
        for (var car : FuelPumps.nearby(level, pos, FuelPumps.radius())) {
            if (plate.equals(car.getPlate())) {
                found = car;
                break;
            }
        }
        if (found == null) {
            source.sendFailure(Component.translatable("command.automobility.pump.notNear", plate,
                    String.format(Locale.ROOT, "%.1f", FuelPumps.radius())));
            return 0;
        }

        float want = litres;
        FuelPumpBlockEntity buffer = null;
        if (level.getBlockEntity(pos) instanceof FuelPumpBlockEntity pump) {
            buffer = pump;
            want = Math.min(want, pump.getFuel());
        }

        float poured = FuelPumps.pour(found, want);
        if (buffer != null) {
            buffer.drain(poured);
        }

        var car = found;
        source.sendSuccess(() -> Component.translatable("command.automobility.pump.filled", plate,
                String.format(Locale.ROOT, "%.1f", poured),
                String.format(Locale.ROOT, "%.1f", car.getFuel()),
                String.format(Locale.ROOT, "%.1f", FuelTank.capacityOf(car))), true);
        return poured > 0 ? 1 : 0;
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
        // Списки колонок и топлива пересобираются тут же, а не при первом обращении: тот, кто подал
        // reload, смотрит в консоль именно сейчас — и именно сейчас должен увидеть свои опечатки.
        FuelPumps.warmUp();

        // Станции перечитываются и тут же рассылаются заново. Без рассылки список у уже вошедших
        // остался бы прежним, и правка конфига «не работала» бы до перезахода — то есть ровно у
        // того, кто её только что сделал.
        ok &= RadioStations.load();
        for (var player : source.getServer().getPlayerList().getPlayers()) {
            CommonPackets.sendRadioStationsPacket(player);
        }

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

    /**
     * Машина по номеру плюс оба отказа сразу — «это не номер» и «такой машины нет».
     *
     * <p>Появилось после того, как эти шесть строк были скопированы в четвёртую подкоманду подряд:
     * копия всегда расходится, а расходятся здесь именно сообщения об ошибке, то есть ровно то, по
     * чему администратор понимает, что он ввёл не так.</p>
     */
    private static @Nullable AutomobileEntity require(CommandSourceStack source, String rawPlate) {
        var plate = VehiclePlate.normalize(rawPlate);
        if (plate == null) {
            source.sendFailure(Component.translatable("command.automobility.badPlate", rawPlate));
            return null;
        }

        var found = findByPlate(source, plate);
        if (found == null) {
            source.sendFailure(Component.translatable("command.automobility.notFound", plate));
        }
        return found;
    }

    /**
     * Указан ли необязательный аргумент.
     *
     * <p>Brigadier не даёт спросить об этом прямо: {@code getArgument} на отсутствующем аргументе
     * бросает {@link IllegalArgumentException}. Ловить исключение здесь дешевле, чем разводить
     * шесть тел подкоманды под шесть сочетаний необязательных хвостов.</p>
     */
    private static boolean given(CommandContext<CommandSourceStack> ctx, String name) {
        try {
            ctx.getArgument(name, Object.class);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Идентификатор части в ключ реестра — с проверкой, что такая часть есть.
     *
     * <p>Молча взять несуществующую раму нельзя: машина соберётся, но окажется пустой оболочкой без
     * модели и без бака, и разбираться, откуда она такая взялась, придётся уже по факту. Поэтому
     * отказ и перечисление похожих: почти всегда ошибка — это опечатка или забытое пространство
     * имён, и нужное значение стоит прямо в списке.</p>
     */
    private static <T> @Nullable ResourceKey<T> resolve(CommandSourceStack source,
                                                        CommandContext<CommandSourceStack> ctx,
                                                        String name, ResourceKey<Registry<T>> registry) {
        var id = ResourceLocationArgument.getId(ctx, name);
        var entries = source.registryAccess().registryOrThrow(registry);
        if (entries.containsKey(id)) {
            return ResourceKey.create(registry, id);
        }

        source.sendFailure(Component.translatable("command.automobility.spawn.unknown", name, id.toString()));
        var similar = similarTo(id, entries.keySet());
        if (!similar.isEmpty()) {
            source.sendFailure(Component.translatable("command.automobility.spawn.didYouMean",
                    String.join(", ", similar)));
        }
        return null;
    }

    /**
     * Пять ближайших идентификаторов. Близость — длина общего начала пути: опечатка и забытый
     * суффикс дают длинное общее начало, а полный перебор расстояний Левенштейна по реестру на
     * каждую опечатку не окупается.
     */
    private static List<String> similarTo(ResourceLocation wanted, Set<ResourceLocation> all) {
        return all.stream()
                .sorted(Comparator.comparingInt((ResourceLocation id) -> -commonPrefix(wanted.getPath(), id.getPath()))
                        .thenComparing(ResourceLocation::toString))
                .filter(id -> commonPrefix(wanted.getPath(), id.getPath()) > 0)
                .limit(5)
                .map(ResourceLocation::toString)
                .toList();
    }

    private static int commonPrefix(String a, String b) {
        int i = 0;
        while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }

    /**
     * Мир источника команды — с запасным вариантом на случай консоли и RCON.
     *
     * <p>{@code source.getLevel()} у такого источника бывает {@code null}, и обращение к нему даёт
     * не внятный отказ, а {@link NullPointerException} где-нибудь глубже по стеку — эту ловушку
     * ловили уже дважды. Запасной вариант — обычный мир сервера: он всегда есть, а команда, которой
     * важно измерение, всё равно принимает его отдельным аргументом.</p>
     */
    private static ServerLevel levelOf(CommandSourceStack source) {
        var level = source.getLevel();
        return level != null ? level : source.getServer().overworld();
    }

    /**
     * Координата колонки из аргумента команды.
     *
     * <p>Ванильный {@code BlockPosArgument.getLoadedBlockPos} здесь не годится: он проверяет, что
     * чанк загружен, и спрашивает об этом {@code source.getLevel()} напрямую — то есть падает у
     * консоли и RCON ровно там, где команду и подают. Проверку загруженности делаем сами, по миру
     * из {@link #levelOf}.</p>
     */
    private static BlockPos pumpPos(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        var pos = BlockPosArgument.getBlockPos(ctx, "pos");
        var level = levelOf(ctx.getSource());
        if (!level.hasChunkAt(pos)) {
            throw BlockPosArgument.ERROR_NOT_LOADED.create();
        }
        return pos;
    }

    private static String plateOrPending(AutomobileEntity automobile) {
        var plate = automobile.getPlate();
        return plate.isEmpty() ? "???-???" : plate;
    }

    private static void line(CommandSourceStack source, String key, String value) {
        line(source, key, Component.literal(value));
    }

    /**
     * Флаг профиля одним знаком. Те же «+» и «−», которыми в {@code info} уже печатаются «на земле»
     * и «упёрлась в стену»: строка профиля читается глазом целиком, и семь раз «да/нет» в ней
     * превратились бы в простыню.
     */
    private static String mark(boolean value) {
        return value ? "+" : "−";
    }

    /**
     * То же, но значение переводимое. Нужно там, где значение — это слово, а не число: «заперта»
     * обязана перевестись на языке того, кто смотрит, а не того, на ком стоит сервер.
     */
    private static void line(CommandSourceStack source, String key, Component value) {
        source.sendSuccess(() -> Component.translatable(key)
                .withStyle(ChatFormatting.GRAY)
                .append(value.copy().withStyle(ChatFormatting.WHITE)), false);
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
