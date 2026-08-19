package io.github.foundationgames.automobility.debug;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Показания машины, снятые на сервере, — чтобы клиент мог поставить их рядом со своими.
 *
 * <p><b>Зачем это вообще нужно.</b> Машину считают обе стороны: клиент водителя ведёт свою физику и
 * шлёт результат серверу, сервер ведёт свою. Пока числа сходятся, всё хорошо. Когда они разъезжаются
 * — а разъезжаются они именно на столкновениях, где скорость меняется рывком, — увидеть это можно
 * только положив два столбца цифр рядом. Никакой другой способ поймать рассинхрон физики в игре не
 * работает: на глаз машина едет одинаково у обоих.</p>
 *
 * <p>Снимок — величины на конец серверного тика, без интерполяции. Сглаженное число сравнивать
 * бессмысленно: сгладить можно так, что разойдётся всё что угодно, а сойдётся на экране.</p>
 */
public record AutomobileSnapshot(
        int entityId,
        String plate,
        float hSpeed,
        float vSpeed,
        float grip,
        boolean onGround,
        boolean touchingWall,
        boolean drifting,
        boolean offRoad,
        Vec3 addedVelocity,
        float steering,
        Vec3 pos,
        float yaw,
        @Nullable Hit hit
) {

    /**
     * Последний удар глазами сервера.
     *
     * @param ticksAgo сколько тиков назад он случился — по нему клиент понимает, о том же ударе речь
     *                 или он свой пропустил
     */
    public record Hit(AutomobilityEvents.CollisionKind kind, Vec3 pos, Vec3 depth, Vec3 velocity,
                      float inertia, float speed, int ticksAgo) {
    }

    public static AutomobileSnapshot of(AutomobileEntity automobile) {
        Hit hit = null;
        var last = automobile.getLastCollision();
        if (last != null) {
            var c = last.context();
            hit = new Hit(c.kind(), c.pos(), c.depth(), c.velocity(), c.inertia(), c.speed(),
                    automobile.ticksSinceCollision());
        }

        return new AutomobileSnapshot(
                automobile.getId(),
                automobile.getPlate(),
                automobile.getHSpeed(),
                automobile.getVSpeed(),
                automobile.getGrip(),
                automobile.automobileOnGround(),
                automobile.isTouchingWall(),
                automobile.isDrifting(),
                automobile.isOffRoad(),
                automobile.getAddedVelocity(),
                automobile.getSteeringAmount(),
                automobile.position(),
                automobile.getYRot(),
                hit);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
        buf.writeUtf(this.plate);
        buf.writeFloat(this.hSpeed);
        buf.writeFloat(this.vSpeed);
        buf.writeFloat(this.grip);
        buf.writeBoolean(this.onGround);
        buf.writeBoolean(this.touchingWall);
        buf.writeBoolean(this.drifting);
        buf.writeBoolean(this.offRoad);
        writeVec(buf, this.addedVelocity);
        buf.writeFloat(this.steering);
        writeVec(buf, this.pos);
        buf.writeFloat(this.yaw);

        buf.writeBoolean(this.hit != null);
        if (this.hit != null) {
            buf.writeEnum(this.hit.kind());
            writeVec(buf, this.hit.pos());
            writeVec(buf, this.hit.depth());
            writeVec(buf, this.hit.velocity());
            buf.writeFloat(this.hit.inertia());
            buf.writeFloat(this.hit.speed());
            buf.writeVarInt(this.hit.ticksAgo());
        }
    }

    public static AutomobileSnapshot read(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        var plate = buf.readUtf();
        float hSpeed = buf.readFloat();
        float vSpeed = buf.readFloat();
        float grip = buf.readFloat();
        boolean onGround = buf.readBoolean();
        boolean touchingWall = buf.readBoolean();
        boolean drifting = buf.readBoolean();
        boolean offRoad = buf.readBoolean();
        var addedVelocity = readVec(buf);
        float steering = buf.readFloat();
        var pos = readVec(buf);
        float yaw = buf.readFloat();

        Hit hit = null;
        if (buf.readBoolean()) {
            hit = new Hit(buf.readEnum(AutomobilityEvents.CollisionKind.class), readVec(buf), readVec(buf),
                    readVec(buf), buf.readFloat(), buf.readFloat(), buf.readVarInt());
        }

        return new AutomobileSnapshot(entityId, plate, hSpeed, vSpeed, grip, onGround, touchingWall,
                drifting, offRoad, addedVelocity, steering, pos, yaw, hit);
    }

    // Координаты идут float'ами: снимок отладочный, шлётся часто, а разглядеть на экране разницу
    // в седьмом знаке всё равно нельзя.
    private static void writeVec(FriendlyByteBuf buf, Vec3 vec) {
        buf.writeFloat((float) vec.x());
        buf.writeFloat((float) vec.y());
        buf.writeFloat((float) vec.z());
    }

    private static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }
}
