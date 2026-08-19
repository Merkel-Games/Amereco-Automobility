package io.github.foundationgames.automobility.fuel;

import io.github.foundationgames.automobility.chassis.Chassis;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * Бак машины: сколько в него влезает, как быстро пустеет и заводится ли машина на остатке.
 *
 * <p><b>Почему расход считает отдельный класс, а не сама машина.</b> {@code AutomobileEntity} —
 * это две с половиной тысячи строк апстрима, которые ещё придётся обновлять. Всё, что вставлено в
 * него отсюда, — три вызова; переносить такое между версиями можно, а разбросанную по методам
 * арифметику расхода — уже нет.</p>
 *
 * <p><b>Единицы.</b> Ёмкость — литры, расход двигателя — литры в минуту на полном газу. В тик
 * пересчитывает {@link #TICKS_PER_MINUTE} здесь и только здесь: наружу тиковая дробь не выходит
 * ни в датапак, ни в конфиг, ни на экран.</p>
 */
public final class FuelTank {

    /**
     * Какую долю полного расхода двигатель жжёт, вообще не двигая машину.
     *
     * <p>Ноль здесь был бы удобнее в расчёте и неверен по сути: заведённый двигатель тратит топливо
     * и стоя. Без этой доли машина, брошенная заведённой на сутки, поехала бы на полном баке —
     * а на ролевом сервере машины простаивают куда дольше, чем ездят.</p>
     */
    private static final float IDLE_SHARE = 0.15f;

    private static final float TICKS_PER_MINUTE = 20 * 60;

    private FuelTank() {
    }

    /** Ёмкость бака этой машины, литры. Ноль означает «бака нет». */
    public static float capacityOf(AutomobileEntity auto) {
        float capacity = auto.getFrame().fuelCapacity();
        return Float.isFinite(capacity) && capacity > 0 ? capacity : 0;
    }

    /**
     * Расход двигателя, литры в минуту на полном газу. Ноль означает «топливо не нужно».
     *
     * <p>Шасси спрашивается раньше двигателя и отвечает за всю машину: велосипед не тратит топлива,
     * даже если кто-то ухитрился поставить на него двигатель. Ответ именно нулём, а не отдельным
     * флагом «не тратит», нарочен — ноль здесь уже значит «топливо не нужно», и вся остальная
     * подсистема (заводится ли, рисовать ли полосу, списывать ли в тике) разбирает этот случай с
     * первого дня.</p>
     */
    public static float consumptionOf(AutomobileEntity auto) {
        if (!Chassis.of(auto).consumesFuel()) {
            return 0;
        }

        float consumption = auto.getEngine().fuelConsumption();
        return Float.isFinite(consumption) && consumption > 0 ? consumption : 0;
    }

    /**
     * Тянет ли двигатель прямо сейчас.
     *
     * <p>Двигатель с нулевым расходом заводится всегда и не смотрит на бак вовсе. Это не поблажка,
     * а единственный способ не сломать разом творческий двигатель, пустой двигатель у только что
     * заспавненной командой машины и любую будущую электрическую тележку: у всех троих бак либо
     * бессмысленен, либо отсутствует.</p>
     */
    public static boolean fueled(AutomobileEntity auto) {
        return consumptionOf(auto) <= 0 || auto.getFuel() > 0;
    }

    /** Сколько бака осталось, от 0 до 1. Машине без бака отвечает нулём — рисовать нечего. */
    public static float level(AutomobileEntity auto) {
        float capacity = capacityOf(auto);
        return capacity <= 0 ? 0 : Mth.clamp(auto.getFuel() / capacity, 0, 1);
    }

    /**
     * Сжигает топливо за один тик и отвечает, тянет ли двигатель после этого.
     *
     * <p>Вызывается из {@code movementTick()} до того, как газ превращается в ускорение: иначе на
     * последних каплях машина успевала бы разогнаться на топливе, которого в этом же тике уже нет.</p>
     *
     * <p>Считает только сервер. Бак — синхронизируемое поле, и если бы клиент жёг своё, то у
     * водителя стрелка падала бы вдвое быстрее, чем у наблюдателя рядом. Читают же остаток обе
     * стороны: клиент водителя ведёт физику сам, и без этой проверки он продолжал бы разгоняться
     * на пустом баке, а сервер бы его дёргал назад.</p>
     */
    public static boolean tick(AutomobileEntity auto) {
        if (auto.level().isClientSide()) {
            return fueled(auto);
        }

        float consumption = consumptionOf(auto);
        if (consumption <= 0) {
            return true;
        }

        float fuel = auto.getFuel();
        if (fuel <= 0) {
            return false;
        }

        if (!auto.engineRunning()) {
            return true;
        }

        // Проверка каждый тик и без запоминания: водитель меняется на ходу, а «водил творческий,
        // значит и дальше творческий» — это способ проехать весь сервер на одном баке, пересев.
        if (auto.getControllingPassenger() instanceof Player player && player.isCreative()) {
            return true;
        }

        float factor = AutomobilityConfig.get().fuelUsageFactor;
        if (factor <= 0) {
            return true;
        }

        float burned = consumption * throttleShare(auto) * factor / TICKS_PER_MINUTE;
        auto.setFuel(Math.max(0, fuel - burned));

        return auto.getFuel() > 0;
    }

    /**
     * Доля полного расхода, соответствующая текущему нажатию на газ.
     *
     * <p>Мерой газа взята скорость двигателя относительно той, которую эта сборка держит спокойно
     * ({@code comfortableSpeed}), а не сам факт нажатия клавиши: нажатая клавиша одинакова у
     * ползущей в горку рикши и у разогнанного автобуса, а топливо они жгут по-разному. Скорость
     * берётся своя, двигателя, без ускорителей — за буст топливо не платят, он и так подарок.</p>
     */
    private static float throttleShare(AutomobileEntity auto) {
        float top = auto.getStats().getComfortableSpeed();
        float load = top > 0 ? Mth.clamp(Math.abs(auto.getEngineSpeed()) / top, 0, 1) : 1;
        return IDLE_SHARE + (1 - IDLE_SHARE) * load;
    }
}
