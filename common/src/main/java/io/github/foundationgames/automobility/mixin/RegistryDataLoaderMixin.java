package io.github.foundationgames.automobility.mixin;

import io.github.foundationgames.automobility.Automobility;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;

/**
 * Делает разбор реестров Automobility снисходительным: битая запись пропускается, остальные грузятся.
 *
 * <p><b>Зачем понадобился миксин.</b> Ванильный {@code RegistryDataLoader} копит ошибки разбора всех
 * записей в один список и в конце бросает {@code IllegalStateException}. Одна забытая строчка в одном
 * файле одного датапака — и мир не грузится вовсе, причём сообщение об этом теряется в стеке. Для
 * сервера, где датапаки пишут несколько человек, это неприемлемо: сломать должно ту машину, у которой
 * опечатка, а не сервер.</p>
 *
 * <p><b>Почему нельзя было обойтись кодеком.</b> Кодек не знает, какую запись он разбирает, и не умеет
 * сказать «пропусти меня»: у {@code Decoder} есть только «получилось» и «не получилось». Снисходительный
 * кодек мог бы вернуть подставное значение — но тогда битая рама молча зарегистрировалась бы пустышкой,
 * а это ровно то враньё, от которого правило снисходительного разбора и защищает.</p>
 *
 * <p><b>Границы.</b> Перехват сужен до реестров этого мода. Чужие реестры — ванильные биомы, чужие
 * аддоны — падают, как падали: решать за них, что их данные необязательны, мы не вправе.</p>
 */
@Mixin(RegistryDataLoader.class)
public abstract class RegistryDataLoaderMixin {

    /**
     * Ванильный код кладёт сюда причину, по которой запись не разобралась, чтобы позже упасть по
     * всему списку сразу. Для своих реестров мы вместо этого пишем строку в журнал и возвращаем
     * {@code null} — как если бы записи в датапаке не было.
     */
    @Redirect(
            method = "loadRegistryContents",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")
    )
    private static Object automobility$skipBrokenEntry(Map<ResourceKey<?>, Exception> errors,
                                                       Object entryKey, Object error) {
        if (entryKey instanceof ResourceKey<?> key && Automobility.isLenientRegistry(key)) {
            Automobility.LOG.error("Запись {} не разобралась и пропущена; остальные загружены",
                    key.location(), error instanceof Throwable t ? t : null);
            return null;
        }

        return errors.put((ResourceKey<?>) entryKey, (Exception) error);
    }
}
