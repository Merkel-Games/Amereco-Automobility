package io.github.foundationgames.automobility.damage;

import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.entity.AutomobilityEntities;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Откуда берётся урон машине и во что он превращается.
 *
 * <p><b>Сила удара измеряется скоростью, а не глубиной проникновения.</b> Это вывод фазы 1, а не
 * вкус: хитбоксы машин раздуты на 0.15, поэтому лёгкое касание даёт глубину ≈0.25, а медленная
 * давка в пробке — 1.5, то есть больше настоящего удара на полном ходу (1.25). По глубине сильный
 * удар от слабого не отличить вовсе.</p>
 *
 * <p><b>Скорость берётся относительная.</b> У столкновения машин апстрим даёт скорость ударившего
 * в мировых координатах, и по ней две машины, едущие рядом с одинаковой скоростью, «бьют» друг
 * друга на полном ходу от одного касания бортами. Разница принципиальная и её легко не заметить:
 * ошибка проявляется не на испытательном стенде, а в колонне на дороге.</p>
 *
 * <p><b>Считает только сервер.</b> Клиент и сервер на ударе расходятся вдвое — измерено там же, в
 * фазе 1. Урон, посчитанный клиентом, был бы вторым, независимым и неверным.</p>
 */
public final class CrashDamage {

    /**
     * Урон в очках прочности при ударе ровно на {@code crashSpeedMax}.
     *
     * <p>Полсотни — это половина стандартной рамы. Вместе с порогами по умолчанию выходит, что
     * удар о стену на полном ходу (0.6225) снимает около трети: первая авария пугает, вторая
     * заставляет дымить, третья добивает. Число живёт здесь, а не в конфиге, потому что крутить
     * силу аварий удобнее одним порогом скорости, а не двумя связанными числами.</p>
     */
    private static final float HIT_DAMAGE = 50f;

    /**
     * Сколько тиков после удара машина не получает нового урона.
     *
     * <p>Своя пауза нужна затем, что у удара о стену в апстриме её нет вовсе: машина с зажатым
     * газом у стены выдаёт удар раз в двенадцать тиков бесконечно. Порог по скорости такую машину
     * уже отсекает, но пауза — вторая независимая защита от того же: порог правится в конфиге, и
     * администратор, опустивший его «чтобы аварии были заметнее», не должен получить автопарк,
     * рассыпающийся у бордюров. Двенадцать тиков взяты у апстримного счётчика столкновений машин,
     * чтобы у обоих видов удара пауза была одинаковой.</p>
     */
    private static final int HIT_COOLDOWN = 12;

    /**
     * Сколько тиков надо падать, чтобы приземление вообще считалось падением.
     *
     * <p>Гейт нужен не ради силы удара, а ради ложных срабатываний: на ухабах и при работе подвески
     * {@code automobileOnGround} мигает на тик-другой, и без него машина «падала» бы на каждой
     * кочке.</p>
     */
    private static final int FALL_TICKS_MIN = 5;

    /**
     * Мера высоты падения в тиках.
     *
     * <p><b>Зачем делить скорость на время.</b> Одной вертикальной скорости мало: она упирается в
     * терминальную (1.2 блока в тик, набирается за пятнадцать тиков) и дальше не растёт вовсе —
     * падение с десяти блоков и падение с сотни приходили бы с одинаковым числом. Умножение на
     * долю времени падения возвращает высоту в расчёт: сила выходит примерно
     * пропорциональной пройденным блокам.</p>
     *
     * <p><b>Почему двадцать, а не пятнадцать.</b> Пятнадцать — это честное время разгона до
     * терминальной скорости, и оно проверено измерением: съезд с двухблочного бордюра давал
     * ровно 0.34 при пороге 0.35, то есть держался на самой границе. Счётчик падения набегает на
     * тик-другой больше свободного падения — приземление замечается по состоянию прошлого тика, —
     * и запас здесь дешевле, чем помятая машина от съезда с тротуара. С двадцатью урон начинается
     * примерно с трёх с половиной блоков, с пятнадцати блоков стандартная рама гибнет, с двадцати
     * с лишним — разбивается сразу.</p>
     */
    private static final float FALL_TICKS_TERMINAL = 20;

    private CrashDamage() {
    }

    /** Отсчитывает паузу между ударами. Зовётся из тика машины на сервере. */
    public static void serverTick(AutomobileEntity auto) {
        if (auto.getCrashCooldown() > 0) {
            auto.setCrashCooldown(auto.getCrashCooldown() - 1);
        }
    }

    /**
     * Удар о другую машину.
     *
     * @param otherMovement перемещение чужой машины за тик, в мировых координатах
     * @param otherWeight   вес чужой рамы
     */
    public static void onVehicleHit(AutomobileEntity auto, Vec3 otherMovement, float otherWeight) {
        // Вертикальная составляющая обнуляется намеренно. Машина, упавшая на другую, уже получит
        // своё от приземления, и засчитать ту же самую вертикаль второй раз значило бы взять с неё
        // двойную плату за одно падение.
        var relative = otherMovement.subtract(auto.getMeasuredMovement()).multiply(1, 0, 1);

        hit(auto, (float) relative.length(), massShare(auto, otherWeight));
    }

    /**
     * Удар о стену. Сила — собственная горизонтальная скорость: стена неподвижна, и вся энергия
     * удара пришла с машиной.
     */
    public static void onWallHit(AutomobileEntity auto) {
        hit(auto, Math.abs(auto.getHSpeed()), 1);
    }

    /**
     * Приземление после падения. Сила считается по скорости и времени падения сразу — почему
     * одной скорости мало, написано у {@link #FALL_TICKS_TERMINAL}.
     *
     * @param fallTicks сколько тиков машина падала
     * @param vSpeed    вертикальная скорость в момент касания, отрицательная при падении
     */
    public static void onLanding(AutomobileEntity auto, int fallTicks, float vSpeed) {
        if (fallTicks < FALL_TICKS_MIN || vSpeed >= 0) {
            return;
        }

        hit(auto, -vSpeed * fallTicks / FALL_TICKS_TERMINAL, 1);
    }

    /**
     * Взрыв рядом.
     *
     * <p>Зовётся крючком {@code ExplosionMixin} — ванильные источники урона до машины не доходят
     * сами: она не {@code LivingEntity}, и {@code hurt} у неё ничего не делает.</p>
     *
     * <p>Прямой видимости мод не проверяет, хотя ваниль для живых существ проверяет. Это упрощение,
     * а не недосмотр: машина — не точка, её кузов торчит из-за угла, за которым «спрятался» её
     * центр, и честная проверка одной линии до центра врала бы чаще, чем её отсутствие.</p>
     *
     * @param radius сила взрыва — та самая, что у ваниль­ного {@code Explosion}: у динамита 4,
     *               у крипера 3, у заряженного 6
     */
    public static void onExplosion(Level level, double x, double y, double z, float radius) {
        if (level.isClientSide() || !(radius > 0)) {
            return;
        }

        // Двойной радиус — ванильная граница действия взрыва на сущности; за ней не толкает и не
        // жжёт даже игрока, и машине там взяться урону неоткуда.
        double reach = radius * 2;
        var center = new Vec3(x, y, z);
        var box = new AABB(x - reach, y - reach, z - reach, x + reach, y + reach, z + reach);

        for (var auto : level.getEntitiesOfClass(AutomobileEntity.class, box)) {
            double distance = auto.position().distanceTo(center);
            if (distance > reach) {
                continue;
            }

            // Сила переводится в те же блоки в тик, что и у остальных источников: динамит в упор
            // даёт единицу — вдвое сильнее хорошего удара о стену; заряженный крипер в упор
            // перешагивает порог полного разрушения, и это ровно то, чего от него ждут.
            float force = (float) (radius * 0.25 * (1 - distance / reach));
            hit(auto, force, 1);
        }
    }

    /**
     * Общий путь всех ударов: порог, пауза, порог разрушения, урон.
     *
     * @param force     сила удара в блоках за тик
     * @param massShare поправка на вес ударившего; для стены, падения и взрыва единица
     */
    private static void hit(AutomobileEntity auto, float force, float massShare) {
        if (auto.level().isClientSide() || !Float.isFinite(force)) {
            return;
        }

        var config = AutomobilityConfig.get();
        if (!config.damageEnabled || !Integrity.tracked(auto)) {
            return;
        }

        // Ниже порога — только звук, который апстрим уже сыграл. Сюда попадают трение бортами в
        // свалке и упершаяся в стену машина с зажатым газом; ни то ни другое не авария.
        if (force < config.crashSpeedMin) {
            return;
        }

        // Порог полного разрушения проверяется до паузы: удар такой силы не должен пропасть
        // оттого, что пять тиков назад машина задела бордюр.
        if (force >= config.crashDestroyThreshold) {
            hurtPassengers(auto, force);
            Integrity.destroy(auto);
            return;
        }

        if (auto.getCrashCooldown() > 0) {
            return;
        }
        auto.setCrashCooldown(HIT_COOLDOWN);

        hurtPassengers(auto, force);

        float scale = (force - config.crashSpeedMin) / (config.crashSpeedMax - config.crashSpeedMin);
        Integrity.damage(auto, HIT_DAMAGE * scale * massShare);
    }

    /**
     * Во сколько раз удар тяжёлой машины больнее удара лёгкой.
     *
     * <p>Формула взята той же, какой апстрим считает отталкивание при столкновении: при равных
     * весах единица, тяжёлый бьёт сильнее, лёгкий слабее. Пределы поставлены не от осторожности, а
     * от датапаков: рама с почти нулевым весом иначе била бы всех остальных с сорокакратной силой.</p>
     */
    private static float massShare(AutomobileEntity auto, float otherWeight) {
        float own = auto.getFrame().weight();
        if (!(own > 0) || !Float.isFinite(otherWeight) || otherWeight < 0) {
            return 1;
        }

        return Mth.clamp((1 + otherWeight / own) * 0.5f, 0.25f, 4f);
    }

    /**
     * Урон сидящим внутри. По умолчанию выключен множителем ноль — обоснование в конфиге.
     *
     * <p>Десятка в формуле — та же мера, по которой апстрим считает урон сбитому пешеходу
     * ({@code runOverEntities}): удар на скорости 0.6 при множителе единица снимает шесть сердец.
     * Одинаковая мера здесь важнее точности: тот, кто будет включать этот множитель, уже видел,
     * во что обходится наезд, и сможет отмерить от знакомого числа.</p>
     */
    private static void hurtPassengers(AutomobileEntity auto, float force) {
        float factor = AutomobilityConfig.get().passengerDamageFactor;
        if (!(factor > 0) || auto.getPassengers().isEmpty()) {
            return;
        }

        AutomobilityEntities.automobileDamageSource(auto.level()).ifPresent(source -> {
            float amount = force * factor * 10;
            for (var passenger : auto.getPassengers()) {
                if (passenger instanceof LivingEntity living) {
                    living.hurt(source, amount);
                }
            }
        });
    }
}
