package io.github.foundationgames.automobility.key;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.item.AutomobilityItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Привязка ключа к машине: чтение и запись метки в предмете, поиск ключа в инвентаре.
 *
 * <p><b>Почему привязка — отдельный UUID, а не номер машины.</b> Номер выводится из ванильного UUID
 * сущности и печатается на самом ключе, но сравнивать по нему нельзя: номер знает каждый, кто хоть
 * раз посмотрел на машину, и подделать его в NBT — дело одной команды {@code /give}. Отдельный
 * случайный UUID нигде игроку не показывается, поэтому подделать его можно только зная содержимое
 * сохранения сервера. Номер на ключе остаётся, но он подпись, а не замок.</p>
 *
 * <p><b>Почему копию ключа сделать можно.</b> Мы сознательно расходимся с симуляторами, где
 * дубликат невозможен: на ролевом сервере ключ теряется вместе с инвентарём при смерти в лаве, и
 * машина, к которой нет ключа, превращается в неразбираемый кирпич посреди улицы. Копия делается
 * на верстаке автомеханика — см. {@link #transferBinding}.</p>
 */
public final class CarKeys {

    /** Всё, что мод пишет в ключ, лежит в одном поддереве: так копию делает одна операция. */
    private static final String TAG = "AutomobilityKey";
    private static final String ID = "id";
    private static final String PLATE = "plate";

    private CarKeys() {
    }

    public static boolean isKey(ItemStack stack) {
        return !stack.isEmpty() && stack.is(AutomobilityItems.CAR_KEY.require());
    }

    /**
     * UUID машины, к которой привязан ключ, либо {@code null} у заготовки.
     *
     * <p>Разбор снисходительный: испорченная строка — это «ключ ни от чего», а не исключение.
     * Ключ с мусором в NBT приезжает из чужого {@code /give} и из старых сохранений, и ронять на
     * нём наведение курсора нельзя.</p>
     */
    public static @Nullable UUID idOf(ItemStack stack) {
        if (!isKey(stack)) {
            return null;
        }

        var tag = stack.getTagElement(TAG);
        if (tag == null || !tag.contains(ID)) {
            return null;
        }

        try {
            return UUID.fromString(tag.getString(ID));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Номер машины, записанный на ключе. Пустая строка — заготовка. Это подпись, а не проверка. */
    public static String plateOf(ItemStack stack) {
        var tag = stack.getTagElement(TAG);
        return tag == null ? "" : tag.getString(PLATE);
    }

    public static boolean isBlank(ItemStack stack) {
        return isKey(stack) && idOf(stack) == null;
    }

    /**
     * Привязывает ключ к машине и подписывает его номером.
     *
     * <p>Номер идёт в имя предмета, а не только в подсказку: связка ключей в инвентаре должна
     * читаться сразу, без наведения курсора на каждый. Курсив снимается — иначе имя выглядит как
     * переименованное на наковальне.</p>
     */
    public static void bind(ItemStack stack, UUID id, String plate) {
        var tag = new CompoundTag();
        tag.putString(ID, id.toString());
        tag.putString(PLATE, plate == null ? "" : plate);
        stack.getOrCreateTag().put(TAG, tag);

        stack.setHoverName(Component.translatable("item.automobility.car_key.bound", plate)
                .withStyle(style -> style.withItalic(false)));
    }

    /** Открывает ли этот ключ эту машину. Непривязанная машина не открывается ничем — её и не заперли. */
    public static boolean opens(ItemStack stack, AutomobileEntity automobile) {
        var carId = automobile.getKeyId();
        if (carId == null) {
            return false;
        }

        return carId.equals(idOf(stack));
    }

    /**
     * Есть ли у игрока ключ от этой машины.
     *
     * <p>Ищем во всём инвентаре, а не в руках: держать ключ в руке всю дорогу — значит не иметь
     * возможности ни посигналить канистрой, ни поставить знак. Проверка идёт каждый тик, поэтому
     * обход дешёвый: сравнение начинается с типа предмета и обрывается на первом же не-ключе.</p>
     */
    public static boolean carries(@Nullable Player player, AutomobileEntity automobile) {
        if (player == null || automobile.getKeyId() == null) {
            return false;
        }

        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (opens(inventory.getItem(i), automobile)) {
                return true;
            }
        }

        return false;
    }

    /** Новый ключ от этой машины. Если машина ещё не привязана — привязывает её здесь же. */
    public static ItemStack createFor(AutomobileEntity automobile) {
        var id = automobile.getKeyId();
        if (id == null) {
            id = UUID.randomUUID();
            automobile.setKeyId(id);
        }

        var stack = new ItemStack(AutomobilityItems.CAR_KEY.require());
        bind(stack, id, automobile.getPlate());
        return stack;
    }

    /**
     * Переносит привязку с ключа, лежащего во входе верстака, на его копию в выходном слоте.
     *
     * <p>Это единственная точка, где ключ размножается. Рецепт при этом обычный: он съедает
     * заготовку и исходный ключ и выдаёт два — то есть исходный ключ формально расходуется и
     * возвращается в составе результата. Так сделано затем, чтобы не заводить в чужом классе
     * рецепта понятие «ингредиент, который не тратится»: одно исключение в общем механизме дороже,
     * чем строчка {@code "count": 2} в файле рецепта.</p>
     *
     * <p>Если во входе ключа нет — результат остаётся заготовкой. Это не ошибка: тот же рецепт
     * должен уметь выдать чистый ключ.</p>
     */
    public static ItemStack transferBinding(ItemStack result, Container input) {
        if (!isKey(result)) {
            return result;
        }

        for (int i = 0; i < input.getContainerSize(); i++) {
            var stack = input.getItem(i);
            var id = idOf(stack);
            if (id != null) {
                bind(result, id, plateOf(stack));
                return result;
            }
        }

        return result;
    }
}
