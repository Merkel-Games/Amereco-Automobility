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
    private static final List<CollisionListener> COLLISION = new CopyOnWriteArrayList<>();

    public static void onBeforeDestroy(DestroyListener listener) {
        DESTROY.add(listener);
    }

    public static void onSpawn(SpawnListener listener) {
        SPAWN.add(listener);
    }

    public static void onCollision(CollisionListener listener) {
        COLLISION.add(listener);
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

    /**
     * Сообщает слушателям об ударе.
     *
     * <p>Событие мгновенное и неотменяемое: к моменту вызова машину уже оттолкнуло, скорость уже
     * срезана. Отменять тут нечего — вмешаться можно только в последствия, а последствия (урон,
     * запись в журнал происшествий) слушатель волен придумать себе сам.</p>
     *
     * <p>Зовётся только на сервере. На клиенте та же машина считает столкновения своим порядком,
     * и второй вызов дал бы слушателю ложное удвоение — а тот, скорее всего, начислит по нему урон.</p>
     */
    public static void fireCollision(CollisionContext context) {
        for (var listener : COLLISION) {
            try {
                listener.onCollision(context);
            } catch (Throwable t) {
                io.github.foundationgames.automobility.Automobility.LOG.error(
                        "Слушатель столкновения машины {} упал", context.plate(), t);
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

    @FunctionalInterface
    public interface CollisionListener {
        void onCollision(CollisionContext context);
    }

    /**
     * Замер удара — всё, из чего можно посчитать его силу.
     *
     * <p>Здесь нарочно лежат сырые величины, а не готовая «сила удара». Порог, за которым удар
     * считается серьёзным, придётся подбирать по живым числам, и подбирать его будет тот, кто
     * пишет урон, — а он должен видеть, из чего число собрано, иначе калибровка превращается
     * в угадывание.</p>
     *
     * @param automobile кого ударило
     * @param plate      номер этой машины
     * @param kind       обо что ударилась: о другую машину или о стену
     * @param pos        точка удара: середина пересечения хитбоксов либо, для стены, сама машина
     * @param depth      насколько хитбоксы вошли друг в друга по X и Z; для стены — ноль,
     *                   стену мод нащупывает пробным телом, а не глубиной проникновения
     * @param velocity   скорость ударившей стороны за тик: у столкновения машин — фактическое
     *                   перемещение чужой машины, у стены — собственная намеченная скорость
     *                   (фактическое перемещение у упёршейся машины ноль, стена её и остановила)
     * @param inertia    вес рамы ударившей стороны; для стены — свой собственный
     * @param speed      собственная горизонтальная скорость в момент удара
     */
    public record CollisionContext(AutomobileEntity automobile, String plate, CollisionKind kind,
                                   Vec3 pos, Vec3 depth, Vec3 velocity, float inertia, float speed) {
    }

    public enum CollisionKind {
        /** Столкновение с другой машиной. */
        VEHICLE,
        /** Удар о стену — блок, на который машина не может заехать. */
        WALL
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
