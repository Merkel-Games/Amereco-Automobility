package io.github.foundationgames.automobility.entity;

import io.github.foundationgames.automobility.automobile.AutomobileFrame;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

public class HitboxEntity extends Entity implements EntityWithContainer {
    public static final EntityDataAccessor<Integer> AUTOMOBILE = SynchedEntityData.defineId(HitboxEntity.class, EntityDataSerializers.INT);
    public static final EntityDataAccessor<Vector3f> ORIGIN = SynchedEntityData.defineId(HitboxEntity.class, EntityDataSerializers.VECTOR3);
    public static final EntityDataAccessor<Float> WIDTH = SynchedEntityData.defineId(HitboxEntity.class, EntityDataSerializers.FLOAT);
    public static final EntityDataAccessor<Float> HEIGHT = SynchedEntityData.defineId(HitboxEntity.class, EntityDataSerializers.FLOAT);

    private EntityDimensions size;

    public HitboxEntity(Level level, AutomobileEntity automobile, AutomobileFrame.Hitbox hitbox) {
        super(AutomobilityEntities.HITBOX.require(), level);

        this.entityData.set(AUTOMOBILE, automobile.getId());
        this.entityData.set(ORIGIN, new Vector3f((float) hitbox.origin().x(), (float) hitbox.origin().y(), (float) hitbox.origin().z()));
        this.entityData.set(WIDTH, hitbox.width());
        this.entityData.set(HEIGHT, hitbox.height());

        this.size = EntityDimensions.scalable(hitbox.width(), hitbox.height());
    }

    public HitboxEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.size = EntityDimensions.scalable(1.1f, 0.7f);
    }

    public AutomobileEntity automobile() {
        var entity = this.level().getEntity(this.entityData.get(AUTOMOBILE));
        if (entity instanceof AutomobileEntity auto) {
            return auto;
        }
        return null;
    }

    public Vector3d boxOrigin() {
        var o = this.entityData.get(ORIGIN);
        return new Vector3d(o.x(), o.y(), o.z());
    }

    public float width() {
        return this.size.width;
    }

    public float height() {
        return this.size.height;
    }

    @Override
    public void tick() {
        var automobile = automobile();

        if (automobile == null) {
            if (!this.level().isClientSide()) {
                this.remove(RemovalReason.DISCARDED);
            }

            return;
        }

        if (!this.level().isClientSide()) {
            if (!automobile.isAlive()) {
                this.remove(RemovalReason.DISCARDED);
                return;
            }
        } else {
            if (!automobile.hitboxes.contains(this)) {
                automobile.hitboxes.add(this);
            }
        }

        var pos = this.boxOrigin();
        automobile.localPosToWorldSpace(pos);

        this.setPos(pos.x(), pos.y() - this.size.height * 0.5, pos.z());
        super.tick();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return this.size;
    }

    /**
     * Запоминает, в какую точку машины попал луч, и пропускает щелчок дальше.
     *
     * <p><b>Зачем это здесь, а не в {@code interact}.</b> Точку попадания несёт только вариант
     * {@code INTERACT_AT} ванильного пакета взаимодействия, и до {@code handleInteraction}, где
     * решается посадка, она не доезжает: туда приходит уже {@code INTERACT} без координат. Клиент
     * всегда шлёт оба и именно в этом порядке, поэтому к моменту посадки точка уже запомнена —
     * и на сервере, и на клиенте, который зовёт ту же пару у себя.</p>
     *
     * <p>Ответ обязан быть {@code PASS}: {@code SUCCESS} остановил бы ванильную цепочку, и щелчок
     * никогда не дошёл бы до {@code interact}, то есть до самой посадки. Своего поведения у этого
     * метода нет — он только смотрит.</p>
     */
    @Override
    public InteractionResult interactAt(Player player, Vec3 hit, InteractionHand hand) {
        var automobile = automobile();
        if (automobile != null) {
            // Точка приходит относительно самой сущности-хитбокса, а сидения считаются в мире.
            automobile.aimedAt(player, hit.add(this.position()));
        }

        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        var automobile = automobile();
        if (automobile == null) return super.interact(player, hand);

        return automobile.handleInteraction(player, hand);
    }

    @Override
    public @Nullable ItemStack getPickResult() {
        var automobile = automobile();
        if (automobile == null) return super.getPickResult();

        return automobile.asPrefabItem();
    }

    @Override
    public Component getName() {
        var auto = automobile();
        if (auto != null) {
            return auto.getName();
        }

        return super.getName();
    }

    @Override
    public boolean canCollideWith(Entity other) {
        return !(other instanceof AutomobileEntity) && Boat.canVehicleCollide(this, other);
    }

    @Override
    public boolean canBeCollidedWith() {
        return this.level().isClientSide();
    }

    @Override
    public boolean isPickable() {
        return !this.isRemoved();
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps, boolean interpolate) {
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(AUTOMOBILE, Integer.MIN_VALUE);
        this.entityData.define(ORIGIN, new Vector3f());
        this.entityData.define(WIDTH, 1.1f);
        this.entityData.define(HEIGHT, 0.7f);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> dataAccessor) {
        super.onSyncedDataUpdated(dataAccessor);

        if (WIDTH.equals(dataAccessor) || HEIGHT.equals(dataAccessor)) {
            this.size = EntityDimensions.scalable(this.entityData.get(WIDTH), this.entityData.get(HEIGHT));
            this.refreshDimensions();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    public Container underlyingContainer() {
        var auto = automobile();
        if (auto != null) {
            return auto.underlyingContainer();
        }

        return null;
    }
}
