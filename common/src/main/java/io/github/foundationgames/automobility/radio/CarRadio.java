package io.github.foundationgames.automobility.radio;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Правила приёмника: кто вправе что включить и что из этого услышат остальные.
 *
 * <p>Три уровня доступа, и различаются они не «важностью» действия, а тем, куда уходит его
 * последствие:</p>
 * <ol>
 *   <li><b>Станция из конфига</b> — любой сидящий в машине. Тот, кто в неё попал, уже прошёл
 *       замок; второй барьер на кнопке приёмника был бы барьером ни от чего.</li>
 *   <li><b>Произвольный адрес</b> — только оператор. Адрес, введённый игроком, уезжает на
 *       клиенты всех, кто рядом, и заставляет чужие машины ходить на названный хост. Наш
 *       {@code Amereco-TV} по этой причине запретил игрокам задавать адрес вовсе; здесь правило
 *       ослаблено ровно до оператора и не ниже.</li>
 *   <li><b>Своя папка на диске</b> — любой, но слышит только он сам. Иначе и быть не может:
 *       этих файлов у остальных нет, а гнать звук по сети значило бы платить трафиком сервера за
 *       каждого слушателя. Поэтому папка вообще не доезжает до сервера — см.
 *       {@link ClientRadio}.</li>
 * </ol>
 *
 * <p>Класс серверный: клиент спрашивает те же вопросы только затем, чтобы не рисовать кнопку, на
 * которую всё равно придёт отказ. Решает сервер.</p>
 */
public final class CarRadio {

    /** Уровень прав, с которого разрешён произвольный адрес. Тот же, что у команд мода. */
    public static final int URL_PERMISSION_LEVEL = 2;

    private CarRadio() {
    }

    /** Вправе ли игрок трогать приёмник этой машины: достаточно в ней сидеть. */
    public static boolean mayTune(AutomobileEntity automobile, @Nullable Player player) {
        return player != null && player.getVehicle() == automobile;
    }

    /** Вправе ли игрок задать произвольный адрес. */
    public static boolean maySetUrl(@Nullable Player player) {
        return player != null && player.hasPermissions(URL_PERMISSION_LEVEL);
    }

    /**
     * Включает станцию из конфига. Пустой идентификатор выключает приёмник.
     *
     * @return {@code false}, если такой станции в конфиге нет — значит её нет вовсе
     */
    public static boolean tune(AutomobileEntity automobile, String stationId) {
        if (stationId == null || stationId.isEmpty()) {
            automobile.setRadioStation("");
            automobile.setRadioUrl("");
            return true;
        }
        if (RadioStations.byId(stationId) == null) {
            return false;
        }
        automobile.setRadioStation(stationId);
        // Адрес и станция — два способа сказать одно и то же, и держать оба разом означало бы
        // спор о том, что играть. Побеждает последнее сказанное.
        automobile.setRadioUrl("");
        return true;
    }

    /**
     * Ставит произвольный адрес. Права проверяет вызывающий — здесь только разбор строки.
     *
     * @return {@code false}, если адрес не {@code http(s)}
     */
    public static boolean tuneUrl(AutomobileEntity automobile, String url) {
        if (!RadioStation.validUrl(url)) {
            return false;
        }
        automobile.setRadioUrl(url);
        automobile.setRadioStation("");
        return true;
    }

    /** Играет ли приёмник хоть что-нибудь. */
    public static boolean playing(AutomobileEntity automobile) {
        return !automobile.getRadioStation().isEmpty() || !automobile.getRadioUrl().isEmpty();
    }

    /**
     * Что показать про приёмник в {@code /automobility info} и в подсказках.
     *
     * <p>Адрес печатается как есть: его задал оператор, и увидеть, что именно он задал, —
     * единственный способ понять, почему из машины ничего не слышно.</p>
     */
    public static Component describe(AutomobileEntity automobile) {
        String url = automobile.getRadioUrl();
        if (!url.isEmpty()) {
            return Component.literal(url);
        }
        String id = automobile.getRadioStation();
        if (id.isEmpty()) {
            return Component.translatable("radio.automobility.off");
        }
        var station = RadioStations.byId(id);
        return Component.literal(station == null ? id : station.name());
    }
}
