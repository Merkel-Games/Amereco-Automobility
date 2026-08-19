package io.github.foundationgames.automobility.fuel;

import io.github.foundationgames.automobility.Automobility;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Кому какая колонка вправе налить — при включённом {@code pumpRequiresAuthorization}.
 *
 * <p><b>Почему это не поле блок-сущности.</b> Колонкой работает и чужой блок из конфига или тега,
 * у которого блок-сущности нет вовсе и приделать её некуда. Разрешения, живущие только у нашего
 * блока, означали бы, что касса умеет работать лишь с колонками мода, — а мод как раз обещает
 * обратное. Поэтому хранилище одно на измерение, а колонка адресуется координатой: колонка
 * неподвижна, координата у неё уже есть, и заводить блокам второй вид номеров рядом с номерами
 * машин незачем.</p>
 *
 * <p><b>Мод не знает, за что выдано разрешение.</b> Ни цены, ни счёта, ни кассира здесь нет и не
 * будет: разрешение — это «столько-то литров этой машине с этой колонки», а чем оно оплачено,
 * решает тот, кто его выдал.</p>
 */
public class PumpAuthorizations extends SavedData {

    /** Имя файла в {@code data/} измерения. Меняя его, вы забываете все выданные разрешения. */
    public static final String FILE = "automobility_pumps";

    /**
     * Разрешение без предела по объёму: наливать этой машине, пока не отзовут.
     *
     * <p>Отрицательное число, а не бесконечность: бесконечность пришлось бы отдельно оговаривать
     * при каждом вычитании, а отрицательный остаток и так не может возникнуть у обычного разрешения —
     * исчерпанное удаляется целиком.</p>
     */
    public static final float UNLIMITED = -1f;

    private static final String PUMPS = "pumps";
    private static final String GRANTS = "grants";
    private static final String PLATE = "plate";
    private static final String LITRES = "litres";

    private final ServerLevel level;
    private final Map<BlockPos, Map<String, Float>> grants = new HashMap<>();

    private PumpAuthorizations(ServerLevel level) {
        this.level = level;
    }

    public static PumpAuthorizations get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                tag -> load(level, tag), () -> new PumpAuthorizations(level), FILE);
    }

    private static PumpAuthorizations load(ServerLevel level, CompoundTag tag) {
        var data = new PumpAuthorizations(level);

        for (var pumpTag : tag.getList(PUMPS, Tag.TAG_COMPOUND)) {
            var pump = (CompoundTag) pumpTag;
            var pos = new BlockPos(pump.getInt("x"), pump.getInt("y"), pump.getInt("z"));

            var perPlate = new LinkedHashMap<String, Float>();
            for (var grantTag : pump.getList(GRANTS, Tag.TAG_COMPOUND)) {
                var grant = (CompoundTag) grantTag;
                var plate = grant.getString(PLATE);
                if (plate.isEmpty()) {
                    // Разрешение без номера машины некому предъявить. Пропускаем со строкой в лог,
                    // а не роняем загрузку измерения: файл мог пережить смену формата номера.
                    Automobility.LOG.warn("Разрешение колонки {} без номера машины — пропущено", pos);
                    continue;
                }
                perPlate.put(plate, grant.getFloat(LITRES));
            }

            if (!perPlate.isEmpty()) {
                data.grants.put(pos, perPlate);
            }
        }

        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        // Мусор выметается перед записью, а не по таймеру: разрешение, выданное блоку, которого
        // больше нет, никому уже не пригодится, а файл будет расти от каждой снесённой заправки.
        sweep();

        var pumps = new ListTag();
        for (var pump : grants.entrySet()) {
            var pumpTag = new CompoundTag();
            pumpTag.putInt("x", pump.getKey().getX());
            pumpTag.putInt("y", pump.getKey().getY());
            pumpTag.putInt("z", pump.getKey().getZ());

            var list = new ListTag();
            for (var grant : pump.getValue().entrySet()) {
                var grantTag = new CompoundTag();
                grantTag.putString(PLATE, grant.getKey());
                grantTag.putFloat(LITRES, grant.getValue());
                list.add(grantTag);
            }
            pumpTag.put(GRANTS, list);

            pumps.add(pumpTag);
        }

        tag.put(PUMPS, pumps);
        return tag;
    }

    /**
     * Сколько литров разрешено налить этой машине с этой колонки.
     *
     * @return ноль — разрешения нет, {@link #UNLIMITED} — без предела, иначе остаток в литрах
     */
    public float allowance(BlockPos pump, String plate) {
        // Разрешение, выданное координате, которая перестала быть колонкой, гаснет прямо здесь, а
        // не ждёт уборки: иначе снесённую и отстроенную заново заправку унаследовали бы чужие
        // разрешения, выданные предыдущему хозяину места.
        if (!stillAPump(pump)) {
            if (grants.remove(pump) != null) {
                setDirty();
            }
            return 0;
        }

        var perPlate = grants.get(pump);
        if (perPlate == null) {
            return 0;
        }
        return perPlate.getOrDefault(plate, 0f);
    }

    public void grant(BlockPos pump, String plate, float litres) {
        grants.computeIfAbsent(pump.immutable(), key -> new LinkedHashMap<>()).put(plate, litres);
        setDirty();
    }

    public boolean revoke(BlockPos pump, String plate) {
        var perPlate = grants.get(pump);
        if (perPlate == null || perPlate.remove(plate) == null) {
            return false;
        }

        if (perPlate.isEmpty()) {
            grants.remove(pump);
        }
        setDirty();
        return true;
    }

    /**
     * Списывает налитое с разрешения. Исчерпанное разрешение исчезает — следующий тычок в колонку
     * получит отказ, и это единственный способ узнать, что бак не влез в оплаченный объём.
     */
    public void spend(BlockPos pump, String plate, float litres) {
        var perPlate = grants.get(pump);
        if (perPlate == null) {
            return;
        }

        var left = perPlate.get(plate);
        if (left == null || left == UNLIMITED) {
            return;
        }

        float rest = left - litres;
        if (rest > 0) {
            perPlate.put(plate, rest);
        } else {
            perPlate.remove(plate);
            if (perPlate.isEmpty()) {
                grants.remove(pump);
            }
        }
        setDirty();
    }

    /** Действующие разрешения этой колонки — то, что печатает {@code pump scan}. */
    public Map<String, Float> at(BlockPos pump) {
        var perPlate = grants.get(pump);
        return perPlate == null ? Map.of() : Map.copyOf(perPlate);
    }

    /** Забывает всё, что было выдано этой координатой. Зовётся, когда наш блок сносят. */
    public void forget(BlockPos pump) {
        if (grants.remove(pump) != null) {
            setDirty();
        }
    }

    /**
     * Выбрасывает разрешения координат, которые больше не колонки.
     *
     * @return сколько колонок забыто
     */
    public int sweep() {
        var stale = new ArrayList<BlockPos>();
        for (var pump : grants.keySet()) {
            if (!stillAPump(pump)) {
                stale.add(pump);
            }
        }

        for (var pump : stale) {
            grants.remove(pump);
            Automobility.LOG.info("Колонки на {} больше нет — её разрешения забыты", pump);
        }

        if (!stale.isEmpty()) {
            setDirty();
        }
        return stale.size();
    }

    /**
     * Осталась ли по этой координате колонка.
     *
     * <p>Выгруженный чанк считается «колонка на месте». Иначе уборка сносила бы разрешения всех
     * заправок, куда сейчас никто не смотрит: {@code getBlockState} по выгруженному чанку вернул бы
     * воздух — или, что хуже, потянул бы чанк с диска прямо посреди сохранения мира.</p>
     */
    private boolean stillAPump(BlockPos pos) {
        return !level.hasChunkAt(pos) || FuelPumps.isPump(level, pos);
    }

    /** Все колонки, о которых что-то помнится. Порядок не определён — это карта. */
    public List<BlockPos> positions() {
        return List.copyOf(grants.keySet());
    }
}
