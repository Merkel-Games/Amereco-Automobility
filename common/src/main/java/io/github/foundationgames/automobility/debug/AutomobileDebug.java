package io.github.foundationgames.automobility.debug;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import io.github.foundationgames.automobility.util.network.CommonPackets;

import java.util.Locale;

/**
 * Серверная сторона отладки: рассылка снимков и запись ударов в журнал.
 *
 * <p>Отдельный класс нужен затем, чтобы в {@link AutomobileEntity} — коде апстрима, который придётся
 * переносить на следующие версии, — от всей отладки остался один вызов.</p>
 *
 * <p><b>Про журнал ударов.</b> Он выключен по умолчанию и включается настройкой. Это не роскошь:
 * пороги, за которыми удар считается серьёзным, выбирают по живым числам с живого сервера, а не по
 * ощущению, и получить эти числа больше неоткуда — на выделенном сервере ни экрана, ни отладочной
 * отрисовки нет. Запись идёт от крючка {@link AutomobilityEvents}, а не из самой машины: урон в
 * следующей фазе будет считать по тому же крючку, и если журнал показывает одни удары, а урон
 * приходит по другим — виноват крючок, и это сразу видно.</p>
 */
public final class AutomobileDebug {

    private AutomobileDebug() {
    }

    public static void init() {
        AutomobilityEvents.onCollision(AutomobileDebug::logCollision);
    }

    /**
     * Шлёт снимок тем, кто следит за этой машиной.
     *
     * <p>Порядок проверок здесь важнее их содержания: сначала отсекается случай «никто не следит»
     * одним сравнением, потом «не тот тик», и только у машины, за которой действительно следят,
     * что-то считается. На сервере с сотней стоящих машин отладка не должна стоить ничего.</p>
     */
    public static void serverTick(AutomobileEntity automobile) {
        var server = automobile.getServer();
        if (server == null || !DebugSubscriptions.hasFollowers(server)) {
            return;
        }

        int period = AutomobilityConfig.get().debugSnapshotTicks;
        if (automobile.tickCount % period != 0) {
            return;
        }

        var followers = DebugSubscriptions.followersOf(server, automobile.getPlate());
        if (followers.isEmpty()) {
            return;
        }

        var snapshot = AutomobileSnapshot.of(automobile);
        for (var player : followers) {
            CommonPackets.sendDebugSnapshotPacket(snapshot, player);
        }
        DebugSubscriptions.countSnapshots(followers.size());
    }

    private static void logCollision(AutomobilityEvents.CollisionContext context) {
        if (!AutomobilityConfig.get().debugLogCollisions) {
            return;
        }

        Automobility.LOG.info(describe(context));
    }

    /**
     * Одна строка на удар — та самая, по которой будут выбираться пороги урона. Формат нарочно
     * плоский и одинаковый для обоих видов удара: такие строки удобно выбирать из журнала и
     * складывать в таблицу.
     */
    public static String describe(AutomobilityEvents.CollisionContext context) {
        var automobile = context.automobile();
        return String.format(Locale.ROOT,
                "Удар %s %s: hSpeed=%.4f глубина=(%.4f, %.4f) |глубина|=%.4f "
                        + "скорость_ударившего=%.4f инерция=%.3f мой_вес=%.3f "
                        + "точка=(%.2f, %.2f, %.2f) мир=%s",
                context.plate(), context.kind(), context.speed(),
                context.depth().x(), context.depth().z(), context.depth().length(),
                context.velocity().length(), context.inertia(), automobile.getFrame().weight(),
                context.pos().x(), context.pos().y(), context.pos().z(),
                automobile.level().dimension().location());
    }
}
