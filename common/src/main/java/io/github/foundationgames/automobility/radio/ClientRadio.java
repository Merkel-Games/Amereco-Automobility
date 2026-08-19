package io.github.foundationgames.automobility.radio;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.platform.Platform;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Что знает и чего хочет от радио этот конкретный клиент.
 *
 * <p>Здесь две разные вещи, и обе клиентские. Первая — <b>список станций</b>, каким его прислал
 * сервер: только отсюда проигрыватель берёт адреса, и никакого другого пути от игрока к
 * произвольному URL в клиентском коде не проложено. Подставить строку просто некуда — это и есть
 * то, чем держится ограничение, а не проверка где-то в глубине.</p>
 *
 * <p>Вторая — <b>своя папка</b>. Она не уезжает на сервер вовсе, и это не упрощение, а
 * единственно возможное устройство: файлов игрока нет ни у кого больше, а гнать звук по сети
 * значило бы платить трафиком сервера за каждого слушателя. Поэтому свою папку слышит только
 * тот, кто её включил, — у соседа в той же машине продолжает играть станция.</p>
 */
public final class ClientRadio {

    /** Больше файлов в папке всё равно не пролистать вручную. */
    private static final int MAX_TRACKS = 512;

    /** Расширения, которые игра разбирает сама. Остальное — только с чужим декодером. */
    private static final String VANILLA_EXTENSION = ".ogg";

    private static final List<String> DECODER_EXTENSIONS = List.of(
            ".mp3", ".flac", ".wav", ".m4a", ".aac", ".opus", ".webm");

    /** volatile: пишется в сетевом потоке, читается в игровом. */
    private static volatile List<RadioStation> stations = List.of();
    private static volatile boolean maySetUrl;

    private static boolean localFolder;
    private static List<Path> tracks = List.of();
    private static int track;

    private ClientRadio() {
    }

    // ----- Список станций с сервера ---------------------------------------------------

    public static List<RadioStation> stations() {
        return stations;
    }

    /** Вправе ли этот игрок задать произвольный адрес. Решает всё равно сервер. */
    public static boolean maySetUrl() {
        return maySetUrl;
    }

    public static void accept(List<RadioStation> list, boolean urlAllowed) {
        stations = List.copyOf(list);
        maySetUrl = urlAllowed;
    }

    /** Забыть всё при выходе из мира: на другом сервере станции другие. */
    public static void clear() {
        stations = List.of();
        maySetUrl = false;
        localFolder = false;
    }

    public static @Nullable RadioStation byId(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (var station : stations) {
            if (station.id().equals(id)) {
                return station;
            }
        }
        return null;
    }

    /** Имя станции для экрана. Неизвестный id показывается как есть — это диагностика. */
    public static String nameOf(String id) {
        var station = byId(id);
        return station == null ? id : station.name();
    }

    // ----- Своя папка -----------------------------------------------------------------

    /**
     * Где лежат дорожки игрока. Пустая настройка значит {@code .minecraft/automobility_radio} —
     * каталог рядом с игрой, а не внутри {@code config}: туда кладут настройки, а не музыку.
     */
    public static Path folder() {
        String configured = AutomobilityConfig.get().radioLocalFolder;
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured.trim());
        }
        return Platform.get().getGameDir().resolve("automobility_radio");
    }

    public static boolean localFolderOn() {
        return localFolder;
    }

    /** Включает свою папку и перечитывает её. {@code false} — играть нечего, папка пуста. */
    public static boolean toggleLocalFolder() {
        if (localFolder) {
            localFolder = false;
            return false;
        }
        rescan();
        localFolder = !tracks.isEmpty();
        return localFolder;
    }

    public static void nextTrack() {
        if (tracks.isEmpty()) {
            return;
        }
        track = (track + 1) % tracks.size();
    }

    public static @Nullable Path currentTrack() {
        if (!localFolder || tracks.isEmpty()) {
            return null;
        }
        return tracks.get(Math.floorMod(track, tracks.size()));
    }

    public static int trackCount() {
        return tracks.size();
    }

    /**
     * Перечитывает папку. Список расширений зависит от того, есть ли в сборке чужой декодер:
     * {@code .ogg} игра разбирает сама, всё остальное — только он. Показывать игроку mp3, который
     * заведомо не заиграет, значило бы обещать невыполнимое.
     */
    public static void rescan() {
        var dir = folder();
        var found = new ArrayList<Path>();
        boolean decoder = Platform.get().radioStreamsAvailable();

        if (Files.isDirectory(dir)) {
            try (Stream<Path> list = Files.list(dir)) {
                list.filter(Files::isRegularFile)
                        .filter(p -> playable(p, decoder))
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .limit(MAX_TRACKS)
                        .forEach(found::add);
            } catch (Exception e) {
                Automobility.LOG.warn("Радио: папку {} не прочитать ({})", dir, e.toString());
            }
        }

        tracks = List.copyOf(found);
        if (track >= tracks.size()) {
            track = 0;
        }
    }

    private static boolean playable(Path path, boolean decoder) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(VANILLA_EXTENSION)) {
            return true;
        }
        return decoder && DECODER_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    /** Разбирает ли эту дорожку сама игра. Ложь значит «нужен чужой декодер». */
    public static boolean vanillaTrack(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(VANILLA_EXTENSION);
    }
}
