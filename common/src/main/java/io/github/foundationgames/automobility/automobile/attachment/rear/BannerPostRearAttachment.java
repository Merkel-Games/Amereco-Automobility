package io.github.foundationgames.automobility.automobile.attachment.rear;

import com.mojang.datafixers.util.Pair;
import io.github.foundationgames.automobility.automobile.attachment.RearAttachmentType;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.screen.SingleSlotScreenHandler;
import io.github.foundationgames.automobility.util.network.CommonPackets;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPattern;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class BannerPostRearAttachment extends RearAttachment {
    private static final Component UI_TITLE = Component.translatable("container.automobility.banner_post");

    private @Nullable DyeColor baseColor = null;
    private ListTag patternNbt = new ListTag();
    private @Nullable List<Pair<Holder<BannerPattern>, DyeColor>> patterns = null;

    public final SimpleContainer inventory = new SimpleContainer(1) {
        @Override
        public void setItem(int slot, ItemStack stack) {
            super.setItem(slot, stack);

            BannerPostRearAttachment.this.setFromItem(stack);
        }
    };

    public BannerPostRearAttachment(RearAttachmentType<?> type, AutomobileEntity entity) {
        super(type, entity);
    }

    public void sendPacket() {
        if (!this.world().isClientSide()) {
            this.automobile().forPlayersTrackingMe(false, p ->
                    CommonPackets.sendBannerPostAttachmentUpdatePacket(this.automobile(), this.baseColor, this.patternNbt, p));
        }
    }

    @Override
    public void updatePacketRequested(ServerPlayer player) {
        super.updatePacketRequested(player);

        CommonPackets.sendBannerPostAttachmentUpdatePacket(this.automobile(), this.baseColor, this.patternNbt, player);
    }

    public void setBanner(@Nullable DyeColor color, ListTag patternNbt) {
        this.baseColor = color;
        this.patternNbt = patternNbt != null ? patternNbt : new ListTag();
        this.patterns = null;
    }

    public void setFromItem(ItemStack stack) {
        if (stack.getItem() instanceof BannerItem banner) {
            this.baseColor = banner.getColor();
        } else {
            this.erase();
            return;
        }

        var nbt = BlockItem.getBlockEntityData(stack);
        if (nbt != null && nbt.contains("Patterns", Tag.TAG_LIST)) {
            this.patternNbt = nbt.getList("Patterns", Tag.TAG_COMPOUND);
        } else {
            this.patternNbt = new ListTag();
        }
        this.patterns = null;

        if (!this.world().isClientSide()) {
            this.sendPacket();
        }
    }

    public void erase() {
        this.baseColor = null;

        if (!this.world().isClientSide()) {
            this.sendPacket();
        }
    }

    public @Nullable DyeColor getBaseColor() {
        return this.baseColor;
    }

    public @Nullable List<Pair<Holder<BannerPattern>, DyeColor>> getPatterns() {
        if (this.patterns == null && this.baseColor != null) {
            this.patterns = BannerBlockEntity.createPatterns(this.baseColor, this.patternNbt);
        }

        return this.patterns;
    }

    /** Та же ловушка дубликата, что и у сундука; обоснование — там. */
    @Override
    public void onRemoved() {
        super.onRemoved();

        if (!this.automobile().shouldSpillCargo()) {
            return;
        }

        var pos = this.pos();
        Containers.dropItemStack(this.world(), pos.x, pos.y, pos.z, this.inventory.getItem(0));
    }

    @Override
    public Container cargo() {
        return this.inventory;
    }

    @Override
    public void writeNbt(CompoundTag nbt, HolderLookup.Provider registry) {
        super.writeNbt(nbt, registry);

        nbt.put("Banner", this.inventory.createTag());
    }

    @Override
    public void readNbt(CompoundTag nbt, HolderLookup.Provider registry) {
        super.readNbt(nbt, registry);

        this.inventory.fromTag(nbt.getList("Banner", Tag.TAG_COMPOUND));
    }

    @Override
    public boolean hasMenu(@Nullable Player player) {
        return (player != null && player.isCreative()) || !this.automobile().isDecorative();
    }

    @Override
    public @Nullable MenuProvider createMenu(ContainerLevelAccess ctx) {
        return new SimpleMenuProvider((syncId, playerInv, player) ->
                new SingleSlotScreenHandler(syncId, playerInv, this.inventory), UI_TITLE);
    }
}
