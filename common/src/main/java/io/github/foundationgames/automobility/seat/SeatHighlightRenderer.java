package io.github.foundationgames.automobility.seat;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.entity.HitboxEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Подсветка мест — рамки на сиденьях той машины, на которую игрок смотрит.
 *
 * <p><b>Почему это не отладка.</b> Отладочная отрисовка из первой фазы включается командой и
 * показывает то, чем считает физика; подсветка показывает игроку, куда он сядет, если щёлкнет. Без
 * неё выбор места был бы игрой в угадайку: сиденья спрятаны внутри кузова, снаружи их не видно, и
 * попал ты в третий ряд или в четвёртый, выяснялось бы только после посадки. Поэтому канал
 * отрисовки тот же самый, что и у отладки, а вот флаг отладки здесь не спрашивается.</p>
 *
 * <p><b>Красное рисуется наравне с зелёным.</b> Показывать только свободные места мало: занятое
 * место, которого не видно, выглядит как промах игрока, а не как занятое место. Белым отмечено то
 * место, которое достанется по этому щелчку, — то же самое, что выберет сервер.</p>
 */
public final class SeatHighlightRenderer {

    private static final float SIZE = 0.22f;

    private SeatHighlightRenderer() {
    }

    public static void render(PoseStack pose, MultiBufferSource buffers, Vec3 camera, float tickDelta) {
        var client = Minecraft.getInstance();
        var automobile = aimedAutomobile(client);
        if (automobile == null) {
            return;
        }

        var hit = ((EntityHitResult) client.hitResult).getLocation();
        int aimed = Seats.nearest(automobile, hit, false);
        var lines = buffers.getBuffer(SeatRenderType.SEAT_LINES);

        for (int seat = 0; seat < Seats.count(automobile); seat++) {
            var at = Seats.worldPos(automobile, seat).subtract(camera);
            var box = new AABB(at.x() - SIZE, at.y(), at.z() - SIZE,
                    at.x() + SIZE, at.y() + SIZE * 2, at.z() + SIZE);

            boolean free = Seats.occupant(automobile, seat) == null;

            // Место под прицелом красится белым, только если оно этому игроку достанется. Занятое
            // чужим игроком место под прицелом остаётся красным, и красным ярким: узнать об отказе
            // до щелчка лучше, чем после.
            if (seat == aimed && Seats.claimable(automobile, client.player, seat)) {
                LevelRenderer.renderLineBox(pose, lines, box, 1f, 1f, 1f, 1f);
            } else if (seat == aimed) {
                LevelRenderer.renderLineBox(pose, lines, box, 1f, 0.2f, 0.2f, 1f);
            } else if (free) {
                LevelRenderer.renderLineBox(pose, lines, box, 0.25f, 1f, 0.4f, 0.85f);
            } else {
                LevelRenderer.renderLineBox(pose, lines, box, 1f, 0.3f, 0.3f, 0.5f);
            }
        }
    }

    /**
     * Машина под прицелом — или {@code null}.
     *
     * <p>Луч попадает не в саму машину, а в одну из сущностей-хитбоксов, из которых собран её
     * кузов; сама машина при этом хитбокса для луча не имеет. Поэтому спрашиваем именно у
     * хитбокса, чей он.</p>
     *
     * <p>Сидящему в машине подсветка не показывается: он и так внутри, а его собственный луч
     * упирается в кузов изнутри и подсвечивал бы соседнее сиденье при каждом повороте головы.
     * Пересаживается он через меню водителя.</p>
     */
    private static @Nullable AutomobileEntity aimedAutomobile(Minecraft client) {
        if (client.player == null || !(client.hitResult instanceof EntityHitResult hit)) {
            return null;
        }

        AutomobileEntity automobile = null;
        if (hit.getEntity() instanceof HitboxEntity hitbox) {
            automobile = hitbox.automobile();
        } else if (hit.getEntity() instanceof AutomobileEntity direct) {
            automobile = direct;
        }

        if (automobile == null || automobile.isDecorative() || automobile.getFrame() == null
                || client.player.getVehicle() == automobile) {
            return null;
        }

        return automobile;
    }
}
