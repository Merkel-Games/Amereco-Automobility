package io.github.foundationgames.automobility.block.entity;

import io.github.foundationgames.automobility.automobile.AutomobileEngine;
import io.github.foundationgames.automobility.automobile.AutomobileFrame;
import io.github.foundationgames.automobility.automobile.AutomobileStats;
import io.github.foundationgames.automobility.automobile.AutomobileWheel;
import io.github.foundationgames.automobility.automobile.attachment.front.FrontAttachment;
import io.github.foundationgames.automobility.automobile.attachment.rear.RearAttachment;
import io.github.foundationgames.automobility.automobile.render.RenderableAutomobile;
import io.github.foundationgames.automobility.block.AutomobileAssemblerBlock;
import io.github.foundationgames.automobility.block.AutomobilityBlocks;
import io.github.foundationgames.automobility.chassis.Chassis;
import io.github.foundationgames.automobility.chassis.ChassisKind;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.item.AutomobileEngineItem;
import io.github.foundationgames.automobility.item.AutomobileFrameItem;
import io.github.foundationgames.automobility.item.AutomobileWheelItem;
import io.github.foundationgames.automobility.item.AutomobilityItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

public class AutomobileAssemblerBlockEntity extends BlockEntity implements RenderableAutomobile {
    protected ResourceKey<AutomobileFrame> frame = AutomobileFrame.EMPTY_KEY;
    protected ResourceKey<AutomobileEngine> engine = AutomobileEngine.EMPTY_KEY;
    protected ResourceKey<AutomobileWheel> wheel = AutomobileWheel.EMPTY_KEY;
    protected int wheelCount = 0;

    private @Nullable AutomobileFrame cachedFrame;
    private @Nullable AutomobileWheel cachedWheel;
    private @Nullable AutomobileEngine cachedEngine;

    public final List<Component> label = new ArrayList<>();
    protected final AutomobileStats stats = new AutomobileStats();

    public AutomobileAssemblerBlockEntity(BlockPos pos, BlockState state) {
        super(AutomobilityBlocks.AUTOMOBILE_ASSEMBLER_ENTITY.require(), pos, state);
    }

    @Override
    public AutomobileFrame getFrame() {
        if (this.cachedFrame == null) {
            if (this.level == null) {
                return AutomobileFrame.EMPTY;
            }

            this.cachedFrame = AutomobileFrame.get(this.frame, this.level.registryAccess());
        }

        return this.cachedFrame;
    }

    @Override
    public AutomobileWheel getWheels() {
        if (this.cachedWheel == null) {
            if (this.level == null) {
                return AutomobileWheel.EMPTY;
            }

            this.cachedWheel = this.level.registryAccess().lookupOrThrow(AutomobileWheel.REGISTRY)
                    .get(this.wheel).map(Holder.Reference::value).orElse(AutomobileWheel.EMPTY);
        }

        return this.cachedWheel;
    }

    @Override
    public AutomobileEngine getEngine() {
        if (this.cachedEngine == null) {
            if (this.level == null) {
                return AutomobileEngine.EMPTY;
            }

            this.cachedEngine = this.level.registryAccess().lookupOrThrow(AutomobileEngine.REGISTRY)
                    .get(this.engine).map(Holder.Reference::value).orElse(AutomobileEngine.EMPTY);
        }

        return this.cachedEngine;
    }

    private void invalidateComponentCache() {
        this.cachedFrame = null;
        this.cachedWheel = null;
        this.cachedEngine = null;
    }

    /**
     * Род техники, который собирают на этом столе. Берётся у рамы; пока рамы нет — обычная машина,
     * потому что пустой стол ничего про будущую сборку не знает.
     */
    public ChassisKind getChassis() {
        if (this.level == null) {
            return ChassisKind.DEFAULT;
        }

        return Chassis.resolve(this.getFrame().chassis(), this.level.registryAccess());
    }

    @Override
    public @Nullable RearAttachment getRearAttachment() {
        return null;
    }

    @Override
    public @Nullable FrontAttachment getFrontAttachment() {
        return null;
    }

    private void partChanged() {
        this.invalidateComponentCache();
        this.sync();
        this.setChanged();
        this.level.gameEvent(GameEvent.BLOCK_CHANGE, this.getBlockPos(), new GameEvent.Context(null, this.getBlockState()));
    }

    protected InteractionResult handleItemInteract(Player player, ItemStack stack) {
        // Returns success on the server since the client is never 100% confident that the action was valid
        // Subsequent handling is performed with the action result

        if (stack.is(AutomobilityItems.CROWBAR.require())) {
            if (!level.isClientSide()) {
                this.dropParts();
                this.partChanged();
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.FAIL;
        }
        if (this.getFrame().isEmpty() && stack.getItem() instanceof AutomobileFrameItem frameItem) {
            if (!level.isClientSide()) {
                this.frame = frameItem.lookupComponent(stack, getLevel().registryAccess())
                        .unwrapKey().orElse(AutomobileFrame.EMPTY_KEY);
                if (!player.isCreative()) {
                    stack.shrink(1);
                }
                this.partChanged();
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.FAIL;
        }
        if (!this.getFrame().isEmpty()) {
            if (this.getEngine().isEmpty() && stack.getItem() instanceof AutomobileEngineItem engineItem) {
                if (!level.isClientSide()) {
                    this.engine = engineItem.lookupComponent(stack, getLevel().registryAccess())
                            .unwrapKey().orElse(AutomobileEngine.EMPTY_KEY);
                    if (!player.isCreative()) {
                        stack.shrink(1);
                    }
                    this.partChanged();
                    return InteractionResult.SUCCESS;
                }
                return InteractionResult.FAIL;
            }
            if (stack.getItem() instanceof AutomobileWheelItem wheelItem) {
                if (!level.isClientSide()) {
                    var wheelType = wheelItem.lookupComponent(stack, getLevel().registryAccess())
                            .unwrapKey().orElse(AutomobileWheel.EMPTY_KEY);
                    if (this.getWheels().isEmpty()) {
                        this.wheel = wheelType;
                        this.invalidateComponentCache();
                        this.wheelCount = 0; // Fix wheel count if ever invalid
                    }
                    if (this.wheel == wheelType && this.wheelCount < this.getFrame().model().wheelBase().wheelCount()) {
                        this.wheelCount++;
                        if (!player.isCreative()) {
                            stack.shrink(1);
                        }
                        this.partChanged();
                        return InteractionResult.SUCCESS;
                    }
                } else {
                    return InteractionResult.FAIL;
                }
            }
        }
        if (!this.level.isClientSide() && stack.is(AutomobilityItems.FRONT_ATTACHMENT.require()) || stack.is(AutomobilityItems.REAR_ATTACHMENT.require())) {
            player.displayClientMessage(AutomobileAssemblerBlock.INCOMPLETE_AUTOMOBILE_DIALOG, true);
        }

        return InteractionResult.FAIL;
    }

    public InteractionResult interact(Player player, ItemStack stack, InteractionHand hand) {
        var result = this.handleItemInteract(player, stack);

        if (!this.level.isClientSide() && result == InteractionResult.SUCCESS) {
            if (!isComplete()) {
                level.playSound(null, this.worldPosition, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.7f, 0.6f + (this.level.random.nextFloat() * 0.15f));
            }

            tryConstructAutomobile();
            return InteractionResult.SUCCESS;
        }
        return result;
    }

    protected Vec3 centerPos() {
        return new Vec3(this.worldPosition.getX() + 0.5, this.worldPosition.getY() + 0.75, this.worldPosition.getZ() + 0.5);
    }

    /**
     * Готова ли сборка.
     *
     * <p>Двигатель спрашивается не всегда: у мускульной техники его нет и взять неоткуда, и
     * требовать его значило бы, что велосипед на сборочном столе не собирается вовсе. Что именно
     * требуется, решает профиль шасси рамы, а не список деталей на столе, — иначе «велосипед без
     * двигателя» пришлось бы угадывать по числу колёс.</p>
     */
    public boolean isComplete() {
        return !this.getFrame().isEmpty() &&
               (!this.getChassis().powered() || !this.getEngine().isEmpty()) &&
               ((!this.getWheels().isEmpty()) && (this.wheelCount >= this.getFrame().model().wheelBase().wheelCount()));
    }

    public void tryConstructAutomobile() {
        if (this.isComplete()) {
            var pos = this.centerPos();
            var auto = new AutomobileEntity(this.level);
            auto.moveTo(pos.x, pos.y, pos.z, this.getAutomobileYaw(0), 0);
            auto.setComponents(this.frame, this.wheel, this.engine);
            level.addFreshEntity(auto);

            level.players().forEach(p -> {
                if (p instanceof ServerPlayer player && p.blockPosition().distSqr(this.worldPosition) < 80000) {
                    player.connection.send(new ClientboundLevelParticlesPacket(ParticleTypes.EXPLOSION, false, pos.x, pos.y + 0.47, pos.z, 0, 0, 0, 0, 1));
                }
            });
            level.playSound(null, this.worldPosition, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.23f, 0.5f);

            this.clear();
        }
    }

    public void dropParts() {
        var pos = this.centerPos();

        if (!this.getFrame().isEmpty()) {
            this.level.addFreshEntity(new ItemEntity(level, pos.x, pos.y, pos.z, AutomobilityItems.AUTOMOBILE_FRAME.require().createStack(this.frame)));
        }
        if (!this.getEngine().isEmpty()) {
            this.level.addFreshEntity(new ItemEntity(level, pos.x, pos.y, pos.z, AutomobilityItems.AUTOMOBILE_ENGINE.require().createStack(this.engine)));
        }

        if (!this.getWheels().isEmpty() && this.wheelCount > 0) {
            var wheelStack = AutomobilityItems.AUTOMOBILE_WHEEL.require().createStack(this.wheel);
            wheelStack.setCount(this.wheelCount);
            this.level.addFreshEntity(new ItemEntity(level, pos.x, pos.y, pos.z, wheelStack));
        }

        this.clear();
    }

    public void clear() {
        this.frame = AutomobileFrame.EMPTY_KEY;
        this.wheel = AutomobileWheel.EMPTY_KEY;
        this.engine = AutomobileEngine.EMPTY_KEY;
        this.wheelCount = 0;
        this.invalidateComponentCache();
    }

    /** Есть ли на столе всё, из чего считаются характеристики. Двигатель — только там, где он нужен. */
    private boolean hasAllParts() {
        return !this.getFrame().isEmpty() && !this.getWheels().isEmpty()
                && (!this.getChassis().powered() || !this.getEngine().isEmpty());
    }

    private void onComponentsUpdated() {
        if (level == null || level.isClientSide()) {
            this.label.clear();
            if (this.hasAllParts()) {
                // Тот же подменённый двигатель, что и у готовой машины: иначе табличка над столом
                // обещала бы велосипеду разгон пустого двигателя, то есть почти нулевой.
                this.stats.from(this.getFrame(), this.getWheels(),
                        Chassis.effectiveEngine(this.getChassis(), this.getEngine()));
                this.stats.appendTexts(this.label::add, this.stats);
            }
        }
    }

    private void sync() {
        if (this.level instanceof ServerLevel sWorld) {
            sWorld.getChunkSource().blockChanged(this.worldPosition);
        }
    }

    @Override
    public void load(CompoundTag nbt) {
        super.load(nbt);

        var frameId = ResourceLocation.tryParse(nbt.getString("frame"));
        this.frame = frameId != null ? ResourceKey.create(AutomobileFrame.REGISTRY, frameId) : AutomobileFrame.EMPTY_KEY;
        var engineId = ResourceLocation.tryParse(nbt.getString("engine"));
        this.engine = engineId != null ? ResourceKey.create(AutomobileEngine.REGISTRY, engineId) : AutomobileEngine.EMPTY_KEY;

        var wheelNbt = nbt.getCompound("wheels");
        var wheelId = ResourceLocation.tryParse(wheelNbt.getString("type"));
        this.wheel = wheelId != null ? ResourceKey.create(AutomobileWheel.REGISTRY, wheelId) : AutomobileWheel.EMPTY_KEY;
        this.wheelCount = wheelNbt.getInt("count");

        this.invalidateComponentCache();
        onComponentsUpdated();
    }

    @Override
    protected void saveAdditional(CompoundTag nbt) {
        super.saveAdditional(nbt);

        nbt.putString("frame", this.frame.location().toString());
        nbt.putString("engine", this.engine.location().toString());

        var wheelNbt = new CompoundTag();
        wheelNbt.putString("type", this.wheel.location().toString());
        wheelNbt.putInt("count", this.wheelCount);
        nbt.put("wheels", wheelNbt);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag() {
        var nbt = new CompoundTag();
        this.saveAdditional(nbt);
        return nbt;
    }

    protected boolean powered() {
        var state = this.level.getBlockState(this.worldPosition);
        return state.hasProperty(AutomobileAssemblerBlock.POWERED) && state.getValue(AutomobileAssemblerBlock.POWERED);
    }

    @Override
    public float getAutomobileYaw(float tickDelta) {
        var state = this.level.getBlockState(this.worldPosition);
        return state.hasProperty(AutomobileAssemblerBlock.FACING) ? (state.getValue(AutomobileAssemblerBlock.FACING).toYRot() - 90) : 0;
    }

    @Override
    public int getWheelCount() {
        return this.wheelCount;
    }

    @Override
    public float getRearAttachmentYaw(float tickDelta) {
        return 0;
    }

    @Override
    public float getWheelAngle(float tickDelta) {
        return this.powered() ? (this.getTime() + tickDelta) * 36 : 0;
    }

    @Override
    public float getSteering(float tickDelta) {
        return 0;
    }

    @Override
    public float getSuspensionBounce(float tickDelta) {
        return 0;
    }

    @Override
    public boolean engineRunning() {
        return this.powered();
    }

    @Override
    public int getBoostTimer() {
        return this.powered() ? 1 : 0;
    }

    @Override
    public int getTurboCharge() {
        return 0;
    }

    @Override
    public long getTime() {
        return this.level.getGameTime();
    }

    @Override
    public boolean automobileOnGround() {
        return false;
    }

    @Override
    public boolean debris() {
        return false;
    }

    @Override
    public Vector3f debrisColor() {
        return null;
    }
}
