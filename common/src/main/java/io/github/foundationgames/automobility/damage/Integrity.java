package io.github.foundationgames.automobility.damage;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3d;

/**
 * Прочность кузова: сколько её осталось, что при этом отваливается и когда машина погибает.
 *
 * <p><b>Почему это отдельный класс, а не поля в машине.</b> По той же причине, что и
 * {@code FuelTank}: {@code AutomobileEntity} — это две с половиной тысячи строк апстрима, которые
 * придётся переносить на следующие версии, и вся прочность врезана в него десятком вызовов, а не
 * разбросанной по методам арифметикой.</p>
 *
 * <p><b>Две стадии, а не шкала.</b> Ниже половины машина дымит и сыплет искрами, ниже 15 % —
 * глохнет. Спущенных колёс и поагрегатного урона тут нет и не будет: это симуляторная сложность,
 * которая на ролевом сервере не окупается — игрок всё равно поедет в ремонт, и ему важно
 * «доеду или нет», а не «какой узел выбит».</p>
 *
 * <p><b>Что здесь сознательно не читает конфиг.</b> Стадии и разрушение считаются по одному только
 * синхронизированному остатку прочности, без оглядки на {@code damageEnabled}. Иначе клиент,
 * у которого свой файл настроек, рисовал бы дым не тогда, когда сервер считает машину помятой.
 * Флаг выключает <b>получение</b> урона, и живёт он в {@link CrashDamage}.</p>
 */
public final class Integrity {

    /** Ниже этой доли машина дымит и сыплет искрами. */
    public static final float SMOKE_LEVEL = 0.5f;

    /** Ниже этой доли двигатель глохнет и машину не завести. */
    public static final float STALL_LEVEL = 0.15f;

    private Integrity() {
    }

    /**
     * Полная прочность этой сборки, очки. Ноль означает «прочности у рамы нет вовсе» — такая
     * машина не мнётся и не разбивается.
     */
    public static float maxOf(AutomobileEntity auto) {
        float max = auto.getFrame().integrity();
        return Float.isFinite(max) && max > 0 ? max : 0;
    }

    /**
     * Считается ли у этой машины прочность. Ложь — у пустой рамы и у любой другой, чей автор
     * объявил нулевую прочность; подробности у {@code AutomobileFrame#integrity}.
     */
    public static boolean tracked(AutomobileEntity auto) {
        return maxOf(auto) > 0;
    }

    /**
     * Доля оставшейся прочности, от 0 до 1.
     *
     * <p>Машине без прочности отвечает единицей, а не нулём. Это не мелочь: по этой доле считаются
     * стадии, и ноль означал бы, что недособранная машина на пустой раме дымит и не заводится.</p>
     */
    public static float level(AutomobileEntity auto) {
        float max = maxOf(auto);
        return max <= 0 ? 1 : Mth.clamp(auto.getIntegrity() / max, 0, 1);
    }

    /** Дымит ли машина: помята больше чем наполовину. */
    public static boolean smoking(AutomobileEntity auto) {
        return tracked(auto) && level(auto) < SMOKE_LEVEL;
    }

    /** Заглох ли двигатель от повреждений. Проверяется рядом с пустым баком и означает то же самое. */
    public static boolean stalled(AutomobileEntity auto) {
        return tracked(auto) && level(auto) < STALL_LEVEL;
    }

    /**
     * Наливает прочность машине, которая своей не знает: только что собранной либо поставленной из
     * предмета, сделанного до появления прочности. Полной, по тем же соображениям, что и бак.
     *
     * <p>Первым тиком, а не конструктором: прочность берётся из рамы, а раму машине выставляют уже
     * после создания — из NBT, из предмета или командой.</p>
     */
    public static void restoreIfNew(AutomobileEntity auto) {
        if (auto.level().isClientSide() || auto.isIntegrityKnown()) {
            return;
        }

        auto.setIntegrity(maxOf(auto));
    }

    /**
     * Снимает прочность и, если она кончилась, разбивает машину.
     *
     * @return {@code true}, если машина этим ударом погибла
     */
    public static boolean damage(AutomobileEntity auto, float amount) {
        if (!(amount > 0) || !tracked(auto) || auto.level().isClientSide()) {
            return false;
        }

        float left = auto.getIntegrity() - amount;
        if (left > 0) {
            auto.setIntegrity(left);
            return false;
        }

        auto.setIntegrity(0);
        destroy(auto);
        return true;
    }

    /**
     * Чинит на заданное число очков и отвечает, сколько прочности прибавилось.
     *
     * <p>Это примитив, а не игровая механика ремонта: он не спрашивает, где машина, кто её чинит и
     * за сколько. Экономика ремонта живёт снаружи мода — там же, где и деньги.</p>
     */
    public static float repair(AutomobileEntity auto, float amount) {
        if (!tracked(auto) || !(amount > 0)) {
            return 0;
        }

        float before = auto.getIntegrity();
        auto.setIntegrity(before + amount);
        return auto.getIntegrity() - before;
    }

    /**
     * Разбивает машину насмерть.
     *
     * <p>Дроп ставится «да», а не «нет»: слушатель {@code BEFORE_DESTROY} снаружи его отменит, если
     * берёт машину себе, и это единственное место, где такое решение принимается. Мод же не вправе
     * молча съесть детали машины, за которую игрок платил.</p>
     */
    public static void destroy(AutomobileEntity auto) {
        auto.playHitSound(auto.position());

        if (auto.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.LARGE_SMOKE, auto.getX(), auto.getY() + 0.5, auto.getZ(),
                    18, 0.4, 0.3, 0.4, 0.02);
        }

        auto.destroyAutomobile(true, Entity.RemovalReason.KILLED, AutomobilityEvents.Cause.CRASH);
    }

    /**
     * Дым и искры из-под капота. Зовётся с клиента каждый тик.
     *
     * <p>Частицы ставятся у двигателя, а не в середине машины: помятой считается вся машина, но
     * смотрит игрок на капот, и дым из-под днища читался бы как горящее колесо.</p>
     *
     * <p>Разреженность нарочная. На стоянке разбитых машин может стоять десяток, и струя дыма
     * каждый тик от каждой — это заметные кадры на ровном месте; глазу же хватает пары частиц
     * в секунду, чтобы понять, что машина не в порядке.</p>
     */
    public static void clientTick(AutomobileEntity auto) {
        if (!auto.level().isClientSide() || !smoking(auto)) {
            return;
        }

        var random = auto.level().random;
        float level = level(auto);
        boolean critical = level < STALL_LEVEL;

        if (random.nextInt(critical ? 2 : 3) != 0) {
            return;
        }

        var enginePos = auto.getFrame().model().enginePos();
        var pos = new Vector3d(enginePos.x() * 0.0625, enginePos.y() * 0.0625, enginePos.z() * 0.0625);
        auto.localPosToWorldSpace(pos);

        // Точка двигателя из модели лежит внутри кузова, у самого днища: дым, пущенный прямо из
        // неё, теряется под машиной и виден только снизу. Поднимаем над капотом — так же, как
        // апстрим поднимает дым из-под колёс в заносе.
        pos.add(0, 0.45, 0);

        double spread = 0.12;
        double x = pos.x() + (random.nextDouble() - 0.5) * spread;
        double y = pos.y() + (random.nextDouble() - 0.5) * spread;
        double z = pos.z() + (random.nextDouble() - 0.5) * spread;

        // Дым крупный на обеих стадиях. Мелкий {@code SMOKE} пробовался для первой и был отвергнут
        // по скриншотам: с трёх метров он читается как две чёрные точки, то есть не читается вовсе,
        // а стадия существует ровно затем, чтобы её заметили со стороны.
        auto.level().addParticle(ParticleTypes.LARGE_SMOKE, x, y, z, 0, 0.02, 0);

        // Искры реже дыма и только у сильно разбитой машины: дым — это «помята», искры — «вот-вот
        // встанет», и различать их на глаз игрок должен без подсказки.
        if (critical && random.nextInt(3) == 0) {
            auto.level().addParticle(ParticleTypes.ELECTRIC_SPARK, x, y, z,
                    (random.nextDouble() - 0.5) * 0.05, 0.04, (random.nextDouble() - 0.5) * 0.05);
        }
    }
}
