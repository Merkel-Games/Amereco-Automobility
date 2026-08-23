package io.github.foundationgames.automobility.chassis;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.automobile.AutomobileEngine;
import io.github.foundationgames.automobility.automobile.AutomobileFrame;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceKey;

/**
 * Всё, что род техники меняет в движении: тяга без двигателя, толчок ногой, наклон, потолок скорости.
 *
 * <p><b>Почему это отдельный класс, а не поля в машине.</b> По той же причине, что {@code FuelTank}
 * и {@code Integrity}: {@code AutomobileEntity} — три тысячи строк апстрима, которые ещё придётся
 * переносить на новые версии, и весь велосипед врезан в него горсткой вызовов, а не разбросанной по
 * методам арифметикой.</p>
 *
 * <p><b>Что такое «толчок».</b> Толчком считается зажатая клавиша спринта — та самая, которую мод
 * уже передаёт на сервер как сигнал клаксона. Своей клавиши у толчка нет и не будет: клавиша мода
 * ровно одна (меню водителя), а всё остальное управление обязано работать на ванильных, иначе
 * севший на чужой велосипед игрок не сможет с него тронуться. Побочный звонок велосипедного звонка
 * при разгоне — не помеха, а ровно то, что делает велосипедист.</p>
 */
public final class Chassis {

    /**
     * Во сколько раз сильнее мускульная тяга, когда водитель жмёт на спринт.
     *
     * <p>Надбавка аркадная и не притворяется физикой: настоящий велосипедист разгоняется стоя на
     * педалях не в полтора раза быстрее. Она нужна затем, чтобы у мускульной техники вообще был
     * второй регистр — иначе единственное решение водителя велосипеда за всю поездку это «ехать
     * или не ехать».</p>
     */
    private static final float SPRINT_THRUST = 1.6f;

    /** Ниже этой скорости техника с {@code push_to_start} не разгоняется одним газом. */
    private static final float PUSH_STALL_SPEED = 0.05f;

    /**
     * До какой скорости разгоняет один толчок ногой.
     *
     * <p>Заметно выше {@link #PUSH_STALL_SPEED}: толчок обязан вывести доску из мёртвой зоны за
     * один раз, иначе она будет дёргаться на месте, и игрок решит, что скейт сломан.</p>
     */
    private static final float PUSH_KICK_SPEED = 0.16f;

    private Chassis() {
    }

    /** Профиль этой машины. Никогда не {@code null}: ненайденный подменяется обычной машиной. */
    public static ChassisKind of(AutomobileEntity auto) {
        return auto.getChassis();
    }

    /**
     * Разбирает ссылку на профиль.
     *
     * <p>Ненайденный профиль — это строка в журнал и обычная машина, а не исключение: ссылка
     * приезжает из чужого датапака, и опечатка в ней не должна ронять ни чанк, ни сборочный стол.</p>
     */
    public static ChassisKind resolve(ResourceKey<ChassisKind> key, HolderLookup.Provider registries) {
        var found = ChassisKind.get(key, registries);
        if (found == ChassisKind.DEFAULT && !key.equals(ChassisKind.CAR)) {
            Automobility.LOG.warn("Шасси {} не найдено — рама поедет как обычная машина", key.location());
        }

        return found;
    }

    /**
     * Валится ли эта машина в поворот.
     *
     * <p>Пустое поле профиля значит «как раньше», а раньше это было буквально «колёс ровно два».
     * Проверка по числу колёс здесь не рудимент: она держит на плаву всю двухколёсную технику,
     * собранную до появления шасси, — её автор про профили ничего не знал и в поворотах она
     * наклонялась.</p>
     */
    public static boolean leans(ChassisKind kind, AutomobileFrame frame) {
        return kind.lean().orElseGet(() -> frame.model().wheelBase().wheelCount() == 2);
    }

    public static boolean leans(AutomobileEntity auto) {
        return leans(of(auto), auto.getFrame());
    }

    /**
     * Двигатель, каким его видят сводные характеристики сборки.
     *
     * <p>Подмена, а не третье слагаемое в формулах {@code AutomobileStats}: у мускульной техники
     * двигателя нет вовсе, а разгон и спокойная скорость ей нужны те же самые и считаются той же
     * самой формулой. Вписать «а если велосипед, то…» в каждую из четырёх характеристик значило бы
     * переписать апстримный класс ради того, что выражается подстановкой.</p>
     *
     * <p>{@code max_speed_scale} применяется здесь же и умножением на скорость двигателя: спокойная
     * скорость сборки линейна по ней, поэтому множитель профиля попадает в потолок ровно один раз и
     * не задевает ни разгон, ни управляемость.</p>
     */
    public static AutomobileEngine effectiveEngine(ChassisKind kind, AutomobileEngine engine) {
        float scale = speedScale(kind);
        if (kind.powered() && scale == 1) {
            return engine;
        }

        float torque = kind.powered() ? engine.torque() : positive(kind.muscleTorque(), ChassisKind.DEFAULT.muscleTorque());
        float speed = (kind.powered() ? engine.speed() : positive(kind.muscleSpeed(), ChassisKind.DEFAULT.muscleSpeed())) * scale;

        return new AutomobileEngine(engine.empty(), torque, speed, engine.fuelConsumption(),
                engine.sound(), engine.model());
    }

    /** Множитель потолка скорости, подрезанный до осмысленного. Ноль и мусор значат «без изменений». */
    public static float speedScale(ChassisKind kind) {
        return positive(kind.maxSpeedScale(), 1);
    }

    /** Разрешён ли этой машине занос — и, значит, пробуксовка и заряд турбо. */
    public static boolean drifts(AutomobileEntity auto) {
        return of(auto).driftAllowed();
    }

    /**
     * С какой вертикальной скоростью техника подпрыгивает; ноль — не прыгает.
     *
     * <p>Мусор в записи датапака даёт ноль, а не отказ: непрыгающая техника — законное и самое
     * частое состояние, так что худшее, чем обернётся опечатка, — велосипед без прыжка.</p>
     */
    public static float jumpStrength(AutomobileEntity auto) {
        return positive(of(auto).jumpStrength(), 0);
    }

    /**
     * Прыгает ли техника по пробелу вместо заноса.
     *
     * <p>Нужно подсказке в HUD, а не физике: та спрашивает прямо про силу. Условие двойное потому,
     * что профиль волен разрешить и то и другое разом — тогда пробел остаётся за заносом, как
     * было, и подсказка не должна врать про прыжок, до которого нажатие не дойдёт.</p>
     */
    public static boolean jumpsInsteadOfDrifting(AutomobileEntity auto) {
        return jumpStrength(auto) > 0 && !drifts(auto);
    }

    /**
     * Слушается ли газ прямо сейчас.
     *
     * <p>Ложь бывает только у техники с толчком и только пока она стоит вовсе без толчка: доска под
     * ногами не едет от одного желания, её надо оттолкнуть. Как только доска покатилась, газ
     * работает как у всех остальных — держать педаль второй ногой не заставляем.</p>
     */
    public static boolean mayAccelerate(AutomobileEntity auto) {
        var kind = of(auto);
        return !kind.pushToStart()
                || kicking(auto)
                || Math.abs(auto.getEngineSpeed()) >= PUSH_STALL_SPEED;
    }

    /** Во сколько раз усилен разгон этим тиком. Больше единицы — водитель мускульной техники жмёт спринт. */
    public static float thrustFactor(AutomobileEntity auto) {
        return !of(auto).powered() && sprinting(auto) ? SPRINT_THRUST : 1;
    }

    /**
     * Скорость, до которой толчок ногой разгоняет технику в этом тике; ноль — толчка нет.
     *
     * <p>Толчок работает только по земле и только пока техника едет медленно: оттолкнуться в
     * полёте не от чего, а разгоняться толчками до предела — это уже не толчок, а второй газ.</p>
     */
    public static float pushImpulse(AutomobileEntity auto) {
        var kind = of(auto);
        if (!kind.pushToStart() || !kicking(auto) || !auto.automobileOnGround()) {
            return 0;
        }

        return auto.getEngineSpeed() < PUSH_KICK_SPEED ? PUSH_KICK_SPEED : 0;
    }

    /**
     * Отталкивается ли седок прямо сейчас.
     *
     * <p><b>Газ — тоже толчок, и это главное здесь.</b> Сначала толчком считался один только спринт,
     * и получалось, что на стоящей доске клавиша «вперёд» не делает ровно ничего, пока игрок сам не
     * догадается зажать спринт, — а «назад» при этом трогает доску сразу, потому что тормоз и задний
     * ход никакого толчка не спрашивают. Со стороны это выглядит как перевёрнутое управление:
     * единственная клавиша, от которой доска вообще шевелится, — задняя. Скрытого условия, без
     * которого не работает основная клавиша движения, быть не должно.</p>
     *
     * <p>Замысел «доска не едет сама, пока её не оттолкнули» при этом цел: газ на стоящей доске даёт
     * разовый толчок {@link #PUSH_KICK_SPEED}, а не плавный разгон с нуля, — трогается она рывком,
     * как настоящая. Спринт остаётся усиленным толчком и мускульной надбавкой, но перестаёт быть
     * единственным способом сдвинуться с места.</p>
     */
    private static boolean kicking(AutomobileEntity auto) {
        return auto.input.accelerating || sprinting(auto);
    }

    /** Жмёт ли седок спринт — мускульная надбавка. Подробности в javadoc класса. */
    private static boolean sprinting(AutomobileEntity auto) {
        return auto.input.holdingHorn;
    }

    private static float positive(float value, float fallback) {
        return Float.isFinite(value) && value > 0 ? value : fallback;
    }
}
