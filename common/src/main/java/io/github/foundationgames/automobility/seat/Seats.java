package io.github.foundationgames.automobility.seat;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.key.VehicleLock;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * Места в машине: их нумерация, их положение и правила, кто на какое вправе сесть.
 *
 * <p><b>Почему нумерация именно такая.</b> До этой фазы номера места не существовало вовсе:
 * раскладка в {@code positionRider} читала позицию пассажира в списке {@code passengers}, то есть
 * место было следствием порядка посадки. Нумерация здесь повторяет ту же лестницу — 0 водитель,
 * дальше пассажирские в порядке рамы, последним навесное, — чтобы у машин, которых выбор места ещё
 * не касался (мобы, чужие моды, старые сохранения), раскладка не съехала ни на одно место.</p>
 *
 * <p><b>Место навесного — последнее и не всегда существует.</b> Оно появляется и исчезает вместе с
 * прицепом, поэтому номер у него не постоянный: снять с автобуса сиденье и повесить сундук значит
 * уменьшить число мест на одно. Пассажира с исчезнувшего места ссаживает
 * {@code setRearAttachment}, а раскладка тут ничего доопределять не должна.</p>
 *
 * <p><b>Водительское место и первый в списке — одно и то же.</b> Весь остальной мод спрашивает
 * «кто ведёт» через {@code getFirstPassenger()}, и переучивать его на номер места значило бы
 * переписать десяток чужих мест вместо двух своих. Поэтому сажающий код обязан держать
 * договорённость: занявший место 0 идёт в начало списка. Обратное — «первый в списке ведёт» —
 * больше не верно: сидящий на пятом месте в пустом автобусе тоже первый, но руля у него нет.</p>
 */
public final class Seats {

    /** Места нет: ни заявки, ни раскладки. */
    public static final int NONE = -1;

    /** Водительское место. Оно есть у любой рамы: {@code driver_seat} — обязательное поле. */
    public static final int DRIVER = 0;

    private Seats() {
    }

    /** Сколько мест в машине сейчас, вместе с водительским и местом навесного. */
    public static int count(AutomobileEntity automobile) {
        int count = 1;

        var frame = automobile.getFrame();
        if (frame != null) {
            count += frame.model().passengerSeats().size();
        }

        var rear = automobile.getRearAttachment();
        if (rear != null && rear.isRideable()) {
            count++;
        }

        return count;
    }

    public static boolean exists(AutomobileEntity automobile, int seat) {
        return seat >= 0 && seat < count(automobile);
    }

    /**
     * Номер места на навесном — независимо от того, есть ли оно сейчас. Нужен ровно там, где
     * навесное меняют: снятое сиденье надо уметь назвать уже после того, как его сняли.
     */
    public static int rearSeat(AutomobileEntity automobile) {
        var frame = automobile.getFrame();
        return 1 + (frame != null ? frame.model().passengerSeats().size() : 0);
    }

    /**
     * Положение места в собственных координатах машины — ровно то, что раскладка отдаёт
     * {@code localPosToWorldSpace}.
     *
     * <p>Выражения перенесены из {@code positionRider} без изменений, включая странность последней
     * ветки: место навесного считается уже повёрнутым по рысканью машины, хотя дальше его вместе с
     * остальными ещё раз повернут. Так было до выбора места; трогать это здесь — значит менять
     * посадку на прицепе под видом правки нумерации.</p>
     *
     * <p>Несуществующий номер отдаёт место навесного, а не бросает: раскладку зовут каждый тик на
     * каждого пассажира, и рама, сменившаяся под сидящим на автобусном месте игроком, не должна
     * ронять тик.</p>
     */
    public static Vec3 localPos(AutomobileEntity automobile, int seat) {
        var model = automobile.getFrame().model();

        if (seat == DRIVER) {
            return automobile.fixPassengerRidingOffset(model.driverSeatPos());
        }

        if (seat >= 1 && seat <= model.passengerSeats().size()) {
            return automobile.fixPassengerRidingOffset(model.passengerSeats().get(seat - 1));
        }

        var rear = automobile.getRearAttachment();
        return new Vec3(0, 0, -model.rearAttachmentPos() / 16)
                .add(rear.scaledYawVec().yRot((float) Math.toRadians(automobile.getYRot())))
                .add(0, rear.getPassengerHeightOffset(), 0);
    }

    /** Положение места в мире — им подсвечивают места и по нему выбирают ближайшее к лучу. */
    public static Vec3 worldPos(AutomobileEntity automobile, int seat) {
        var local = localPos(automobile, seat);
        var pos = new Vector3d(local.x(), local.y(), local.z());
        automobile.localPosToWorldSpace(pos);
        return new Vec3(pos.x(), pos.y(), pos.z());
    }

    /** Кто сидит на месте, или {@code null}. */
    public static @Nullable Entity occupant(AutomobileEntity automobile, int seat) {
        if (seat == NONE) {
            return null;
        }

        for (var passenger : automobile.getPassengers()) {
            if (automobile.seatOf(passenger) == seat) {
                return passenger;
            }
        }

        return null;
    }

    public static boolean free(AutomobileEntity automobile, int seat) {
        return exists(automobile, seat) && occupant(automobile, seat) == null;
    }

    /**
     * Ближайшее к точке место.
     *
     * <p>Точка — это место попадания луча, то есть точка на обшивке, а не на сиденье: внутрь
     * машины луч не проходит. Поэтому «ближайшее» здесь означает «за этим куском борта сидят вот
     * тут», и на автобусе с шагом сидений в 14 пикселей этого хватает, чтобы различать ряды.</p>
     *
     * @param freeOnly считать только свободные места
     */
    public static int nearest(AutomobileEntity automobile, Vec3 point, boolean freeOnly) {
        int best = NONE;
        double bestDistance = Double.MAX_VALUE;

        for (int seat = 0; seat < count(automobile); seat++) {
            if (freeOnly && occupant(automobile, seat) != null) {
                continue;
            }

            double distance = worldPos(automobile, seat).distanceToSqr(point);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = seat;
            }
        }

        return best;
    }

    /**
     * Пускает ли замок этого пассажира на это место. Занятость не проверяется — она отдельный
     * вопрос и отдельный отказ.
     *
     * <p>Условия ровно те же, что и у посадки без выбора места ({@code canAddPassenger}): на
     * водительское — с ключом, на остальные — если машина отперта либо ключ есть. Иначе выбор
     * места стал бы дырой в замке: любой пассажирский номер пускал бы туда, куда не пускает
     * щелчок.</p>
     */
    public static boolean mayTake(AutomobileEntity automobile, @Nullable Entity who, int seat) {
        if (!exists(automobile, seat)) {
            return false;
        }

        return seat == DRIVER ? VehicleLock.mayDrive(automobile, who) : VehicleLock.mayRide(automobile, who);
    }

    /**
     * Можно ли подвинуть того, кто сидит на этом месте.
     *
     * <p>Так работает вытеснение с руля из апстрима: игрок садится за руль машины, в которую забрела
     * свинья, а свинья переезжает на свободное место. С выбором места это правило распространилось
     * на все места — «сел туда, куда ткнул» иначе означало бы «ткнул в свинью и получил отказ».</p>
     *
     * <p>Игрока не двигает никто: {@code canKickPassengerOut} отвечает про него отказом, и это
     * единственное, что отличает занятое место от свободного с точки зрения щёлкнувшего.</p>
     */
    public static boolean displaceable(AutomobileEntity automobile, Entity who, int seat) {
        var occupant = occupant(automobile, seat);
        if (occupant == null || occupant == who) {
            return true;
        }

        // Пересаживать вытесненного некуда — значит и вытеснять нельзя: двое на одном месте хуже
        // отказа. Водительское место в запас не годится, иначе подвинутый моб оказался бы за рулём.
        return who instanceof Player player && automobile.canKickPassengerOut(occupant, player)
                && firstFree(automobile, 1) != NONE;
    }

    /** Достанется ли это место тому, кто его просит: и замок пускает, и сесть есть куда. */
    public static boolean claimable(AutomobileEntity automobile, Entity who, int seat) {
        return mayTake(automobile, who, seat) && displaceable(automobile, who, seat);
    }

    /** Первое свободное место, начиная с указанного номера, или {@link #NONE}. */
    public static int firstFree(AutomobileEntity automobile, int from) {
        for (int seat = Math.max(0, from); seat < count(automobile); seat++) {
            if (occupant(automobile, seat) == null) {
                return seat;
            }
        }

        return NONE;
    }

    /**
     * Следующее по кругу свободное место, доступное этому игроку. Нужен пункту «место» в меню
     * водителя: пересадка по кругу — самый дешёвый способ дать выбор изнутри машины, где щёлкнуть
     * по сиденью нельзя, потому что игрок уже внутри её хитбокса.
     */
    public static int nextFree(AutomobileEntity automobile, Entity who, int from) {
        int total = count(automobile);

        for (int step = 1; step <= total; step++) {
            int seat = Math.floorMod(from + step, total);
            if (occupant(automobile, seat) == null && mayTake(automobile, who, seat)) {
                return seat;
            }
        }

        return NONE;
    }

    /**
     * Куда пассажир сядет, если сядет: сначала заявка, потом автоподбор. Ничего не меняет.
     *
     * <p>Отдельно от {@link #assign} нарочно. Замок спрашивают раньше посадки — и в
     * {@code canAddPassenger}, и в {@code handleInteraction}, — а спрашивать его надо про то самое
     * место, на которое пассажир в итоге сядет. Считай решение два раза разным кодом, и рано или
     * поздно проверка окажется про одно место, а посадка — про другое; это и есть та самая дыра,
     * которой выбор места не должен стать.</p>
     *
     * <p>Автоподбор остаётся именно запасным вариантом. Он нужен там, где заявки нет и быть не
     * может: {@code /ride}, чужие моды, забредшая в машину живность, восстановление пассажиров из
     * сохранения. Отказать им значило бы, что игрок, ткнувший мимо сиденья, останется стоять.</p>
     */
    public static int plan(AutomobileEntity automobile, Entity passenger) {
        int requested = automobile.requestedSeat(passenger);
        if (requested != NONE && claimable(automobile, passenger, requested)) {
            return requested;
        }

        // Записанное в раскладке место — это память, а не мусор. Вышедший из игры пассажир
        // сохраняется вместе с машиной и возвращается в неё уже готовым, без всякой заявки: без
        // этой ветки он приезжал бы обратно на первое свободное место, а не на своё.
        int remembered = automobile.rememberedSeat(passenger);
        if (remembered != NONE && free(automobile, remembered) && mayTake(automobile, passenger, remembered)) {
            return remembered;
        }

        return autoPick(automobile, passenger);
    }

    /**
     * Выбирает место садящемуся и записывает его в раскладку.
     *
     * <p>Побочное действие ровно одно и оно намеренное: игрок с ключом, севший в машину, где за
     * рулём моб, пересаживает моба на свободное место и садится за руль сам. Это поведение
     * апстрима («подвинуть свинью с руля»), и держится оно здесь, потому что здесь же решается
     * порядок в списке пассажиров.</p>
     */
    public static int assign(AutomobileEntity automobile, Entity passenger) {
        int seat = plan(automobile, passenger);
        automobile.clearSeatRequest(passenger);

        // Единственный случай, когда посадка трогает чужое место: выбранное занимал моб, и его
        // подвинули. Что двигать есть куда, проверено раньше — и в plan, и в autoPick, — поэтому
        // здесь остаётся только пересадить. Запасное место ищется с первого, а не с нулевого:
        // подвинутый моб не должен оказаться за рулём машины, из которой его только что согнали.
        var displaced = occupant(automobile, seat);
        if (displaced != null && displaced != passenger) {
            int spare = firstFree(automobile, 1);
            if (spare == NONE) {
                // Недостижимо при исправном plan. Оставляем сидящего в покое и сажаем новичка
                // куда придётся: двое на одном месте — худший из возможных исходов.
                int fallback = firstFree(automobile, 0);
                seat = fallback != NONE ? fallback : seat;
            } else {
                automobile.setSeat(displaced, spare);
            }
        }

        automobile.setSeat(passenger, seat);
        return seat;
    }

    private static int autoPick(AutomobileEntity automobile, Entity passenger) {
        // Первый пассажир садится за руль — как и до выбора места, где место было позицией в
        // списке. Иначе одинокая свинья, забредшая в машину, оказывалась бы на заднем сиденье, а
        // переднее навесное с мод-водителем перестало бы работать вовсе.
        if (automobile.getPassengers().isEmpty()) {
            return DRIVER;
        }

        // Вытеснение с руля: моба пересаживаем, а не высаживаем — высаживать его будет ветка
        // «мест нет» в handleInteraction, и то лишь тогда, когда сесть больше некуда.
        if (claimable(automobile, passenger, DRIVER)) {
            return DRIVER;
        }

        int free = firstFree(automobile, 1);
        return free != NONE ? free : DRIVER;
    }

    /**
     * Название места для игрока. Номер пассажирского места считается от единицы: «пассажирское 1» —
     * это первое место в списке рамы, а не второе место в машине.
     */
    public static Component name(AutomobileEntity automobile, int seat) {
        if (seat == DRIVER) {
            return Component.translatable("dialog.automobility.seat.driver");
        }

        var frame = automobile.getFrame();
        int passengerSeats = frame != null ? frame.model().passengerSeats().size() : 0;
        if (seat >= 1 && seat <= passengerSeats) {
            return Component.translatable("dialog.automobility.seat.passenger", seat);
        }

        if (exists(automobile, seat)) {
            return Component.translatable("dialog.automobility.seat.rear");
        }

        return Component.literal("—").withStyle(ChatFormatting.GRAY);
    }
}
