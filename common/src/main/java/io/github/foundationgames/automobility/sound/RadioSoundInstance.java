package io.github.foundationgames.automobility.sound;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.radio.RadioAudio;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;

/**
 * Радио, играющее ванильным звуковым событием, — то, как приёмник звучит в голой сборке.
 *
 * <p><b>Почему это основной путь, а не запасной.</b> Мод публичный, и рассчитывать он вправе
 * только на то, что есть в самой игре. Музыкальные пластинки есть у каждого; интернет-вещание —
 * надстройка, которой у большинства не будет. Поэтому станция без потока играет пластинкой и
 * ведёт себя ровно так же: слышна снаружи, затухает, глохнет при выключении приёмника.</p>
 *
 * <p><b>Почему без доплера.</b> У двигателя сдвиг высоты по скорости сближения — половина
 * узнаваемости звука. У музыки он звучит поломкой воспроизведения: проезжающая машина играла бы
 * фальшиво, а стоящая — нет. Поэтому {@link #dopplerScale()} обнулён, а не унаследован.</p>
 *
 * <p>Ключ — тот же, по которому {@link RadioAudio} решает, что этой машине играть. Звук
 * спрашивает его каждый тик и замолкает сам, как только ответ перестал совпадать: иначе
 * выключенный приёмник, смена станции и включённая своя папка оставляли бы пластинку играть.</p>
 */
public class RadioSoundInstance extends AutomobileSoundInstance {

    private final String key;

    public RadioSoundInstance(Minecraft client, AutomobileEntity automobile, SoundEvent event,
                              String key) {
        super(event, client, automobile);
        this.key = key;
    }

    @Override
    protected boolean canPlay(AutomobileEntity automobile) {
        return RadioAudio.stillWanted(automobile, this.key);
    }

    @Override
    protected float getPitch(AutomobileEntity automobile) {
        return 1;
    }

    @Override
    protected float getVolume(AutomobileEntity automobile) {
        return automobile.getRadioVolume();
    }

    @Override
    protected double dopplerScale() {
        return 0;
    }

    /**
     * То же число, что и у потоков, — {@link RadioAudio#AUDIBLE_BLOCKS}. Радио обязано быть
     * слышно одинаково независимо от того, каким способом эта конкретная станция играет:
     * иначе одна и та же машина была бы слышна с разного расстояния у разных игроков.
     */
    @Override
    protected float audibleDistance() {
        return (float) RadioAudio.AUDIBLE_BLOCKS;
    }
}
