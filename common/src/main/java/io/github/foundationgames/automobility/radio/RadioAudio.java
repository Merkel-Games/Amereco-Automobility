package io.github.foundationgames.automobility.radio;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.sound.RadioSoundInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Клиентское хозяйство приёмников: что сейчас звучит, где стоит источник и когда пора замолчать.
 *
 * <p><b>Ключ — станция, а не машина.</b> Десять машин, слушающих одну станцию, дают один
 * декодер и один источник звука, поставленный туда, где стоит ближайшая из них. Разница между
 * «десять машин» и «одна» — это десять записей в карте позиций, а не десять сетевых соединений.
 * Решение и число {@link #AUDIBLE_BLOCKS} взяты у {@code Amereco-TV}, где та же задача решается
 * для телевизоров; двадцать четыре блока — это городской квартал, а не тридцать два, на которых
 * настаивают автосимуляторы: в плотной застройке радио с тридцати двух блоков слышно сквозь два
 * дома.</p>
 *
 * <p><b>Два разных способа играть, и главный из них — ванильный.</b> У станции может не быть
 * ничего, кроме имени звукового события: тогда играет обычная музыкальная пластинка ванильным
 * механизмом, и никакого декодера для этого не нужно вовсе. Интернет-поток — надстройка, которой
 * в публичной сборке может не быть; тогда станция звучит пластинкой, а экран радио честно
 * пишет, почему вещания нет.</p>
 *
 * <p>Всё здесь живёт в игровом потоке клиента — том же, в котором работает OpenAL. Отдельной
 * синхронизации нет и не нужно; в своих потоках крутятся только декодеры за {@link PcmSource}.</p>
 */
public final class RadioAudio {

    /** Докуда слышно машину с включённым радио. То же число стоит порогом затухания в OpenAL. */
    public static final double AUDIBLE_BLOCKS = 24.0;
    private static final double AUDIBLE_SQ = AUDIBLE_BLOCKS * AUDIBLE_BLOCKS;

    /** Сколько поток живёт после того, как его перестали слышать. */
    private static final long IDLE_MS = 3000;

    /** Всё, что нужно одному играющему потоку. */
    private static final class Stream {
        final PcmSource source;
        final RadioSink sink;

        long lastSeenMs;
        Vec3 nearest;
        float volume = 1;

        double pendingSq = Double.MAX_VALUE;
        Vec3 pending;
        float pendingVolume = 1;

        Stream(PcmSource source, RadioSink sink) {
            this.source = source;
            this.sink = sink;
        }
    }

    private static final Map<String, Stream> STREAMS = new HashMap<>();
    private static final Map<Integer, RadioSoundInstance> VANILLA = new HashMap<>();

    /**
     * Когда последний раз не удалось открыть источник под таким ключом.
     *
     * <p>Без этого битая дорожка или недоступный адрес пробовались бы заново каждый тик — двадцать
     * попыток и двадцать строк в журнале в секунду. Повтор нужен (сеть возвращается, файл
     * дописывают), но раз в несколько секунд, а не двадцать раз.</p>
     */
    private static final Map<String, Long> FAILED = new HashMap<>();
    private static final long RETRY_MS = 5000;

    /** Тик, на котором последний раз сводили накопленное. Позиции копятся в течение тика. */
    private static long lastTick = Long.MIN_VALUE;

    private RadioAudio() {
    }

    /**
     * Клиентский тик мира. Зовётся платформой, и это не дубликат {@link #carTick}.
     *
     * <p>Свести накопленное надо и тогда, когда машин в поле зрения не осталось вовсе: игрок
     * уехал, чанк выгрузился, машину разобрали. Если бы сведение жило только внутри
     * {@link #carTick}, последний поток остался бы играть навсегда — его некому было бы
     * погасить.</p>
     */
    public static void clientTick() {
        var client = Minecraft.getInstance();
        if (client.level == null) {
            return;
        }
        flushIfNewTick(client.level.getGameTime());
    }

    /**
     * Клиентский тик одной загруженной машины. Зовётся из самой машины — так же, как зовутся
     * звуки двигателя и заноса, через статический крючок, назначенный клиентской точкой входа.
     */
    public static void carTick(AutomobileEntity automobile) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) {
            return;
        }
        flushIfNewTick(client.level.getGameTime());

        var target = targetFor(automobile, client);
        if (target == null) {
            return;
        }

        var pos = automobile.position();
        double distSq = pos.distanceToSqr(client.player.position());
        if (distSq > AUDIBLE_SQ) {
            return;
        }

        if (target.event() != null) {
            ensureVanilla(client, automobile, target);
            return;
        }

        var stream = STREAMS.get(target.key());
        if (stream == null) {
            long now = System.currentTimeMillis();
            var failedAt = FAILED.get(target.key());
            if (failedAt != null && now - failedAt < RETRY_MS) {
                return;
            }
            stream = open(target);
            if (stream == null) {
                FAILED.put(target.key(), now);
                return;
            }
            FAILED.remove(target.key());
            STREAMS.put(target.key(), stream);
        }

        stream.lastSeenMs = System.currentTimeMillis();
        if (distSq < stream.pendingSq) {
            stream.pendingSq = distSq;
            stream.pending = pos;
            stream.pendingVolume = automobile.getRadioVolume();
        }
    }

    /**
     * Годится ли ещё звуковое событие, заведённое этой машине под таким ключом.
     *
     * <p>Спрашивает сам звук, каждый тик. Иначе выключенное радио, смена станции и включённая
     * своя папка не глушили бы уже играющую пластинку: ванильный звук, однажды запущенный, живёт
     * до тех пор, пока сам не решит замолчать.</p>
     */
    public static boolean stillWanted(AutomobileEntity automobile, String key) {
        var client = Minecraft.getInstance();
        if (client.player == null) {
            return false;
        }
        var target = targetFor(automobile, client);
        return target != null && target.event() != null && target.key().equals(key);
    }

    /** Выключить всё: выход из мира, смена сервера, закрытие игры. */
    public static void shutdown() {
        for (var stream : STREAMS.values()) {
            close(stream);
        }
        STREAMS.clear();
        VANILLA.clear();
        FAILED.clear();
        lastTick = Long.MIN_VALUE;
    }

    // ----- Что играть -----------------------------------------------------------------

    /**
     * Что этот клиент должен играть для этой машины.
     *
     * <p>Своя папка спрашивается первой и только у того, кто в машине сидит: она заменяет собой
     * станцию, а не подмешивается к ней, и заменяет только у себя. Сосед в той же машине
     * по-прежнему слышит то, что стоит в приёмнике.</p>
     */
    private static @Nullable Target targetFor(AutomobileEntity automobile, Minecraft client) {
        if (client.player != null && client.player.getVehicle() == automobile
                && ClientRadio.localFolderOn()) {
            var file = ClientRadio.currentTrack();
            if (file != null) {
                return new Target("local:" + file.getFileName(), null, file);
            }
        }

        String url = automobile.getRadioUrl();
        if (!url.isEmpty()) {
            // Ключ по адресу, а не по машине: две машины на одном адресе — один декодер.
            return Platform.get().radioStreamsAvailable()
                    ? new Target("url:" + url, null, null, url) : null;
        }

        String id = automobile.getRadioStation();
        if (id.isEmpty()) {
            return null;
        }
        var station = ClientRadio.byId(id);
        if (station == null) {
            return null; // сервер такой станции не присылал — играть нечего
        }
        if (station.hasStream() && Platform.get().radioStreamsAvailable()) {
            return new Target("station:" + id, null, null, station.url());
        }
        var event = station.sound().map(RadioAudio::soundEvent).orElse(null);
        return event == null ? null : new Target("station:" + id, event, null);
    }

    private static @Nullable SoundEvent soundEvent(ResourceLocation id) {
        return BuiltInRegistries.SOUND_EVENT.get(id);
    }

    // ----- Ванильные события ----------------------------------------------------------

    private static void ensureVanilla(Minecraft client, AutomobileEntity automobile, Target target) {
        var existing = VANILLA.get(automobile.getId());
        if (existing != null && client.getSoundManager().isActive(existing)) {
            return;
        }
        var sound = new RadioSoundInstance(client, automobile, target.event(), target.key());
        VANILLA.put(automobile.getId(), sound);
        client.getSoundManager().play(sound);
    }

    // ----- Потоки ---------------------------------------------------------------------

    private static @Nullable Stream open(Target target) {
        if (!RadioSink.available()) {
            return null;
        }

        PcmSource source = null;
        if (target.file() != null) {
            source = ClientRadio.vanillaTrack(target.file())
                    ? OggFileSource.open(target.file())
                    : Platform.get().openRadioStream(target.key(),
                            target.file().toAbsolutePath().toString());
        } else if (target.url() != null) {
            source = Platform.get().openRadioStream(target.key(), target.url());
        }
        if (source == null) {
            return null;
        }

        var sink = new RadioSink(target.key(), source.sampleRate());
        if (!sink.init()) {
            source.close();
            return null;
        }
        Automobility.LOG.info("Радио: «{}» включено", target.key());
        return new Stream(source, sink);
    }

    /**
     * Сводит накопленное за прошлый тик и обслуживает очереди OpenAL.
     *
     * <p>Раз в тик, а не на каждой машине: машины тикают по очереди, и «ближайшая» известна
     * только тогда, когда прошли все. Отсюда же и один тик задержки у положения источника —
     * на слух он неотличим, а альтернативой был бы отдельный обход всех машин каждый тик.</p>
     */
    private static void flushIfNewTick(long gameTime) {
        if (gameTime == lastTick) {
            return;
        }
        lastTick = gameTime;

        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Stream>> it = STREAMS.entrySet().iterator();
        while (it.hasNext()) {
            var pair = it.next();
            var stream = pair.getValue();

            stream.nearest = stream.pending;
            stream.volume = stream.pendingVolume;
            stream.pending = null;
            stream.pendingSq = Double.MAX_VALUE;

            if (now - stream.lastSeenMs > IDLE_MS || !stream.source.alive() || stream.sink.broken()) {
                Automobility.LOG.info("Радио: «{}» выключено", pair.getKey());
                close(stream);
                it.remove();
                continue;
            }
            pump(stream);
        }
    }

    private static void pump(Stream stream) {
        stream.sink.pump();
        if (stream.nearest == null) {
            // Слушателя рядом нет. Звук глушим и выбрасываем накопленное: иначе оно «догонит»
            // с опозданием, когда игрок вернётся, и радио заиграет прошлое.
            stream.sink.updateVolume(0);
            while (stream.source.next() != null) {
                // просто выбрасываем
            }
            return;
        }

        stream.sink.setPosition(stream.nearest.x, stream.nearest.y, stream.nearest.z);
        stream.sink.updateVolume(stream.volume);
        while (stream.sink.hasRoom()) {
            var chunk = stream.source.next();
            if (chunk == null) {
                break;
            }
            stream.sink.enqueue(chunk);
        }
    }

    private static void close(Stream stream) {
        stream.sink.close();
        stream.source.close();
    }

    /**
     * @param key   по чему склеиваются слушатели одного и того же
     * @param event ванильное звуковое событие, если играет оно
     * @param file  дорожка из своей папки, если играет она
     * @param url   сетевой адрес, если играет он
     */
    private record Target(String key, @Nullable SoundEvent event, @Nullable Path file,
                          @Nullable String url) {
        Target(String key, @Nullable SoundEvent event, @Nullable Path file) {
            this(key, event, file, null);
        }
    }
}
