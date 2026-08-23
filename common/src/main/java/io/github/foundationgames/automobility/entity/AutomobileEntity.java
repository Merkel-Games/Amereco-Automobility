package io.github.foundationgames.automobility.entity;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.automobile.AutomobileData;
import io.github.foundationgames.automobility.automobile.AutomobileEngine;
import io.github.foundationgames.automobility.automobile.AutomobileFrame;
import io.github.foundationgames.automobility.automobile.AutomobileStats;
import io.github.foundationgames.automobility.automobile.AutomobileWheel;
import io.github.foundationgames.automobility.automobile.VehicleState;
import io.github.foundationgames.automobility.automobile.WheelBase;
import io.github.foundationgames.automobility.automobile.attachment.FrontAttachmentType;
import io.github.foundationgames.automobility.automobile.attachment.RearAttachmentType;
import io.github.foundationgames.automobility.automobile.attachment.front.FrontAttachment;
import io.github.foundationgames.automobility.automobile.attachment.rear.DeployableRearAttachment;
import io.github.foundationgames.automobility.automobile.attachment.rear.RearAttachment;
import io.github.foundationgames.automobility.automobile.render.RenderableAutomobile;
import io.github.foundationgames.automobility.block.AutomobileAssemblerBlock;
import io.github.foundationgames.automobility.block.LaunchGelBlock;
import io.github.foundationgames.automobility.block.OffRoadBlock;
import io.github.foundationgames.automobility.block.SpecialAutomobileColliderBlock;
import io.github.foundationgames.automobility.chassis.Chassis;
import io.github.foundationgames.automobility.chassis.ChassisKind;
import io.github.foundationgames.automobility.damage.CrashDamage;
import io.github.foundationgames.automobility.damage.Integrity;
import io.github.foundationgames.automobility.controller.AutomobileController;
import io.github.foundationgames.automobility.debug.AutomobileDebug;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import io.github.foundationgames.automobility.fuel.FuelTank;
import io.github.foundationgames.automobility.item.AutomobileInteractable;
import io.github.foundationgames.automobility.item.AutomobilityItems;
import io.github.foundationgames.automobility.key.VehicleLock;
import io.github.foundationgames.automobility.particle.AutomobilityParticles;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.screen.AutomobileContainerLevelAccess;
import io.github.foundationgames.automobility.seat.SeatMap;
import io.github.foundationgames.automobility.seat.Seats;
import io.github.foundationgames.automobility.sound.AutomobilitySounds;
import io.github.foundationgames.automobility.util.AUtils;
import io.github.foundationgames.automobility.util.duck.CollisionArea;
import io.github.foundationgames.automobility.util.network.ClientPackets;
import io.github.foundationgames.automobility.util.network.CommonPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Cursor3D;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public class AutomobileEntity extends Entity implements RenderableAutomobile, EntityWithInventory, EntityWithContainer {
    public static Consumer<AutomobileEntity> engineSound = e -> {};
    public static Consumer<AutomobileEntity> skidSound = e -> {};
    public static Consumer<AutomobileEntity> hornSound = e -> {};

    /**
     * Клиентский тик приёмника. Крючок, а не прямой вызов, по той же причине, что и у звуков
     * двигателя: проигрыватель живёт в клиентской части мода, а машина — общая, и знать о нём
     * она не должна. На выделенном сервере крючок остаётся пустым.
     */
    public static Consumer<AutomobileEntity> radioTick = e -> {};

    private static final EntityDataAccessor<Float> REAR_ATTACHMENT_YAW = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> REAR_ATTACHMENT_ANIMATION = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> FRONT_ATTACHMENT_ANIMATION = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Номер машины. Синхронизируется, потому что его показывают игроку — в подсказке при наведении,
     * на ключе и в ответе команды, а всё это рисует клиент.
     */
    private static final EntityDataAccessor<String> PLATE = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.STRING);

    /**
     * Остаток топлива, литры. Синхронизируется, а не шлётся своим пакетом: полосу в HUD рисует
     * клиент, подсказку над машиной — тоже он, и заводить ради одного числа третий канал синхронизации
     * рядом с уже существующими двумя было бы платой без покупки.
     */
    private static final EntityDataAccessor<Float> FUEL = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Остаток прочности, очки. Синхронизируется потому же, почему и топливо, и ещё по одной
     * причине: дым и искры у помятой машины рисует клиент, и рисует он их по каждой машине в поле
     * зрения, а не только по своей. Спрашивать про них сервер отдельным пакетом значило бы
     * заводить третий канал синхронизации там, где уже есть готовый.
     */
    private static final EntityDataAccessor<Float> INTEGRITY = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.FLOAT);

    /**
     * Привязка к ключу и состояние замка.
     *
     * <p>Синхронизируются оба, и по одной причине: отказ в посадке обязан прозвучать на клиенте
     * <b>до</b> {@code startRiding}. Если бы клиент узнавал о замке только по молчанию сервера, он
     * успевал бы проиграть щелчок и посадку, а потом отменить их, — игрока дёргало бы на каждой
     * чужой машине.</p>
     *
     * <p>Привязка синхронизируется как {@code Optional<UUID>}: клиенту нужен не сам секрет, а
     * возможность сравнить его с UUID в собственном ключе, который у него и так на руках.</p>
     */
    private static final EntityDataAccessor<Optional<UUID>> KEY_ID = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Boolean> LOCKED = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.BOOLEAN);

    /**
     * Раскладка мест — кто на каком сидит.
     *
     * <p>Синхронизируется, потому что рассаживает пассажиров не только сервер: {@code positionRider}
     * зовётся на клиенте каждый кадр, и без раскладки клиент рисовал бы всех по порядку списка,
     * то есть выбравший пятое место игрок сидел бы у себя на экране на первом.</p>
     *
     * <p>Одним значением, а не полем на пассажира: пассажир — чужая сущность, места на ней нет и
     * быть не должно, иначе снятое с машины сиденье пришлось бы вычищать из игрока.</p>
     */
    private static final EntityDataAccessor<CompoundTag> SEATS = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.COMPOUND_TAG);

    /**
     * Приёмник: станция из конфига, произвольный адрес и громкость.
     *
     * <p>Синхронизируются все три, потому что играет радио клиент, и не только свой: машина
     * соседа, проехавшая мимо, обязана быть слышна, а её станцию клиент узнаёт только отсюда.
     * Своим пакетом это стоило бы третьего канала синхронизации рядом с двумя готовыми.</p>
     *
     * <p>Станция и адрес — два поля, а не одно с префиксом. Разбирать «это id или URL» пришлось
     * бы в каждом месте, где значение читают, и первая же станция с именем вроде
     * {@code https} превратила бы разбор в источник дыр. Заполнено всегда не больше одного из
     * них: включение станции гасит адрес и наоборот.</p>
     */
    private static final EntityDataAccessor<String> RADIO_STATION = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> RADIO_URL = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> RADIO_VOLUME = SynchedEntityData.defineId(AutomobileEntity.class, EntityDataSerializers.FLOAT);

    private static final EntityDataAccessor<ResourceKey<AutomobileFrame>> FRAME_TYPE = SynchedEntityData.defineId(AutomobileEntity.class, AutomobileFrame.SERIALIZER);
    private static final EntityDataAccessor<ResourceKey<AutomobileWheel>> WHEEL_TYPE = SynchedEntityData.defineId(AutomobileEntity.class, AutomobileWheel.SERIALIZER);
    private static final EntityDataAccessor<ResourceKey<AutomobileEngine>> ENGINE_TYPE = SynchedEntityData.defineId(AutomobileEntity.class, AutomobileEngine.SERIALIZER);

    private @Nullable AutomobileFrame cachedFrame;
    private @Nullable AutomobileWheel cachedWheels;
    private @Nullable AutomobileEngine cachedEngine;

    /**
     * Профиль движения. Кэшируется рядом с частями и сбрасывается вместе с ними: спрашивают его
     * каждый тик и по нескольку раз, а лежит он в динамическом реестре, поиск в котором стоит
     * дороже, чем хранение ссылки.
     */
    private @Nullable ChassisKind cachedChassis;

    /**
     * Раскладка мест и заявки на них. Правит её только сервер: на клиенте раскладка приезжает
     * синхронизацией целиком, а {@code ClientboundSetPassengersPacket} каждый раз ссаживает всех
     * пассажиров и сажает заново — клиентская правка стирала бы присланное.
     */
    private final SeatMap seats = new SeatMap();

    private RearAttachment rearAttachment;
    private FrontAttachment frontAttachment;

    private final AutomobileStats stats = new AutomobileStats();

    public static final int SMALL_TURBO_TIME = 35;
    public static final int MEDIUM_TURBO_TIME = 70;
    public static final int LARGE_TURBO_TIME = 115;
    public static final float TERMINAL_VELOCITY = -1.2f;

    /**
     * На сколько градусов седок с прибитым корпусом волен отвести взгляд от хода машины.
     *
     * <p>Число ванильное — ровно столько же позволяет лодка, разворачивающая седока той же силой.
     * Смысл предела в том, что голова рисуется как разница между её поворотом и поворотом корпуса:
     * без подрезки оглянувшийся назад велосипедист вывернул бы шею на все сто восемьдесят.</p>
     */
    private static final float MAX_LOOK_OFF_AXIS = 105;

    /**
     * Сколько тиков после прыжка техника не прыгает снова.
     *
     * <p>Само по себе повторное нажатие в воздухе и так не сработает — прыжок требует земли под
     * колёсами. Задержка нужна на другое: на посадке техника касается земли на один тик раньше,
     * чем гасится скорость падения, и зажатый пробел выстрелил бы её обратно вверх бесконечно.
     * Число то же, что у отскока от гель-блока, — ровно по той же причине.</p>
     */
    private static final int JUMP_COOLDOWN = 5;

    public final Input input = new Input();
    private boolean prevHoldDrift = input.holdingDrift;

    private long clientTime;

    private double trackedX;
    private double trackedY;
    private double trackedZ;
    private float trackedYaw;
    private int lerpTicks;

    private static final int CLIENT_SYNC_INTERVAL = 4;
    private int clientSyncTicks = CLIENT_SYNC_INTERVAL;

    public final List<HitboxEntity> hitboxes = new ArrayList<>();
    private EntityDimensions size;
    private AABB cullingBox = new AABB(0, 0, 0, 0, 0, 0);

    private boolean dirty = false;

    private float engineSpeed = 0;
    private float boostSpeed = 0;
    private float speedDirection = 0;
    private float lastBoostSpeed = boostSpeed;

    private float lossySyncedEffectiveSpeed = 0;
    private float lastSyncedBoostSpeed = 0;
    private float lossySyncedBoostSpeed = 0;
    private float lastSyncedWheelAngle = 0;
    private float lossySyncedWheelAngle = 0;
    private int dataLerpTicks;

    private int boostTimer = 0;
    private float boostPower = 0;
    private int jumpCooldown = 0;

    private float hSpeed = 0;
    private float vSpeed = 0;

    private Vec3 addedVelocity = getDeltaMovement();

    private float steering = 0;
    private float lastSteering = steering;

    private float angularSpeed = 0;

    private float wheelAngle = 0;
    private float lastWheelAngle = 0;

    private final Displacement displacement = new AutomobileEntity.Displacement();

    private boolean drifting = false;
    private boolean burningOut = false;
    private int driftDir = 0;
    private int turboCharge = 0;

    private boolean honking = false;

    private boolean automobileOnGround = true;
    private boolean wasOnGround = automobileOnGround;
    private boolean isFloorDirectlyBelow = true;
    private boolean touchingWall = false;
    private int hadVehicleCollision = 0;

    /**
     * Касание стены, каким оно было в этом тике.
     *
     * <p>Отдельное поле нужно потому, что {@link #touchingWall} гаснет в середине тика: его выставляет
     * {@link #collisionStateTick()}, а {@link #postMovementTick()} сразу за использованием сбрасывает
     * его в {@code false}. К концу тика — то есть к моменту, когда отладка снимает показания, — оно
     * всегда ложь, и стену в снимке было бы не увидеть никогда.</p>
     */
    private boolean touchedWallThisTick = false;

    /**
     * Последний удар. Не сохраняется в NBT намеренно: удар — это мгновенное событие, а не состояние
     * машины, и машина, поднятая из сохранения через час, «только что врезалась» быть не может.
     */
    private @Nullable LastCollision lastCollision = null;

    private Vec3 lastVelocity = Vec3.ZERO;
    private Vec3 lastMeasuredPos = Vec3.ZERO;

    private float measuredAngVel = 0;
    private float smoothAngVel = 0;

    private Vec3 prevTailPos = null;
    private float prevYawForRotate = 0;

    private int slopeStickingTimer = 0;
    private float grip = 1;

    private int suspensionBounceTimer = 0;
    private int lastSusBounceTimer = suspensionBounceTimer;

    private final Deque<Double> prevYDisplacements = new ArrayDeque<>();

    private boolean offRoad = false;
    private Vector3f debrisColor = new Vector3f();

    private int fallTicks = 0;

    private int despawnTime = -1;
    private int despawnCountdown = 0;
    private boolean decorative = false;

    private boolean wasEngineRunning = false;

    /** Номер пришёл извне — из сохранения или из предмета. Значит машина не новая. */
    private boolean plateRestored = false;

    /**
     * Остаток топлива известен: пришёл из сохранения или из предмета. Пока флаг не поднят, машина
     * считается только что собранной, и первый же тик наливает ей полный бак.
     */
    private boolean fuelKnown = false;

    /** То же самое для прочности: пока флаг не поднят, машина считается только что собранной. */
    private boolean integrityKnown = false;

    /**
     * Сколько тиков машина ещё не получает урона от ударов.
     *
     * <p>В NBT не сохраняется намеренно: это пауза длиной в полсекунды, и машина, поднятая из
     * сохранения через час, находится не «в середине аварии», а в покое.</p>
     */
    private int crashCooldown = 0;

    /**
     * Высыпать ли содержимое навесного на землю, когда его снимают с машины.
     *
     * <p>Флаг нужен потому, что сундук высыпался <b>всегда</b>, независимо от того, роняет ли
     * машина детали. У отменённого дропа — а его отменяет тот, кто забирает машину себе, чтобы
     * возродить её на парковке, — это чистый дубликат: груз оказывался и на земле, и в снимке
     * состояния. Живёт на машине, а не на навесном, потому что решение принимается один раз на всё
     * разрушение, а навесных у машины два.</p>
     */
    private boolean spillCargoOnRemoval = true;

    private boolean spawnAnnounced = false;

    private float standStillTime = -1.3f;

    public void writeSyncStateData(FriendlyByteBuf buf) {
        buf.writeInt(boostTimer);
        buf.writeFloat(steering);
        buf.writeFloat(wheelAngle);
        buf.writeInt(turboCharge);
        buf.writeFloat(engineSpeed);
        buf.writeFloat(boostSpeed);
        input.writePacket(buf);

        buf.writeBoolean(drifting);
        buf.writeBoolean(burningOut);
    }

    public void readSyncStateData(FriendlyByteBuf buf) {
        boostTimer = buf.readInt();
        steering = buf.readFloat();
        wheelAngle = buf.readFloat();
        turboCharge = buf.readInt();
        engineSpeed = buf.readFloat();
        boostSpeed = buf.readFloat();
        input.readPacket(buf);

        setDrifting(buf.readBoolean());
        setBurningOut(buf.readBoolean());

        this.dataLerpTicks = CLIENT_SYNC_INTERVAL;
    }

    @Override
    public void readAdditionalSaveData(CompoundTag nbt) {
        setComponents(
                keyOrDefault(nbt.getString("frame"), AutomobileFrame.REGISTRY, AutomobileFrame.EMPTY_KEY),
                keyOrDefault(nbt.getString("wheels"), AutomobileWheel.REGISTRY, AutomobileWheel.EMPTY_KEY),
                keyOrDefault(nbt.getString("engine"), AutomobileEngine.REGISTRY, AutomobileEngine.EMPTY_KEY)
        );

        var rAtt = nbt.getCompound("rearAttachment");
        setRearAttachment(RearAttachment.fromNbt(rAtt));
        rearAttachment.readNbt(rAtt, this.level().registryAccess());

        var fAtt = nbt.getCompound("frontAttachment");
        setFrontAttachment(FrontAttachment.fromNbt(fAtt));
        frontAttachment.readNbt(fAtt, this.level().registryAccess());

        engineSpeed = nbt.getFloat("engineSpeed");
        boostSpeed = nbt.getFloat("boostSpeed");
        boostTimer = nbt.getInt("boostTimer");
        boostPower = nbt.getFloat("boostPower");
        speedDirection = nbt.getFloat("speedDirection");
        vSpeed = nbt.getFloat("verticalSpeed");
        hSpeed = nbt.getFloat("horizontalSpeed");
        addedVelocity = AUtils.v3dFromNbt(nbt.getCompound("addedVelocity"));
        lastVelocity = AUtils.v3dFromNbt(nbt.getCompound("lastVelocity"));
        angularSpeed = nbt.getFloat("angularSpeed");
        steering = nbt.getFloat("steering");
        wheelAngle = nbt.getFloat("wheelAngle");
        drifting = nbt.getBoolean("drifting");
        driftDir = nbt.getInt("driftDir");
        burningOut = nbt.getBoolean("burningOut");
        honking = nbt.getBoolean("honking");
        turboCharge = nbt.getInt("turboCharge");
        input.accelerating = nbt.getBoolean("accelerating");
        input.braking = nbt.getBoolean("braking");
        input.steering = nbt.getFloat("steeringInput");
        input.holdingDrift = nbt.getBoolean("holdingDrift");
        input.holdingHorn = nbt.getBoolean("holdingHorn");
        fallTicks = nbt.getInt("fallTicks");
        despawnTime = nbt.getInt("despawnTime");
        despawnCountdown = nbt.getInt("despawnCountdown");
        decorative = nbt.getBoolean("decorative");

        // Номер из NBT — признак того, что машина не новая: она уже жила в мире, и снаружи мода
        // на неё, возможно, уже заведена запись. Такой машине событие появления не полагается.
        // Пустое поле бывает у машин, стоявших в мире до появления номеров, и у /summon без NBT —
        // им номер выводится из UUID, который к этому моменту уже прочитан из того же NBT.
        // Отсутствие ключа и ноль — разные вещи: первое значит «машина из сохранения, сделанного до
        // появления баков», и такой машине бак нальётся полным, второе — «бензин кончился».
        if (nbt.contains("fuel")) {
            setFuel(nbt.getFloat("fuel"));
        }

        // Прочность читается по тому же правилу: отсутствие ключа значит «сохранение сделано до
        // появления прочности», и такая машина встанет целой. Ноль означал бы разрушенную машину,
        // а разрушенных машин в сохранении быть не может.
        if (nbt.contains("integrity")) {
            setIntegrity(nbt.getFloat("integrity"));
        }

        // Привязка разбирается снисходительно: испорченный UUID делает машину ничьей, а не роняет
        // её загрузку. Мусор в этом поле приезжает из чужого /summon и из правленых руками сохранений.
        setKeyId(parseKeyId(nbt.getString("keyId")));
        this.entityData.set(LOCKED, nbt.getBoolean("locked"));

        // Раскладка обязана пережить выход игрока: разлогинившийся в автобусе игрок сохраняется
        // вместе с машиной в свой собственный файл, и на входе получает новую сущность машины.
        // Без этой строки он вернулся бы в неё на первое свободное место, а не на своё.
        this.seats.read(nbt.getCompound("seats"));
        this.entityData.set(SEATS, this.seats.write());

        // Настройка приёмника переживает перезагрузку: машина, оставленная с включённым радио,
        // обязана быть с ним и завтра. Громкость читается только при наличии ключа — у машин из
        // старых сохранений её нет, и ноль вместо единицы сделал бы их немыми навсегда.
        setRadioStation(nbt.getString("radioStation"));
        setRadioUrl(nbt.getString("radioUrl"));
        if (nbt.contains("radioVolume")) {
            setRadioVolume(nbt.getFloat("radioVolume"));
        }

        var savedPlate = nbt.getString("plate");
        if (savedPlate.isEmpty()) {
            this.entityData.set(PLATE, VehiclePlate.of(this.getUUID()));
        } else {
            this.entityData.set(PLATE, savedPlate);
            this.plateRestored = true;
        }
    }

    /**
     * Разбирает идентификатор части из NBT.
     *
     * <p>Пустую строку надо ловить отдельно: {@code ResourceLocation.tryParse("")} возвращает не
     * {@code null}, а формально годный {@code minecraft:} с пустым путём. Машина, заспавненная
     * командой без NBT, из-за этого сохраняла у себя мусорный ключ вместо честного «пусто» —
     * ездить это не мешало (реестр всё равно откатывался к EMPTY), но в сохранении и в выводе
     * команды оставалась ложь.</p>
     */
    private static <T> ResourceKey<T> keyOrDefault(String raw, ResourceKey<Registry<T>> registry,
                                                   ResourceKey<T> fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }

        var id = ResourceLocation.tryParse(raw);
        return id != null && !id.getPath().isEmpty() ? ResourceKey.create(registry, id) : fallback;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag nbt) {
        nbt.putString("frame", this.entityData.get(FRAME_TYPE).location().toString());
        nbt.putString("wheels", this.entityData.get(WHEEL_TYPE).location().toString());
        nbt.putString("engine", this.entityData.get(ENGINE_TYPE).location().toString());
        nbt.put("rearAttachment", rearAttachment.toNbt());
        nbt.put("frontAttachment", frontAttachment.toNbt());
        nbt.putFloat("engineSpeed", engineSpeed);
        nbt.putFloat("boostSpeed", boostSpeed);
        nbt.putInt("boostTimer", boostTimer);
        nbt.putFloat("boostPower", boostPower);
        nbt.putFloat("speedDirection", speedDirection);
        nbt.putFloat("verticalSpeed", vSpeed);
        nbt.putFloat("horizontalSpeed", hSpeed);
        nbt.put("addedVelocity", AUtils.v3dToNbt(addedVelocity));
        nbt.put("lastVelocity", AUtils.v3dToNbt(lastVelocity));
        nbt.putFloat("angularSpeed", angularSpeed);
        nbt.putFloat("steering", steering);
        nbt.putFloat("wheelAngle", wheelAngle);
        nbt.putBoolean("drifting", drifting);
        nbt.putInt("driftDir", driftDir);
        nbt.putBoolean("burningOut", burningOut);
        nbt.putBoolean("honking", honking);
        nbt.putInt("turboCharge", turboCharge);
        nbt.putBoolean("accelerating", input.accelerating);
        nbt.putBoolean("braking", input.braking);
        nbt.putFloat("steeringInput", input.steering);
        nbt.putBoolean("holdingDrift", input.holdingDrift);
        nbt.putBoolean("holdingHorn", input.holdingHorn);
        nbt.putInt("fallTicks", fallTicks);
        nbt.putInt("despawnTime", despawnTime);
        nbt.putInt("despawnCountdown", despawnCountdown);
        nbt.putBoolean("decorative", decorative);
        nbt.putString("plate", getPlate());
        nbt.putFloat("fuel", getFuel());

        // Прочность пишется только у рамы, которой она положена. У пустой рамы в файл ушёл бы
        // ноль, а ноль при чтении значит «разбита»: недособранная машина, пережившая перезагрузку
        // и достроенная потом до настоящей рамы, родилась бы битой и заглохшей.
        if (Integrity.maxOf(this) > 0) {
            nbt.putFloat("integrity", getIntegrity());
        }

        var keyId = getKeyId();
        if (keyId != null) {
            nbt.putString("keyId", keyId.toString());
        }
        nbt.putBoolean("locked", isLocked());

        // Чистка перед записью, а не по таймеру: пассажиров у машины единицы, а вот записей в
        // раскладке за годы могло накопиться по одной на каждого севшего когда-либо моба. В этот
        // момент список пассажиров ещё полон — выходящего из игры игрока сохраняют до того, как
        // ссадят, — поэтому живая запись отсюда не пропадёт.
        this.seats.retain(this.getPassengers().stream().map(Entity::getUUID).toList());
        nbt.put("seats", this.seats.write());

        nbt.putString("radioStation", getRadioStation());
        nbt.putString("radioUrl", getRadioUrl());
        nbt.putFloat("radioVolume", getRadioVolume());
    }

    /** Станция из конфига, на которую настроен приёмник. Пустая строка — выключен. */
    public String getRadioStation() {
        return this.entityData.get(RADIO_STATION);
    }

    public void setRadioStation(String id) {
        this.entityData.set(RADIO_STATION, id == null ? "" : id);
    }

    /**
     * Произвольный адрес потока. Ставить его вправе только оператор — см. {@link io.github.foundationgames.automobility.radio.CarRadio}, —
     * но здесь проверок нет: сюда приходит и чтение из NBT, где решение принято раньше.
     */
    public String getRadioUrl() {
        return this.entityData.get(RADIO_URL);
    }

    public void setRadioUrl(String url) {
        this.entityData.set(RADIO_URL, url == null ? "" : url);
    }

    /** Громкость приёмника, 0..1. */
    public float getRadioVolume() {
        return this.entityData.get(RADIO_VOLUME);
    }

    public void setRadioVolume(float volume) {
        this.entityData.set(RADIO_VOLUME, Mth.clamp(Float.isFinite(volume) ? volume : 1, 0, 1));
    }

    /**
     * Разбирает привязку из строки. {@code null} и на пустоте, и на мусоре: и то и другое значит
     * «ключа у этой машины нет», а исключение здесь стоило бы всей загрузки чанка.
     */
    private static @Nullable UUID parseKeyId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            Automobility.LOG.warn("У машины испорчена привязка ключа: «{}» — считаю её ничьей", raw);
            return null;
        }
    }

    /**
     * Номер машины. На клиенте может быть пуст ровно один тик после появления сущности — до того,
     * как сервер успел прислать присвоенный номер.
     */
    public String getPlate() {
        return this.entityData.get(PLATE);
    }

    /** Остаток топлива в баке, литры. */
    public float getFuel() {
        return this.entityData.get(FUEL);
    }

    /**
     * Заливает бак. Значение подрезается по ёмкости рамы: залить в рикшу автобусный бак нельзя
     * ни командой, ни колонкой, ни предметом из чужого мира.
     */
    public void setFuel(float fuel) {
        float capacity = FuelTank.capacityOf(this);
        this.entityData.set(FUEL, Mth.clamp(Float.isFinite(fuel) ? fuel : 0, 0, capacity));
        this.fuelKnown = true;
    }

    /** Знает ли машина свой остаток топлива. Ложь — у только что собранной, до первого тика. */
    public boolean isFuelKnown() {
        return this.fuelKnown;
    }

    /** Остаток прочности кузова, очки. */
    public float getIntegrity() {
        return this.entityData.get(INTEGRITY);
    }

    /**
     * Ставит прочность. Значение подрезается по полной прочности рамы — по той же причине, что и
     * бензин: перекинув кузов на другую раму, запас прочности с собой не унесёшь.
     */
    public void setIntegrity(float integrity) {
        float max = Integrity.maxOf(this);
        this.entityData.set(INTEGRITY, Mth.clamp(Float.isFinite(integrity) ? integrity : 0, 0, max));

        // Флаг поднимается только у рамы, которой прочность вообще положена. У пустой рамы ноль
        // означает не «разбита», а «прочности не бывает», и запомнить его значило бы навсегда
        // закрепить ноль за машиной, которую потом достроят до настоящей рамы: та родилась бы
        // разбитой и глохла бы с первого тика.
        this.integrityKnown = max > 0;
    }

    /** Знает ли машина свою прочность. Ложь — у только что собранной, до первого тика. */
    public boolean isIntegrityKnown() {
        return this.integrityKnown;
    }

    /** Сколько тиков машина ещё не получает урона от ударов. Подробности — у {@link CrashDamage}. */
    public int getCrashCooldown() {
        return this.crashCooldown;
    }

    public void setCrashCooldown(int ticks) {
        this.crashCooldown = Math.max(0, ticks);
    }

    /**
     * Высыпать ли груз навесного на землю при его снятии. Ложь означает, что груз уже уехал в
     * состояние машины и на земле оказался бы вторым экземпляром.
     */
    public boolean shouldSpillCargo() {
        return this.spillCargoOnRemoval;
    }

    /**
     * Секрет, который знает только ключ от этой машины. {@code null} — машина ничья: её заводит и
     * разбирает кто угодно, пока к ней не приложили заготовку ключа.
     */
    public @Nullable UUID getKeyId() {
        return this.entityData.get(KEY_ID).orElse(null);
    }

    public void setKeyId(@Nullable UUID keyId) {
        this.entityData.set(KEY_ID, Optional.ofNullable(keyId));
    }

    /** Заперта ли машина. У ничьей машины замка нет, и значение остаётся ложью. */
    public boolean isLocked() {
        return this.entityData.get(LOCKED);
    }

    public void setLocked(boolean locked) {
        this.entityData.set(LOCKED, locked);
    }

    /**
     * Учитывается ли ввод этого пассажира.
     *
     * <p>Отдельный вопрос, а не расширение {@link #isDriving}: «сидит на водительском месте» и
     * «вправе вести» разошлись с появлением ключа, а {@code isDriving} отвечает ещё и на вопрос
     * «кому не слать синхронизацию» — водителю без ключа её как раз слать надо, машина под ним
     * теперь катится по-серверному.</p>
     */
    public boolean canControl(@Nullable Entity entity) {
        return this.isDriving(entity) && VehicleLock.mayDrive(this, entity);
    }

    /**
     * Видна ли этой стороне сумка водителя. На сервере — всегда; на клиенте — только своя, чужие
     * инвентари клиенту не присылают вовсе, и спрашивать про них «есть ли ключ» бессмысленно.
     */
    private boolean knowsDriverInventory() {
        if (!this.level().isClientSide()) {
            return true;
        }

        var first = this.getFirstPassenger();
        return !(first instanceof Player player) || player.isLocalPlayer();
    }

    /** Скорость, которую даёт двигатель, без ускорителей. По ней считается расход топлива. */
    public float getEngineSpeed() {
        return this.engineSpeed;
    }

    /** Сводные характеристики сборки: разгон, спокойная скорость, управляемость, сцепление. */
    public AutomobileStats getStats() {
        return this.stats;
    }

    /** Идентификаторы частей — то, что печатает {@code /automobility info} и чем задают состав. */
    public ResourceKey<AutomobileFrame> getFrameKey() {
        return this.entityData.get(FRAME_TYPE);
    }

    public ResourceKey<AutomobileWheel> getWheelKey() {
        return this.entityData.get(WHEEL_TYPE);
    }

    public ResourceKey<AutomobileEngine> getEngineKey() {
        return this.entityData.get(ENGINE_TYPE);
    }

    /**
     * Ставит машине номер, полученный извне — из предмета, из команды. Такая машина считается
     * не новой: её тождество уже где-то записано, и событие появления по ней не шлётся.
     */
    public void setPlate(String plate) {
        this.entityData.set(PLATE, plate == null ? "" : plate);
        this.plateRestored = !this.entityData.get(PLATE).isEmpty();
    }

    /**
     * Объявляет о появлении новой машины — один раз за её жизнь в мире.
     *
     * <p>Событие шлётся только по-настоящему новым машинам. Машина, поднятая из сохранения или
     * поставленная из предмета, — это та же самая машина, а не новая, и слушатель снаружи не должен
     * заводить на неё вторую запись при каждой загрузке чанка.</p>
     *
     * <p>Номер к этому моменту уже есть: его выдаёт конструктор либо чтение из NBT. Проверка на
     * пустоту оставлена страховкой на случай, если появится четвёртый способ создать машину.</p>
     */
    private void announceSpawn() {
        if (this.level().isClientSide() || this.spawnAnnounced) {
            return;
        }

        this.spawnAnnounced = true;

        if (this.entityData.get(PLATE).isEmpty()) {
            this.entityData.set(PLATE, VehiclePlate.of(this.getUUID()));
        }

        if (!this.plateRestored) {
            AutomobilityEvents.fireSpawn(this);
        }
    }

    /**
     * Наливает полный бак машине, о топливе которой ничего не известно.
     *
     * <p>Полный, а не пустой, по двум причинам. Первая: заправлять пока нечем — бензоколонки будут
     * следующей подсистемой, и сухая машина прямо со сборочного стола означала бы, что ездить в моде
     * нельзя вовсе. Вторая: машины, стоявшие в мире до появления баков, попадают сюда же, и отнимать
     * у игрока уже собранную машину за то, что мод обновился, нечестно.</p>
     *
     * <p>Первым тиком, а не конструктором: ёмкость берётся из рамы, а раму машине выставляют уже
     * после создания — из NBT, из предмета или командой.</p>
     */
    private void fillTankIfNew() {
        if (this.level().isClientSide() || this.fuelKnown) {
            return;
        }

        this.setFuel(FuelTank.capacityOf(this));
    }

    public AutomobileEntity(EntityType<?> type, Level world) {
        super(type, world);

        this.setRearAttachment(RearAttachmentType.REGISTRY.getOrDefault(null));
        this.setFrontAttachment(FrontAttachmentType.REGISTRY.getOrDefault(null));

        this.size = type.getDimensions();

        // Номер выдаётся здесь, а не в первом тике. Разница видна сразу: команда, создающая машину
        // и тут же выдающая на неё ключ, обязана знать номер немедленно — а между созданием
        // сущности и её первым тиком проходит целый тик, в течение которого машина безымянна.
        // Чтение из NBT перезапишет это значение своим; клиент — присланным с сервера.
        if (!world.isClientSide()) {
            this.entityData.set(PLATE, VehiclePlate.of(this.getUUID()));
        }
    }

    public AutomobileEntity(Level world) {
        this(AutomobilityEntities.AUTOMOBILE.require(), world);
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        if (level().isClientSide()) {
            ClientPackets.requestSyncAutomobileComponentsPacket(this);
        }
    }

    private void controllerAction(Consumer<AutomobileController> action) {
        if (this.level().isClientSide()) {
            if (this.getControllingPassenger() == Minecraft.getInstance().player) {
                action.accept(Platform.get().controller());
            }
        }
    }

    @Override
    public AutomobileFrame getFrame() {
        if (this.cachedFrame == null) {
            this.cachedFrame = AutomobileFrame.get(this.entityData.get(FRAME_TYPE), this.level().registryAccess());
        }

        return this.cachedFrame;
    }

    @Override
    public AutomobileWheel getWheels() {
        if (this.cachedWheels == null) {
            this.cachedWheels = this.level().registryAccess().lookupOrThrow(AutomobileWheel.REGISTRY)
                    .get(this.entityData.get(WHEEL_TYPE)).map(Holder.Reference::value).orElse(AutomobileWheel.EMPTY);
        }

        return this.cachedWheels;
    }

    @Override
    public AutomobileEngine getEngine() {
        if (this.cachedEngine == null) {
            this.cachedEngine = this.level().registryAccess().lookupOrThrow(AutomobileEngine.REGISTRY)
                    .get(this.entityData.get(ENGINE_TYPE)).map(Holder.Reference::value).orElse(AutomobileEngine.EMPTY);
        }

        return this.cachedEngine;
    }

    /**
     * Род техники этой машины: велосипед, доска, обычная машина. Берётся из рамы — на ней он и
     * объявлен, — и никогда не {@code null}.
     */
    public ChassisKind getChassis() {
        if (this.cachedChassis == null) {
            this.cachedChassis = Chassis.resolve(getFrame().chassis(), this.level().registryAccess());
        }

        return this.cachedChassis;
    }

    @Override
    public @Nullable RearAttachment getRearAttachment() {
        return rearAttachment;
    }

    @Override
    public @Nullable FrontAttachment getFrontAttachment() {
        return frontAttachment;
    }

    @Override
    public boolean steerableWheels() {
        return getChassis().steerableWheels();
    }

    @Override
    public float getSteering(float tickDelta) {
        return Mth.lerp(tickDelta, lastSteering, steering);
    }

    @Override
    public float getWheelAngle(float tickDelta) {
        if (this.isControlledByLocalInstance()) {
            return Mth.lerp(tickDelta, lastWheelAngle, wheelAngle);
        }

        return Mth.lerp(tickDelta, lastSyncedWheelAngle, lossySyncedWheelAngle);
    }

    public float getBoostSpeed(float tickDelta) {
        if (this.isControlledByLocalInstance()) {
            return Mth.lerp(tickDelta, lastBoostSpeed, boostSpeed);
        }

        return Mth.lerp(tickDelta, lastSyncedBoostSpeed, lossySyncedBoostSpeed);
    }

    @Override
    public float getSuspensionBounce(float tickDelta) {
        return Mth.lerp(tickDelta, lastSusBounceTimer, suspensionBounceTimer);
    }

    @Override
    public boolean engineRunning() {
        // Пустой бак глушит двигатель целиком, а не только разгон: иначе машина без бензина
        // продолжала бы урчать и дымить выхлопом, и игрок искал бы поломку не там.
        //
        // Разбитая до последней шестой доли машина глохнет здесь же и по той же причине: это
        // вторая и последняя стадия повреждений, и выглядеть она должна как заглохший двигатель,
        // а не как машина, которая едет, но медленно.
        if (!FuelTank.fueled(this) || Integrity.stalled(this)) {
            return false;
        }

        boolean running = this.boostTimer > 0 || isVehicle();

        if (!running) {
            var fAtt = getFrontAttachment();
            if (fAtt != null) {
                running = fAtt.isProvidingAlternativeInputs(this, getFirstPassenger());
            }
        }

        return running;
    }

    @Override
    public int getTurboCharge() {
        return turboCharge;
    }

    @Override
    public long getTime() {
        return this.clientTime;
    }

    public float getHSpeed() {
        return hSpeed;
    }

    public float getVSpeed() {
        return vSpeed;
    }

    /** Сцепление с поверхностью под колёсами: 1 — асфальт, к нулю — лёд. Пересчитывается каждый тик. */
    public float getGrip() {
        return grip;
    }

    /** Упёрлась ли машина в стену в этом тике. Подробности — у {@link #touchedWallThisTick}. */
    public boolean isTouchingWall() {
        return touchedWallThisTick;
    }

    /** Скорость, добавленная извне: отскок от стены, толчок от чужой машины, ускоритель. */
    public Vec3 getAddedVelocity() {
        return addedVelocity;
    }

    /** Текущий поворот руля, от -1 до 1. Без интерполяции — то самое число, которым считает физика. */
    public float getSteeringAmount() {
        return steering;
    }

    public boolean isOffRoad() {
        return offRoad;
    }

    /** Последний удар этой машины либо {@code null}, если она ещё ни во что не врезалась. */
    public @Nullable LastCollision getLastCollision() {
        return lastCollision;
    }

    /** Сколько тиков прошло с последнего удара; -1, если удара не было вовсе. */
    public int ticksSinceCollision() {
        return lastCollision == null ? -1 : this.tickCount - lastCollision.tick();
    }

    /**
     * Запоминает удар и сообщает о нём наружу.
     *
     * <p>Запоминается на обеих сторонах, а событие шлётся только с сервера. Клиент считает
     * столкновения сам и своими числами — расхождение с сервером на этих числах и видно, ради чего
     * отладка вообще затевалась; а вот слушатель события должен получить ровно одну весть об ударе,
     * иначе он начислит по ней двойной урон.</p>
     */
    private void recordCollision(AutomobilityEvents.CollisionKind kind, Vec3 pos, Vec3 depth,
                                 Vec3 velocity, float inertia) {
        var context = new AutomobilityEvents.CollisionContext(
                this, this.getPlate(), kind, pos, depth, velocity, inertia, this.hSpeed);
        this.lastCollision = new LastCollision(context, this.tickCount);

        if (!this.level().isClientSide()) {
            AutomobilityEvents.fireCollision(context);
        }
    }

    @Override
    public int getBoostTimer() {
        return boostTimer;
    }

    public float calculateEffectiveSpeed() {
        if (this.getControllingPassenger() instanceof Player player && player.isLocalPlayer()) {
            return (float) Math.max(this.addedVelocity.length(), Math.abs(this.hSpeed));
        }

        return (float) Math.max(this.addedVelocity.length(), Math.abs(this.engineSpeed + this.boostSpeed));
    }

    public float getEffectiveSpeed() {
        if (this.isControlledByLocalInstance()) {
            return calculateEffectiveSpeed();
        }

        return this.lossySyncedEffectiveSpeed;
    }

    @Override
    public boolean automobileOnGround() {
        return automobileOnGround;
    }

    @Override
    public boolean debris() {
        return offRoad && hSpeed != 0;
    }

    @Override
    public Vector3f debrisColor() {
        return debrisColor;
    }

    public boolean burningOut() {
        return burningOut;
    }

    public boolean honking() {
        return honking;
    }

    private void setDrifting(boolean drifting) {
        if (this.level().isClientSide()) {
            if (!this.drifting && drifting) {
                skidSound.accept(this);
            }
        }

        this.drifting = drifting;
    }

    private void setBurningOut(boolean burningOut) {
        if (this.level().isClientSide() && !this.drifting && !this.burningOut && burningOut) {
            skidSound.accept(this);
        }

        if (this.burningOut != burningOut || (this.turboCharge >= LARGE_TURBO_TIME) != burningOut) {
            controllerAction(c -> c.updateMaxChargeRumbleState(burningOut));
        }

        this.burningOut = burningOut;
    }

    private void setHonking(boolean honking) {
        if (this.level().isClientSide() && !this.honking && honking) {
            hornSound.accept(this);
        }

        this.honking = honking;
    }

    public boolean isDrifting() {
        return this.drifting;
    }

    /**
     * Валится ли машина в поворот.
     *
     * <p>Раньше метод звался {@code isBike()} и отвечал буквально «колёс ровно два» — другого
     * способа отличить мотоцикл от машины у мода не было. Теперь про это отвечает профиль шасси, а
     * старое правило осталось внутри него умолчанием: у профиля без поля {@code lean} наклоняется
     * всё двухколёсное, как и раньше. Название сменилось потому, что вопрос сменился: наклоняться
     * может и трёхколёсная развалюха, а доска на четырёх колёсиках — велосипед по устройству, но не
     * по наклону.</p>
     */
    public boolean leansInTurns() {
        return Chassis.leans(this);
    }

    public boolean isDecorative() {
        return this.decorative;
    }

    public <T extends RearAttachment> void setRearAttachment(RearAttachmentType<T> rearAttachment) {
        if (rearAttachment == null) {
            return;
        }
        if (this.rearAttachment == null || this.rearAttachment.type != rearAttachment) {
            boolean replacing = this.rearAttachment != null;
            if (replacing) {
                this.rearAttachment.onRemoved();
            }

            this.rearAttachment = rearAttachment.constructor().apply(rearAttachment, this);
            this.rearAttachment.setYaw(this.getYRot());

            // Сиденье на прицепе сняли — ссаживаем того, кто на нём сидел. Апстрим брал здесь
            // второго пассажира по списку, потому что до выбора места место и было позицией в
            // списке; у автобуса с четырнадцатью местами по этому правилу вылетал бы случайный
            // пассажир из салона, а сидящий на прицепе оставался бы висеть в воздухе.
            //
            // Только при замене: первое присвоение идёт из конструктора, где мира у сущности ещё
            // нет, а пассажиров не может быть по определению — машина в этот момент не существует.
            if (replacing && !level().isClientSide() && !this.rearAttachment.isRideable()) {
                var rider = Seats.occupant(this, Seats.rearSeat(this));
                if (rider != null) {
                    rider.stopRiding();
                }
            }

            syncAttachments();
        }
    }

    public <T extends FrontAttachment> void setFrontAttachment(FrontAttachmentType<T> frontAttachment) {
        if (frontAttachment == null) {
            return;
        }
        if (this.frontAttachment == null || this.frontAttachment.type != frontAttachment) {
            if (this.frontAttachment != null) {
                this.frontAttachment.onRemoved();
            }
            this.frontAttachment = frontAttachment.constructor().apply(frontAttachment, this);

            syncAttachments();
        }
    }

    public void setComponents(ResourceKey<AutomobileFrame> frame, ResourceKey<AutomobileWheel> wheel, ResourceKey<AutomobileEngine> engine) {
        this.entityData.set(FRAME_TYPE, frame);
        this.entityData.set(WHEEL_TYPE, wheel);
        this.entityData.set(ENGINE_TYPE, engine);
        this.cachedFrame = null;
        this.cachedWheels = null;
        this.cachedEngine = null;
        this.cachedChassis = null;

        // Двигатель для расчёта характеристик берётся не тот, что стоит в машине, а тот, каким его
        // видит шасси: у велосипеда двигателя нет вовсе, и разгон со скоростью ему даёт профиль.
        this.stats.from(getFrame(), getWheels(), Chassis.effectiveEngine(getChassis(), getEngine()));

        this.size = getFrame().makeBounds();
        this.displacement.applyWheelbase(getFrame().model().wheelBase());
        this.refreshDimensions();

        // Раму меняют вместе с баком: перекинув кузов автобуса на рикшу, бензин из него не унесёшь.
        if (this.fuelKnown) {
            this.setFuel(this.getFuel());
        }
        if (this.integrityKnown) {
            this.setIntegrity(this.getIntegrity());
        }
    }

    public void verifyHitboxesFor(AutomobileFrame frame) {
        this.hitboxes.removeIf(Entity::isRemoved);

        if (this.level().isClientSide()) {
            return;
        }

        var boxes = frame.hitboxes();
        if (boxes.isEmpty()) boxes = List.of(AutomobileFrame.Hitbox.DEFAULT);

        if (this.hitboxes.size() != boxes.size()) {
            this.hitboxes.forEach(e -> e.remove(RemovalReason.DISCARDED));
            this.hitboxes.clear();

            for (var box : boxes) {
                var boxEntity = new HitboxEntity(this.level(), this, box);
                boxEntity.setPos(this.position());
                this.hitboxes.add(boxEntity);

                this.level().addFreshEntity(boxEntity);
            }
        }
    }

    @Override
    public float maxUpStep() {
        return this.getWheels().size();
    }

    public void forPlayersTrackingMe(boolean ignoreDriver, Consumer<ServerPlayer> action) {
        if (level() instanceof ServerLevel sl) {
            var cPos = new ChunkPos(blockPosition());
            for (var p : sl.getChunkSource().chunkMap.getPlayers(cPos, false)) {
                if (ignoreDriver && isDriving(p)) {
                    continue;
                }
                action.accept(p);
            }
        }
    }

    public Vec3 getTailPos() {
        return this.position()
                .add(new Vec3(0, 0, this.getFrame().model().rearAttachmentPos() * 0.0625)
                        .yRot((float) Math.toRadians(180 - this.getYRot()))
                );
    }

    public Vec3 getHeadPos() {
        return this.position()
                .add(new Vec3(0, 0, this.getFrame().model().frontAttachmentPos() * 0.0625)
                        .yRot((float) Math.toRadians(-this.getYRot()))
                );
    }

    public void updateCullingBox() {
        this.cullingBox = super.getBoundingBoxForCulling();
        for (var hitbox : this.hitboxes) {
            this.cullingBox = this.cullingBox.minmax(hitbox.getBoundingBox());
        }
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return this.cullingBox;
    }

    public boolean hasSpaceForPassengers() {
        var frame = this.getFrame();
        int maxPassengers = this.rearAttachment.isRideable() ? 2 : 1;
        if (frame != null) {
            maxPassengers += frame.model().passengerSeats().size();
        }
        return this.getPassengers().size() < maxPassengers;
    }

    /**
     * Место, на котором сидит пассажир, или {@link Seats#NONE}.
     *
     * <p>Запасной ответ — позиция в списке пассажиров, то есть ровно то, чем место было до этой
     * фазы. Он нужен на клиенте в те кадры, когда пассажир уже приехал
     * {@code ClientboundSetPassengersPacket}, а раскладка ещё нет: без него игрок на один кадр
     * прыгал бы на место навесного.</p>
     */
    public int seatOf(Entity passenger) {
        int seat = this.seats.seatOf(passenger.getUUID());
        return seat != Seats.NONE ? seat : this.getPassengers().indexOf(passenger);
    }

    /**
     * Место из раскладки без запасного ответа — про того, кто в машине ещё (или уже) не сидит.
     * {@link #seatOf} для не-пассажира ответил бы позицией в списке, то есть тем же {@code -1},
     * но по совсем другой причине, и опираться на такое совпадение нельзя.
     */
    public int rememberedSeat(Entity passenger) {
        return this.seats.seatOf(passenger.getUUID());
    }

    /** Сидит ли пассажир за рулём. Первым в списке — мало: место 0 может быть и пустым. */
    public boolean inDriverSeat(@Nullable Entity entity) {
        return entity != null && this.hasPassenger(entity) && this.seatOf(entity) == Seats.DRIVER;
    }

    /** Записывает пассажиру место. Только сервер — на клиенте раскладка приезжает целиком. */
    public void setSeat(Entity passenger, int seat) {
        this.seats.put(passenger.getUUID(), seat);
        this.syncSeats();
    }

    public void clearSeat(Entity passenger) {
        this.seats.remove(passenger.getUUID());
        this.syncSeats();
    }

    private void syncSeats() {
        if (!this.level().isClientSide()) {
            this.entityData.set(SEATS, this.seats.write());
        }
    }

    /** Заявка на место — «сажай вот сюда», сказанное до посадки. */
    public void requestSeat(Entity passenger, int seat) {
        this.seats.request(passenger.getUUID(), seat, this.level().getGameTime());
    }

    /**
     * Щелчок по машине превращается в заявку на ближайшее к точке попадания место.
     *
     * <p>Ближайшее среди всех, а не среди свободных: ткнувший в занятое сиденье обязан получить
     * отказ, а не пересадку на соседнее. Свободные места ищет только автоподбор, и то лишь тогда,
     * когда целились не в сиденье вовсе.</p>
     */
    public void aimedAt(Entity who, Vec3 point) {
        this.requestSeat(who, Seats.nearest(this, point, false));
    }

    public int requestedSeat(Entity passenger) {
        return this.seats.peekRequest(passenger.getUUID(), this.level().getGameTime());
    }

    public int takeSeatRequest(Entity passenger) {
        return this.seats.takeRequest(passenger.getUUID(), this.level().getGameTime());
    }

    public void clearSeatRequest(Entity passenger) {
        this.seats.clearRequest(passenger.getUUID());
    }

    /**
     * Пересаживает уже сидящего пассажира. Отдельно от посадки: пересадка не меняет число
     * пассажиров, поэтому проходит мимо {@code startRiding} и мимо {@code canAddPassenger}, а
     * условия замка ей нужны те же самые.
     *
     * @return удалось ли
     */
    public boolean moveSeat(Entity passenger, int seat) {
        if (!this.hasPassenger(passenger) || !Seats.free(this, seat)
                || !Seats.mayTake(this, passenger, seat)) {
            return false;
        }

        this.setSeat(passenger, seat);
        this.putDriverFirst();
        return true;
    }

    /**
     * Возвращает занявшего водительское место в начало списка пассажиров.
     *
     * <p>Договорённость «за рулём сидит первый» держится на этом методе. Нарушить её значит
     * получить машину, у которой {@code getControllingPassenger()} и {@code getFirstPassenger()}
     * указывают на разных, — а на них смотрит весь остальной мод, от ввода до звука двигателя.</p>
     */
    private void putDriverFirst() {
        var driver = Seats.occupant(this, Seats.DRIVER);
        if (driver == null || this.getFirstPassenger() == driver) {
            return;
        }

        var reordered = Lists.newArrayList(this.passengers);
        reordered.remove(driver);
        reordered.add(0, driver);
        this.passengers = ImmutableList.copyOf(reordered);
    }

    /**
     * Сидит ли пассажир за рулём и пускает ли его туда переднее навесное.
     *
     * <p>К проверке «первый в списке» добавилось место: пассажир, выбравший себе пятое сиденье в
     * пустом автобусе, тоже первый в списке, но руль ему не полагается.</p>
     */
    public boolean isDriving(@Nullable Entity entity) {
        if (entity != null && entity == getFirstPassenger() && this.inDriverSeat(entity)) {
            var fAtt = getFrontAttachment();
            if (fAtt != null) {
                return fAtt.canDrive(entity);
            }

            return true;
        }

        return false;
    }

    public void setSpeed(float horizontal, float vertical) {
        this.hSpeed = horizontal;
        this.vSpeed = vertical;
    }

    public void clientOnAboutToDismount() {
        ClientPackets.sendServerboundAutomobileSyncPacket(this);
    }

    private void lerpAutomobileData() {
        this.lastSyncedWheelAngle = this.lossySyncedWheelAngle;
        this.lastSyncedBoostSpeed = this.lossySyncedBoostSpeed;
        if (this.dataLerpTicks <= 0) return;

        this.lossySyncedEffectiveSpeed = this.lossySyncedEffectiveSpeed + (this.calculateEffectiveSpeed() - this.lossySyncedEffectiveSpeed) / (float)this.dataLerpTicks;
        this.lossySyncedBoostSpeed = this.lossySyncedBoostSpeed + (this.boostSpeed - this.lossySyncedBoostSpeed) / (float)this.dataLerpTicks;
        this.lossySyncedWheelAngle = this.lossySyncedWheelAngle + (this.wheelAngle - this.lossySyncedWheelAngle) / (float)this.dataLerpTicks;

        this.dataLerpTicks--;
    }

    @Override
    public void tick() {
        boolean first = this.firstTick;

        this.announceSpawn();
        this.fillTankIfNew();
        Integrity.restoreIfNew(this);
        Integrity.clientTick(this);
        // Пауза между ударами отсчитывается до физики этого тика, а не после: удары, которые
        // паузой гасятся, случаются как раз внутри неё.
        CrashDamage.serverTick(this);

        if (lastWheelAngle != wheelAngle) markDirty();
        lastWheelAngle = wheelAngle;

        if (!this.wasEngineRunning && this.engineRunning() && this.level().isClientSide()) {
            engineSound.accept(this);
        }
        this.wasEngineRunning = this.engineRunning();

        // Радио тикает и у стоящей заглушенной машины: приёмник — не часть двигателя, и
        // припаркованная у входа в бар машина обязана играть, пока в ней не выключили радио.
        if (this.level().isClientSide()) {
            radioTick.accept(this);
        }

        var fAtt = this.getFrontAttachment();
        boolean fAttDriving = fAtt != null && fAtt.isProvidingAlternativeInputs(this, getFirstPassenger());
        if (!(this.isVehicle() || this.isDriving(this.getFirstPassenger()) || fAttDriving)) {
            input.clearInputs();
        }

        // Ключ спрашивается каждый тик, и ввод гасится здесь, а не только отбрасыванием пакетов.
        // Выброшенный на ходу ключ обязан останавливать машину: последний принятый пакет говорил
        // «газ в полу», и без явной чистки машина уехала бы на нём в горизонт. Чистка стоит до
        // steeringTick и movementTick этого же тика, поэтому ввод пропадает в тот же тик.
        //
        // Спрашивать имеет смысл не всегда: чужого инвентаря клиент не видит, и на клиенте вопрос
        // «есть ли у того водителя ключ» всегда отвечал бы «нет». Поэтому проверяем на сервере и на
        // своём же клиенте — то есть ровно там, где ответ известен, и там, где считается физика.
        if (!fAttDriving && this.knowsDriverInventory() && !this.canControl(this.getFirstPassenger())) {
            input.clearInputs();
        }

        if (this.jumpCooldown > 0) {
            this.jumpCooldown--;
        }

        super.tick();
        if (!this.rearAttachment.type.isEmpty()) this.rearAttachment.tick();
        if (!this.frontAttachment.type.isEmpty()) this.frontAttachment.tick();

        var prevPos = this.position();
        this.prevYawForRotate = getYRot();

        this.setHonking(this.input.holdingHorn);

        lerpAutomobileData();
        positionTrackingTick();
        collisionStateTick();
        steeringTick();
        driftingTick();
        burnoutTick();

        receiveVehicleCollisions();
        movementTick();
        if (this.isControlledByLocalInstance()) {
            this.move(MoverType.SELF, this.getDeltaMovement());
        }
        postMovementTick();

        this.verifyHitboxesFor(getFrame());
        if (!level().isClientSide()) {
            var prevTailPos = this.prevTailPos != null ? this.prevTailPos : this.getTailPos();
            var tailPos = this.getTailPos();

            this.rearAttachment.pull(prevTailPos.subtract(tailPos));
            this.prevTailPos = tailPos;

            if (dirty) {
                syncData();
                dirty = false;
            }

            AutomobileDebug.serverTick(this);

            // Запертая машина не собирает и живность: «чтоб никто лишний не сел» относится и к
            // курице, забредшей на водительское место, пока хозяин отошёл.
            if (this.hasSpaceForPassengers() && !decorative && !this.isLocked()) {
                var touchingEntities = this.level().getEntities(this, this.getBoundingBox().inflate(0.2, 0, 0.2), EntitySelector.pushableBy(this));
                for (Entity entity : touchingEntities) {
                    if (!entity.hasPassenger(this)) {
                        if (!entity.isPassenger() && entity.getBbWidth() <= this.getBbWidth() && entity instanceof Mob && !(entity instanceof WaterAnimal)) {
                            entity.startRiding(this);
                        }
                    }
                }
            }
            if (fAttDriving) {
                boolean wasHoldingHorn = this.input.holdingHorn;
                fAtt.provideAlternativeInputs(this, this.input, this.getFirstPassenger());
                this.despawnCountdown = 0;

                if (wasHoldingHorn != this.input.holdingHorn) {
                    this.syncData();
                }
            } else if (this.isVehicle()) {
                this.despawnCountdown = 0;
            } else if (this.despawnTime > 0) {
                this.despawnCountdown++;

                if (this.despawnCountdown >= this.despawnTime) {
                    this.destroyAutomobile(false, RemovalReason.DISCARDED);
                }
            }
        } else {
            clientTime++;

            lastSusBounceTimer = suspensionBounceTimer;
            if (suspensionBounceTimer > 0) {
                suspensionBounceTimer--;
            }

            if (Math.abs(this.hSpeed) < 0.05 && !this.burningOut && this.getControllingPassenger() instanceof Player) {
                this.standStillTime = AUtils.shift(this.standStillTime, 0.05f, 1f);
            } else {
                this.standStillTime = AUtils.shift(this.standStillTime, 0.15f, -1.3f);
            }

            this.clientSyncTicks--;
            if (this.clientSyncTicks <= 0) {
                this.clientSyncTicks = CLIENT_SYNC_INTERVAL;

                ClientPackets.sendServerboundAutomobileSyncPacket(this);
            }

            updateCullingBox();
        }

        displacementTick(first || (this.position().subtract(prevPos).length() > 0 || this.getYRot() != this.yRotO));
    }

    public void positionTrackingTick() {
        if (this.isControlledByLocalInstance()) {
            this.lerpTicks = 0;
            syncPacketPositionCodec(getX(), getY(), getZ());
        } else if (lerpTicks > 0) {
            this.setPos(
                    this.getX() + ((this.trackedX - this.getX()) / (double)this.lerpTicks),
                    this.getY() + ((this.trackedY - this.getY()) / (double)this.lerpTicks),
                    this.getZ() + ((this.trackedZ - this.getZ()) / (double)this.lerpTicks)
            );
            this.setYRot(this.getYRot() + (Mth.wrapDegrees(this.trackedYaw - this.getYRot()) / (float)this.lerpTicks));

            this.lerpTicks--;
        }
    }

    public void markDirty() {
        dirty = true;
    }

    private void syncData() {
        forPlayersTrackingMe(true, player -> CommonPackets.sendClientboundAutomobileSyncPacket(this, player));
    }

    private void syncAttachments() {
        forPlayersTrackingMe(false, player -> CommonPackets.sendSyncAutomobileAttachmentsPacket(this, player));
    }

    /**
     * Предмет-заготовка для творческого копирования по средней кнопке.
     *
     * <p>Состояние сюда намеренно не кладётся, хотя {@link #toData()} рядом его несёт. Средняя
     * кнопка в творческом режиме — это <b>копия</b>, а не сама машина: оригинал остаётся стоять.
     * Положи в копию номер — и в мире окажутся две машины с одним номером, а поиск по номеру
     * начнёт находить произвольную из них.</p>
     */
    public ItemStack asPrefabItem() {
        return AutomobileData.of(this.getFrameKey(), this.getWheelKey(), this.getEngineKey()).asStack();
    }

    public void updateEngineSpeed(float speed) {
         if (!this.isControlledByLocalInstance()) {
             return;
         }

         this.engineSpeed = speed;
    }

    public void updateBoostSpeed(float speed) {
        if (!this.isControlledByLocalInstance()) {
            return;
        }

        this.boostSpeed = speed;
    }

    public void movementTick() {
        // Handles boosting
        lastBoostSpeed = boostSpeed;
        if (boostTimer > 0) {
            boostTimer--;
            this.updateBoostSpeed(Math.min(boostPower, boostSpeed + 0.09f));
            if (engineSpeed < stats.getComfortableSpeed()) {
                engineSpeed += 0.012f;
            }
            markDirty();

            if (boostTimer == 0) {
                controllerAction(c -> c.updateBoostingRumbleState(false, 0));
            }
        } else {
            this.updateBoostSpeed(AUtils.zero(boostSpeed, 0.09f));
        }

        // Get block below's friction
        var blockBelow = new BlockPos((int) getX(), (int) (getY() - 0.05), (int) getZ());
        this.grip = 1 - ((Mth.clamp((level().getBlockState(blockBelow).getBlock().getFriction() - 0.6f) / 0.4f, 0, 1) * (1 - stats.getGrip() * 0.8f)));
        this.grip *= this.grip;

        // Bounce on gel
        if (this.automobileOnGround && this.jumpCooldown <= 0 && level().getBlockState(this.blockPosition()).getBlock() instanceof LaunchGelBlock) {
            this.setSpeed(Math.max(this.getHSpeed(), 0.1f), Math.max(this.getVSpeed(), 0.9f));
            this.jumpCooldown = 5;
            this.automobileOnGround = false;
        }

        // Track the last position of the automobile
        this.lastMeasuredPos = position();

        // cumulative will be modified by the following code and then the automobile will be moved by it
        // Currently initialized with the value of addedVelocity (which is a general velocity vector applied to the automobile, i.e. for when it bumps into a wall and is pushed back)
        var cumulative = addedVelocity;

        // Reduce gravity underwater
        cumulative = cumulative.add(0, (vSpeed * (isUnderWater() ? 0.15f : 1)), 0);

        // This is the general direction the automobile will move, which is slightly offset to the side when drifting
        this.speedDirection = getYRot() - (drifting ? Math.min(turboCharge * 6, 43 + (-steering * 12)) * driftDir : -steering * 12); //MathHelper.lerp(grip, getYaw(), getYaw() - (drifting ? Math.min(turboCharge * 6, 43 + (-steering * 12)) * driftDir : -steering * 12));

        // Топливо списывается здесь, до превращения газа в ускорение: иначе на последних каплях
        // машина успевала бы разогнаться на баке, которого в этом же тике уже нет. Вызов стоит
        // отдельной строкой, а не внутри условия ниже: на холостом ходу топливо тратится тоже, и
        // «&&» с ненажатым газом до него бы попросту не дошёл.
        boolean fueled = FuelTank.tick(this);

        // На сухом баке машина докатывается по инерции, как если бы водитель отпустил газ, —
        // поэтому дальше по методу вместо input.accelerating идёт accelerating. Разбитая машина
        // ведёт себя ровно так же: заглохший двигатель не отличается от сухого бака ничем, кроме
        // причины, и разводить два разных способа остановки было бы враньём про физику.
        boolean accelerating = input.accelerating && fueled && !Integrity.stalled(this);

        // Доска под ногами не едет от одного желания: пока её не оттолкнули, газ ей не помогает.
        // Проверка стоит здесь, а не внутри условия разгона, потому что дальше по методу тем же
        // самым «accelerating» решается и накат: доска, которую не толкнули, обязана катиться к
        // остановке, а не стоять как вкопанная.
        if (accelerating && !Chassis.mayAccelerate(this)) {
            accelerating = false;
        }

        // Толчок ногой — разовый разгон, а не постоянная тяга: он поднимает скорость до своей
        // невеликой величины и на этом кончается, сколько его ни держи.
        float push = Chassis.pushImpulse(this);
        if (push > this.engineSpeed) {
            this.updateEngineSpeed(push);
        }

        // Handle acceleration
        if (accelerating) {
            float speed = Math.max(this.engineSpeed, 0);
            // yeah ...
            double acc =
                    // The following conditions check whether the automobile should NOT receive normal acceleration
                    // It will not receive this acceleration if the automobile is steering or tight-drifting
                    (
                            (this.drifting && AUtils.haveSameSign(this.steering, this.driftDir)) ||
                            (!this.drifting && this.steering != 0 && hSpeed > 0.5)
                    ) ? (this.hSpeed < stats.getComfortableSpeed() ? 0.001 : 0) // This will supply a small amount of acceleration if the automobile is moving slowly only

                    // Otherwise, it will receive acceleration as normal
                    // It will receive this acceleration if the automobile is moving straight or wide-drifting (the latter slightly reduces acceleration)
                    : calculateAcceleration(speed, stats) * (drifting ? 0.86 : 1) * (engineSpeed > stats.getComfortableSpeed() ? 0.25f : 1) * grip;

            // Мускульная надбавка: велосипедист, привставший на педалях, разгоняется заметно
            // бодрее. У машины множитель всегда единица — двигателю спринт водителя безразличен.
            acc *= Chassis.thrustFactor(this);

            this.updateEngineSpeed(this.engineSpeed + (float) acc);
        }

        // Handle braking/reverse
        if (input.braking) {
            this.updateEngineSpeed(Math.max(this.engineSpeed - 0.15f, -0.25f));
        }
        // Handle when the automobile is rolling to a stop
        if (!accelerating && !input.braking) {
            this.updateEngineSpeed(AUtils.zero(this.engineSpeed, 0.025f));
        }

        // Slow the automobile a bit while steering and moving fast
        if (!drifting && steering != 0 && hSpeed > 0.8) {
            this.updateEngineSpeed(engineSpeed - (engineSpeed * 0.00042f));
        }

        if (this.burningOut()) {
            this.updateEngineSpeed(engineSpeed - (engineSpeed * 0.5f));
        }

        // Allows for the sticky slope effect to continue for a tick after not being on a slope
        // This prevents the automobile from randomly jumping if it's moving down a slope quickly
        var below = new BlockPos((int) getX(), (int) (getY() - 0.51), (int) getZ());
        var state = level().getBlockState(below);
        if (state.is(Automobility.STICKY_SLOPES)) {
            slopeStickingTimer = 1;
        } else {
            slopeStickingTimer = Math.max(0, slopeStickingTimer--);
        }

        boolean wasOffRoad = this.offRoad && this.hSpeed > 0.01;

        // Handle being in off-road
        if (boostSpeed < 0.4f && level().getBlockState(blockPosition()).getBlock() instanceof OffRoadBlock block) {
            int layers = level().getBlockState(blockPosition()).getValue(OffRoadBlock.LAYERS);
            float cap = stats.getComfortableSpeed() * (1 - ((float)layers / 3.5f));
            this.updateEngineSpeed(Math.min(cap, engineSpeed));
            this.debrisColor = block.color;
            this.offRoad = true;
        } else this.offRoad = false;

        if ((this.offRoad && this.hSpeed > 0.01) != wasOffRoad) {
            controllerAction(c -> c.updateOffRoadRumbleState(this.offRoad));
        }

        // Set the horizontal speed
        if (!burningOut()) hSpeed = engineSpeed + boostSpeed;

        // Sticking to sticky slopes
        double lowestPrevYDisp = 0;
        for (double d : prevYDisplacements) {
            lowestPrevYDisp = Math.min(d, lowestPrevYDisp);
        }
        if (slopeStickingTimer > 0 && automobileOnGround && lowestPrevYDisp <= 0) {
            double cumulHSpeed = Math.sqrt((cumulative.x * cumulative.x) + (cumulative.z * cumulative.z));
            cumulative = cumulative.add(0, -(0.25 + cumulHSpeed), 0);
        }


        float angle = (float) Math.toRadians(-speedDirection);
        if (this.burningOut()) {
            if (Math.abs(hSpeed) > 0.02) {
                this.addedVelocity = new Vec3(Math.sin(angle) * hSpeed, 0, Math.cos(angle) * hSpeed);
                this.hSpeed = 0;
                cumulative = cumulative.add(addedVelocity);
            }
        } else {
            // Apply the horizontal speed to the cumulative movement
            cumulative = cumulative.add(Math.sin(angle) * hSpeed, 0, Math.cos(angle) * hSpeed);
        }

        cumulative = cumulative.scale(this.grip).add(this.lastVelocity.scale(1 - this.grip));
        if (cumulative.length() < 0.001) {
            cumulative = Vec3.ZERO;
        }

        // Turn the wheels
        float wheelCircumference = (float)(2 * (getWheels().model().radius() / 16) * Math.PI);
        if (hSpeed > 0) markDirty();
        wheelAngle += 300 * (hSpeed / wheelCircumference) + (hSpeed > 0 ? ((1 - grip) * 15) : 0); // made it a bit slower intentionally, also make it spin more when on slippery surface

        // Set the automobile's velocity
        if (this.isControlledByLocalInstance()) {
            this.setDeltaMovement(cumulative);
        }
        this.markHurt();
        this.hasImpulse = true;

        lastVelocity = cumulative;

        // Damage and launch entities that are hit by a moving automobile
        if (Math.abs(hSpeed) > 0.2) {
            runOverEntities(cumulative);
        }
    }

    public void runOverEntities(Vec3 velocity) {
        var entitiesToHit = new HashSet<LivingEntity>();
        var velAdd = velocity.add(0, 0.1, 0).scale(3);

        for (var box : this.hitboxes) {
            var bbox = box.getBoundingBox().move(velocity.scale(0.5));
            for (var entity : level().getEntities(EntityTypeTest.forClass(Entity.class), bbox, entity -> entity != this && entity.getVehicle() != this)) {
                if (!entity.isInvulnerable() && !entity.isSpectator()) {
                    if (entity instanceof LivingEntity living && entity.getVehicle() != this) {
                        entitiesToHit.add(living);
                    }
                }
            }
        }

        entitiesToHit.forEach(e -> {
            AutomobilityEntities.automobileDamageSource(level()).ifPresent(dmg -> e.hurt(dmg, hSpeed * 10));
            e.push(velAdd.x, velAdd.y, velAdd.z);
        });
    }

    public void receiveVehicleCollisions() {
        if (this.decorative) {
            return;
        }

        var collisions = new HashMap<AutomobileEntity, IncomingCollision>();

        for (var box : this.hitboxes) {
            var bbox = box.getBoundingBox().inflate(0.15);
            for (var hitbox : level().getEntities(EntityTypeTest.forClass(HitboxEntity.class), bbox, h -> h.automobile() != this)) {
                var auto = hitbox.automobile();
                var intersect = hitbox.getBoundingBox().inflate(0.15).intersect(bbox);

                var collDepth = new Vec3(intersect.getXsize(), 0, intersect.getZsize());
                if (auto == null || collisions.containsKey(auto) && collisions.get(auto).depth().lengthSqr() > collDepth.lengthSqr()) {
                    continue;
                }

                var momentum = auto.getMeasuredMovement();
                var origin = intersect.getCenter();

                collisions.put(auto, new IncomingCollision(collDepth, momentum, origin, auto.getFrame().weight()));
            }
        }

        hadVehicleCollision = Math.max(0, hadVehicleCollision - 1);
        for (var col : collisions.values()) {
            var meToCollision = col.origin().subtract(this.position()).multiply(1, 0, 1);
            double hitScale = hadVehicleCollision <= 0 ? 0.15 : 0.07;
            hitScale *= (1 + col.inertia() / this.getFrame().weight()) * 0.5;
            this.addedVelocity = this.addedVelocity.add(
                    meToCollision.reverse().normalize().scale(hitScale * (1 + 0.1 * Math.sqrt(col.velocity().length())) * col.depth().lengthSqr())
                            .multiply(1, 0, 1));

            if (hadVehicleCollision <= 0) {
                level().playLocalSound(this.getX(), this.getY(), this.getZ(), AutomobilitySounds.COLLISION.require(), SoundSource.AMBIENT, 0.22f, 0.7f + (0.06f * (this.level().random.nextFloat() - 0.5f)), false);
                this.engineSpeed *= 0.6f;
                hadVehicleCollision = 12;

                // Ударом считается только этот случай, а не каждый тик соприкосновения. Пока две
                // машины трутся боками, отталкивание применяется каждый тик, и удар «случался» бы
                // двадцать раз в секунду. Апстрим уже отделил удар от трения счётчиком
                // hadVehicleCollision — по нему играется звук; отсюда же берётся и событие.
                recordCollision(AutomobilityEvents.CollisionKind.VEHICLE,
                        col.origin(), col.depth(), col.velocity(), col.inertia());
                CrashDamage.onVehicleHit(this, col.velocity(), col.inertia());
            }
        }
    }

    public Vec3 getMeasuredMovement() {
        return position().subtract(lastMeasuredPos);
    }

    public void postMovementTick() {
        float addedVelReduction = 0.1f;
        if (this.burningOut()) {
            addedVelReduction = 0.05f;
        }

        // Reduce the values of addedVelocity incrementally
        double addVelLen = addedVelocity.length();
        if (addVelLen > 0) addedVelocity = addedVelocity.scale(Math.max(0, addVelLen - addedVelReduction) / addVelLen);

        float angle = (float) Math.toRadians(-speedDirection);
        if (touchingWall && hSpeed > 0.1 && addedVelocity.length() <= 0) {
            this.updateEngineSpeed(engineSpeed / 3.6f);
            double knockSpeed = ((-0.2 * hSpeed) - 0.5);
            addedVelocity = addedVelocity.add(Math.sin(angle) * knockSpeed, 0, Math.cos(angle) * knockSpeed);

            level().playLocalSound(this.getX(), this.getY(), this.getZ(), AutomobilitySounds.COLLISION.require(), SoundSource.AMBIENT, 0.76f, 0.65f + (0.06f * (this.level().random.nextFloat() - 0.5f)), true);

            // Глубины проникновения у удара о стену нет: стена нащупывается пробным телом, сдвинутым
            // по ходу движения, а не пересечением хитбоксов.
            //
            // Скорость берётся намеченная (lastVelocity), а не пройденная за тик. Пройденная у
            // упёршейся машины равна нулю — её остановил тот самый блок, о который она ударилась, —
            // и по замеру выходило бы, что на полном ходу в стену въехали со скоростью ноль.
            recordCollision(AutomobilityEvents.CollisionKind.WALL, this.position(), Vec3.ZERO,
                    this.lastVelocity, this.getFrame().weight());
            CrashDamage.onWallHit(this);

            if (isVehicle() && level().isClientSide()) {
                if (getPassengers().stream().anyMatch(p -> p instanceof LocalPlayer)) {
                    controllerAction(c -> c.crashRumble());
                }
            }

        }

        this.touchingWall = false;
        double yDisp = getMeasuredMovement().y();

        // Increment the falling timer
        if (!automobileOnGround && yDisp < 0) {
            fallTicks += 1;
        } else {
            // Приземление ловится здесь, до обнуления счётчика, и до того, как ниже по методу
            // гравитация перепишет vSpeed: сейчас это ещё скорость падения, а через десяток строк
            // будет уже скорость следующего тика.
            CrashDamage.onLanding(this, fallTicks, vSpeed);
            fallTicks = 0;
        }

        // Handle launching off slopes
        double highestPrevYDisp = 0;
        for (double d : prevYDisplacements) {
            highestPrevYDisp = Math.max(d, highestPrevYDisp);
        }
        if (wasOnGround && !automobileOnGround && !isFloorDirectlyBelow) {
            vSpeed = (float)Mth.clamp(highestPrevYDisp, 0, hSpeed * 0.6f);
        }

        // Handles gravity
        vSpeed = Math.max(vSpeed - 0.08f, !automobileOnGround ? TERMINAL_VELOCITY : -0.01f);

        // Store previous y displacement to use when launching off slopes
        prevYDisplacements.push(yDisp);
        if (prevYDisplacements.size() > 2) {
            prevYDisplacements.removeLast();
        }

        float newAngularSpeed = this.angularSpeed;
        if (this.burningOut()) {
            float speed = (float) this.addedVelocity.length();
            float acc = (1.7f / (1 + this.getFrame().weight())) + (4 * speed);
            float lim = 9 + (4 * speed);
            if (this.steering != 0) {
                newAngularSpeed = Mth.clamp(newAngularSpeed + (acc * this.steering), -lim, lim);
            } else {
                newAngularSpeed = AUtils.shift(newAngularSpeed, acc * 0.5f, 0);
            }
        } else if (hSpeed != 0) {
            float traction = (1 / (1 + (4 * this.hSpeed))) + (0.3f * this.stats.getGrip());
            newAngularSpeed = AUtils.shift(newAngularSpeed, 6 * traction,
                    (drifting ? (((this.steering + (driftDir)) * driftDir * 2.5f + 1.5f) * driftDir) * (((1 - stats.getGrip()) + 2) / 2.5f) : this.steering * ((4f * Math.min(hSpeed, 1)) + (hSpeed > 0 ? 2 : -3.5f))) * ((stats.getHandling() + 1) / 2));
        } else {
            newAngularSpeed = AUtils.shift(newAngularSpeed, 3, 0);
        }

        this.angularSpeed = (newAngularSpeed * this.grip) + (this.angularSpeed * (1 - this.grip));
        if (Math.abs(this.angularSpeed) < 0.00003) {
            this.angularSpeed = 0;
        }

        float yawInc = angularSpeed;
        if (hSpeed == 0 && !this.burningOut()) {
            yawInc = 0;
        }

        // Turns the automobile
        if (this.isControlledByLocalInstance()) {
            this.setYRot(getYRot() + yawInc);

            var first = this.getFirstPassenger();
            if (first != null && this.isDriving(first)) {
                if (inLockedViewMode()) {
                    whenRotatedSmooth(first);
                } else {
                    whenRotated(yawInc, first);
                }
            }
        }

        this.measuredAngVel = yawInc;
        if (this.automobileOnGround()) {
            this.smoothAngVel = Mth.lerp(0.34f, this.smoothAngVel, this.measuredAngVel);
        }
    }

    public void whenRotated(float dYaw, Entity e) {
        e.setYRot(Mth.wrapDegrees(e.getYRot() + dYaw));
        e.setYBodyRot(Mth.wrapDegrees(e.getYRot() + dYaw));
    }

    private void whenRotatedSmooth(Entity passenger) {
        double lockStrength = 0.36;

        if (this.drifting) {
            lockStrength = 0.16;
        } else if (this.burningOut()) {
            lockStrength = 0.43;
        }

        var selfDir = new Vec3(0, 0, 1).yRot((float) Math.toRadians(180 - this.getYRot()));
        var playerDir = new Vec3(0, 0, 1).yRot((float) Math.toRadians(180 - passenger.getYRot()));
        var newDir = playerDir.add(selfDir.scale(lockStrength));

        float rot = 180 - (float) Math.toDegrees(Math.atan2(newDir.x, newDir.z));
        passenger.setYRot(rot);
        passenger.setYBodyRot(rot);
    }

    @Override
    public void move(MoverType movementType, Vec3 movement) {
        if (movementType == MoverType.PLAYER) {
            this.setPos(this.position().add(movement));
            return;
        }

        super.move(movementType, movement);
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float damageMultiplier, DamageSource damageSource) {
        return false; // Riders shouldn't take fall damage
    }

    public boolean isOneOfMyHitboxes(Entity e) {
        return e instanceof HitboxEntity hitbox && hitbox.automobile() == this;
    }

    public void accumulateCollisionAreas(Collection<CollisionArea> areas) {
        this.level().getEntitiesOfClass(Entity.class, this.getBoundingBox().inflate(3, 3, 3),
                        e -> e != this &&
                                e.getVehicle() != this &&
                                !(e instanceof AutomobileEntity) &&
                                !this.isOneOfMyHitboxes(e))
                .forEach(e -> areas.add(CollisionArea.entity(e)));
    }

    public void displacementTick(boolean tick) {
        if (this.level().isClientSide()) {
            this.displacement.preTick();

            if (tick) {
                this.displacement.otherColliders.clear();
                this.accumulateCollisionAreas(this.displacement.otherColliders);

                this.displacement.tick(this.level(), this, this.position(), this.getYRot(), this.maxUpStep());
            }

            if (level().getBlockState(this.blockPosition()).getBlock() instanceof AutomobileAssemblerBlock) {
                this.displacement.lastVertical = this.displacement.verticalTarget = (this.getY() - this.getWheels().model().radius() / 16);
            }

            this.displacement.postTick();
        } else {
            this.displacement.lastVertical = this.displacement.currVertical = this.displacement.verticalTarget = this.getY();
        }
    }

    public Displacement getDisplacement() {
        return this.displacement;
    }

    public void collisionStateTick() {
        wasOnGround = automobileOnGround;
        automobileOnGround = false;
        isFloorDirectlyBelow = false;
        var b = getBoundingBox();
        var groundBox = new AABB(b.minX, b.minY - 0.04, b.minZ, b.maxX, b.minY, b.maxZ);
        var wid = (b.getXsize() + b.getZsize()) * 0.5f;
        var floorBox = new AABB(b.minX + (wid * 0.94), b.minY - 0.05, b.minZ + (wid * 0.94), b.maxX - (wid * 0.94), b.minY, b.maxZ - (wid * 0.94));
        var wallBox = b.deflate(0.05).move(this.lastVelocity.normalize().scale(0.12));
        var start = new BlockPos((int) Math.floor(b.minX - 0.1), (int) Math.floor(b.minY - 0.2), (int) Math.floor(b.minZ - 0.1));
        var end = new BlockPos((int) Math.floor(b.maxX + 0.1), (int) Math.floor(b.maxY + 0.2 + this.maxUpStep()), (int) Math.floor(b.maxZ + 0.1));
        var groundCuboid = Shapes.create(groundBox);
        var floorCuboid = Shapes.create(floorBox);
        var wallCuboid = Shapes.create(wallBox);
        var stepWallCuboid = wallCuboid.move(0, this.maxUpStep() - 0.05, 0);
        boolean wallHit = false;
        boolean stepWallHit = false;
        var shapeCtx = CollisionContext.of(this);
        if (this.level().hasChunksAt(start, end)) {
            var pos = new BlockPos.MutableBlockPos();
            for(int x = start.getX(); x <= end.getX(); ++x) {
                for(int y = start.getY(); y <= end.getY(); ++y) {
                    for(int z = start.getZ(); z <= end.getZ(); ++z) {
                        pos.set(x, y, z);
                        var state = this.level().getBlockState(pos);
                        var blockShape = state.getCollisionShape(this.level(), pos, shapeCtx).move(pos.getX(), pos.getY(), pos.getZ());
                        this.automobileOnGround |= Shapes.joinIsNotEmpty(blockShape, groundCuboid, BooleanOp.AND);
                        this.isFloorDirectlyBelow |= Shapes.joinIsNotEmpty(blockShape, floorCuboid, BooleanOp.AND);
                        wallHit |= Shapes.joinIsNotEmpty(blockShape, wallCuboid, BooleanOp.AND);
                        stepWallHit |= Shapes.joinIsNotEmpty(blockShape, stepWallCuboid, BooleanOp.AND);
                    }
                }
            }
        }
        this.touchingWall = (wallHit && stepWallHit);
        this.touchedWallThisTick = this.touchingWall;

        var otherColliders = new HashSet<CollisionArea>();
        this.accumulateCollisionAreas(otherColliders);
        this.automobileOnGround |= otherColliders.stream().anyMatch(col -> col.boxIntersects(groundBox));
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int interpolationSteps, boolean interpolate) {
        this.trackedX = x;
        this.trackedY = y;
        this.trackedZ = z;
        this.trackedYaw = yaw;
        this.lerpTicks = this.getType().updateInterval() + 1;
    }

    private float calculateAcceleration(float speed, AutomobileStats stats) {
        // A somewhat over-engineered function to accelerate the automobile, since I didn't want to add a hard speed cap
        return (1 / ((300 * speed) + (18.5f - (stats.getAcceleration() * 5.3f)))) * (0.9f * ((stats.getAcceleration() + 1) / 2));
    }

    public float getHandling() {
        return stats.getHandling();
    }

    public void provideClientInput(boolean fwd, boolean back, boolean left, boolean right, boolean space, boolean ctrl) {
        // Receives inputs client-side and sends them to the server
        if (this.input.setDigitalInputs(fwd, back, left, right, space, ctrl)) {
            ClientPackets.sendServerboundAutomobileSyncPacket(this);
        }
    }

    public void boost(float power, int time) {
        if (power > boostPower || time > boostTimer) {
            boostTimer = time;
            boostPower = power;
        }
        if (this.isControlledByLocalInstance()) {
            this.updateEngineSpeed(Math.max(this.engineSpeed, this.stats.getComfortableSpeed() * 0.5f));
        }

        controllerAction(c -> c.updateBoostingRumbleState(true, power));
    }

    private void steeringTick() {
        // Adjust the steering based on the left/right inputs
        this.lastSteering = steering;
        this.steering = AUtils.shift(this.steering, 0.42f, this.input.steering);
    }

    private void consumeTurboCharge() {
        if (turboCharge > LARGE_TURBO_TIME) {
            boost(0.38f, 38);
        } else if (turboCharge > MEDIUM_TURBO_TIME) {
            boost(0.3f, 21);
        } else if (turboCharge > SMALL_TURBO_TIME) {
            boost(0.23f, 9);
        }
        turboCharge = 0;
    }

    private void driftingTick() {
        int prevTurboCharge = turboCharge;

        // Handles starting a drift
        if (!prevHoldDrift && input.holdingDrift) {
            // Занос спрашивается у шасси, а не у числа колёс: это игровой трюк с зарядом турбо, и
            // велосипеду он не идёт. Вторая ветка условия — раскладывание навесного — остаётся
            // доступной любой технике: прицеп кладут стоя, а не в заносе.
            if (Chassis.drifts(this) && steering != 0 && !drifting && hSpeed > 0.4f && automobileOnGround) {
                setDrifting(true);
                controllerAction(AutomobileController::driftChargeRumble);
                driftDir = steering > 0 ? 1 : -1;
                // Reduce speed when a drift starts, based on how long the last drift was for
                // This allows you to do a series of short drifts without tanking all your speed, while still reducing your speed when you begin the drift(s)
                this.updateEngineSpeed(engineSpeed - (0.028f * engineSpeed));
            } else if (jump()) {
                // Прыжок съел нажатие: раскладывать прицеп тем же пробелом уже не будем.
            } else if (steering == 0 && !this.level().isClientSide() && this.getRearAttachment() instanceof DeployableRearAttachment att) {
                att.deploy();
            }
        }

        // Handles drifting effects, ending a drift, and the drift timer (for drift turbos)
        if (drifting) {
            if (this.automobileOnGround()) createDriftParticles();
            // Ending a drift successfully, giving you a turbo boost
            if (prevHoldDrift && !input.holdingDrift) {
                setDrifting(false);
                controllerAction(c -> c.updateMaxChargeRumbleState(false));
                consumeTurboCharge();
            // Ending a drift unsuccessfully, not giving you a boost
            } else if (hSpeed < 0.33f) {
                setDrifting(false);
                controllerAction(c -> c.updateMaxChargeRumbleState(false));
                turboCharge = 0;
            }
            if (automobileOnGround) turboCharge += (input.steering * driftDir > 0) ? 2 : 1;
        }

        if (turboCharge == SMALL_TURBO_TIME || turboCharge == MEDIUM_TURBO_TIME || turboCharge == LARGE_TURBO_TIME) {
            controllerAction(AutomobileController::driftChargeRumble);
        }

        if (turboCharge >= LARGE_TURBO_TIME && prevTurboCharge < LARGE_TURBO_TIME) {
            controllerAction(c -> c.updateMaxChargeRumbleState(true));
        } else if (prevTurboCharge >= LARGE_TURBO_TIME && turboCharge < LARGE_TURBO_TIME) {
            controllerAction(c -> c.updateMaxChargeRumbleState(false));
        }

        this.prevHoldDrift = input.holdingDrift;
    }

    /**
     * Подпрыгнуть, если этому шасси положено.
     *
     * <p><b>Почему пробел, а не своя клавиша.</b> Единственный бинд мода уже занят меню водителя, а
     * заводить второй ради техники, которой пробел и так не нужен, — это отбирать клавишу у игрока
     * за то, чего он не просил. Занос и прыжок взаимоисключающи по профилю: заносит машина, прыгает
     * мускульная техника, и ни одна не умеет обоих сразу. Разделять две клавиши, из которых на
     * каждой машине работает ровно одна, незачем.</p>
     *
     * <p>Развилка стоит <b>перед</b> раскладыванием прицепа нарочно. Прицеп раскладывают стоя и
     * изредка, прыгают на ходу и постоянно; поменять их местами значило бы, что велосипед с
     * прицепом на прямой дороге вместо прыжка каждый раз роняет груз. Машин это не касается вовсе:
     * у них сила прыжка нулевая, и ветка их пропускает насквозь.</p>
     *
     * <p>Скорость берётся по максимуму с нынешней, а не складывается: подпрыгнуть с трамплина
     * второй раз в воздухе нельзя (мешает {@code automobileOnGround}), но отскок от гель-блока и
     * прыжок в один тик сложились бы в вылет вдвое выше любого из них.</p>
     *
     * @return было ли нажатие израсходовано на прыжок
     */
    private boolean jump() {
        float strength = Chassis.jumpStrength(this);

        if (strength <= 0 || !this.automobileOnGround || this.jumpCooldown > 0) {
            return false;
        }

        this.setSpeed(this.hSpeed, Math.max(this.vSpeed, strength));
        this.jumpCooldown = JUMP_COOLDOWN;
        this.automobileOnGround = false;

        return true;
    }

    private void endBurnout() {
        setBurningOut(false);
        this.updateEngineSpeed(0);
    }

    private void burnoutTick() {
        if (this.burningOut()) {
            if (this.automobileOnGround()) {
                if (this.addedVelocity.length() > 0.05 || Math.abs(this.angularSpeed) > 0.05) {
                    createDriftParticles();
                }
                if (hSpeed < 0.08 && turboCharge <= SMALL_TURBO_TIME) turboCharge += 1;
            }
            if (!input.braking) {
                endBurnout();
                consumeTurboCharge();
            } else if (!input.accelerating) {
                endBurnout();
                this.turboCharge = 0;
            }
            this.wheelAngle += 20;
        // Пробуксовка — из той же семьи, что и занос, и запрещается тем же полем профиля: буксующий
        // на месте велосипед с дымом из-под колеса выглядел бы поломкой мода, а не трюком.
        } else if (Chassis.drifts(this) && (input.accelerating || hSpeed > 0.05) && input.braking) {
            setBurningOut(true);
            this.turboCharge = 0;
        }
    }

    public void createDriftParticles() {
        for (var wheel : this.getFrame().model().wheelBase().wheels()) {
            if (wheel.end() == WheelBase.WheelEnd.BACK) {
                var pos = new Vector3d(wheel.right() + ((wheel.right() > 0 ? 1 : -1) * this.getWheels().model().width() * wheel.scale()), 0, wheel.forward())
                        .mul(0.0625);

                this.localPosToWorldSpace(pos);
                pos.add(0, 0.4, 0);

                level().addParticle(AutomobilityParticles.DRIFT_SMOKE.require(), pos.x(), pos.y(), pos.z(), 0, 0, 0);
            }
        }
    }

    private static boolean inLockedViewMode() {
        return Platform.get().controller().inControllerMode();
    }

    @Override
    public float getAutomobileYaw(float tickDelta) {
        return getViewYRot(tickDelta);
    }

    @Override
    public float getRearAttachmentYaw(float tickDelta) {
        return this.rearAttachment.yaw(tickDelta);
    }

    /**
     * Кто ведёт. К условиям апстрима добавилось одно: сидеть надо на водительском месте.
     *
     * <p>Раньше вопрос «кто ведёт» и вопрос «кто сел первым» были одним и тем же вопросом, потому
     * что места выбирать было нельзя. Теперь машина может ехать без водителя вовсе — с полным
     * салоном пассажиров и пустым водительским местом, — и {@code null} здесь означает именно это,
     * а не «в машине никого».</p>
     */
    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        final var firstPassenger = getFirstPassenger();

        boolean canDrive = true;
        var fAtt = getFrontAttachment();
        if (fAtt != null) {
            canDrive = fAtt.canDrive(firstPassenger);
        }

        if (firstPassenger instanceof LivingEntity living && canDrive && this.inDriverSeat(living)) {
            return living;
        } else {
            return null;
        }
    }

    /**
     * Второй, последний рубеж замка.
     *
     * <p>Отказ игроку выдаётся раньше, в {@link #handleInteraction}, вместе с внятным сообщением —
     * здесь его выдать некуда. Но щелчок по машине не единственный способ в неё сесть: есть
     * {@code /ride}, есть чужие моды, есть посадка мобов. Поэтому проверка стоит и здесь, у самого
     * {@code startRiding}, и именно она — та, которую нельзя обойти.</p>
     */
    @Override
    protected boolean canAddPassenger(Entity passenger) {
        if (!this.hasSpaceForPassengers()) {
            return false;
        }

        // Требования зависят от места: на водительское — с ключом, на пассажирское достаточно, чтобы
        // машина была отперта. Место спрашивается у Seats.plan, а не выводится из «список пуст»:
        // с выбором места первый севший вовсе не обязан оказаться за рулём, и старое условие
        // требовало бы ключ от того, кто попросился на заднее сиденье пустого автобуса.
        return Seats.mayTake(this, passenger, Seats.plan(this, passenger));
    }

    @Override
    protected void addPassenger(Entity passenger) {
        if (passenger.getVehicle() != this) {
            super.addPassenger(passenger);
        } else {
            // Место выбирается до вставки в список, потому что от него зависит и порядок: занявший
            // водительское место обязан оказаться первым. Замок при этом спрашивает Seats.mayTake —
            // то же условие, что и раньше стояло здесь: подсесть пассажиром в отпертую машину и
            // подвинуть с руля моба без ключа по-прежнему нельзя.
            //
            // На клиенте место не выбирается вовсе: раскладку он получает синхронизацией, а порядок
            // пассажиров — ClientboundSetPassengersPacket, и вмешиваться в них значило бы спорить с
            // сервером о том, что он уже решил.
            int seat = this.level().isClientSide() ? Seats.NONE : Seats.assign(this, passenger);

            if (this.passengers.isEmpty()) {
                this.passengers = ImmutableList.of(passenger);
            } else {
                var newPassengerList = Lists.newArrayList(this.passengers);
                if (seat == Seats.DRIVER) {
                    newPassengerList.add(0, passenger);
                } else {
                    newPassengerList.add(passenger);
                }

                this.passengers = ImmutableList.copyOf(newPassengerList);
            }

            this.gameEvent(GameEvent.ENTITY_MOUNT, passenger);
        }
    }

    /**
     * Ссаженный пассажир освобождает место.
     *
     * <p>Только на сервере: на клиенте {@code ClientboundSetPassengersPacket} ссаживает всех
     * пассажиров разом и сажает заново, и уборка здесь стёрла бы присланную раскладку целиком.</p>
     */
    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);

        if (!this.level().isClientSide()) {
            this.clearSeat(passenger);
        }
    }

    /**
     * Багажник запертой машины не открывается: иначе замок защищал бы сиденья, но не груз, и
     * запирать машину, оставляя в ней сундук, было бы бессмысленно.
     *
     * <p>Проверка стоит здесь, а не в одной ветке {@code handleInteraction}, потому что в багажник
     * ведут три двери: щелчок с приседанием снаружи, клавиша инвентаря изнутри
     * ({@code ServerGamePacketListenerImplMixin}) и клиентская догадка о том, чей это инвентарь
     * ({@code MultiPlayerGameModeMixin}).</p>
     */
    @Override
    public boolean hasInventory(@Nullable Player player) {
        return VehicleLock.mayOpenTrunk(this, player) && this.getRearAttachment().hasMenu(player);
    }

    @Override
    public void openInventory(Player player) {
        var factory = this.getRearAttachment().createMenu(new AutomobileContainerLevelAccess(this));
        if (factory != null) {
            player.openMenu(factory);
        }
    }

    public float getStandStillTime() {
        return this.standStillTime;
    }

    public void playHitSound(Vec3 pos) {
        level().gameEvent(this, GameEvent.ENTITY_DAMAGE, pos);
        level().playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.COPPER_BREAK, SoundSource.AMBIENT, 1, 0.9f + (this.level().random.nextFloat() * 0.2f));
    }

    private void dropParts(Vec3 pos) {
        if (!this.getFrame().isEmpty()) {
            level().addFreshEntity(new ItemEntity(level(), pos.x, pos.y, pos.z,
                    AutomobilityItems.AUTOMOBILE_FRAME.require().createStack(this.entityData.get(FRAME_TYPE))));
        }
        if (!this.getEngine().isEmpty()) {
            level().addFreshEntity(new ItemEntity(level(), pos.x, pos.y, pos.z,
                    AutomobilityItems.AUTOMOBILE_ENGINE.require().createStack(this.entityData.get(ENGINE_TYPE))));
        }

        int wheelCount = this.getFrame().model().wheelBase().wheelCount();
        if (!this.getWheels().isEmpty() && wheelCount > 0) {
            var wheelStack = AutomobilityItems.AUTOMOBILE_WHEEL.require().createStack(this.entityData.get(WHEEL_TYPE));
            wheelStack.setCount(wheelCount);
            level().addFreshEntity(new ItemEntity(level(), pos.x, pos.y, pos.z, wheelStack));
        }
    }

    /**
     * Снимает заднее навесное, при {@code drop} роняя его предметом.
     *
     * <p>Груз внутри высыпается по тому же условию, что и само навесное. До этой правки он
     * высыпался всегда, и у машины, чьё разрушение забрал себе слушатель, содержимое сундука
     * оказывалось разом и на земле, и в снимке состояния — то есть удваивалось. Обратная сторона
     * решения: в творческом режиме, где детали не роняются, груз теперь пропадает вместе с ними.
     * Это принято сознательно — «творческий лом ничего не роняет» должно значить одно и то же для
     * рамы и для сундука, а сам груз в снимке состояния всё равно записан.</p>
     */
    public void destroyRearAttachment(boolean drop) {
        if (drop) {
            var dropPos = this.rearAttachment.pos();
            level().addFreshEntity(new ItemEntity(level(), dropPos.x, dropPos.y, dropPos.z,
                    AutomobilityItems.REAR_ATTACHMENT.require().createStack(this.getRearAttachmentType())));
        }

        this.spillCargoOnRemoval = drop;
        try {
            this.setRearAttachment(RearAttachmentType.EMPTY);
        } finally {
            // Флаг возвращается всегда: он читается ещё и при загрузке машины из сохранения, где
            // старое навесное сменяется прочитанным, и оставленная там ложь однажды съела бы
            // сундук у машины, которую никто не разбивал.
            this.spillCargoOnRemoval = true;
        }
    }

    public void destroyFrontAttachment(boolean drop) {
        if (drop) {
            var dropPos = this.frontAttachment.pos();
            level().addFreshEntity(new ItemEntity(level(), dropPos.x, dropPos.y, dropPos.z,
                    AutomobilityItems.FRONT_ATTACHMENT.require().createStack(this.getFrontAttachmentType())));
        }
        this.setFrontAttachment(FrontAttachmentType.EMPTY);
    }

    public void destroyAutomobile(boolean drop, RemovalReason reason) {
        this.destroyAutomobile(drop, reason, AutomobilityEvents.Cause.CROWBAR);
    }

    /**
     * Уничтожает машину, дав сначала высказаться слушателям.
     *
     * <p>Слушатель может отменить дроп деталей — так ролевой сервер забирает разбитую машину себе,
     * чтобы возродить её на парковке, а не оставить игроку комплект запчастей вдобавок к целой
     * машине. Спрашиваем только на сервере: на клиенте эта же машина уничтожается своим порядком,
     * и второй опрос слушателей дал бы им ложное второе срабатывание.</p>
     */
    public void destroyAutomobile(boolean drop, RemovalReason reason, AutomobilityEvents.Cause cause) {
        if (!this.level().isClientSide()) {
            drop = AutomobilityEvents.fireBeforeDestroy(new AutomobilityEvents.DestroyContext(
                    this, this.getPlate(), this.toData(), this.position(), cause, drop));
        }

        if (!this.rearAttachment.type.isEmpty()) {
            this.destroyRearAttachment(drop);
        }
        if (!this.frontAttachment.type.isEmpty()) {
            this.destroyFrontAttachment(drop);
        }
        if (drop) {
            this.dropParts(this.position().add(0, 0.3, 0));
        }
        this.remove(reason);
    }

    /**
     * Снимок машины, достаточный, чтобы собрать её заново: состав частей плюс состояние.
     * Именно это уезжает слушателям разрушения и кладётся в предмет.
     */
    public AutomobileData toData() {
        return new AutomobileData(
                Optional.empty(),
                this.entityData.get(FRAME_TYPE),
                this.entityData.get(WHEEL_TYPE),
                this.entityData.get(ENGINE_TYPE),
                Optional.of(new VehicleState(this.getPlate(), Optional.of(this.getFuel()),
                        Optional.ofNullable(this.getKeyId()).map(UUID::toString),
                        Optional.of(this.isLocked()), Optional.of(this.getIntegrity()),
                        collectCargo(), Optional.of(this.getRadioStation()),
                        Optional.of(this.getRadioUrl()), Optional.of(this.getRadioVolume())))
        );
    }

    /**
     * Снимок груза из навесного — сундука, бочки, знамени на держателе.
     *
     * <p>Нужен затем, чтобы разрушение можно было отменить целиком, вместе с грузом: слушатель,
     * забирающий машину себе, получает её содержимое здесь, а не собирает потом с земли. Пустые
     * ячейки отброшены — восстанавливать раскладку по номерам всё равно некуда, навесное у
     * возрождённой машины может оказаться другим.</p>
     *
     * <p>Пусто, если груза нет вовсе: у машины без навесного и у машины с плугом. Отсутствие поля
     * и пустой список — разные вещи, и путать их нельзя: второе значит «багажник был и был пуст».</p>
     */
    private Optional<List<ItemStack>> collectCargo() {
        var cargo = this.rearAttachment != null ? this.rearAttachment.cargo() : null;
        if (cargo == null) {
            return Optional.empty();
        }

        var items = new ArrayList<ItemStack>();
        for (int slot = 0; slot < cargo.getContainerSize(); slot++) {
            var stack = cargo.getItem(slot);
            if (!stack.isEmpty()) {
                items.add(stack.copy());
            }
        }

        return Optional.of(items);
    }

    public boolean canKickPassengerOut(@Nullable Entity passenger, Player kickerOuter) {
        if (passenger != null) {
            if (passenger instanceof Player) {
                return false;
            }

            var fAtt = getFrontAttachment();
            if (fAtt != null && fAtt.canDrive(passenger)) {
                return kickerOuter.isCreative();
            }

            if (passenger.isInvulnerable()) {
                return !this.canAddPassenger(kickerOuter) && kickerOuter.isCreative();
            }
        }

        return true;
    }

    public InteractionResult handleInteraction(Player player, InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            if (this.hasInventory(player)) {
                if (!level().isClientSide()) {
                    openInventory(player);
                    return InteractionResult.PASS;
                } else {
                    return InteractionResult.SUCCESS;
                }
            }

            // Багажник есть, но заперт. Молчать нельзя: приседание с щелчком провалилось бы дальше,
            // в посадку или в лом, и игрок решил бы, что сундук на машине сломался.
            if (this.getRearAttachment().hasMenu(player)) {
                return refuse(player, "dialog.automobility.lock.trunk");
            }
        }

        var stack = player.getItemInHand(hand);
        boolean vulnerable = !this.isInvulnerable() || player.isCreative();

        // Замок против лома — сознательное расхождение с апстримом; обоснование у VehicleLock.
        // Проверка стоит перед самой веткой лома, потому что в апстриме эта ветка идёт раньше
        // посадки: без правки запертую машину разобрал бы на детали любой прохожий.
        if (vulnerable && stack.is(AutomobilityItems.CROWBAR.require())
                && !VehicleLock.mayDismantle(this, player)) {
            return refuse(player, "dialog.automobility.lock.crowbar");
        }

        if (vulnerable && stack.is(AutomobilityItems.CROWBAR.require())) {
            double playerAngle = Math.toDegrees(Math.atan2(player.getZ() - this.getZ(), player.getX() - this.getX()));
            double angleDiff = Mth.wrapDegrees(this.getYRot() - playerAngle);

            if (angleDiff < 0 && !this.frontAttachment.type.isEmpty()) {
                if (level().isClientSide()) {
                    return InteractionResult.SUCCESS;
                }

                this.destroyFrontAttachment(!player.isCreative());
                this.playHitSound(this.getHeadPos());

                return InteractionResult.PASS;
            } else if (!this.rearAttachment.type.isEmpty()) {
                if (level().isClientSide()) {
                    return InteractionResult.SUCCESS;
                }

                this.destroyRearAttachment(!player.isCreative());
                this.playHitSound(this.rearAttachment.pos());

                return InteractionResult.PASS;
            } else {
                if (level().isClientSide()) {
                    return InteractionResult.SUCCESS;
                }

                this.destroyAutomobile(!player.isCreative(), RemovalReason.KILLED);
                this.playHitSound(this.position());

                return InteractionResult.PASS;
            }
        }

        if (vulnerable && stack.getItem() instanceof AutomobileInteractable interactable) {
            return interactable.interactAutomobile(stack, player, hand, this);
        }

        if (!this.decorative) {
            if (!this.hasSpaceForPassengers()) {
                if (canKickPassengerOut(this.getFirstPassenger(), player)) {
                    if (!level().isClientSide()) {
                        this.getFirstPassenger().stopRiding();
                    }
                    return InteractionResult.sidedSuccess(level().isClientSide);
                }
                return InteractionResult.PASS;
            }

            // Отказ выдаётся до startRiding, а не в canAddPassenger, и это не перестраховка:
            // проверка в canAddPassenger срабатывает только на сервере, а клиент к тому моменту уже
            // ответил на щелчок и ждёт посадки. Здесь обе стороны отвечают одинаково — привязка,
            // замок и раскладка мест синхронизированы, — поэтому клиент вообще не начинает садиться
            // и игрока не дёргает.
            int wanted = Seats.plan(this, player);
            if (!Seats.mayTake(this, player, wanted)) {
                return refuse(player, wanted == Seats.DRIVER
                        ? "dialog.automobility.lock.noKey" : "dialog.automobility.lock.seat");
            }

            // Ткнули в занятое кем-то место. Молча посадить на соседнее нельзя: игрок выбирал, куда
            // сесть, и оказаться не там, куда целился, для него то же самое, что промахнуться.
            // Автоподбор на этот случай не запасной вариант, а подмена ответа.
            //
            // Моб на выбранном месте отказом не считается: его подвинут. Отказывать здесь значило бы
            // отменить вытеснение с руля — свинья, забредшая за руль, запирала бы машину надёжнее
            // замка.
            int requested = this.requestedSeat(player);
            if (requested != Seats.NONE && Seats.exists(this, requested)
                    && !Seats.displaceable(this, player, requested)) {
                this.clearSeatRequest(player);
                return refuse(player, "dialog.automobility.seat.taken");
            }

            if (!level().isClientSide()) {
                player.startRiding(this);
            }
            return InteractionResult.sidedSuccess(level().isClientSide());
        }

        return InteractionResult.PASS;
    }

    /**
     * Отказ игроку: сообщение с сервера, взмах руки на клиенте.
     *
     * <p>{@code CONSUME} на сервере, а не {@code PASS}: {@code PASS} пустил бы щелчок дальше по
     * ванильной цепочке, и в руке с ломом он кончился бы попыткой поставить блок в машину.</p>
     */
    private InteractionResult refuse(Player player, String key) {
        if (this.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        player.displayClientMessage(Component.translatable(key, this.getPlate())
                .withStyle(ChatFormatting.RED), true);
        return InteractionResult.CONSUME;
    }

    public Vec3 fixPassengerRidingOffset(Vec3 offset) {
        return offset.add(0, getWheels().model().radius(), 0).scale(1.0 / 16);
    }

    @Override
    public void positionRider(Entity passenger, Entity.MoveFunction moveFunc) {
        if (getFrame() == null) {
            super.positionRider(passenger, moveFunc);
        }

        // 1.20.1 players report a riding offset of -0.35, but the seat math (shared with the 1.21
        // branch) expects the 0.6 vehicle-attachment height players got in the 1.20.5 rework
        var attPoint = new Vec3(0, passenger instanceof Player ? 0.6 : -passenger.getMyRidingOffset(), 0);
        double attYOffset = passenger.getEyeHeight() - attPoint.y();

        if (this.hasPassenger(passenger)) {
            // Стоячая посадка входит в место подошвами, а не бёдрами. Вычитание ниже опускает седока
            // на высоту точки посадки — тем самым подводя сиденье под таз; стоящему тот же спуск
            // загоняет ноги внутрь настила. Возвращаем ровно столько же вверх, и тогда «место» у
            // стоячего шасси значит буквально то, что видно: пятно, на котором он стоит.
            double standLift = getChassis().standing() ? attPoint.y() : 0;

            // Место берётся из раскладки, а не из позиции в списке пассажиров. Это и есть вся
            // разница между «сел куда посадили» и «сел куда ткнул»: сама геометрия сидений не
            // изменилась и живёт теперь в Seats — оттуда же её берёт подсветка.
            var offset = Seats.localPos(this, this.seatOf(passenger));
            var pos = new Vector3d(offset.x(), offset.y() + attYOffset, offset.z());
            this.localPosToWorldSpace(pos);
            pos.sub(attPoint.x(), attPoint.y() + attYOffset - standLift, attPoint.z());

            moveFunc.accept(passenger, pos.x(), pos.y(), pos.z());

            if (getControllingPassenger() != passenger) whenRotated(this.getYRot() - this.prevYawForRotate, passenger);

            clampRiderLook(passenger);
        }
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        clampRiderLook(passenger);
    }

    /**
     * Не даёт седоку с прибитым корпусом отвести взгляд дальше, чем позволяет шея.
     *
     * <p>Сам разворот корпуса по ходу движения тиковому коду не принадлежит и живёт в отрисовке
     * ({@code LivingEntityRendererMixin}) — здесь остаётся только предел взгляда, и это не деление
     * работы пополам, а разделение по природе. Куда смотрит игрок — величина игровая: она уезжает на
     * сервер, ею целятся и ею же поворачивают машину. Куда развёрнуто туловище — величина чисто
     * внешняя, её никто, кроме модели, не спрашивает.</p>
     *
     * <p>Прибивать корпус тут было ошибкой ровно потому, что поле {@code yBodyRot} за тик пишут
     * трое: {@link #whenRotated} доворачивает его вслед за машиной, ванильный {@code tickHeadTurn}
     * тянет обратно к взгляду, и снимок для межтиковой интерполяции успевает лечь между ними. Три
     * автора одного поля дают дрожь ровно в размер поворота — тем заметнее, чем круче руль.</p>
     *
     * <p>Предел нужен и без разворота корпуса: голова рисуется как разница между её поворотом и
     * поворотом корпуса, так что оглянувшийся назад велосипедист вывернул бы шею на все сто
     * восемьдесят. Число и способ — ванильные, лодка подрезает седока той же силой и по той же
     * причине. Правится и {@code yRotO}: иначе подрезка этого тика разошлась бы с прошлым значением
     * и промежуточные кадры мотали бы голову рывками.</p>
     */
    private void clampRiderLook(Entity passenger) {
        if (!getChassis().lockBodyForward()) {
            return;
        }

        float offBy = Mth.wrapDegrees(passenger.getYRot() - this.getYRot());
        float allowed = Mth.clamp(offBy, -MAX_LOOK_OFF_AXIS, MAX_LOOK_OFF_AXIS);
        passenger.yRotO += allowed - offBy;
        passenger.setYRot(passenger.getYRot() + allowed - offBy);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        float maxWidth = this.getBbWidth();
        float maxHeight = this.getBbHeight();

        for (var box : this.getFrame().hitboxes()) {
            var origin = box.origin();
            if (Math.abs(origin.z()) > 0.5f * box.width()) {
                continue;
            }

            float width = ((float) Math.abs(origin.x()) + 0.5f * box.width()) * 2;
            if (width > maxWidth) maxWidth = width;

            float height = (float) (origin.y() + box.height() * 0.5);
            if (height > maxHeight) maxHeight = height;
        }

        float yaw = this.getYRot() + (passenger.getMainArm() == HumanoidArm.RIGHT ? 90 : -90);
        var dir = Entity.getCollisionHorizontalEscapeVector(maxWidth + 0.25, passenger.getBbWidth(), yaw);

        var scanPos = new Vector3d(
                dir.x() + getX(),
                dir.y() + this.displacement.getVertical(1),
                dir.z() + getZ());

        var pos = new BlockPos.MutableBlockPos();
        double maxDismountHeight = this.getBoundingBox().maxY + 0.75;

        for (var pose : passenger.getDismountPoses()) {
            pos.set(scanPos.x(), scanPos.y(), scanPos.z());

            while (true) {
                double height = this.level().getBlockFloorHeight(pos);
                if (pos.getY() + height > maxDismountHeight) break;

                if (DismountHelper.isBlockFloorValid(height)) {
                    var bounds = passenger.getLocalBoundsForPose(pose);
                    var dismountPos = new Vec3(scanPos.x(), (double)pos.getY() + height, scanPos.z());
                    if (DismountHelper.canDismountTo(this.level(), passenger, bounds.move(dismountPos))) {
                        passenger.setPose(pose);
                        return dismountPos;
                    }
                }

                pos.move(Direction.UP);
                if (pos.getY() > maxDismountHeight) break;
            }
        }

        return new Vec3(this.getX(), this.getY() + maxHeight, this.getZ());
    }

    @Override
    public boolean canCollideWith(Entity entity) {
        return entity instanceof HitboxEntity hitbox && hitbox.automobile() != this;
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(PLATE, "");
        this.entityData.define(FUEL, 0f);
        this.entityData.define(INTEGRITY, 0f);
        this.entityData.define(KEY_ID, Optional.empty());
        this.entityData.define(LOCKED, false);
        this.entityData.define(SEATS, new CompoundTag());
        this.entityData.define(RADIO_STATION, "");
        this.entityData.define(RADIO_URL, "");
        this.entityData.define(RADIO_VOLUME, 1f);
        this.entityData.define(REAR_ATTACHMENT_YAW, 0f);
        this.entityData.define(REAR_ATTACHMENT_ANIMATION, 0f);
        this.entityData.define(FRONT_ATTACHMENT_ANIMATION, 0f);

        this.entityData.define(FRAME_TYPE, AutomobileFrame.EMPTY_KEY);
        this.entityData.define(WHEEL_TYPE, AutomobileWheel.EMPTY_KEY);
        this.entityData.define(ENGINE_TYPE, AutomobileEngine.EMPTY_KEY);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> data) {
        super.onSyncedDataUpdated(data);

        // Раскладку клиент только принимает. Поле final, но метод зовётся и из конструктора
        // Entity — до того, как оно проинициализировано, — поэтому проверка на null не лишняя.
        if (SEATS.equals(data) && this.level().isClientSide() && this.seats != null) {
            this.seats.read(this.entityData.get(SEATS));
        }

        if (FRAME_TYPE.equals(data)) {
            this.cachedFrame = null;
        } else if (WHEEL_TYPE.equals(data)) {
            this.cachedWheels = null;
        } else if (ENGINE_TYPE.equals(data)) {
            this.cachedEngine = null;
        }

        if (REAR_ATTACHMENT_YAW.equals(data)) {
            this.rearAttachment.onTrackedYawUpdated(getTrackedRearAttachmentYaw());
        } else if (REAR_ATTACHMENT_ANIMATION.equals(data)) {
            this.rearAttachment.onTrackedAnimationUpdated(getTrackedRearAttachmentAnimation());
        } else if (FRONT_ATTACHMENT_ANIMATION.equals(data)) {
            this.frontAttachment.onTrackedAnimationUpdated(getTrackedFrontAttachmentAnimation());
        } else if (FRAME_TYPE.equals(data)) {
            this.displacement.applyWheelbase(getFrame().model().wheelBase());

            this.size = getFrame().makeBounds();
            this.refreshDimensions();
        }

        if (FRAME_TYPE.equals(data) || WHEEL_TYPE.equals(data) || ENGINE_TYPE.equals(data)) {
            this.stats.from(getFrame(), getWheels(), getEngine());
        }
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return new ClientboundAddEntityPacket(this);
    }

    public void setTrackedRearAttachmentYaw(float value) {
        this.entityData.set(REAR_ATTACHMENT_YAW, value);
    }

    public float getTrackedRearAttachmentYaw() {
        return this.entityData.get(REAR_ATTACHMENT_YAW);
    }

    public void setTrackedRearAttachmentAnimation(float animation) {
        this.entityData.set(REAR_ATTACHMENT_ANIMATION, animation);
    }

    public float getTrackedRearAttachmentAnimation() {
        return this.entityData.get(REAR_ATTACHMENT_ANIMATION);
    }

    public void setTrackedFrontAttachmentAnimation(float animation) {
        this.entityData.set(FRONT_ATTACHMENT_ANIMATION, animation);
    }

    public float getTrackedFrontAttachmentAnimation() {
        return this.entityData.get(FRONT_ATTACHMENT_ANIMATION);
    }

    public void bounce() {
        suspensionBounceTimer = 3;
        level().playLocalSound(this.getX(), this.getY(), this.getZ(), AutomobilitySounds.LANDING.require(), SoundSource.AMBIENT, 1, 1.5f + (0.15f * (this.level().random.nextFloat() - 0.5f)), true);
        controllerAction(AutomobileController::groundThudRumble);
    }

    @Override
    public Vec3 collide(Vec3 mvmt) {
        var myCollider = this.getBoundingBox();

        var entityColliders = this.level().getEntityCollisions(this, myCollider.expandTowards(mvmt));
        var mvmtHit = mvmt.lengthSqr() == 0 ? mvmt : collideBoundingBox(this, mvmt, myCollider, this.level(), entityColliders);

        boolean movedIntoGround = mvmt.y != mvmtHit.y && mvmt.y < 0;

        if (this.maxUpStep() > 0 &&
                (movedIntoGround || this.onGround()) &&
                (mvmt.x != mvmtHit.x || mvmt.z != mvmtHit.z)) {
            double upStep = this.maxUpStep();
            var mvmtUpHit = moveAndCollide(this, new Vec3(mvmt.x, upStep, mvmt.z), myCollider, this.level(), entityColliders);
            var mvmtHorizHit = moveAndCollide(this, new Vec3(0, upStep, 0), myCollider.expandTowards(mvmt.x, 0, mvmt.z), this.level(), entityColliders);
            if (mvmtHorizHit.y < upStep) {
                var mvmtHorizThenUp = moveAndCollide(this, new Vec3(mvmt.x, 0, mvmt.z), myCollider.move(mvmtHorizHit), this.level(), entityColliders).add(mvmtHorizHit);
                if (mvmtHorizThenUp.horizontalDistanceSqr() > mvmtUpHit.horizontalDistanceSqr()) {
                    mvmtUpHit = mvmtHorizThenUp;
                }
            }

            if (mvmtUpHit.horizontalDistanceSqr() > mvmtHit.horizontalDistanceSqr()) {
                return mvmtUpHit.add(moveAndCollide(this, new Vec3(0, mvmt.y - mvmtUpHit.y, 0), myCollider.move(mvmtUpHit), this.level(), entityColliders));
            }
        }

        return mvmtHit;
    }

    public static Vec3 moveAndCollide(Entity entity, Vec3 mvmt, AABB myCollider, Level level, List<VoxelShape> nearbyEntities) {
        return collideBoundingBox(entity, mvmt, myCollider, level, nearbyEntities);
    }

    /**
     * Transform a local (model space) position into world space
     */
    public void localPosToWorldSpace(Vector3d position) {
        position.rotateY(Math.toRadians(-this.getYRot()));
        var disp = this.getDisplacement();

        var rot = new Quaternionf();
        disp.getAngular(1, rot);

        position.rotate(new Quaterniond(rot.x(), rot.y(), rot.z(), rot.w()));

        var pos = this.position();
        position.add(pos.x(), pos.y() + disp.getVerticalOffset(1, this), pos.z());
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return size;
    }

    @Override
    public Container underlyingContainer() {
        if (getRearAttachment() instanceof Container container) {
            return container;
        }

        return null;
    }

    public static final class Displacement {
        private static final int SCAN_STEPS_PER_BLOCK = 20;
        private static final double INV_SCAN_STEPS = 1d / SCAN_STEPS_PER_BLOCK;

        private boolean wereAllOnGround = true;
        private double lastVertical = 0;
        private double currVertical = 0;
        private double verticalTarget = 0;
        private final Quaternionf lastAngular = new Quaternionf();
        private final Quaternionf currAngular = new Quaternionf();
        private final Quaternionf angularTarget = new Quaternionf();
        private final List<Vec3> scanPoints = new ArrayList<>();
        public final Set<CollisionArea> otherColliders = new HashSet<>();

        public void preTick() {
            this.lastVertical = currVertical;
            this.lastAngular.set(this.currAngular);
        }

        public void postTick() {
            float lerpAmount = 1;

            var rotation = angularTarget.mul(currAngular.invert(new Quaternionf()), new Quaternionf());
            var rotationInfo = new AxisAngle4f(rotation);
            if (rotationInfo.angle > 0) {
                lerpAmount = (float) Math.min(rotationInfo.angle, Math.toRadians(7)) / rotationInfo.angle;
                lerpAmount = Mth.clamp(lerpAmount, 0, 1);
                this.currAngular.slerp(this.angularTarget, lerpAmount);
            }

            this.currVertical = Mth.lerp(Mth.sqrt(lerpAmount), this.currVertical, this.verticalTarget);
        }

        public void tick(Level world, AutomobileEntity entity, Vec3 centerPos, double yaw, double stepHeight) {
            yaw = 360 - yaw;
            Vec3 lowestDisplacementPos = null;
            Vec3 highestDisplacementPos = null;
            var scannedPoints = new ArrayList<Vec3>();
            var colliders = new HashSet<CollisionArea>();
            boolean anyOnGround = false;
            boolean allOnGround = true;
            for (var scanPoint : scanPoints) {
                scanPoint = scanPoint
                        .yRot((float) Math.toRadians(yaw));
                var pointPos = scanPoint.add(centerPos);
                colliders.clear();
                colliders.addAll(this.otherColliders);

                double scanDist = scanPoint.length();

                int heightOffset = (int) Math.ceil(scanDist);
                var iter = new Cursor3D(
                        (int) Math.min(Math.floor(centerPos.x), Math.floor(pointPos.x)),
                        (int) Math.floor(centerPos.y) - heightOffset,
                        (int) Math.min(Math.floor(centerPos.z), Math.floor(pointPos.z)),
                        (int) Math.max(Math.floor(centerPos.x), Math.floor(pointPos.x)),
                        (int) Math.floor(centerPos.y) + heightOffset,
                        (int) Math.max(Math.floor(centerPos.z), Math.floor(pointPos.z))
                );

                var mpos = new BlockPos.MutableBlockPos();
                while (iter.advance()) {
                    mpos.set(iter.nextX(), iter.nextY(), iter.nextZ());
                    var state = world.getBlockState(mpos);
                    if (state.getBlock() instanceof SpecialAutomobileColliderBlock special) {
                        colliders.add(special.getCollisionArea(state, world, mpos, INV_SCAN_STEPS * 2));
                    } else {
                        var shape = state.getCollisionShape(world, mpos);
                        if (!shape.isEmpty()) {
                            if (shape == Shapes.block()) {
                                colliders.add(CollisionArea.box(mpos.getX(), mpos.getY() - (INV_SCAN_STEPS * 2), mpos.getZ(), mpos.getX() + 1, mpos.getY() + 1, mpos.getZ() + 1));
                            } else {
                                shape.move(mpos.getX(), mpos.getY(), mpos.getZ()).forAllBoxes(((minX, minY, minZ, maxX, maxY, maxZ) ->
                                        colliders.add(CollisionArea.box(minX, minY - (INV_SCAN_STEPS * 2), minZ, maxX, maxY, maxZ))));
                            }
                        }
                    }
                }

                var pointDir = new Vec3(scanPoint.x, 0, scanPoint.z).normalize().scale(INV_SCAN_STEPS);

                double pointY = centerPos.y;
                for (int i = 0; i < Math.ceil(scanDist * SCAN_STEPS_PER_BLOCK); i++) {
                    double pointX = centerPos.x + (i * pointDir.x);
                    double pointZ = centerPos.z + (i * pointDir.z);
                    double originalPointY = pointY;
                    pointY -= INV_SCAN_STEPS * 1.5;

                    boolean ground = false;
                    double nextPointY = pointY;

                    for (int j = 0; j < 2; j++) for (var col : colliders) {
                        if (col.isPointInside(pointX, nextPointY, pointZ)) {
                            nextPointY = Math.max(nextPointY, col.highestY(pointX, nextPointY, pointZ));
                            pointY = originalPointY;
                        }
                    }

                    if (nextPointY - pointY < (stepHeight + (INV_SCAN_STEPS * 1.5))) {
                        pointY = nextPointY;
                        ground = true;
                    }

                    if (ground) {
                        anyOnGround = true;
                    } else {
                        allOnGround = false;
                    }
                }

                pointPos = new Vec3(pointPos.x, pointY, pointPos.z);

                if (lowestDisplacementPos == null || pointPos.y < lowestDisplacementPos.y) {
                    lowestDisplacementPos = pointPos;
                }
                if (highestDisplacementPos == null || pointPos.y > highestDisplacementPos.y) {
                    highestDisplacementPos = pointPos;
                }

                scannedPoints.add(pointPos);
            }

            if (allOnGround && !wereAllOnGround) {
                entity.bounce();
            }
            wereAllOnGround = allOnGround;

            verticalTarget = centerPos.y;
            if (!anyOnGround) {
                return;
            }

            angularTarget.identity();

            if (lowestDisplacementPos != null) {
                var displacementCenterPos = new Vec3(centerPos.x, (lowestDisplacementPos.y + highestDisplacementPos.y) * 0.5, centerPos.z);
                var combinedNormals = Vec3.ZERO;
                int normalCount = 0;

                if (scannedPoints.size() == 2) {
                    var forward = highestDisplacementPos.subtract(lowestDisplacementPos);
                    var alongGround = forward.multiply(1, 0, 1);
                    var side = forward.cross(alongGround).normalize();

                    if (side.lengthSqr() > 0.0001) {
                        combinedNormals = forward.cross(side).normalize();
                        normalCount = 1;
                    }
                } else {
                    Vec3 positiveXOffset = null;
                    Vec3 negativeXOffset = null;
                    Vec3 positiveZOffset = null;
                    Vec3 negativeZOffset = null;

                    for (var pointPos : scannedPoints) {
                        var pointOffset = pointPos.subtract(displacementCenterPos);
                        if (pointOffset.x > 0) {
                            if (positiveXOffset != null) {
                                var normal = positiveXOffset.cross(pointOffset).normalize();
                                if (normal.y < 0) normal = normal.reverse();
                                combinedNormals = combinedNormals.add(normal);
                                normalCount++;
                                positiveXOffset = null;
                            } else positiveXOffset = pointOffset;
                        } else if (pointOffset.x < 0) {
                            if (negativeXOffset != null) {
                                var normal = negativeXOffset.cross(pointOffset).normalize();
                                if (normal.y < 0) normal = normal.reverse();
                                combinedNormals = combinedNormals.add(normal);
                                normalCount++;
                                negativeXOffset = null;
                            } else negativeXOffset = pointOffset;
                        } else if (pointOffset.z > 0) {
                            if (positiveZOffset != null) {
                                var normal = positiveZOffset.cross(pointOffset).normalize();
                                if (normal.y < 0) normal = normal.reverse();
                                combinedNormals = combinedNormals.add(normal);
                                normalCount++;
                                positiveZOffset = null;
                            } else positiveZOffset = pointOffset;
                        } else if (pointOffset.z < 0) {
                            if (negativeZOffset != null) {
                                var normal = negativeZOffset.cross(pointOffset).normalize();
                                if (normal.y < 0) normal = normal.reverse();
                                combinedNormals = combinedNormals.add(normal);
                                normalCount++;
                                negativeZOffset = null;
                            } else negativeZOffset = pointOffset;
                        }
                    }
                }

                combinedNormals = normalCount > 0 ? combinedNormals.scale(1f / normalCount) : new Vec3(0, 1, 0);

                var up = new Vector3f(0, 1, 0);
                var rotatedUp = new Vector3f((float) combinedNormals.x(), (float) combinedNormals.y(), (float) combinedNormals.z());

                if (entity.leansInTurns()) {
                    double sign = entity.input.braking && !entity.input.accelerating ? 1 : -1;
                    var side = new Vec3(entity.smoothAngVel * sign * (entity.isDrifting() ? 0.16 : 0.08), 0, 0).yRot((float) -Math.toRadians(entity.getYRot()));
                    rotatedUp.add((float) side.x(), (float) side.y(), (float) side.z());

                    double overSpeed = entity.getMeasuredMovement().lengthSqr() - Math.pow(entity.stats.getComfortableSpeed() * 0.95, 2);
                    double boost = entity.getBoostTimer() - 5;
                    if (!entity.isDrifting() && boost > 0 && overSpeed > 0) {
                        double wheelie = -overSpeed * 0.65 * Mth.clamp(Math.sqrt(boost * 0.2), 0, 1);
                        double base = entity.getFrame().model().wheelBase().longLength();
                        double sine = -wheelie / Math.sqrt(rotatedUp.lengthSquared() + wheelie * wheelie);

                        var back = new Vec3(0, 0, (float) wheelie).yRot((float) -Math.toRadians(entity.getYRot()));
                        rotatedUp.add((float) back.x(), (float) back.y(), (float) back.z());
                        displacementCenterPos = displacementCenterPos.add(0, base * sine * 0.5, 0);
                    }
                }

                rotatedUp.normalize();
                up.rotationTo(rotatedUp, this.angularTarget);

                verticalTarget = (float) displacementCenterPos.y;
            }
        }

        public void applyWheelbase(WheelBase wheelBase) {
            this.scanPoints.clear();
            for (WheelBase.WheelPos pos : wheelBase.wheels()) if (pos.end() != WheelBase.WheelEnd.NONE) {
                this.scanPoints.add(new Vec3(pos.right() / 16, 0, pos.forward() / 16));
            }
        }

        public double getVertical(float tickDelta) {
            return Mth.lerp(tickDelta, lastVertical, currVertical);
        }

        public float getVerticalOffset(float tickDelta, AutomobileEntity entity) {
            return (float) (getVertical(tickDelta) - entity.getPosition(tickDelta).y());
        }

        public void getAngular(float tickDelta, Quaternionf rot) {
            this.lastAngular.slerp(this.currAngular, tickDelta, rot);
        }
    }

    public static class Input {
        public boolean accelerating, braking, holdingDrift, holdingHorn;
        public float steering;

        public boolean setDigitalInputs(boolean fwd, boolean back, boolean left, boolean right, boolean space, boolean ctrl) {
            boolean isLeft = steering < 0;
            boolean isRight = steering > 0;

            boolean changed = fwd != this.accelerating || back != this.braking || left != isLeft || right != isRight ||
                    space != this.holdingDrift || ctrl != this.holdingHorn;

            this.accelerating = fwd;
            this.braking = back;
            this.steering = (left ? -1 : 0) + (right ? 1 : 0);
            this.holdingDrift = space;
            this.holdingHorn = ctrl;

            return changed;
        }

        public boolean setInputs(boolean fwd, boolean back, float side, boolean space, boolean ctrl) {
            boolean changed = fwd != this.accelerating || back != this.braking || this.steering != side ||
                    space != this.holdingDrift || ctrl != this.holdingHorn;

            this.accelerating = fwd;
            this.braking = back;
            this.steering = side;
            this.holdingDrift = space;
            this.holdingHorn = ctrl;

            return changed;
        }

        public void clearInputs() {
            this.accelerating = false;
            this.braking = false;
            this.steering = 0;
            this.holdingDrift = false;
            this.holdingHorn = false;
        }

        public void writePacket(FriendlyByteBuf buf) {
            buf.writeBoolean(this.accelerating);
            buf.writeBoolean(this.braking);
            buf.writeFloat(this.steering);
            buf.writeBoolean(this.holdingDrift);
            buf.writeBoolean(this.holdingHorn);
        }

        public void readPacket(FriendlyByteBuf buf) {
            this.accelerating = buf.readBoolean();
            this.braking = buf.readBoolean();
            this.steering = buf.readFloat();
            this.holdingDrift = buf.readBoolean();
            this.holdingHorn = buf.readBoolean();
        }
    }

    public record IncomingCollision(Vec3 depth, Vec3 velocity, Vec3 origin, float inertia) {
    }

    /**
     * Последний удар вместе с номером тика, в котором он случился.
     *
     * <p>Номер тика хранится, а не «сколько тиков назад»: считать «назад» на каждом обращении дешевле,
     * чем уменьшать счётчик каждый тик у каждой машины на сервере, а машина, в которую никто не
     * врезался и не врежется, вообще не должна ничего делать.</p>
     */
    public record LastCollision(AutomobilityEvents.CollisionContext context, int tick) {
    }
}
