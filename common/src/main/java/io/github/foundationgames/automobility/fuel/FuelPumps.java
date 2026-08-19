package io.github.foundationgames.automobility.fuel;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.block.FuelPumpBlock;
import io.github.foundationgames.automobility.block.entity.FuelPumpBlockEntity;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.platform.Platform;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Кто считается бензоколонкой и кому она вправе налить.
 *
 * <p><b>Три источника, а не один.</b> Колонкой работает собственный блок мода, любой блок из тега
 * {@code automobility:fuel_pumps} и любой блок из списка {@code fuelPumpBlocks} в конфиге. Это не
 * избыточность: тег — способ для чужого аддона привезти свою колонку датапаком, не трогая
 * серверных настроек, а список в конфиге — способ для администратора назначить колонкой уже
 * стоящий в мире блок, не собирая датапак и не перезагружая мир. Ни один из двух не заменяет
 * другого, поэтому оба работают одновременно.</p>
 *
 * <p><b>Почему заправляется только стоящая машина.</b> Иначе колонка доливает всем, кто проезжает
 * мимо, и «подъехать заправиться» перестаёт быть действием игрока — заправка превращается в
 * придорожную ауру. Порог взят с большим запасом: полный ход у стандартной сборки — около 0.62
 * блока за тик, {@link #STOPPED_SPEED} — три сотых, то есть меньше половины блока в секунду.</p>
 */
public final class FuelPumps {

    /**
     * Тег блоков-колонок. Живёт здесь, а не в {@code Automobility}, вместе с остальными тегами
     * апстрима: тот список придётся переносить на новые версии мода целиком, и чем меньше в нём
     * нашего, тем дешевле перенос.
     */
    public static final TagKey<Block> TAG = TagKey.create(Registries.BLOCK, Automobility.rl("fuel_pumps"));

    /** Ниже этой горизонтальной скорости (блоков за тик) машина считается стоящей. */
    private static final float STOPPED_SPEED = 0.03f;

    private static volatile Configured configured = null;

    private FuelPumps() {
    }

    /** Работает ли этот блок колонкой — по любому из трёх источников. */
    public static boolean isPump(BlockState state) {
        return state.getBlock() instanceof FuelPumpBlock
                || state.is(TAG)
                || fromConfig().contains(state.getBlock());
    }

    public static boolean isPump(BlockGetter level, BlockPos pos) {
        return isPump(level.getBlockState(pos));
    }

    /**
     * Есть ли у этой колонки собственный буфер топлива.
     *
     * <p>Чужой блок буфера не имеет и наливает из ниоткуда. Это сознательная уступка: блок-сущность
     * чужому блоку не приделать, а требовать её значило бы, что назначить колонкой можно только
     * блок с местом под наши данные — то есть почти ничего.</p>
     */
    public static boolean hasBuffer(BlockState state) {
        return state.getBlock() instanceof FuelPumpBlock;
    }

    /** Насколько далеко от колонки машина ещё считается подъехавшей. */
    public static double radius() {
        return AutomobilityConfig.get().pumpRadius;
    }

    /** Стоит ли машина. Проверяется перед каждым наливом, а не запоминается: машина трогается. */
    public static boolean stopped(AutomobileEntity automobile) {
        return Math.abs(automobile.getHSpeed()) < STOPPED_SPEED
                && Math.abs(automobile.getVSpeed()) < STOPPED_SPEED;
    }

    /** Расстояние от середины колонки до машины — то, что сравнивается с {@link #radius()}. */
    public static double distance(BlockPos pump, AutomobileEntity automobile) {
        return Vec3.atCenterOf(pump).distanceTo(automobile.position());
    }

    /**
     * Машины у колонки, от ближней к дальней.
     *
     * <p>Радиус меряется от середины блока до точки машины, а не по коробке: у машины коробка
     * раздута на отладочные полтора десятых, и мерить по ней значило бы, что заявленные в конфиге
     * три блока на деле три с половиной. Число в настройках должно значить то, что написано.</p>
     */
    public static List<AutomobileEntity> nearby(ServerLevel level, BlockPos pump, double radius) {
        var center = Vec3.atCenterOf(pump);
        var box = new AABB(center.subtract(radius, radius, radius), center.add(radius, radius, radius));

        var found = new ArrayList<AutomobileEntity>();
        for (var automobile : level.getEntitiesOfClass(AutomobileEntity.class, box)) {
            if (distance(pump, automobile) <= radius) {
                found.add(automobile);
            }
        }
        found.sort(Comparator.comparingDouble(automobile -> distance(pump, automobile)));
        return found;
    }

    /** Сколько литров ещё влезет в бак этой машины. */
    public static float room(AutomobileEntity automobile) {
        return Math.max(0, FuelTank.capacityOf(automobile) - automobile.getFuel());
    }

    /**
     * Льёт в бак не больше запрошенного и не больше, чем влезает.
     *
     * @return сколько литров действительно налилось
     */
    public static float pour(AutomobileEntity automobile, float litres) {
        float poured = Math.min(room(automobile), Math.max(0, litres));
        if (poured <= 0) {
            return 0;
        }

        automobile.setFuel(automobile.getFuel() + poured);
        return poured;
    }

    /**
     * Подписывается на тычок игрока по любому блоку — ради чужих блоков-колонок.
     *
     * <p>Собственный блок мода обрабатывает тычок сам, в своём {@code use}. Чужому блоку такого
     * метода не подменишь, и единственная точка, где можно вклиниться до его собственного поведения,
     * — общий крючок платформы. Поэтому здесь и только здесь мод перехватывает нажатие по чужому
     * блоку, и только если этот блок объявлен колонкой и рядом действительно есть машина: иначе
     * котёл, назначенный колонкой, перестал бы быть котлом.</p>
     */
    public static void init() {
        Platform.get().registerBlockUseCallback((player, level, hand, hit) -> {
            // Клиент о серверном конфиге не знает и решить, колонка ли это, не может. Он и не
            // должен: тычок всё равно уедет на сервер, а тот ответит.
            if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
                return InteractionResult.PASS;
            }

            // Только основная рука — и это не вкусовщина, а починка двойного налива. Клиент про
            // серверный список колонок не знает, поэтому по чужому блоку его собственное нажатие
            // ничем не кончается, и он честно пробует вторую руку — то есть шлёт на сервер второй
            // пакет по тому же блоку. Без этой проверки один щелчок игрока списывал бы с разрешения
            // два налива подряд. У собственного блока мода такого нет: его use отвечает клиенту
            // SUCCESS, и до второй руки дело не доходит.
            if (hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }

            var pos = hit.getBlockPos();
            var state = serverLevel.getBlockState(pos);
            if (state.getBlock() instanceof FuelPumpBlock || !isPump(state)) {
                return InteractionResult.PASS;
            }

            var result = serve(serverLevel, pos, player);
            if (result.outcome() == Outcome.NO_AUTOMOBILE) {
                return InteractionResult.PASS;
            }

            result.tell(player);
            return InteractionResult.CONSUME;
        });
    }

    /**
     * Обслуживает тычок по колонке: находит ближайшую пригодную машину и наливает ей.
     *
     * <p><b>Одна машина за тычок.</b> У колонки один шланг; заправлять разом всё, что стоит вокруг,
     * — это не заправка, а раздача. Пригодной считается ближайшая: если ближе стоит чужая полная
     * машина, налить дальней всё-таки можно, а вот выбрать дальнюю при пригодной ближней нельзя.</p>
     */
    public static Result serve(ServerLevel level, BlockPos pos, Player player) {
        var state = level.getBlockState(pos);
        var cars = nearby(level, pos, radius());
        if (cars.isEmpty()) {
            return new Result(Outcome.NO_AUTOMOBILE, "", 0);
        }

        boolean needsGrant = AutomobilityConfig.get().pumpRequiresAuthorization;
        var authorizations = needsGrant ? PumpAuthorizations.get(level) : null;

        // Отказ описывает ту машину, из-за которой он получился, а не просто ближайшую: игрок,
        // услышавший «машина едет», должен понять, о какой машине речь, когда у колонки их три.
        Result excuse = null;
        for (var car : cars) {
            if (!stopped(car)) {
                excuse = excuse == null ? new Result(Outcome.MOVING, car.getPlate(), 0) : excuse;
                continue;
            }
            if (room(car) <= 0) {
                excuse = excuse == null ? new Result(Outcome.FULL, car.getPlate(), 0) : excuse;
                continue;
            }

            float allowance = needsGrant ? authorizations.allowance(pos, car.getPlate()) : PumpAuthorizations.UNLIMITED;
            if (needsGrant && allowance == 0) {
                excuse = excuse == null ? new Result(Outcome.DENIED, car.getPlate(), 0) : excuse;
                continue;
            }

            return pourFrom(level, pos, state, car, allowance, player);
        }

        // Список машин не пуст, значит каждая либо обслужена, либо оставила причину отказа. Ветка
        // с пустой причиной недостижима и стоит здесь только затем, чтобы наружу не ушёл null.
        return excuse != null ? excuse : new Result(Outcome.NO_AUTOMOBILE, "", 0);
    }

    /**
     * Наливает выбранной машине столько, сколько позволяют бак, разрешение и буфер колонки.
     *
     * <p>Порядок именно такой: сперва считается желаемое, потом оно урезается разрешением, и лишь
     * затем — буфером. Списывается же с разрешения только фактически налитое, иначе пустая колонка
     * съедала бы оплаченные литры, ничего не отдав.</p>
     */
    private static Result pourFrom(ServerLevel level, BlockPos pos, BlockState state,
                                   AutomobileEntity car, float allowance, Player player) {
        float want = room(car);
        if (allowance != PumpAuthorizations.UNLIMITED) {
            want = Math.min(want, allowance);
        }

        FuelPumpBlockEntity buffer = null;
        if (hasBuffer(state) && level.getBlockEntity(pos) instanceof FuelPumpBlockEntity pump) {
            buffer = pump;
            want = Math.min(want, pump.getFuel());
            if (want <= 0) {
                return new Result(Outcome.EMPTY_PUMP, car.getPlate(), 0);
            }
        }

        float poured = pour(car, want);
        if (poured <= 0) {
            return new Result(Outcome.FULL, car.getPlate(), 0);
        }

        if (buffer != null) {
            buffer.drain(poured);
        }
        if (AutomobilityConfig.get().pumpRequiresAuthorization) {
            PumpAuthorizations.get(level).spend(pos, car.getPlate(), poured);
        }

        level.playSound(null, pos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.7f, 1.4f);
        if (player != null) {
            level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos);
        }

        return new Result(Outcome.POURED, car.getPlate(), poured);
    }

    /** Чем кончился тычок по колонке. */
    public enum Outcome {
        /** Машин в радиусе нет вовсе — чужой блок в этом случае обязан остаться собой. */
        NO_AUTOMOBILE,
        /** Машина едет. Колонка не догоняет проезжающих. */
        MOVING,
        /** Бак и так полон. */
        FULL,
        /** Разрешение на эту машину не выдано либо исчерпано. */
        DENIED,
        /** В самой колонке нет топлива. */
        EMPTY_PUMP,
        /** Налито. */
        POURED
    }

    /**
     * @param plate  номер машины, о которой речь; пуст, если речи ни о ком
     * @param litres сколько налито
     */
    public record Result(Outcome outcome, String plate, float litres) {

        /** Говорит игроку строкой над горячей панелью: тычок — действие, ответ на него нужен сразу. */
        public void tell(Player player) {
            var message = switch (outcome) {
                case NO_AUTOMOBILE -> Component.translatable("dialog.automobility.pump.noAutomobile",
                        String.format(Locale.ROOT, "%.0f", AutomobilityConfig.get().pumpRadius));
                case MOVING -> Component.translatable("dialog.automobility.pump.moving", plate);
                case FULL -> Component.translatable("dialog.automobility.pump.full", plate);
                case DENIED -> Component.translatable("dialog.automobility.pump.denied", plate);
                case EMPTY_PUMP -> Component.translatable("dialog.automobility.pump.empty");
                case POURED -> Component.translatable("dialog.automobility.pump.poured", plate,
                        String.format(Locale.ROOT, "%.1f", litres));
            };

            player.displayClientMessage(message.withStyle(
                    outcome == Outcome.POURED ? ChatFormatting.GOLD : ChatFormatting.RED), true);
        }
    }

    /**
     * Разбирает список колонок заранее, не дожидаясь первого тычка.
     *
     * <p>Разбор ленив по необходимости: конфиг читается раньше, чем заполнен реестр блоков. Но
     * администратор, ошибшийся в идентификаторе, должен увидеть строку в журнале сразу — при
     * поднятии сервера и при {@code /automobility reload}, — а не через неделю, когда кто-нибудь
     * первым подъедет к заправке.</p>
     */
    public static void warmUp() {
        fromConfig();
        FuelValues.warmUp();
    }

    private static Set<Block> fromConfig() {
        var config = AutomobilityConfig.get();
        var known = configured;
        if (known != null && known.source() == config) {
            return known.blocks();
        }

        var built = new Configured(config, parse(config));
        configured = built;
        return built.blocks();
    }

    /**
     * Разбирает {@code fuelPumpBlocks} снисходительно: неизвестный идентификатор пропускается со
     * строкой в лог, остальные записи работают. Список правят руками на живом сервере, и одна
     * опечатка не должна отключать все заправки разом.
     */
    private static Set<Block> parse(AutomobilityConfig config) {
        var blocks = new HashSet<Block>();

        for (var raw : config.fuelPumpBlocks) {
            var id = ResourceLocation.tryParse(raw == null ? "" : raw);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
                Automobility.LOG.warn("fuelPumpBlocks: блока {} нет, запись пропущена", raw);
                continue;
            }

            blocks.add(BuiltInRegistries.BLOCK.get(id));
        }

        return blocks;
    }

    private record Configured(AutomobilityConfig source, Set<Block> blocks) {
    }
}
