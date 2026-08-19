package io.github.foundationgames.automobility.debug;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Кто из игроков сейчас смотрит отладку и за какой машиной следит.
 *
 * <p><b>Почему это не сохраняется.</b> Отладочная отрисовка стоит кадров, а серверный снимок — тика
 * и трафика. Включённая отладка, пережившая перезапуск, — это включённая отладка, о которой все
 * забыли: она не мешает настолько, чтобы её заметили, и ровно настолько, чтобы портить измерения.
 * Поэтому подписка живёт не дольше запуска сервера и снимается сама, стоит игроку выйти.</p>
 *
 * <p><b>Почему привязка к экземпляру сервера, а не просто статическая карта.</b> Внутри одной
 * виртуальной машины сервер поднимается не один раз — так устроен одиночный мир: вышел в меню,
 * зашёл в другой мир, и это уже другой сервер. Статическая карта пережила бы такую смену и раздала
 * бы подписки чужого мира по совпадению UUID. Хозяин карты запоминается и сверяется на каждом
 * обращении; сменился — карта пуста.</p>
 *
 * <p>Все обращения идут из игрового потока (команда и тик), поэтому обычной {@code volatile}-ссылки
 * на хозяина достаточно; сама карта всё же конкурентная — сетевой поток может заглянуть в неё
 * раньше, чем игровой закончит обход.</p>
 */
public final class DebugSubscriptions {

    /** Числа рядом со спидометром. */
    public static final int HUD = 1;
    /** Отрисовка хитбоксов и векторов в мире. */
    public static final int WORLD = 2;
    public static final int ALL = HUD | WORLD;

    private static final Map<UUID, Subscription> SUBSCRIPTIONS = new ConcurrentHashMap<>();

    private static volatile MinecraftServer owner = null;
    private static volatile long snapshotsSent = 0;

    private DebugSubscriptions() {
    }

    /**
     * @param channels что игрок хочет видеть — набор флагов {@link #HUD} и {@link #WORLD}
     * @param plate    номер машины, за которой игрок следит; пусто — ни за какой
     */
    public record Subscription(int channels, String plate) {
        public boolean has(int channel) {
            return (this.channels & channel) != 0;
        }

        public boolean following() {
            return !this.plate.isEmpty();
        }

        public boolean idle() {
            return this.channels == 0 && !this.following();
        }
    }

    private static final Subscription NONE = new Subscription(0, "");

    /** Сбрасывает всё, если сервер сменился. Дешевле сравнения ссылок ничего нет, зовём не жалея. */
    private static void checkOwner(@Nullable MinecraftServer server) {
        if (owner != server) {
            owner = server;
            SUBSCRIPTIONS.clear();
            snapshotsSent = 0;
        }
    }

    public static Subscription get(ServerPlayer player) {
        checkOwner(player.server);
        return SUBSCRIPTIONS.getOrDefault(player.getUUID(), NONE);
    }

    /** Ставит игроку набор каналов, сохраняя, за кем он следит. */
    public static Subscription setChannels(ServerPlayer player, int channels) {
        return update(player, new Subscription(channels, get(player).plate()));
    }

    /** Подписывает на снимки конкретной машины, сохраняя набор каналов. */
    public static Subscription follow(ServerPlayer player, String plate) {
        return update(player, new Subscription(get(player).channels(), plate));
    }

    /**
     * Снимает всё разом. Именно всё: «выключить» для человека означает, что после этой команды
     * сервер по нему больше ничего не считает, а не что каналы погасли, но снимки продолжают идти.
     */
    public static Subscription clear(ServerPlayer player) {
        return update(player, NONE);
    }

    private static Subscription update(ServerPlayer player, Subscription subscription) {
        checkOwner(player.server);

        if (subscription.idle()) {
            SUBSCRIPTIONS.remove(player.getUUID());
        } else {
            SUBSCRIPTIONS.put(player.getUUID(), subscription);
        }

        return subscription;
    }

    /**
     * Есть ли хоть один следящий. Проверяется на каждом тике каждой машины, поэтому здесь не должно
     * быть ничего дороже сравнения ссылки и чтения размера карты: без подписчиков мод обязан не
     * тратить на отладку вообще ничего.
     */
    public static boolean hasFollowers(@Nullable MinecraftServer server) {
        checkOwner(server);
        return !SUBSCRIPTIONS.isEmpty();
    }

    /**
     * Кому уходит снимок машины с этим номером. Заодно вычищает подписки игроков, которых на сервере
     * уже нет: отдельного крючка на выход игрока у мода нет, а держать вечную запись по UUID вышедшего
     * незачем.
     */
    public static List<ServerPlayer> followersOf(MinecraftServer server, String plate) {
        checkOwner(server);

        var result = new ArrayList<ServerPlayer>();
        for (var entry : SUBSCRIPTIONS.entrySet()) {
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                SUBSCRIPTIONS.remove(entry.getKey());
                continue;
            }

            if (plate.equals(entry.getValue().plate())) {
                result.add(player);
            }
        }

        return result;
    }

    public static int count(@Nullable MinecraftServer server) {
        checkOwner(server);
        return SUBSCRIPTIONS.size();
    }

    /** Сколько снимков ушло с этого запуска сервера. Первый вопрос отладки — идут ли они вообще. */
    public static long snapshotsSent() {
        return snapshotsSent;
    }

    public static void countSnapshots(int sent) {
        snapshotsSent += sent;
    }
}
