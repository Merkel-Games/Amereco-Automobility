package io.github.foundationgames.automobility.seat;

import io.github.foundationgames.automobility.Automobility;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Раскладка машины: кто на каком месте сидит.
 *
 * <p><b>Зачем хранить вообще.</b> До этой фазы место пассажира нигде не хранилось: раскладка в
 * {@code positionRider} брала позицию пассажира в списке {@code passengers}, и «пятое место»
 * означало «пятым сел». Выбор места без хранения невозможен в принципе — сесть на пятое место в
 * пустом автобусе некуда записать.</p>
 *
 * <p><b>Ключ — UUID, а не сетевой номер сущности.</b> Раскладка обязана пережить выход игрока из
 * игры: разлогинившийся в автобусе игрок сохраняется вместе с машиной в собственный файл, и на
 * входе получает и новую сущность машины, и новый сетевой номер. Уцелеет из всего этого только
 * UUID.</p>
 *
 * <p><b>Заявки живут здесь же, но не сохраняются.</b> Заявка — это «я ткнул вот в это сиденье»,
 * сказанное за мгновение до посадки, и жить ей ровно до неё. Заявка, пережившая перезагрузку мира,
 * означала бы, что игрок садится туда, куда целился вчера.</p>
 */
public final class SeatMap {

    /**
     * Сколько тиков заявка ждёт посадки.
     *
     * <p>Между «ткнул» и «сел» проходит меньше тика: ванильный клиент шлёт {@code INTERACT_AT} с
     * точкой попадания и сразу за ним {@code INTERACT}, и оба разбираются в одном тике. Запас
     * нужен только на случай, когда посадку отклонил замок, — тогда заявка обязана протухнуть, а
     * не всплыть при следующей попытке сесть.</p>
     */
    private static final int REQUEST_TTL = 5;

    private final Map<UUID, Integer> seats = new HashMap<>();
    private final Map<UUID, Request> requests = new HashMap<>();

    public int seatOf(UUID passenger) {
        return this.seats.getOrDefault(passenger, Seats.NONE);
    }

    public void put(UUID passenger, int seat) {
        if (seat == Seats.NONE) {
            this.seats.remove(passenger);
        } else {
            this.seats.put(passenger, seat);
        }
    }

    public void remove(UUID passenger) {
        this.seats.remove(passenger);
        this.requests.remove(passenger);
    }

    public void request(UUID passenger, int seat, long now) {
        if (seat == Seats.NONE) {
            this.requests.remove(passenger);
        } else {
            this.requests.put(passenger, new Request(seat, now));
        }
    }

    /** Заявка без её снятия — ею отвечают отказом «место занято», ещё не начав посадку. */
    public int peekRequest(UUID passenger, long now) {
        var request = this.requests.get(passenger);
        if (request == null) {
            return Seats.NONE;
        }

        if (now - request.tick() > REQUEST_TTL) {
            this.requests.remove(passenger);
            return Seats.NONE;
        }

        return request.seat();
    }

    /** Заявка со снятием: посадка — единственное, что заявку тратит. */
    public int takeRequest(UUID passenger, long now) {
        int seat = peekRequest(passenger, now);
        this.requests.remove(passenger);
        return seat;
    }

    public void clearRequest(UUID passenger) {
        this.requests.remove(passenger);
    }

    /**
     * Раскладка одним значением — и в NBT, и в синхронизацию. Формат один нарочно: два разных
     * представления одного и того же расходятся ровно тогда, когда правят одно из них.
     */
    public CompoundTag write() {
        var tag = new CompoundTag();
        this.seats.forEach((passenger, seat) -> tag.putInt(passenger.toString(), seat));
        return tag;
    }

    /**
     * Разбор снисходительный: испорченная запись пропускается со строкой в лог. Раскладка приезжает
     * из сохранения, и одна битая строка в ней не повод не пустить в машину остальных.
     */
    public void read(CompoundTag tag) {
        this.seats.clear();

        for (var key : tag.getAllKeys()) {
            final UUID passenger;
            try {
                passenger = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                Automobility.LOG.warn("В раскладке мест машины испорчен пассажир «{}» — пропускаю", key);
                continue;
            }

            if (!tag.contains(key, Tag.TAG_INT)) {
                Automobility.LOG.warn("В раскладке мест машины у пассажира {} не число — пропускаю", key);
                continue;
            }

            this.seats.put(passenger, tag.getInt(key));
        }
    }

    /**
     * Выкидывает из раскладки всех, кого в машине уже нет.
     *
     * <p>Мусор берётся из путей, которые о нашей раскладке ничего не знают: сущность, снятая с
     * машины вместе с чанком, {@code /kill} по пассажиру, чужой мод, ссадивший игрока напрямую.
     * Оставленная запись означала бы вечно занятое место, на которое уже никто не сядет.</p>
     */
    public void retain(Collection<UUID> present) {
        this.seats.keySet().retainAll(present);
    }

    private record Request(int seat, long tick) {
    }
}
