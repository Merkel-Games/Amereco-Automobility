package io.github.foundationgames.automobility.radio;

import io.github.foundationgames.automobility.Automobility;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Звук одной станции: собственный источник OpenAL, стоящий в мире там, где машина.
 *
 * <p><b>Почему не ванильный {@code SoundInstance}.</b> Ванильный звук умеет играть только то,
 * что лежит в наборе ресурсов: событие, файл, заранее известная длина. Поток из сети и файл с
 * диска игрока не подходят под это ни одним боком, а разбирать их вручную и класть в игру можно
 * только своим источником. Ванильные события мод по-прежнему играет ванилью — см.
 * {@code RadioSoundInstance}; сюда попадает только то, чего ваниль не умеет.</p>
 *
 * <p>Контекст OpenAL берётся тот же, в котором играет весь остальной звук игры: свой не
 * создаётся, чужой не трогается. Нужен один источник и небольшая очередь буферов, которую
 * игровой поток подкладывает по мере того, как OpenAL их отыгрывает.</p>
 *
 * <p><b>Один источник на станцию, а не на машину.</b> Декодер у станции один; N источников с
 * одной и той же волной сложились бы в кашу, а не в громкий звук. Источник ставится туда, где
 * стоит ближайшая к слушателю машина этой станции.</p>
 *
 * <p>Любая ошибка OpenAL гасит станцию навсегда и пишется в лог ровно один раз: беззвучное
 * радио лучше, чем шестьдесят строк в секунду в консоли.</p>
 */
public final class RadioSink implements AutoCloseable {

    /** Буферов в очереди: около четверти секунды запаса, как у {@code Amereco-TV}. */
    private static final int BUFFERS = 10;
    /** Ближе этого громкость не растёт — иначе радио в салоне било бы по ушам. */
    private static final float REFERENCE_DISTANCE = 4.0f;

    private final String key;
    private final int sampleRate;

    private int source;
    private boolean broken;
    private boolean started;

    private final ArrayDeque<Integer> freeBuffers = new ArrayDeque<>();
    private int queued;

    private ByteBuffer staging = ByteBuffer.allocateDirect(8192);
    private float gain = -1;

    public RadioSink(String key, int sampleRate) {
        this.key = key;
        this.sampleRate = sampleRate;
    }

    /** Есть ли вообще звуковой контекст. На выделенном сервере и с {@code --nosound} его нет. */
    public static boolean available() {
        try {
            return AL.getCapabilities() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean broken() {
        return this.broken;
    }

    /** Заводит источник и пул буферов. {@code false} — звука у этой станции не будет. */
    public boolean init() {
        if (this.broken) {
            return false;
        }
        try {
            this.source = AL10.alGenSources();
            if (check("alGenSources")) {
                return false;
            }
            AL10.alSourcei(this.source, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
            AL10.alSourcei(this.source, AL10.AL_LOOPING, AL10.AL_FALSE);
            AL10.alSourcef(this.source, AL10.AL_REFERENCE_DISTANCE, REFERENCE_DISTANCE);
            AL10.alSourcef(this.source, AL10.AL_MAX_DISTANCE, (float) RadioAudio.AUDIBLE_BLOCKS);
            AL10.alSourcef(this.source, AL10.AL_ROLLOFF_FACTOR, 1.0f);
            AL10.alSourcef(this.source, AL10.AL_GAIN, 0.0f);
            for (int i = 0; i < BUFFERS; i++) {
                int buffer = AL10.alGenBuffers();
                if (check("alGenBuffers")) {
                    return false;
                }
                this.freeBuffers.add(buffer);
            }
            return true;
        } catch (Throwable t) {
            fail("не удалось завести источник", t);
            return false;
        }
    }

    /** Куда поставить источник. Координаты мировые, как у игры. */
    public void setPosition(double x, double y, double z) {
        if (this.broken) {
            return;
        }
        try {
            AL10.alSource3f(this.source, AL10.AL_POSITION, (float) x, (float) y, (float) z);
        } catch (Throwable t) {
            fail("alSource3f", t);
        }
    }

    /**
     * Громкость складывается из громкости приёмника и двух ванильных ползунков — общего и
     * «Окружения». Радио — часть обстановки, и игрок, убравший окружение, вправе ожидать, что
     * машины перестанут петь; свой источник ползунков не слушается сам, их надо учесть руками.
     */
    public void updateVolume(float wanted) {
        var client = Minecraft.getInstance();
        float value = wanted;
        if (client != null && client.options != null) {
            value *= client.options.getSoundSourceVolume(SoundSource.MASTER)
                    * client.options.getSoundSourceVolume(SoundSource.AMBIENT);
        }
        if (this.broken || Math.abs(value - this.gain) < 0.01f) {
            return;
        }
        this.gain = value;
        try {
            AL10.alSourcef(this.source, AL10.AL_GAIN, value);
        } catch (Throwable t) {
            fail("alSourcef(GAIN)", t);
        }
    }

    /** Свободен ли хоть один буфер под новый кусок звука. */
    public boolean hasRoom() {
        return !this.broken && !this.freeBuffers.isEmpty();
    }

    /** Отдать кусок звука в OpenAL. Буфер копируется здесь же — дальше он источнику не нужен. */
    public void enqueue(ByteBuffer pcm) {
        if (this.broken || this.freeBuffers.isEmpty() || pcm == null || !pcm.hasRemaining()) {
            return;
        }
        try {
            int buffer = this.freeBuffers.poll();
            int size = pcm.remaining();
            if (this.staging.capacity() < size) {
                this.staging = ByteBuffer.allocateDirect(size);
            }
            this.staging.clear();
            this.staging.put(pcm);
            this.staging.flip();

            AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, this.staging, this.sampleRate);
            if (check("alBufferData")) {
                return;
            }
            AL10.alSourceQueueBuffers(this.source, buffer);
            if (check("alSourceQueueBuffers")) {
                return;
            }
            this.queued++;
            this.started = true;
        } catch (Throwable t) {
            fail("постановка буфера в очередь", t);
        }
    }

    /**
     * Вернуть отыгранные буферы в пул и, если источник встал, запустить его заново. Вставший
     * источник с непустой очередью — это и есть «данные не поспели», и лечится он повторным
     * запуском, а не пересозданием.
     */
    public void pump() {
        if (this.broken) {
            return;
        }
        try {
            int processed = AL10.alGetSourcei(this.source, AL10.AL_BUFFERS_PROCESSED);
            while (processed-- > 0) {
                int buffer = AL10.alSourceUnqueueBuffers(this.source);
                if (check("alSourceUnqueueBuffers")) {
                    return;
                }
                this.freeBuffers.add(buffer);
                this.queued--;
            }
            if (this.started && this.queued > 0
                    && AL10.alGetSourcei(this.source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
                AL10.alSourcePlay(this.source);
            }
        } catch (Throwable t) {
            fail("обслуживание очереди", t);
        }
    }

    private boolean check(String what) {
        int error = AL10.alGetError();
        if (error != AL10.AL_NO_ERROR) {
            fail(what + " → ошибка OpenAL " + error, null);
            return true;
        }
        return false;
    }

    private void fail(String why, Throwable t) {
        if (this.broken) {
            return;
        }
        this.broken = true;
        Automobility.LOG.warn("Радио «{}» замолчало: {}", this.key, why, t);
        release();
    }

    @Override
    public void close() {
        this.broken = true;
        release();
    }

    private void release() {
        try {
            if (this.source != 0) {
                AL10.alSourceStop(this.source);
                int processed = AL10.alGetSourcei(this.source, AL10.AL_BUFFERS_PROCESSED);
                while (processed-- > 0) {
                    this.freeBuffers.add(AL10.alSourceUnqueueBuffers(this.source));
                }
                AL10.alSourcei(this.source, AL10.AL_BUFFER, 0);
                AL10.alDeleteSources(this.source);
                this.source = 0;
            }
            for (Integer buffer : this.freeBuffers) {
                AL10.alDeleteBuffers(buffer);
            }
            AL10.alGetError();
        } catch (Throwable ignored) {
            // Игра закрывается — контекста может уже не быть, и это нормально.
        }
        this.freeBuffers.clear();
        this.queued = 0;
    }
}
