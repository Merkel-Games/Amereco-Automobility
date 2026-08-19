package io.github.foundationgames.automobility.util.network;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.automobile.attachment.FrontAttachmentType;
import io.github.foundationgames.automobility.automobile.attachment.RearAttachmentType;
import io.github.foundationgames.automobility.automobile.attachment.rear.BannerPostRearAttachment;
import io.github.foundationgames.automobility.automobile.attachment.rear.ExtendableRearAttachment;
import io.github.foundationgames.automobility.debug.AutomobileSnapshot;
import io.github.foundationgames.automobility.debug.ClientDebugState;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.platform.Platform;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

public enum ClientPackets {;
    public static final Map<ResourceLocation, BiConsumer<Minecraft, FriendlyByteBuf>> CLIENTBOUND_HANDLERS = new HashMap<>();

    public static void registerReceiver(ResourceLocation rl, BiConsumer<Minecraft, FriendlyByteBuf> run) {
        CLIENTBOUND_HANDLERS.put(rl, run);
    }

    public static void sendServerboundAutomobileSyncPacket(AutomobileEntity entity) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(entity.getId());
        entity.writeSyncStateData(buf);
        Platform.get().clientSendPacket(Automobility.rl("sync_automobile_data"), buf);
    }

    /**
     * Просьба переключить замок из меню водителя.
     *
     * <p>Именно просьба: замок живёт на сервере, и решает он. Клиент не трогает своё значение
     * заранее — иначе на отказ надпись в меню на полсекунды показала бы не то, что есть.</p>
     */
    public static void sendToggleLockPacket(AutomobileEntity entity) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(entity.getId());
        Platform.get().clientSendPacket(Automobility.rl("toggle_lock"), buf);
    }

    /**
     * Просьба пересесть на другое место, из меню водителя.
     *
     * <p>Отдельный пакет нужен ровно изнутри машины: щелчок по сиденью сидящему недоступен — он
     * внутри её же хитбокса, и луч из его глаз в неё не входит. Снаружи посадка обходится без
     * этого пакета: точку попадания ванильный {@code INTERACT_AT} и так везёт на сервер.</p>
     */
    public static void sendSelectSeatPacket(AutomobileEntity entity, int seat) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(entity.getId());
        buf.writeVarInt(seat);
        Platform.get().clientSendPacket(Automobility.rl("select_seat"), buf);
    }

    public static void requestSyncAutomobileComponentsPacket(AutomobileEntity entity) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(entity.getId());
        Platform.get().clientSendPacket(Automobility.rl("request_sync_automobile_components"), buf);
    }

    public static void initClient() {
        ClientPackets.registerReceiver(Automobility.rl("sync_automobile_data"), (client, buf) -> {
            var dup = new FriendlyByteBuf(buf.copy());
            int entityId = dup.readInt();
            client.execute(() -> {
                if (client.player.level().getEntity(entityId) instanceof AutomobileEntity automobile) {
                    automobile.readSyncStateData(dup);
                }
            });
        });
        ClientPackets.registerReceiver(Automobility.rl("sync_automobile_attachments"), (client, buf) -> {
            int entityId = buf.readInt();
            var rearAtt = RearAttachmentType.REGISTRY.getOrDefault(ResourceLocation.tryParse(buf.readUtf()));
            var frontAtt = FrontAttachmentType.REGISTRY.getOrDefault(ResourceLocation.tryParse(buf.readUtf()));
            client.execute(() -> {
                if (client.player.level().getEntity(entityId) instanceof AutomobileEntity automobile) {
                    automobile.setRearAttachment(rearAtt);
                    automobile.setFrontAttachment(frontAtt);
                }
            });
        });
        ClientPackets.registerReceiver(Automobility.rl("update_banner_post"), (client, buf) -> {
            int entityId = buf.readInt();
            final DyeColor baseColor;
            final ListTag patterns;
            if (buf.readBoolean()) {
                baseColor = DyeColor.byId(buf.readVarInt());
                var nbt = buf.readNbt();
                patterns = nbt != null ? nbt.getList("Patterns", Tag.TAG_COMPOUND) : new ListTag();
            } else {
                baseColor = null;
                patterns = null;
            }
            client.execute(() -> {
                if (client.player.level().getEntity(entityId) instanceof AutomobileEntity automobile &&
                        automobile.getRearAttachment() instanceof BannerPostRearAttachment bannerPost) {
                    bannerPost.setBanner(baseColor, patterns);
                }
            });
        });
        ClientPackets.registerReceiver(Automobility.rl("debug_channels"), (client, buf) -> {
            int channels = buf.readVarInt();
            var plate = buf.readUtf();
            client.execute(() -> ClientDebugState.setChannels(channels, plate));
        });
        // Разбор снимка отделён от применения намеренно: читаем в сетевом потоке, пока буфер жив,
        // а кладём в игровом. Испорченный снимок гасится здесь же — отладка не тот повод, чтобы
        // ронять клиенту соединение.
        ClientPackets.registerReceiver(Automobility.rl("debug_snapshot"), (client, buf) -> {
            final AutomobileSnapshot snapshot;
            try {
                snapshot = AutomobileSnapshot.read(buf);
            } catch (Exception e) {
                Automobility.LOG.warn("Не разобрался отладочный снимок машины", e);
                return;
            }
            client.execute(() -> ClientDebugState.receive(snapshot));
        });
        ClientPackets.registerReceiver(Automobility.rl("update_extendable_attachment"), (client, buf) -> {
            int entityId = buf.readInt();
            boolean extended = buf.readBoolean();
            client.execute(() -> {
                if (client.player.level().getEntity(entityId) instanceof AutomobileEntity automobile &&
                        automobile.getRearAttachment() instanceof ExtendableRearAttachment att) {
                    att.setExtended(extended);
                }
            });
        });
    }
}
