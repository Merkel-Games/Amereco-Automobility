package io.github.foundationgames.automobility.key;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Кто и что вправе сделать с машиной. Вся таблица условий замка собрана здесь одним куском.
 *
 * <table>
 *   <caption>Условия</caption>
 *   <tr><th>Действие</th><th>Условие</th></tr>
 *   <tr><td>сесть за руль</td><td>ключ в инвентаре</td></tr>
 *   <tr><td>управлять</td><td>ключ в инвентаре</td></tr>
 *   <tr><td>сесть пассажиром</td><td>отперта <b>либо</b> ключ</td></tr>
 *   <tr><td>открыть багажник</td><td>отперта <b>либо</b> ключ</td></tr>
 *   <tr><td>разобрать ломом</td><td>отперта <b>либо</b> ключ <b>либо</b> креатив</td></tr>
 * </table>
 *
 * <p><b>Машина без привязанного ключа не проверяется вовсе.</b> Иначе только что собранную на
 * верстаке машину нельзя было бы завести, пока к ней не выточили ключ, — а ключ выдаёт только та
 * же машина. Отсутствие привязки значит «замка нет», а не «замок закрыт навсегда».</p>
 *
 * <p><b>Про лом мы расходимся с апстримом сознательно.</b> В апстриме ветка лома в
 * {@code handleInteraction} стоит раньше посадки и не спрашивает вообще ничего, кроме
 * неуязвимости. Замок, который защищает от угона, но не от лома, на ролевом сервере бесполезен:
 * запертую машину просто разбирают на детали и уносят в кармане. Творческий режим при этом
 * проходит — иначе администратор не разберёт брошенную машину, ключ от которой утонул вместе с
 * владельцем.</p>
 *
 * <p><b>Управление проверяется каждый тик, а не при посадке.</b> Ключ можно выбросить, отдать или
 * потерять уже сидя за рулём, и запомненный при посадке ответ означал бы, что угонщику достаточно
 * сесть в машину, пока хозяин показывает ему ключ.</p>
 */
public final class VehicleLock {

    private VehicleLock() {
    }

    /** Есть ли у машины замок вообще: он появляется вместе с привязкой ключа. */
    public static boolean hasLock(AutomobileEntity automobile) {
        return automobile.getKeyId() != null;
    }

    /** Сесть за руль и вести. Одно условие на оба действия: сел — значит поехал. */
    public static boolean mayDrive(AutomobileEntity automobile, @Nullable Entity entity) {
        if (!hasLock(automobile)) {
            return true;
        }

        // Не игрок за рулём — это мод-водитель из переднего навесного оборудования либо чужая
        // мобильность. Ключей у них не бывает, а запрещать им — значит сломать автопилот.
        if (!(entity instanceof Player player)) {
            return true;
        }

        return CarKeys.carries(player, automobile);
    }

    /** Сесть пассажиром. Запертая машина не пускает никого без ключа — в том числе на заднее сиденье. */
    public static boolean mayRide(AutomobileEntity automobile, @Nullable Entity entity) {
        if (!automobile.isLocked()) {
            return true;
        }

        return entity instanceof Player player && CarKeys.carries(player, automobile);
    }

    /** Открыть багажник — сундук или бочку на задней подвеске. */
    public static boolean mayOpenTrunk(AutomobileEntity automobile, @Nullable Player player) {
        return mayRide(automobile, player);
    }

    /** Разобрать ломом. Единственное место, где творческий режим проходит замок. */
    public static boolean mayDismantle(AutomobileEntity automobile, @Nullable Player player) {
        return (player != null && player.isCreative()) || mayRide(automobile, player);
    }

    /**
     * Переключить замок. Требуется именно ключ, а не «сидит внутри»: без ключа замок открыл бы
     * первый же подсевший пассажир, и запирать машину при отъезде стало бы бессмысленно.
     */
    public static boolean mayLock(AutomobileEntity automobile, @Nullable Player player) {
        return CarKeys.carries(player, automobile);
    }
}
