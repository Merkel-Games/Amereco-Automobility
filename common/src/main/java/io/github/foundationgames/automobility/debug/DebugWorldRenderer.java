package io.github.foundationgames.automobility.debug;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.foundationgames.automobility.automobile.WheelBase;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.util.duck.CollisionArea;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Отладочная отрисовка машины поверх мира.
 *
 * <p><b>Почему всё рисуется без интерполяции</b> — по {@code position()} и {@code getYRot()}, а не
 * по сглаженным между тиками значениям. Отладка показывает то, чем считает физика, а физика знает
 * только целые тики. Сглаженная рамка красивее и врёт: она стоит там, где машины не было ни в один
 * тик, и по ней нельзя судить, задела машина стену или нет.</p>
 *
 * <p>Хитбоксы рисуются дважды: повёрнутый — тем, чем он на самом деле является, и осепараллельный —
 * тем, чем его видит ванильная система столкновений. Расхождение между ними и есть причина, по
 * которой машина цепляется за стены боком, стоя к ним под углом.</p>
 */
public final class DebugWorldRenderer {

    private static final int FRAME = 0xFFFFFFFF;
    private static final int FRAME_WALL = 0xFFFF4040;
    private static final int HITBOX = 0xFF40E0FF;
    private static final int HITBOX_AABB = 0x6040E0FF;
    private static final int COLLIDER = 0xFFFFD040;
    private static final int SLOPE_COLLIDER = 0xFFFF9020;
    private static final int VELOCITY = 0xFF40FF60;
    private static final int ADDED_VELOCITY = 0xFFFF60FF;
    private static final int DISPLACEMENT = 0xFFB060FF;
    private static final int WHEEL_GROUNDED = 0xFF40FF40;
    private static final int WHEEL_AIRBORNE = 0xFFFF8040;
    private static final int OFF_ROAD = 0xFFA07040;
    private static final int HIT = 0xFFFF2020;

    /** Перемещение за тик само по себе меньше полуметра — вектор такой длины на экране не разглядеть. */
    private static final double VELOCITY_SCALE = 10;

    /** За сколько тиков гаснет вспышка удара. Полсекунды: достаточно, чтобы заметить, и мало, чтобы
     *  не смешать два удара подряд в один. */
    private static final int HIT_FLASH_TICKS = 10;

    private DebugWorldRenderer() {
    }

    public static void render(PoseStack pose, MultiBufferSource buffers, Vec3 camera, float tickDelta) {
        if (!ClientDebugState.world()) {
            return;
        }

        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }

        double maxDistance = AutomobilityConfig.get().debugRenderDistance;
        double maxDistanceSqr = maxDistance * maxDistance;
        var lines = buffers.getBuffer(RenderType.lines());

        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof AutomobileEntity automobile
                    && automobile.position().distanceToSqr(camera) <= maxDistanceSqr) {
                renderAutomobile(pose, lines, camera, automobile);
            }
        }
    }

    private static void renderAutomobile(PoseStack pose, VertexConsumer lines, Vec3 camera,
                                         AutomobileEntity automobile) {
        var pos = automobile.position();
        var displacement = automobile.getDisplacement();

        // Тело машины: то, чем она щупает блоки в collisionStateTick. Красное — значит в этом тике
        // она упёрлась в стену; именно этот случай тормозит машину и отбрасывает её назад.
        box(pose, lines, automobile.getBoundingBox().move(-camera.x, -camera.y, -camera.z),
                automobile.isTouchingWall() ? FRAME_WALL : FRAME);

        for (var hitbox : automobile.hitboxes) {
            box(pose, lines, hitbox.getBoundingBox().move(-camera.x, -camera.y, -camera.z), HITBOX_AABB);
        }

        // Собственные координаты машины — та же цепочка преобразований, что и в
        // localPosToWorldSpace: сдвиг, наклон подвески, поворот кузова.
        pose.pushPose();
        pose.translate(pos.x() - camera.x, displacement.getVertical(1) - camera.y, pos.z() - camera.z);

        var angular = new Quaternionf();
        displacement.getAngular(1, angular);
        pose.mulPose(angular);
        pose.mulPose(Axis.YP.rotationDegrees(-automobile.getYRot()));

        for (var hitbox : automobile.hitboxes) {
            var origin = hitbox.boxOrigin();
            double halfWidth = hitbox.width() * 0.5;
            double halfHeight = hitbox.height() * 0.5;
            box(pose, lines, new AABB(
                    origin.x() - halfWidth, origin.y() - halfHeight, origin.z() - halfWidth,
                    origin.x() + halfWidth, origin.y() + halfHeight, origin.z() + halfWidth), HITBOX);
        }

        renderWheelSupport(pose, lines, automobile);
        pose.popPose();

        renderColliders(pose, lines, camera, automobile);
        renderVectors(pose, lines, camera, automobile, pos);
        renderLastHit(pose, lines, camera, automobile);
    }

    /**
     * Опора под колёсами. Столбик под каждым колесом показывает, на какой высоте подвеска нащупала
     * землю; цвет — считает ли машина себя стоящей на земле. Разъехавшиеся столбики означают, что
     * машина стоит на склоне или на краю блока, и наклон кузова взялся именно оттуда.
     */
    private static void renderWheelSupport(PoseStack pose, VertexConsumer lines, AutomobileEntity automobile) {
        int color = automobile.automobileOnGround() ? WHEEL_GROUNDED : WHEEL_AIRBORNE;

        for (var wheel : automobile.getFrame().model().wheelBase().wheels()) {
            if (wheel.end() == WheelBase.WheelEnd.NONE) {
                continue;
            }

            double x = wheel.right() / 16.0;
            double z = wheel.forward() / 16.0;
            line(pose, lines, x, -0.25, z, x, 0.25, z, color);
        }
    }

    /**
     * Зоны {@link CollisionArea} — то, по чему ползает подвеска. Их набирает клиентский
     * {@code displacementTick}, поэтому здесь ничего не пересчитывается: рисуется ровно то, что мод
     * уже посчитал для этого тика.
     */
    private static void renderColliders(PoseStack pose, VertexConsumer lines, Vec3 camera,
                                        AutomobileEntity automobile) {
        for (var area : automobile.getDisplacement().otherColliders) {
            AABB box = null;
            int color = COLLIDER;

            if (area instanceof CollisionArea.SlopeArea slope) {
                box = slope.box();
                color = SLOPE_COLLIDER;
            } else if (area instanceof AABB aabb) {
                box = aabb;
            }

            if (box != null) {
                box(pose, lines, box.move(-camera.x, -camera.y, -camera.z), color);
            }
        }
    }

    private static void renderVectors(PoseStack pose, VertexConsumer lines, Vec3 camera,
                                      AutomobileEntity automobile, Vec3 pos) {
        double x = pos.x() - camera.x;
        double y = pos.y() - camera.y;
        double z = pos.z() - camera.z;

        var velocity = automobile.getDeltaMovement().scale(VELOCITY_SCALE);
        line(pose, lines, x, y + 0.5, z, x + velocity.x(), y + 0.5 + velocity.y(), z + velocity.z(), VELOCITY);

        var added = automobile.getAddedVelocity().scale(VELOCITY_SCALE);
        line(pose, lines, x, y + 0.55, z, x + added.x(), y + 0.55 + added.y(), z + added.z(), ADDED_VELOCITY);

        // Смещение подвески: насколько кузов приподнят или опущен относительно самой сущности.
        double vertical = automobile.getDisplacement().getVertical(1) - camera.y;
        line(pose, lines, x, y, z, x, vertical, z, DISPLACEMENT);

        if (automobile.isOffRoad()) {
            double half = automobile.getBbWidth() * 0.5;
            box(pose, lines, new AABB(x - half, y - 0.05, z - half, x + half, y, z + half), OFF_ROAD);
        }
    }

    /**
     * Вспышка на месте последнего удара. Гаснет за несколько тиков — удар мгновенный, и вечная
     * метка на его месте через минуту стала бы враньём.
     */
    private static void renderLastHit(PoseStack pose, VertexConsumer lines, Vec3 camera,
                                      AutomobileEntity automobile) {
        var last = automobile.getLastCollision();
        if (last == null) {
            return;
        }

        int age = automobile.ticksSinceCollision();
        if (age < 0 || age > HIT_FLASH_TICKS) {
            return;
        }

        int alpha = (int) (0xFF * (1 - (float) age / HIT_FLASH_TICKS));
        int color = (alpha << 24) | (HIT & 0x00FFFFFF);

        // Размер вспышки — сила удара: с чем сильнее въехали, тем крупнее метка.
        var hit = last.context();
        double size = 0.15 + Math.min(1.5, Math.abs(hit.speed()) + hit.depth().length());
        var at = hit.pos().subtract(camera);

        line(pose, lines, at.x() - size, at.y(), at.z(), at.x() + size, at.y(), at.z(), color);
        line(pose, lines, at.x(), at.y() - size, at.z(), at.x(), at.y() + size, at.z(), color);
        line(pose, lines, at.x(), at.y(), at.z() - size, at.x(), at.y(), at.z() + size, color);
    }

    private static void box(PoseStack pose, VertexConsumer lines, AABB box, int color) {
        LevelRenderer.renderLineBox(pose, lines, box,
                red(color), green(color), blue(color), alpha(color));
    }

    private static void line(PoseStack pose, VertexConsumer lines, double x1, double y1, double z1,
                             double x2, double y2, double z2, int color) {
        var matrix = pose.last();
        float dx = (float) (x2 - x1);
        float dy = (float) (y2 - y1);
        float dz = (float) (z2 - z1);
        float length = Math.max(1e-5f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));

        // Нормаль у линии — направление, в котором она идёт: без неё RenderType.lines рисует мусор.
        lines.vertex(matrix.pose(), (float) x1, (float) y1, (float) z1)
                .color(red(color), green(color), blue(color), alpha(color))
                .normal(matrix.normal(), dx / length, dy / length, dz / length).endVertex();
        lines.vertex(matrix.pose(), (float) x2, (float) y2, (float) z2)
                .color(red(color), green(color), blue(color), alpha(color))
                .normal(matrix.normal(), dx / length, dy / length, dz / length).endVertex();
    }

    private static float alpha(int color) {
        return ((color >> 24) & 0xFF) / 255f;
    }

    private static float red(int color) {
        return ((color >> 16) & 0xFF) / 255f;
    }

    private static float green(int color) {
        return ((color >> 8) & 0xFF) / 255f;
    }

    private static float blue(int color) {
        return (color & 0xFF) / 255f;
    }
}
