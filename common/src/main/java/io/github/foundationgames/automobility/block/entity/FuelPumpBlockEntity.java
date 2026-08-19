package io.github.foundationgames.automobility.block.entity;

import io.github.foundationgames.automobility.block.AutomobilityBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Буфер топлива собственной колонки мода.
 *
 * <p><b>Зачем буфер вообще.</b> Без него колонка — это кран в никуда: она наливает бесконечно, и
 * заправка перестаёт быть хозяйством, которое надо снабжать. Чужой блок из конфига буфера иметь не
 * может и наливает именно бесконечно — но это цена за то, что колонкой работает что угодно, а не
 * заявленный порядок вещей.</p>
 *
 * <p><b>Почему буфер не синхронизируется с клиентом.</b> Смотреть на него негде: у колонки нет ни
 * экрана, ни модели с делениями. Синхронизация означала бы пакет на каждый налив каждому, кто
 * стоит рядом, ради числа, которое никто не видит. Остаток спрашивают командой
 * {@code /automobility pump scan}.</p>
 */
public class FuelPumpBlockEntity extends BlockEntity {

    /**
     * Сколько литров держит колонка. Пять тысяч — это двадцать пять кусков угля по умолчанию и
     * больше сотни полных баков стандартной машины: заправку надо снабжать, но не каждый день.
     */
    public static final float CAPACITY = 5000f;

    private static final String FUEL = "fuel";

    private float fuel = 0;

    public FuelPumpBlockEntity(BlockPos pos, BlockState state) {
        super(AutomobilityBlocks.FUEL_PUMP_ENTITY.require(), pos, state);
    }

    public float getFuel() {
        return this.fuel;
    }

    /**
     * Принимает топливо в буфер.
     *
     * @return сколько литров влезло — остальное вызывающий обязан не тратить
     */
    public float insert(float litres) {
        float accepted = Math.min(CAPACITY - this.fuel, Math.max(0, litres));
        if (accepted <= 0) {
            return 0;
        }

        this.fuel += accepted;
        setChanged();
        return accepted;
    }

    /**
     * Забирает топливо из буфера.
     *
     * @return сколько литров удалось забрать
     */
    public float drain(float litres) {
        float taken = Math.min(this.fuel, Math.max(0, litres));
        if (taken <= 0) {
            return 0;
        }

        this.fuel -= taken;
        setChanged();
        return taken;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        // Подрезка на чтении, а не только на записи: файл мира правят руками, а буфер сверх ёмкости
        // означал бы колонку, из которой льётся больше, чем в неё когда-либо влили.
        this.fuel = Mth.clamp(tag.getFloat(FUEL), 0, CAPACITY);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putFloat(FUEL, this.fuel);
    }
}
