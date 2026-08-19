package io.github.foundationgames.automobility.entity;

import java.util.Locale;
import java.util.UUID;

/**
 * Номер машины — короткий печатаемый код вида {@code A7K-2QF}.
 *
 * <p><b>Зачем он, если у сущности уже есть UUID.</b> Две причины, и обе практические. Первая:
 * команды на живом сервере подают через RCON, где селектор {@code @e[type=...]} набирать неудобно,
 * а UUID нечитаем и не запоминается. Вторая, и главная: ванильный UUID пересоздаётся, когда машину
 * сворачивают в предмет и ставят обратно, — а снаружи мода машину будут привязывать к парковочному
 * месту, и эта привязка не должна рваться от того, что машину подняли и переставили.</p>
 *
 * <p><b>Про алфавит.</b> Из него выброшены {@code I}, {@code L}, {@code O}, {@code U} и цифры
 * {@code 0}, {@code 1}: номер будут переписывать с экрана и диктовать голосом, а «ноль или О» —
 * ровно тот вопрос, которого хочется избежать. Остаётся 30 символов, шесть знаков дают 729 миллионов
 * сочетаний — для одного сервера с запасом.</p>
 */
public final class VehiclePlate {

    /** Без I, L, O, U, нуля и единицы — их путают при переписывании и надиктовке. */
    private static final char[] ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

    private static final int GROUP = 3;
    private static final int LENGTH = GROUP * 2;

    private VehiclePlate() {
    }

    /**
     * Выводит номер из UUID сущности. Детерминированно: одна и та же машина при перезаходе получит
     * тот же номер, даже если поле в NBT почему-то потерялось.
     */
    public static String of(UUID uuid) {
        long bits = uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits();

        var out = new StringBuilder(LENGTH + 1);
        for (int i = 0; i < LENGTH; i++) {
            if (i == GROUP) {
                out.append('-');
            }
            out.append(ALPHABET[(int) Math.floorMod(bits, ALPHABET.length)]);
            bits /= ALPHABET.length;
        }
        return out.toString();
    }

    /**
     * Приводит введённое человеком к каноническому виду: регистр, потерянный дефис, пробелы по краям.
     * Возвращает {@code null}, если это вообще не похоже на номер, — тогда команда честно скажет об
     * этом, вместо того чтобы искать по всему миру заведомо несуществующую машину.
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }

        var cleaned = raw.trim().toUpperCase(Locale.ROOT).replace("-", "");
        if (cleaned.length() != LENGTH) {
            return null;
        }

        for (int i = 0; i < cleaned.length(); i++) {
            if (indexIn(cleaned.charAt(i)) < 0) {
                return null;
            }
        }

        return cleaned.substring(0, GROUP) + "-" + cleaned.substring(GROUP);
    }

    private static int indexIn(char c) {
        for (int i = 0; i < ALPHABET.length; i++) {
            if (ALPHABET[i] == c) {
                return i;
            }
        }
        return -1;
    }
}
