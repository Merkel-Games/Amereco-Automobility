package io.github.foundationgames.automobility.event;

import io.github.foundationgames.automobility.automobile.AutomobileData;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Крючки, за которые снаружи цепляются другие моды.
 *
 * <p><b>Почему свои списки слушателей, а не события Fabric API.</b> Этот класс живёт в {@code common/} —
 * единственном месте мода, где нет и не должно быть ни {@code net.fabricmc}, ни любой другой
 * платформенной зависимости. Событие Fabric API здесь означало бы, что общий код перестал быть общим.
 * Списка на {@code CopyOnWriteArrayList} для десятка слушателей более чем достаточно: подписываются
 * один раз при загрузке мода, а читают на каждое разрушение машины.</p>
 *
 * <p><b>Зачем это вообще.</b> Ролевой сервер захочет, чтобы разбитая машина не рассыпалась деталями,
 * а возродилась на своём парковочном месте. Знать про парковки Automobility не имеет права — они
 * живут в другом моде, а связывает их третий. Поэтому мод не решает судьбу машины, а спрашивает:
 * кто-нибудь хочет забрать это разрушение себе?</p>
 */
public final class AutomobilityEvents {

    private AutomobilityEvents() {
    }

    private static final List<DestroyListener> DESTROY = new CopyOnWriteArrayList<>();
    private static final List<SpawnListener> SPAWN = new CopyOnWriteArrayList<>();

    public static void onBeforeDestroy(DestroyListener listener) {
        DESTROY.add(listener);
    }

    public static void onSpawn(SpawnListener listener) {
        SPAWN.add(listener);
    }

    /**
     * Спрашивает слушателей, ронять ли детали разрушенной машины.
     *
     * <p>Достаточно одного возражения: если хоть один слушатель ответил «не ронять», дропа не будет.
     * Так задумано — слушатель отказывается от штатного дропа именно тогда, когда берёт машину под
     * свою ответственность, и второй слушатель не должен мочь это отменить обратно.</p>
     *
     * <p>Исключение из слушателя не отменяет разрушение: машина уже разрушена, и падение чужого
     * кода не должно оставить в мире полутруп. Причина уходит в лог, дроп идёт по умолчанию.</p>
     */
    public static boolean fireBeforeDestroy(DestroyContext context) {
        boolean drop = context.dropByDefault();
        for (var listener : DESTROY) {
            try {
                if (!listener.onBeforeDestroy(context)) {
                    drop = false;
                }
            } catch (Throwable t) {
                io.github.foundationgames.automobility.Automobility.LOG.error(
                        "Слушатель разрушения машины {} упал", context.plate(), t);
            }
        }
        return drop;
    }

    public static void fireSpawn(AutomobileEntity automobile) {
        for (var listener : SPAWN) {
            try {
                listener.onSpawn(automobile);
            } catch (Throwable t) {
                io.github.foundationgames.automobility.Automobility.LOG.error(
                        "Слушатель появления машины упал", t);
            }
        }
    }

    @FunctionalInterface
    public interface DestroyListener {
        /**
         * @return {@code false}, чтобы отменить штатный дроп деталей — слушатель забирает машину себе
         */
        boolean onBeforeDestroy(DestroyContext context);
    }

    @FunctionalInterface
    public interface SpawnListener {
        void onSpawn(AutomobileEntity automobile);
    }

    /**
     * Всё, что нужно знать о разрушении, чтобы принять решение и суметь восстановить машину позже.
     *
     * @param automobile     сама сущность; на момент вызова ещё жива и стоит в мире
     * @param plate          номер машины — по нему снаружи ищут её запись
     * @param data           состав и состояние: этого достаточно, чтобы собрать машину заново
     * @param pos            где это случилось
     * @param cause          отчего машина погибла
     * @param dropByDefault  уронил бы мод детали, не вмешайся никто (лом в креативе, например, не роняет)
     */
    public record DestroyContext(AutomobileEntity automobile, String plate, AutomobileData data,
                                 Vec3 pos, Cause cause, boolean dropByDefault) {
    }

    public enum Cause {
        /** Разобрали ломом. */
        CROWBAR,
        /** Разбилась при столкновении. */
        CRASH,
        /** Убрали командой или иным служебным путём. */
        COMMAND
    }
}
