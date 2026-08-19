package io.github.foundationgames.automobility.fuel;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Таблица «предмет — сколько литров он даёт», собранная из {@code fuelItems} конфига.
 *
 * <p><b>Почему разбор ленивый, а не в момент чтения конфига.</b> Конфиг читается первым делом в
 * {@code Automobility.init()} — раньше, чем реестр предметов вообще заполнен. Разобрать
 * идентификаторы там нельзя: {@code minecraft:coal} ещё не существует. Поэтому таблица собирается
 * при первом обращении и пересобирается, когда конфиг подменили целиком.</p>
 *
 * <p><b>Как замечается перезагрузка.</b> Сравнением ссылки на объект конфига, а не флагом «грязно»:
 * {@code AutomobilityConfig.load()} подменяет экземпляр целиком, поэтому «мой снимок собран по
 * другому объекту» — это ровно и только «конфиг перечитали». Флаг пришлось бы не забывать взводить
 * из всех мест, где конфиг может смениться, а ссылку забыть невозможно.</p>
 */
public final class FuelValues {

    private static volatile Table table = null;

    private FuelValues() {
    }

    /** Сколько литров даёт один такой предмет. Ноль — предмет топливом не считается. */
    public static float litresOf(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        return current().values().getOrDefault(stack.getItem(), 0f);
    }

    /** Разбирает таблицу заранее — см. {@link FuelPumps#warmUp()}, причина та же. */
    static void warmUp() {
        current();
    }

    private static Table current() {
        var config = AutomobilityConfig.get();
        var known = table;
        if (known != null && known.source() == config) {
            return known;
        }

        var built = new Table(config, parse(config));
        table = built;
        return built;
    }

    /**
     * Разбирает таблицу снисходительно: неизвестный идентификатор пропускается со строкой в лог.
     *
     * <p>Иначе одна опечатка в имени предмета из мода, который админ вчера удалил, лишила бы
     * заправку всего остального топлива — а узнал бы он об этом от игроков, а не из журнала.</p>
     */
    private static Map<Item, Float> parse(AutomobilityConfig config) {
        var values = new HashMap<Item, Float>();

        for (var entry : config.fuelItems.entrySet()) {
            var id = ResourceLocation.tryParse(entry.getKey() == null ? "" : entry.getKey());
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
                Automobility.LOG.warn("fuelItems: предмета {} нет, запись пропущена", entry.getKey());
                continue;
            }

            var litres = entry.getValue();
            if (litres == null || !Float.isFinite(litres) || litres <= 0) {
                Automobility.LOG.warn("fuelItems: у {} нездоровый объём {}, запись пропущена",
                        entry.getKey(), litres);
                continue;
            }

            values.put(BuiltInRegistries.ITEM.get(id), litres);
        }

        return values;
    }

    private record Table(AutomobilityConfig source, Map<Item, Float> values) {
    }
}
