package io.github.foundationgames.automobility.radio;

import com.mojang.blaze3d.audio.OggAudioStream;
import io.github.foundationgames.automobility.Automobility;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.LoopingAudioStream;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Файл {@code .ogg} с диска игрока, разобранный ванильным декодером игры.
 *
 * <p><b>Почему именно ogg и почему без чужих библиотек.</b> В игре уже есть разборщик Vorbis —
 * им она играет собственные звуки, — и он доступен прямо из кода мода. Это значит, что «своя
 * папка» работает в голом моде, без единой зависимости: ни FFmpeg, ни {@code Amereco-TV} для неё
 * не нужны. Второй декодер ради mp3 утяжелил бы публичный мод десятками мегабайт ради формата,
 * который игрок и сам переведёт в ogg; поэтому mp3 и прочее играются только тогда, когда чужой
 * декодер в сборке уже есть — см. {@code Platform.openRadioStream}.</p>
 *
 * <p><b>Почему свой поток.</b> Разбор Vorbis — это чтение с диска и арифметика с плавающей
 * точкой на каждый сэмпл. В игровом потоке это заметное подтормаживание раз в тик, поэтому
 * декодирование живёт в своём демоне, а игровой поток забирает готовое из очереди и никогда не
 * ждёт.</p>
 *
 * <p>Файл проигрывается по кругу: {@link LoopingAudioStream} переоткрывает его сам, дойдя до
 * конца. Так и задумано — приёмник, замолкающий через три минуты, читался бы как поломка, а
 * следующую дорожку игрок выбирает сам.</p>
 */
public final class OggFileSource implements PcmSource {

    /** Столько сэмплов просим у декодера за раз: ~85 мс при 48 кГц. */
    private static final int CHUNK_BYTES = 8192;
    /** Кусков в очереди — около секунды. Больше значит только задержку на смене дорожки. */
    private static final int QUEUE = 12;

    private final Path path;
    private final BlockingQueue<ByteBuffer> ready = new ArrayBlockingQueue<>(QUEUE);

    private volatile boolean running = true;
    private volatile int sampleRate = 48_000;
    private volatile boolean opened;

    private Thread worker;

    private OggFileSource(Path path) {
        this.path = path;
    }

    /**
     * Открывает файл и запускает разбор. Возвращает {@code null}, если файл не читается: битая
     * дорожка в папке игрока не должна ронять приёмник, она просто не заиграет.
     */
    public static @Nullable OggFileSource open(Path path) {
        var source = new OggFileSource(path);
        try {
            // Формат читается синхронно, один раз: частота нужна приёмнику до первого куска,
            // иначе он завёл бы источник OpenAL не на той частоте и звук поехал бы по высоте.
            try (InputStream probe = new BufferedInputStream(Files.newInputStream(path))) {
                var stream = new OggAudioStream(probe);
                source.sampleRate = (int) stream.getFormat().getSampleRate();
                stream.close();
            }
        } catch (Throwable t) {
            Automobility.LOG.warn("Радио: дорожка {} не читается ({})", path.getFileName(), t.toString());
            return null;
        }

        source.opened = true;
        source.worker = new Thread(source::run, "automobility-radio-ogg");
        source.worker.setDaemon(true);
        source.worker.start();
        return source;
    }

    @Override
    public int sampleRate() {
        return this.sampleRate;
    }

    @Override
    public @Nullable ByteBuffer next() {
        return this.ready.poll();
    }

    @Override
    public boolean alive() {
        return this.running && this.opened;
    }

    @Override
    public void close() {
        this.running = false;
        if (this.worker != null) {
            this.worker.interrupt();
        }
        this.ready.clear();
    }

    private void run() {
        try (AudioStream stream = new LoopingAudioStream(OggAudioStream::new,
                new BufferedInputStream(Files.newInputStream(this.path)))) {
            int channels = 1;
            try {
                channels = Math.max(1, stream.getFormat().getChannels());
            } catch (Throwable ignored) {
                // Формат уже прочитан при открытии; сюда попадаем только на совсем битом файле.
            }

            while (this.running) {
                var raw = stream.read(CHUNK_BYTES * channels);
                if (raw == null || !raw.hasRemaining()) {
                    // LoopingAudioStream переоткрывает файл сам; пустой ответ значит, что и это
                    // не помогло — играть больше нечего.
                    break;
                }
                var mono = channels == 1 ? copy(raw) : downmix(raw);
                while (this.running && !this.ready.offer(mono)) {
                    // Очередь полна — слушатель ещё не забрал прошлое. Ждём, а не выбрасываем:
                    // выброшенный кусок в музыке слышен щелчком.
                    Thread.sleep(20);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            Automobility.LOG.warn("Радио: разбор {} прерван ({})", this.path.getFileName(), t.toString());
        } finally {
            this.running = false;
        }
    }

    /** Копия в свой буфер: тот, что вернул декодер, он вправе переиспользовать. */
    private static ByteBuffer copy(ByteBuffer raw) {
        var out = ByteBuffer.allocateDirect(raw.remaining()).order(ByteOrder.nativeOrder());
        out.put(raw);
        out.flip();
        return out;
    }

    /**
     * Сведение стерео в моно полусуммой.
     *
     * <p>Нужно не ради экономии: OpenAL размещает в пространстве только моно-источники, а
     * стерео играет «в голове» слушателя, без затухания. Стереофайл, отданный как есть, звучал
     * бы одинаково громко из машины и с другого конца города.</p>
     */
    private static ByteBuffer downmix(ByteBuffer raw) {
        var in = raw.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        int frames = in.remaining() / 2;
        var out = ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            int left = in.get();
            int right = in.get();
            out.putShort((short) ((left + right) / 2));
        }
        out.flip();
        return out;
    }
}
