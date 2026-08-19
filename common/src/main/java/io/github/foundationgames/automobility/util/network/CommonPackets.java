package io.github.foundationgames.automobility.util.network;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.automobile.attachment.rear.BannerPostRearAttachment;
import io.github.foundationgames.automobility.automobile.attachment.rear.ExtendableRearAttachment;
import io.github.foundationgames.automobility.debug.AutomobileSnapshot;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.key.VehicleLock;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.radio.CarRadio;
import io.github.foundationgames.automobility.radio.RadioStation;
import io.github.foundationgames.automobility.radio.RadioStations;
import io.github.foundationgames.automobility.seat.Seats;
import io.github.foundationgames.automobility.util.TriCons;
import io.netty.buffer.Unpooled;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;

import java.util.HashMap;
import java.util.Map;

public enum CommonPackets {;
    /** Что просит сделать с приёмником пакет {@code set_radio}. */
    public static final int RADIO_OFF = 0;
    public static final int RADIO_STATION = 1;
    public static final int RADIO_URL = 2;
    /**
     * Только громкость. Отдельный режим, а не «поставь то же самое ещё раз»: иначе ползунок в
     * машине, настроенной оператором на свой адрес, требовал бы от пассажира прав оператора.
     */
    public static final int RADIO_VOLUME = 3;

    public static final Map<ResourceLocation, TriCons<MinecraftServer, ServerPlayer, FriendlyByteBuf>> SERVERBOUND_HANDLERS = new HashMap<>();

    public static void registerReceiver(ResourceLocation rl, TriCons<MinecraftServer, ServerPlayer, FriendlyByteBuf> run) {
        SERVERBOUND_HANDLERS.put(rl, run);
    }

    public static void sendClientboundAutomobileSyncPacket(AutomobileEntity entity, ServerPlayer player) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(entity.getId());
        entity.writeSyncStateData(buf);
        Platform.get().serverSendPacket(player, Automobility.rl("sync_automobile_data"), buf);
    }

    /**
     * Говорит клиенту, что ему теперь показывать. Каналы включает серверная команда, поэтому знать
     * о них клиент может только с сервера.
     */
    public static void sendDebugChannelsPacket(ServerPlayer player, int channels, String plate) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(channels);
        buf.writeUtf(plate);
        Platform.get().serverSendPacket(player, Automobility.rl("debug_channels"), buf);
    }

    public static void sendDebugSnapshotPacket(AutomobileSnapshot snapshot, ServerPlayer player) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        snapshot.write(buf);
        Platform.get().serverSendPacket(player, Automobility.rl("debug_snapshot"), buf);
    }

    /**
     * Список радиостанций целиком — на входе игрока и после {@code /automobility reload}.
     *
     * <p>Целиком, а не разницей: список короткий и меняется раз в жизни сервера, и разница
     * стоила бы больше самих данных. Адреса едут вместе со станциями — играть поток обязан сам
     * клиент, иначе звук каждого слушателя пошёл бы через сервер. Сервер здесь не барьер доступа
     * к звуку, а единственный источник правды о том, какие станции бывают.</p>
     */
    public static void sendRadioStationsPacket(ServerPlayer player) {
        var stations = RadioStations.all();
        int count = Math.min(stations.size(), RadioStations.MAX_STATIONS);

        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            var station = stations.get(i);
            buf.writeUtf(station.id(), RadioStation.MAX_ID);
            buf.writeUtf(station.name(), RadioStation.MAX_NAME);
            buf.writeUtf(station.url(), RadioStation.MAX_URL);
            buf.writeUtf(station.sound().map(ResourceLocation::toString).orElse(""), RadioStation.MAX_URL);
        }
        // Права едут тем же пакетом: экрану они нужны только затем, чтобы не рисовать кнопку, на
        // которую сервер всё равно ответит отказом. Решает по-прежнему сервер.
        buf.writeBoolean(CarRadio.maySetUrl(player));

        Platform.get().serverSendPacket(player, Automobility.rl("radio_stations"), buf);
    }

    public static void sendSyncAutomobileAttachmentsPacket(AutomobileEntity entity, ServerPlayer player) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(entity.getId());
        buf.writeUtf(entity.getRearAttachmentType().id().toString());
        buf.writeUtf(entity.getFrontAttachmentType().id().toString());
        Platform.get().serverSendPacket(player, Automobility.rl("sync_automobile_attachments"), buf);
    }

    public static void sendBannerPostAttachmentUpdatePacket(AutomobileEntity entity, DyeColor baseColor, ListTag patterns, ServerPlayer player) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());

        if (entity.getRearAttachment() instanceof BannerPostRearAttachment) {
            buf.writeInt(entity.getId());
            if (baseColor != null) {
                buf.writeBoolean(true);
                buf.writeVarInt(baseColor.getId());
                var nbt = new CompoundTag();
                nbt.put("Patterns", patterns != null ? patterns : new ListTag());
                buf.writeNbt(nbt);
            } else {
                buf.writeBoolean(false);
            }
            Platform.get().serverSendPacket(player, Automobility.rl("update_banner_post"), buf);
        }
    }

    public static void sendExtendableAttachmentUpdatePacket(AutomobileEntity entity, boolean extended, ServerPlayer player) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());

        if (entity.getRearAttachment() instanceof ExtendableRearAttachment) {
            buf.writeInt(entity.getId());
            buf.writeBoolean(extended);
            Platform.get().serverSendPacket(player, Automobility.rl("update_extendable_attachment"), buf);
        }
    }

    public static void init() {
        CommonPackets.registerReceiver(Automobility.rl("sync_automobile_data"), (server, player, buf) -> {
            var dup = new FriendlyByteBuf(buf.copy());
            int entityId = dup.readInt();
            server.execute(() -> {
                // canControl, а не isDriving: сидеть за рулём мало, нужен ещё ключ. Отбрасывать
                // пакет обязательно, иначе ключ спрашивался бы только у честного клиента.
                if (player.level().getEntity(entityId) instanceof AutomobileEntity automobile && automobile.canControl(player)) {
                    automobile.readSyncStateData(dup);
                    automobile.markDirty();
                }
            });
        });
        // Замок из меню водителя. Условия те же, что и у ключа снаружи: в машине можно сидеть
        // пассажиром, но щёлкать замком — только с ключом, иначе подсевший попутчик запирал бы
        // машину от её же хозяина.
        CommonPackets.registerReceiver(Automobility.rl("toggle_lock"), (server, player, buf) -> {
            int entityId = buf.readInt();
            server.execute(() -> {
                if (!(player.level().getEntity(entityId) instanceof AutomobileEntity automobile)) {
                    return;
                }

                // Машину берём не по одному лишь идентификатору: без проверки «игрок в ней сидит»
                // этот пакет запирал бы любую машину на сервере с любого расстояния.
                if (player.getVehicle() != automobile || !VehicleLock.mayLock(automobile, player)) {
                    player.displayClientMessage(Component.translatable("dialog.automobility.lock.denied")
                            .withStyle(ChatFormatting.RED), true);
                    return;
                }

                boolean locked = !automobile.isLocked();
                automobile.setLocked(locked);
                player.displayClientMessage(Component.translatable(locked
                                ? "dialog.automobility.key.locked" : "dialog.automobility.key.unlocked",
                        automobile.getPlate()).withStyle(ChatFormatting.GOLD), true);
            });
        });
        // Пересадка из меню водителя. Номер места приходит от клиента, поэтому проверяется здесь
        // всё: что игрок вообще в этой машине, что место есть, что оно свободно и что замок пускает
        // его туда. Без последнего пересадка стала бы обходом замка: подсел в отпертую машину,
        // пересел за руль, уехал.
        CommonPackets.registerReceiver(Automobility.rl("select_seat"), (server, player, buf) -> {
            int entityId = buf.readInt();
            int seat = buf.readVarInt();
            server.execute(() -> {
                if (!(player.level().getEntity(entityId) instanceof AutomobileEntity automobile)) {
                    return;
                }

                if (player.getVehicle() != automobile || !automobile.moveSeat(player, seat)) {
                    player.displayClientMessage(Component.translatable("dialog.automobility.seat.denied")
                            .withStyle(ChatFormatting.RED), true);
                    return;
                }

                player.displayClientMessage(Component.translatable("dialog.automobility.seat.moved",
                        Seats.name(automobile, seat)).withStyle(ChatFormatting.GOLD), true);
            });
        });
        // Настройка приёмника из экрана радио. Всё, что здесь приходит от клиента, — «чего хочет
        // игрок»; вправе ли он этого хотеть, решается тут и только тут.
        CommonPackets.registerReceiver(Automobility.rl("set_radio"), (server, player, buf) -> {
            int entityId = buf.readInt();
            int mode = buf.readVarInt();
            String value = buf.readUtf(RadioStation.MAX_URL);
            float volume = buf.readFloat();
            server.execute(() -> {
                if (!(player.level().getEntity(entityId) instanceof AutomobileEntity automobile)) {
                    return;
                }

                // «Сидит в этой машине» — единственное условие для станции из конфига: тот, кто в
                // неё попал, уже прошёл замок. Без этой проверки пакет переключал бы радио в любой
                // машине сервера с любого расстояния.
                if (!CarRadio.mayTune(automobile, player)) {
                    player.displayClientMessage(Component.translatable("dialog.automobility.radio.denied")
                            .withStyle(ChatFormatting.RED), true);
                    return;
                }

                automobile.setRadioVolume(volume);
                if (mode == RADIO_VOLUME) {
                    return; // ползунок и так виден игроку — сообщение здесь было бы спамом
                }

                if (mode == RADIO_URL) {
                    // Произвольный адрес уезжает на клиенты всех, кто рядом, и заставляет их
                    // ходить на названный хост. Поэтому — оператор, и проверка именно здесь, а не
                    // только в отрисовке кнопки: кнопки у поддельного клиента может не быть вовсе.
                    if (!CarRadio.maySetUrl(player)) {
                        player.displayClientMessage(Component.translatable("dialog.automobility.radio.urlDenied")
                                .withStyle(ChatFormatting.RED), true);
                        return;
                    }
                    if (!CarRadio.tuneUrl(automobile, value)) {
                        player.displayClientMessage(Component.translatable("dialog.automobility.radio.badUrl")
                                .withStyle(ChatFormatting.RED), true);
                        return;
                    }
                    player.displayClientMessage(Component.translatable("dialog.automobility.radio.tuned",
                            CarRadio.describe(automobile)).withStyle(ChatFormatting.GOLD), true);
                    return;
                }

                if (mode == RADIO_STATION && !CarRadio.tune(automobile, value)) {
                    player.displayClientMessage(Component.translatable("dialog.automobility.radio.unknown", value)
                            .withStyle(ChatFormatting.RED), true);
                    return;
                }
                if (mode == RADIO_OFF) {
                    CarRadio.tune(automobile, "");
                }
                player.displayClientMessage(Component.translatable("dialog.automobility.radio.tuned",
                        CarRadio.describe(automobile)).withStyle(ChatFormatting.GOLD), true);
            });
        });
        CommonPackets.registerReceiver(Automobility.rl("request_sync_automobile_components"), (server, player, buf) -> {
            int entityId = buf.readInt();
            server.execute(() -> {
                if (player.level().getEntity(entityId) instanceof AutomobileEntity automobile) {
                    sendSyncAutomobileAttachmentsPacket(automobile, player);

                    var fAtt = automobile.getFrontAttachment();
                    if (fAtt != null) fAtt.updatePacketRequested(player);

                    var rAtt = automobile.getRearAttachment();
                    if (rAtt != null) rAtt.updatePacketRequested(player);
                }
            });
        });
    }
}
