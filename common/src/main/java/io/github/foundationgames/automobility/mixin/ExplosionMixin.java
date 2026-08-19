package io.github.foundationgames.automobility.mixin;

import io.github.foundationgames.automobility.damage.CrashDamage;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Крючок, которым взрыв достаёт до машин.
 *
 * <p><b>Почему миксин, а не переопределённый {@code hurt}.</b> Машина — не {@code LivingEntity},
 * и ванильный {@code Entity#hurt} у неё ничего не делает: взрыв честно зовёт его и честно получает
 * «ничего не произошло». Переопределять {@code hurt} ради одного взрыва значило бы открыть машину
 * всем остальным источникам ванильного урона разом — кактусу, огню, стреле, — а машина ни на один
 * из них реагировать не должна.</p>
 *
 * <p>Врезка — в {@code explode()}, потому что именно он на сервере разбирается с сущностями;
 * клиентская сторона взрыва зовёт только {@code finalizeExplosion}, то есть частицы и звук. Ставим
 * в самый конец: к этому моменту ваниль уже раздала свой урон и толчки, и мод не мешает ей это
 * делать, а лишь добавляет своё.</p>
 */
@Mixin(Explosion.class)
public abstract class ExplosionMixin {

    @Shadow @Final private Level level;
    @Shadow @Final private double x;
    @Shadow @Final private double y;
    @Shadow @Final private double z;
    @Shadow @Final private float radius;

    @Inject(method = "explode", at = @At("TAIL"))
    private void automobility$damageAutomobiles(CallbackInfo ci) {
        CrashDamage.onExplosion(this.level, this.x, this.y, this.z, this.radius);
    }
}
