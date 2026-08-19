package io.github.foundationgames.automobility.seat;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

import java.util.OptionalDouble;

/**
 * Линии, которые видно сквозь кузов.
 *
 * <p>Ванильный {@code RenderType.lines()} проверяет глубину, и рамка сиденья в нём тонет в борту
 * машины — то есть исчезает ровно там, где она нужна: сиденья спрятаны внутри кузова, и снаружи
 * подсвечивать нечего. Отсюда свой тип, отличающийся от ванильного одним состоянием.</p>
 *
 * <p><b>Почему через наследника {@link RenderType}.</b> И готовые состояния
 * ({@code NO_DEPTH_TEST} и прочие), и описание {@code CompositeState} объявлены {@code protected},
 * и добраться до них можно только из наследника. Сам {@code RenderType.create} пакетно-приватен и
 * открыт расширителем доступа; это единственная его строчка на весь мод. Сам класс — только
 * держатель константы, экземпляров у него не бывает.</p>
 */
public final class SeatRenderType extends RenderType {

    /** Толщина линии в пикселях. Тоньше ванильных рамок отладки: подсветка не должна кричать. */
    private static final double WIDTH = 2.0;

    public static final RenderType SEAT_LINES = RenderType.create(
            "automobility_seat_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            256,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new LineStateShard(OptionalDouble.of(WIDTH)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(ITEM_ENTITY_TARGET)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .setDepthTestState(NO_DEPTH_TEST)
                    .createCompositeState(false));

    private SeatRenderType() {
        super("automobility_seat_lines", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 256, false, false, () -> {}, () -> {});
    }
}
