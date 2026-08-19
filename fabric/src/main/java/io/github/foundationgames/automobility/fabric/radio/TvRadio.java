package io.github.foundationgames.automobility.fabric.radio;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.radio.PcmSource;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * Необязательная привязка к {@code Amereco-TV}: его декодером играются интернет-станции.
 *
 * <p><b>Почему чужой декодер, а не свой.</b> Разбор HLS, mp3 и AAC — это FFmpeg, то есть
 * десятки мегабайт нативных библиотек и вся возня с их доставкой под каждую платформу. Всё это
 * уже сделано один раз в {@code Amereco-TV}, и вторая копия той же подсистемы внутри публичного
 * мода утяжелила бы его вдвое ради того, что у нас и так есть. Мода нет — коннектор молчит,
 * радио играет ванильными звуковыми событиями, и это основной путь, а не запасной.</p>
 *
 * <p><b>Почему через отражение, а не {@code modCompileOnly}.</b> Форма коннектора, принятая в
 * монорепе, — {@code modCompileOnly} плюс {@code isModLoaded} плюс {@code suggests}, и здесь
 * соблюдены второе и третье. Первое не выполнимо: {@code Amereco-TV} не выложен ни в один
 * репозиторий Maven, а Automobility — публичный мод, который клонируют отдельно, и сослаться на
 * jar соседнего каталога значило бы сломать сборку у всех, кроме нас. Отражение здесь не
 * компромисс, а точный инструмент: вся нужная часть {@code Amereco-TV} — это конструктор от двух
 * строк и пять методов без единого типа Minecraft, поэтому ни маппинги, ни версия игры на неё не
 * влияют, и ошибиться в имени можно ровно один раз — при первом же запуске с установленным
 * модом.</p>
 *
 * <p><b>Пока нативы качаются, коннектор считается недоступным.</b> {@code NativeLoader} тянет
 * FFmpeg из сети при первом обращении, и это минуты. Всё это время станция играет своим
 * ванильным событием, а когда декодер поднимется — переключается на поток. Обратный порядок
 * (молчать в ожидании) выглядел бы поломкой.</p>
 */
public final class TvRadio {

    /** Идентификатор мода из его {@code fabric.mod.json}. */
    private static final String MOD_ID = "amerecotv";

    private static final String NATIVE_LOADER = "ru.amereco.tv.client.media.NativeLoader";
    private static final String CHANNEL_STREAM = "ru.amereco.tv.client.media.ChannelStream";
    private static final String PCM_CHUNK = "ru.amereco.tv.client.media.PcmChunk";

    private static volatile Api api;
    private static volatile boolean resolved;

    private TvRadio() {
    }

    /** Готов ли декодер прямо сейчас. Заодно запускает подготовку нативов, если она не шла. */
    public static boolean available() {
        var found = api();
        if (found == null) {
            return false;
        }
        try {
            return (boolean) found.ensure.invoke(null);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Строка для экрана радио: есть ли вещание и почему нет. */
    public static Component status() {
        if (!FabricLoader.getInstance().isModLoaded(MOD_ID)) {
            return Component.translatable("screen.automobility.radio.noDecoder");
        }
        var found = api();
        if (found == null) {
            return Component.translatable("screen.automobility.radio.decoderBroken");
        }
        if (available()) {
            return Component.translatable("screen.automobility.radio.decoderReady");
        }
        String detail;
        try {
            detail = String.valueOf(found.detail.invoke(null));
        } catch (Throwable t) {
            detail = "";
        }
        return Component.translatable("screen.automobility.radio.decoderLoading", detail);
    }

    /** Открывает поток. {@code null} — декодера нет или он отказался. */
    public static @Nullable PcmSource open(String key, String source) {
        var found = api();
        if (found == null || !available()) {
            return null;
        }
        try {
            Object stream = found.streamCtor.newInstance(key, source);
            found.setAudioWanted.invoke(stream, true);
            found.start.invoke(stream);
            return new TvSource(found, stream);
        } catch (Throwable t) {
            Automobility.LOG.warn("Радио: Amereco-TV не открыл поток «{}»", key, t);
            return null;
        }
    }

    // ----- Разбор чужого API ----------------------------------------------------------

    private static @Nullable Api api() {
        if (resolved) {
            return api;
        }
        return resolve();
    }

    private static synchronized @Nullable Api resolve() {
        if (resolved) {
            return api;
        }
        resolved = true;

        // На выделенном сервере классы Amereco-TV помечены клиентскими и вырезаны загрузчиком:
        // спрашивать про них там бессмысленно, а лишняя строка в журнале сервера — вредна.
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT
                || !FabricLoader.getInstance().isModLoaded(MOD_ID)) {
            return null;
        }

        try {
            var loader = TvRadio.class.getClassLoader();
            var nativeLoader = Class.forName(NATIVE_LOADER, false, loader);
            var channelStream = Class.forName(CHANNEL_STREAM, false, loader);
            var pcmChunk = Class.forName(PCM_CHUNK, false, loader);

            api = new Api(
                    nativeLoader.getMethod("ensure"),
                    nativeLoader.getMethod("detail"),
                    channelStream.getConstructor(String.class, String.class),
                    channelStream.getMethod("setAudioWanted", boolean.class),
                    channelStream.getMethod("start"),
                    channelStream.getMethod("stop"),
                    channelStream.getMethod("running"),
                    channelStream.getMethod("pollAudio"),
                    pcmChunk.getMethod("pcm"),
                    channelStream.getField("AUDIO_RATE").getInt(null));
            Automobility.LOG.info("Радио: интернет-станции играет Amereco-TV ({} Гц)", api.audioRate);
        } catch (Throwable t) {
            // Мод есть, а API не то — значит он несовместимой версии. Это не повод не запуститься:
            // радио остаётся на ванильных событиях, а причина уходит в журнал ровно один раз.
            Automobility.LOG.warn("Радио: Amereco-TV найден, но его декодер не подошёл — "
                    + "интернет-станции недоступны", t);
            api = null;
        }
        return api;
    }

    private record Api(Method ensure, Method detail, Constructor<?> streamCtor,
                       Method setAudioWanted, Method start, Method stop, Method running,
                       Method pollAudio, Method pcm, int audioRate) {
    }

    /**
     * Поток {@code Amereco-TV}, прикинувшийся источником звука.
     *
     * <p>Декодирование идёт в потоке самого {@code ChannelStream}, здесь только перекладывание
     * готовых кусков. Буфер один и переиспользуется — ровно то, что обещает {@link PcmSource}:
     * отданный кусок годен до следующего вызова.</p>
     */
    private static final class TvSource implements PcmSource {
        private final Api api;
        private final Object stream;
        private ByteBuffer buffer = ByteBuffer.allocateDirect(8192);
        private boolean closed;

        TvSource(Api api, Object stream) {
            this.api = api;
            this.stream = stream;
        }

        @Override
        public int sampleRate() {
            return this.api.audioRate();
        }

        @Override
        public @Nullable ByteBuffer next() {
            if (this.closed) {
                return null;
            }
            try {
                Object chunk = this.api.pollAudio().invoke(this.stream);
                if (chunk == null) {
                    return null;
                }
                byte[] pcm = (byte[]) this.api.pcm().invoke(chunk);
                if (pcm == null || pcm.length == 0) {
                    return null;
                }
                if (this.buffer.capacity() < pcm.length) {
                    this.buffer = ByteBuffer.allocateDirect(pcm.length);
                }
                this.buffer.clear();
                this.buffer.put(pcm);
                this.buffer.flip();
                return this.buffer;
            } catch (Throwable t) {
                this.closed = true;
                return null;
            }
        }

        @Override
        public boolean alive() {
            if (this.closed) {
                return false;
            }
            try {
                return (boolean) this.api.running().invoke(this.stream);
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public void close() {
            if (this.closed) {
                return;
            }
            this.closed = true;
            try {
                this.api.stop().invoke(this.stream);
            } catch (Throwable ignored) {
                // Игра закрывается либо мод выгружен — жаловаться уже некуда и некому.
            }
        }
    }
}
