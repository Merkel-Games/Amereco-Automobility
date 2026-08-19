package io.github.foundationgames.automobility.radio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.platform.Platform;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Список радиостанций сервера — {@code config/automobility/radio.json}.
 *
 * <p><b>Почему отдельный файл, а не поле в {@code automobility.json}.</b> Там живут настройки —
 * числа и выключатели, которые правит владелец сервера раз в жизни. Здесь — данные, которые
 * правят регулярно и по одной записи, и разбор которых обязан быть снисходительным: испорченная
 * станция пропускается, остальные играют. Образцом взят {@code Amereco-TV/ChannelConfig}: там
 * ровно та же задача решена ровно так, и разъезжаться этим двум файлам незачем.</p>
 *
 * <p><b>Битый файл не гасит уже играющее.</b> Перезагрузка командой идёт в потоке команды, а
 * читают список игровой и сетевой потоки; поле {@code volatile} и подменяется целиком. Если
 * разбор упал, в памяти остаётся прежний список — лишняя запятая в конфиге не должна выключать
 * радио во всех машинах сервера.</p>
 *
 * <p>Станции уезжают клиенту целиком, вместе с адресами: играть поток клиент обязан сам, гнать
 * звук через сервер значило бы платить трафиком сервера за каждого слушателя. Сервер здесь —
 * не барьер доступа к звуку, а источник правды о том, какие станции вообще бывают.</p>
 */
public final class RadioStations {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Больше шестидесяти четырёх станций — это уже не радио, а каталог. Число взято у TV. */
    public static final int MAX_STATIONS = 64;

    private static final String KEY_STATIONS = "stations";

    /** volatile: пишется в потоке команды и загрузки, читается в игровом и сетевом. */
    private static volatile List<RadioStation> stations = List.of();

    private RadioStations() {
    }

    public static List<RadioStation> all() {
        return stations;
    }

    /** Станция по id или {@code null}. Список короткий — линейный поиск дешевле карты. */
    public static RadioStation byId(String id) {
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

    public static Path file() {
        return Platform.get().getConfigDir().resolve("automobility").resolve("radio.json");
    }

    /**
     * Перечитывает список с диска, создав файл по умолчанию, если его нет.
     *
     * @return {@code false}, если файл не разобрался; причина уже в логе, а в памяти остался
     *         прежний список
     */
    public static synchronized boolean load() {
        var path = file();
        try {
            if (!Files.exists(path)) {
                writeDefault(path);
            }
            var root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                Automobility.LOG.error("radio.json: ожидался объект, получено {}", root);
                return false;
            }
            apply(root.getAsJsonObject());
            return true;
        } catch (Exception e) {
            Automobility.LOG.error("radio.json не прочитан ({}), остаётся прежний список из {} станции(й)",
                    e.toString(), stations.size());
            return false;
        }
    }

    private static void apply(JsonObject root) {
        var parsed = new ArrayList<RadioStation>();
        Set<String> seen = new LinkedHashSet<>();

        var list = root.get(KEY_STATIONS);
        if (list != null && list.isJsonArray()) {
            for (JsonElement element : list.getAsJsonArray()) {
                if (parsed.size() >= MAX_STATIONS) {
                    Automobility.LOG.warn("radio.json: больше {} станций не читается", MAX_STATIONS);
                    break;
                }
                var station = parseStation(element);
                if (station == null) {
                    continue;
                }
                if (!seen.add(station.id())) {
                    Automobility.LOG.warn("radio.json: станция «{}» описана дважды, вторая запись пропущена",
                            station.id());
                    continue;
                }
                parsed.add(station);
            }
        }

        stations = List.copyOf(parsed);
        Automobility.LOG.info("radio.json прочитан: {} станции(й)", parsed.size());
    }

    /**
     * Одна запись. Возвращает {@code null} на всё, что не годится, оставив строку в логе: одна
     * испорченная станция не должна уносить остальные.
     */
    private static RadioStation parseStation(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            Automobility.LOG.warn("radio.json: запись не объект, пропущена — {}", element);
            return null;
        }
        var o = element.getAsJsonObject();
        String id = string(o, "id");
        String url = string(o, "url");
        String name = string(o, "name");
        String sound = string(o, "sound");

        if (!RadioStation.validId(id)) {
            Automobility.LOG.warn("radio.json: id «{}» не годится (только a-z, 0-9, _, -, .), станция пропущена", id);
            return null;
        }
        if (url != null && !url.isEmpty() && !RadioStation.validUrl(url)) {
            // Адрес уезжает на клиенты всех игроков; «file:» и «pipe:» здесь означали бы чтение
            // чужих файлов и запуск чужих команд. Станцию отбрасываем целиком, а не глушим адрес:
            // молча подменённая станция выглядела бы работающей и скрыла бы опечатку.
            Automobility.LOG.warn("radio.json: у станции «{}» адрес не http(s) — «{}», станция пропущена", id, url);
            return null;
        }
        if (name == null || name.isBlank()) {
            name = id;
        }
        if (name.length() > RadioStation.MAX_NAME) {
            name = name.substring(0, RadioStation.MAX_NAME);
        }

        Optional<ResourceLocation> event = Optional.empty();
        if (sound != null && !sound.isBlank()) {
            var parsedSound = ResourceLocation.tryParse(sound);
            // tryParse("") отдаёт годный «minecraft:» с пустым путём — проверять надо путь, а не null.
            if (parsedSound == null || parsedSound.getPath().isEmpty()) {
                Automobility.LOG.warn("radio.json: у станции «{}» звук «{}» не разобран, станция останется без звука",
                        id, sound);
            } else {
                event = Optional.of(parsedSound);
            }
        }

        if ((url == null || url.isEmpty()) && event.isEmpty()) {
            Automobility.LOG.warn("radio.json: у станции «{}» нет ни адреса, ни звука — играть нечего, пропущена", id);
            return null;
        }

        return new RadioStation(id, name, url == null ? "" : url, event);
    }

    private static String string(JsonObject o, String key) {
        var e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    // ----- Файл по умолчанию ----------------------------------------------------------

    /**
     * Файл по умолчанию описывает три станции, и ни у одной из них нет адреса.
     *
     * <p>Так и задумано: у свежепоставленного мода вещания нет и взяться ему неоткуда, а вот
     * ванильные пластинки есть у каждого. Владелец сервера, у которого поток есть, дописывает
     * {@code url} в готовую запись; тот, у кого нет, всё равно слышит радио.</p>
     */
    private static void writeDefault(Path path) throws IOException {
        Files.createDirectories(path.getParent());

        var list = new JsonArray();
        list.add(station("mellohi", "Mellohi", "minecraft:music_disc.mellohi"));
        list.add(station("cat", "Cat", "minecraft:music_disc.cat"));
        list.add(station("blocks", "Blocks", "minecraft:music_disc.blocks"));

        var root = new JsonObject();
        root.addProperty("_комментарий", "Радиостанции Automobility. id — только a-z, 0-9, _, -, . "
                + "url обязан быть http(s) — file:, pipe: и concat: отвергаются. "
                + "sound — ванильное звуковое событие, которое играет, когда декодера потоков нет.");
        root.add(KEY_STATIONS, list);

        Files.writeString(path, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
        Automobility.LOG.info("Создан список станций по умолчанию: {}", path);
    }

    private static JsonObject station(String id, String name, String sound) {
        var o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("name", name);
        o.addProperty("url", "");
        o.addProperty("sound", sound);
        return o;
    }
}
