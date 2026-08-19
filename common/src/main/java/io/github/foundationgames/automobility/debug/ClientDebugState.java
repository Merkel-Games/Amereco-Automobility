package io.github.foundationgames.automobility.debug;

import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/**
 * Что клиент знает об отладке: какие каналы ему включили и какие снимки прислали.
 *
 * <p>Каналы приходят с сервера, а не хранятся на клиенте, потому что включает их серверная команда:
 * иначе после {@code /automobility debug off} у игрока осталась бы включённой отрисовка, которую
 * сервер уже не считает, — и он бы видел мёртвые числа, не понимая, что они мёртвые.</p>
 *
 * <p><b>Про устаревание.</b> У снимка запоминается игровое время его прихода. Показывать чужой
 * тик как текущий нельзя: снимок ходит раз в несколько тиков, между посылками сервер живёт дальше,
 * а на разрыве связи или смене мира последние числа зависли бы на экране навсегда и выглядели бы
 * достоверно. Протухшего снимка для отладки не существует.</p>
 */
public final class ClientDebugState {

    /** Дольше секунды снимок не живёт: раз в пять тиков — это четыре пропущенные посылки подряд. */
    private static final long FRESH_TICKS = 20;

    private static final Map<Integer, Entry> SNAPSHOTS = new HashMap<>();

    private static int channels = 0;
    private static String plate = "";

    /**
     * Мир, к которому относится включённая отладка.
     *
     * <p>Слабая ссылка, а не обычная: держать выгруженный {@code ClientLevel} значит держать вместе
     * с ним все его сущности и чанки. Здесь она нужна только для сравнения «тот же мир или уже
     * другой», а для этого сгодится и опустевшая ссылка.</p>
     *
     * <p>Сама сверка нужна затем, что каналы включает сервер, а выключить их у вышедшего игрока
     * ему уже нечем. Без неё отладка, включённая в одном мире, продолжала бы рисоваться в другом,
     * где её никто не включал и где сервер по ней ничего не считает.</p>
     */
    private static WeakReference<Object> levelRef = new WeakReference<>(null);

    private ClientDebugState() {
    }

    private record Entry(AutomobileSnapshot snapshot, long arrivedAt) {
    }

    public static void setChannels(int channels, String plate) {
        forgetOnWorldChange();

        ClientDebugState.channels = channels;
        ClientDebugState.plate = plate;
        SNAPSHOTS.clear();
    }

    public static boolean hud() {
        forgetOnWorldChange();
        return (channels & DebugSubscriptions.HUD) != 0;
    }

    public static boolean world() {
        forgetOnWorldChange();
        return (channels & DebugSubscriptions.WORLD) != 0;
    }

    private static void forgetOnWorldChange() {
        var level = Minecraft.getInstance().level;
        if (levelRef.get() != level) {
            levelRef = new WeakReference<>(level);
            channels = 0;
            plate = "";
            SNAPSHOTS.clear();
        }
    }

    /** Номер машины, за которой следит игрок; пусто — ни за какой. */
    public static String followedPlate() {
        return plate;
    }

    public static void receive(AutomobileSnapshot snapshot) {
        SNAPSHOTS.put(snapshot.entityId(), new Entry(snapshot, now()));
    }

    /** Свежий снимок этой машины либо {@code null}, если его нет или он протух. */
    public static @Nullable AutomobileSnapshot snapshot(int entityId) {
        var entry = SNAPSHOTS.get(entityId);
        if (entry == null) {
            return null;
        }

        // Время идёт назад при смене мира — там своя нумерация тиков. Такой снимок тоже чужой.
        long age = now() - entry.arrivedAt();
        if (age < 0 || age > FRESH_TICKS) {
            SNAPSHOTS.remove(entityId);
            return null;
        }

        return entry.snapshot();
    }

    /** Первый свежий снимок вообще — им пользуется индикатор, когда игрок следит за чужой машиной. */
    public static @Nullable AutomobileSnapshot anySnapshot() {
        for (var id : SNAPSHOTS.keySet().toArray(new Integer[0])) {
            var snapshot = snapshot(id);
            if (snapshot != null) {
                return snapshot;
            }
        }

        return null;
    }

    private static long now() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }
}
