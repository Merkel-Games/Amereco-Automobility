package io.github.foundationgames.automobility.radio;

import net.minecraft.resources.ResourceLocation;

import java.util.Locale;
import java.util.Optional;

/**
 * Одна радиостанция: короткий идентификатор, человеческое имя, адрес потока и запасное
 * звуковое событие.
 *
 * <p><b>Почему id, а не адрес.</b> В машине хранится именно идентификатор: адрес станции админ
 * поменяет завтра, а машина, настроенная на «Амереко ФМ», обязана остаться настроенной на неё.
 * По этому же идентификатору на клиенте склеиваются в один декодер все машины, слушающие одну
 * станцию, — ровно так же, как в {@code Amereco-TV} склеиваются телевизоры одного канала.</p>
 *
 * <p><b>Почему у станции два источника звука.</b> Интернет-поток играется чужим декодером, и
 * этого декодера в сборке может не быть вовсе. Поле {@code sound} называет ванильное звуковое
 * событие — обычно музыкальную пластинку, — которое зазвучит вместо потока. Это не запасной
 * путь, а основной: публичный мод обязан звучать сам по себе, без единой зависимости, и
 * настоящее вещание к нему прикручивается сверху.</p>
 *
 * @param id    только {@code a-z 0-9 _ - .} — те же символы, что и в пути {@code ResourceLocation}
 * @param name  что видно на экране радио
 * @param url   адрес потока; пустая строка значит «станция только со звуковым событием»
 * @param sound ванильное звуковое событие, играющее без декодера; пусто — станция замолчит
 */
public record RadioStation(String id, String name, String url, Optional<ResourceLocation> sound) {

    /** Хватает и на «amereco-fm», и на «night.jazz». */
    public static final int MAX_ID = 64;
    /** Имя показывается строкой в экране радио — длиннее нет смысла. */
    public static final int MAX_NAME = 128;
    /** Плейлисты бывают длинными, но не настолько. */
    public static final int MAX_URL = 512;

    /** Годится ли id в путь {@code ResourceLocation}: по нему называются ключи потоков. */
    public static boolean validId(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_ID) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Играбелен ли адрес. Сознательно узко: только {@code http} и {@code https}.
     *
     * <p>Ни {@code file:}, ни {@code pipe:}, ни {@code concat:} — и это защита, а не удобство.
     * Конфиг лежит на сервере, но адрес из него уезжает на клиенты всех игроков и скармливается
     * их декодеру. Опечатка вида {@code file:///etc/passwd} превратилась бы в чтение файлов с
     * машины игрока, а {@code pipe:} — в запуск чужой команды. Тот же довод записан в
     * {@code Amereco-TV/Channel}: адрес, попадающий на чужой клиент, обязан быть сетевым.</p>
     */
    public static boolean validUrl(String value) {
        if (value == null || value.length() > MAX_URL) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /** Есть ли у станции интернет-поток. Ложь — станция живёт одним звуковым событием. */
    public boolean hasStream() {
        return url != null && !url.isEmpty();
    }
}
