package io.github.foundationgames.automobility.screen;

import com.google.common.collect.Lists;
import io.github.foundationgames.automobility.debug.AutomobileSnapshot;
import io.github.foundationgames.automobility.debug.ClientDebugState;
import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.event.AutomobilityEvents;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.util.AUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;

public enum AutomobileHud {;
    public static final List<ControlHint> CONTROL_HINTS = Lists.newArrayList(
            new ControlHint("accelerate", options -> options.keyUp),
            new ControlHint("brake", options -> options.keyDown),
            new ControlHint("steer_left", options -> options.keyLeft),
            new ControlHint("steer_right", options -> options.keyRight),
            new ControlHint("drift", options -> options.keyJump),
            new ControlHint("honk", options -> options.keySprint)
    );

    public static void render(GuiGraphics graphics, Player player, AutomobileEntity auto, float tickDelta) {
        if (Minecraft.getInstance().options.hideGui) {
            return;
        }

        renderSpeedometer(graphics, auto);

        // Подсказки по управлению и отладка занимают одно и то же место на экране. Уступают
        // подсказки: они для новичка за рулём, а отладку включает тот, кто новичком уже не является.
        if (!Platform.get().controller().inControllerMode() && !ClientDebugState.hud()) {
            float alpha = Math.max(0, (auto.getStandStillTime() * 2) - 1);

            // Check on a 0-255 converted version of alpha, because 0 alpha will render things at 100% alpha for some
            // reason, and small enough numbers (which would result in 0 alpha as an int, but non zero as a float) would
            // result in a brief tick of 100% alpha, messing up the smoothness of the fade in animation
            if ((int)(alpha * 0xFF) > 0) {
                renderControlHints(graphics, alpha);
            }
        }
    }

    private static void renderSpeedometer(GuiGraphics graphics, AutomobileEntity auto) {
        float speed = auto.getEffectiveSpeed() * 20;
        int color = 0xFFFFFF;
        if (auto.getBoostTimer() > 0) color = 0xFF6F00;
        if (auto.getTurboCharge() > AutomobileEntity.SMALL_TURBO_TIME) color = 0xFFEA4A;
        if (auto.getTurboCharge() > AutomobileEntity.MEDIUM_TURBO_TIME) color = 0x7DE9FF;
        if (auto.getTurboCharge() > AutomobileEntity.LARGE_TURBO_TIME) color = 0x906EFF;
        graphics.drawString(Minecraft.getInstance().font, Component.literal(AUtils.DEC_TWO_PLACES.format(speed) +" m/s"), 20, 20, color);
    }

    /**
     * Числа отладки под спидометром: слева то, что насчитал клиент, справа — что прислал сервер.
     *
     * <p>Два столбца, а не один, потому что интересен не столько сам показатель, сколько разница.
     * Машину считают обе стороны, и расходятся они молча: на экране обе версии выглядят одинаково
     * правдоподобно. Столбцы стоят рядом, чтобы расхождение бросалось в глаза, а не искалось.</p>
     *
     * <p>Рисуется и когда игрок не за рулём — иначе нельзя посмотреть на чужую машину со стороны,
     * а именно так удобнее всего разглядывать удар.</p>
     */
    public static void renderDebug(GuiGraphics graphics) {
        var mc = Minecraft.getInstance();
        if (!ClientDebugState.hud() || mc.options.hideGui || mc.level == null) {
            return;
        }

        var snapshot = ClientDebugState.anySnapshot();
        AutomobileEntity subject = null;

        if (snapshot != null && mc.level.getEntity(snapshot.entityId()) instanceof AutomobileEntity auto) {
            subject = auto;
        } else if (mc.player != null && mc.player.getVehicle() instanceof AutomobileEntity auto) {
            subject = auto;
        }

        int x = 20;
        int y = 34;
        var font = mc.font;

        graphics.drawString(font, Component.literal(
                subject == null ? "automobility debug" : "automobility debug " + subject.getPlate()),
                x, y, 0xFFAA00);
        y += 12;

        if (snapshot == null) {
            graphics.drawString(font, Component.literal("server: no snapshot"), x, y, 0xFF5555);
            y += 12;
        }

        if (subject == null) {
            return;
        }

        var hit = subject.getLastCollision();
        y = pair(graphics, x, y, "hSpeed", fmt(subject.getHSpeed()), server(snapshot, s -> fmt(s.hSpeed())));
        y = pair(graphics, x, y, "vSpeed", fmt(subject.getVSpeed()), server(snapshot, s -> fmt(s.vSpeed())));
        y = pair(graphics, x, y, "grip", fmt(subject.getGrip()), server(snapshot, s -> fmt(s.grip())));
        y = pair(graphics, x, y, "steer", fmt(subject.getSteeringAmount()), server(snapshot, s -> fmt(s.steering())));
        y = pair(graphics, x, y, "addVel", fmt(subject.getAddedVelocity().length()),
                server(snapshot, s -> fmt(s.addedVelocity().length())));
        y = pair(graphics, x, y, "ground", flag(subject.automobileOnGround()),
                server(snapshot, s -> flag(s.onGround())));
        y = pair(graphics, x, y, "wall", flag(subject.isTouchingWall()),
                server(snapshot, s -> flag(s.touchingWall())));
        y = pair(graphics, x, y, "drift", flag(subject.isDrifting()), server(snapshot, s -> flag(s.drifting())));
        y = pair(graphics, x, y, "offroad", flag(subject.isOffRoad()), server(snapshot, s -> flag(s.offRoad())));
        y = pair(graphics, x, y, "pos", pos(subject.position()), server(snapshot, s -> pos(s.pos())));
        y = pair(graphics, x, y, "yaw", fmt(subject.getYRot()), server(snapshot, s -> fmt(s.yaw())));

        y = pair(graphics, x, y, "hit", clientHit(hit, c -> c.kind().toString()),
                serverHit(snapshot, h -> h.kind().toString()));
        y = pair(graphics, x, y, "hit ago", hit == null ? "—" : Integer.toString(subject.ticksSinceCollision()),
                serverHit(snapshot, h -> Integer.toString(h.ticksAgo())));
        y = pair(graphics, x, y, "hit speed", clientHit(hit, c -> fmt(c.speed())),
                serverHit(snapshot, h -> fmt(h.speed())));
        y = pair(graphics, x, y, "hit depth", clientHit(hit, c -> fmt(c.depth().length())),
                serverHit(snapshot, h -> fmt(h.depth().length())));
        y = pair(graphics, x, y, "hit inertia", clientHit(hit, c -> fmt(c.inertia())),
                serverHit(snapshot, h -> fmt(h.inertia())));
        pair(graphics, x, y, "hit vel", clientHit(hit, c -> fmt(c.velocity().length())),
                serverHit(snapshot, h -> fmt(h.velocity().length())));
    }

    /**
     * Одна строка отладки: имя, клиентское значение, серверное. Расхождение подсвечивается — глаз
     * не должен сличать два столбца чисел сам, он этого не делает.
     */
    private static int pair(GuiGraphics graphics, int x, int y, String name, String client, String server) {
        var font = Minecraft.getInstance().font;
        boolean differs = server != null && !server.equals(client);

        // Столбцы разнесены на ширину самой длинной строки — координат. Слипшиеся столбцы в отладке
        // хуже отсутствующих: сравнить их нельзя, а выглядит так, будто данные есть.
        graphics.drawString(font, Component.literal(name), x, y, 0xAAAAAA);
        graphics.drawString(font, Component.literal(client), x + 56, y, 0xFFFFFF);
        if (server != null) {
            graphics.drawString(font, Component.literal(server), x + 156, y, differs ? 0xFF6060 : 0x60FF60);
        }

        return y + 10;
    }

    /** {@code null} означает «серверного столбца нет вовсе», прочерк — «сервер прислал пустоту». */
    private static String server(AutomobileSnapshot snapshot, Function<AutomobileSnapshot, String> value) {
        return snapshot == null ? null : value.apply(snapshot);
    }

    private static String serverHit(AutomobileSnapshot snapshot, Function<AutomobileSnapshot.Hit, String> value) {
        if (snapshot == null) {
            return null;
        }
        return snapshot.hit() == null ? "—" : value.apply(snapshot.hit());
    }

    private static String clientHit(AutomobileEntity.LastCollision hit,
                                    Function<AutomobilityEvents.CollisionContext, String> value) {
        return hit == null ? "—" : value.apply(hit.context());
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    /** Один знак после запятой: строка стоит рядом со второй такой же, и обе должны помещаться. */
    private static String pos(Vec3 pos) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f", pos.x(), pos.y(), pos.z());
    }

    private static String flag(boolean value) {
        return value ? "yes" : "no";
    }

    private static void renderControlHints(GuiGraphics graphics, float alpha) {
        int x = 20;
        int y = 50;
        var options = Minecraft.getInstance().options;
        var font = Minecraft.getInstance().font;

        for (var control : CONTROL_HINTS) {
            var keyTxt = control.getKeybindText(options);
            int keyTxtWid = font.width(keyTxt);

            graphics.fill(x, y, x + keyTxtWid + 6, y + 14, ((int)(alpha * 0xAB) << 24));

            int textColor = 0x00FFFFFF | ((int)(alpha * 0xFF) << 24);
            graphics.drawString(font, keyTxt, x + 3, y + 3, textColor);
            graphics.drawString(font, control.getText(), x + keyTxtWid + 9, y + 3, textColor);

            y += 17;
        }
    }

    public record ControlHint(String name, Function<Options, KeyMapping> keybind) {
        public Component getText() {
            return Component.translatable("automobile_control."+name);
        }

        public Component getKeybindText(Options options) {
            return keybind.apply(options).getTranslatedKeyMessage();
        }
    }
}
