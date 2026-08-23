package io.github.foundationgames.automobility.mixin;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Посадка седока на технике, которой ванильная отрисовка не предусмотрена: стойка и разворот корпуса.
 *
 * <p><b>Почему миксин, а не поле сущности.</b> Ваниль решает вопрос «сидит ли седок» одним
 * выражением {@code model.riding = entity.isPassenger()} прямо в отрисовке — без единой развилки на
 * то, <i>чем</i> он едет. Спросить об этом транспорт негде: метода вроде {@code shouldRiderSit} в
 * 1.20.1 у {@code Entity} ещё нет, он появится только в следующих версиях. Поэтому единственная
 * точка, где можно ответить «на этой технике стоят», — сама запись поля.</p>
 *
 * <p><b>Почему {@code riding}, а не поза ног напрямую.</b> Тот же флаг заодно приподнимает руки —
 * жест держащегося за руль. Скейтеру он тоже не нужен, так что гасить надо именно флаг целиком, а
 * не подправлять углы ног после ванильной анимации: иначе руки остались бы на несуществующем руле.</p>
 *
 * <p>Правка клиентская и только внешняя: сервер о позе не знает вовсе, а хитбокс седока и точка
 * посадки не меняются — стоящий на доске занимает ровно то же место, что и сидящий.</p>
 */
@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererMixin {

    @Redirect(
            method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/model/EntityModel;riding:Z", opcode = Opcodes.PUTFIELD)
    )
    private void automobility$standWhereOneStands(EntityModel<?> model, boolean riding,
                                                  LivingEntity entity, float yaw, float tickDelta,
                                                  PoseStack pose, MultiBufferSource buffers, int light) {
        model.riding = riding && !automobility$standsUp(entity);
    }

    /**
     * Разворот корпуса по ходу машины — для шасси, где седок держится за руль.
     *
     * <p><b>Почему в отрисовке, а не на сущности.</b> Ваниль умеет разворачивать седока за ездовым
     * животным — вот этим самым выражением, чуть ниже по методу, — но развилка там написана под
     * {@code instanceof LivingEntity}, и машина в неё не попадает. Прибивать вместо этого поле
     * {@code yBodyRot} каждый тик — как делалось до этой правки — значит писать в него третьим:
     * машина уже доворачивает корпус вслед за собой, ваниль уже тянет его обратно к взгляду, а
     * снимок для межтиковой интерполяции ложится между ними. Отсюда была дрожь ровно в размер
     * поворота руля.</p>
     *
     * <p>Здесь же вопрос решается один раз и в единственном месте, которое им интересуется. Берётся
     * <i>сглаженный</i> угол машины — тот самый, которым нарисована и сама рама, — так что седок и
     * техника под ним заведомо смотрят в одну сторону в любом кадре, а не только на границе тика.</p>
     *
     * <p>Голову это не трогает: ниже по методу она считается как разница с корпусом, а насколько
     * далеко ей позволено отвернуться, решает подрезка взгляда на самой машине.</p>
     */
    @Redirect(
            method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F", ordinal = 0)
    )
    private float automobility$bodyFollowsChassis(float tickDelta, float from, float to,
                                                  LivingEntity entity, float entityYaw, float unused,
                                                  PoseStack pose, MultiBufferSource buffers, int light) {
        if (entity.getVehicle() instanceof AutomobileEntity automobile
                && automobile.getChassis().lockBodyForward()) {
            return automobile.getAutomobileYaw(tickDelta);
        }

        return Mth.rotLerp(tickDelta, from, to);
    }

    private static boolean automobility$standsUp(LivingEntity entity) {
        return entity.getVehicle() instanceof AutomobileEntity automobile
                && automobile.getChassis().standing();
    }
}
