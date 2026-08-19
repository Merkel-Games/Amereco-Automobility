package io.github.foundationgames.automobility.chassis;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.sound.AutomobileSoundInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

/**
 * Шелест колёс молчаливой техники — то, что звучит вместо двигателя.
 *
 * <p><b>Почему не молчание.</b> Тишину игрок читает как поломку: до этой фазы всякая едущая машина
 * гудела, и беззвучно катящийся велосипед выглядел бы недоделанным, а на сервере — ещё и опаснее,
 * потому что подъехавшего сзади не слышно.</p>
 *
 * <p><b>Почему громкость от скорости, а не единица.</b> У двигателя громкость постоянна — он ревёт
 * и на холостом ходу. Колёса же по определению звучат ровно настолько, насколько крутятся;
 * стоящий велосипед с ровным шелестом был бы враньём про источник звука.</p>
 *
 * <p>Живёт в клиентском коде: сюда попадают только через {@code AutomobilityClient}, сервер этот
 * класс не грузит.</p>
 */
public class ChassisRollingSound extends AutomobileSoundInstance {

    public ChassisRollingSound(Minecraft client, AutomobileEntity automobile) {
        super(Chassis.of(automobile).rollingSound().get(), client, automobile);
    }

    @Override
    protected boolean canPlay(AutomobileEntity automobile) {
        // Профиль спрашивается каждый тик, а не запоминается: рама машины меняется на ходу — её
        // перебирают на сборочном столе, — и снятый с велосипеда шелест обязан замолчать сразу.
        return automobile.engineRunning() && Chassis.of(automobile).silent();
    }

    @Override
    protected float getPitch(AutomobileEntity automobile) {
        return 0.75f + Mth.clamp(Math.abs(automobile.getEffectiveSpeed()) * 0.9f, 0, 0.6f);
    }

    @Override
    protected float getVolume(AutomobileEntity automobile) {
        return Mth.clamp(Math.abs(automobile.getEffectiveSpeed()) * 2.4f, 0, 0.85f);
    }

    /**
     * Слышно ближе, чем двигатель: велосипед за восемнадцать метров не слышно и в жизни, а на
     * стоянке из десятка велосипедов общий шелест перекрыл бы всё остальное.
     */
    @Override
    protected float audibleDistance() {
        return 10;
    }
}
