package io.github.foundationgames.automobility.screen;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.key.VehicleLock;
import io.github.foundationgames.automobility.radio.ClientRadio;
import io.github.foundationgames.automobility.seat.Seats;
import io.github.foundationgames.automobility.util.network.ClientPackets;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Меню водителя — то, что открывается единственной клавишей мода.
 *
 * <p><b>Зачем меню, а не три клавиши.</b> Замку нужен способ сработать изнутри: сидящий в машине
 * игрок по машине щелчком не попадёт, он внутри её же хитбокса. Дальше такой же способ понадобится
 * выбору места и радио. Три клавиши на три фичи — это три отнятые у игрока клавиши и три вещи,
 * которые надо помнить; одно меню показывает пункты подписанными и с текущим значением.</p>
 *
 * <p><b>Значения перечитываются каждый кадр, а не запоминаются при открытии.</b> Замок живёт на
 * сервере: щелчок по пункту только просит его переключить, и пока ответ не пришёл, надпись обязана
 * показывать старое состояние. Иначе меню врало бы ровно в тот момент, когда сервер отказал.</p>
 *
 * <p>Все три фичи, ради которых меню затевалось, уже здесь: место, радио и замок. Список пунктов
 * собран отдельным методом — добавить четвёртую значит дописать одну запись в {@link #entries()}.</p>
 */
public class DriverMenuScreen extends Screen {

    private static final int WIDTH = 180;
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_GAP = 4;

    private final AutomobileEntity automobile;
    private final List<Row> rows = new ArrayList<>();

    private DriverMenuScreen(AutomobileEntity automobile) {
        super(Component.translatable("screen.automobility.driverMenu"));
        this.automobile = automobile;
    }

    /**
     * Открывает меню, если игрок сидит в машине. Иначе молчит: клавиша общая для всей игры, и
     * ругаться на каждое случайное нажатие пешком — худшее, что она может делать.
     */
    public static void openIfRiding() {
        var client = Minecraft.getInstance();
        if (client.screen != null || client.player == null) {
            return;
        }

        if (client.player.getVehicle() instanceof AutomobileEntity automobile) {
            client.setScreen(new DriverMenuScreen(automobile));
        }
    }

    @Override
    protected void init() {
        this.rows.clear();

        var entries = entries();
        int totalHeight = entries.size() * (ROW_HEIGHT + ROW_GAP) - ROW_GAP;
        int top = (this.height - totalHeight) / 2;
        int left = (this.width - WIDTH) / 2;

        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            var button = Button.builder(entry.label().get(), b -> entry.action().run())
                    .bounds(left, top + i * (ROW_HEIGHT + ROW_GAP), WIDTH, ROW_HEIGHT)
                    .build();
            button.active = entry.enabled();

            this.rows.add(new Row(button, entry.label()));
            this.addRenderableWidget(button);
        }
    }

    /** Пункты меню. Добавить пункт — значит дописать сюда одну запись. */
    private List<Entry> entries() {
        var entries = new ArrayList<Entry>();
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return entries;
        }

        // «Место» — единственный способ пересесть, не выходя. Щёлкнуть по сиденью изнутри нельзя:
        // сидящий игрок находится внутри хитбокса машины, и луч из его глаз в неё не входит.
        // Перебор по кругу, а не список сидений: у автобуса их четырнадцать, и полноценный выбор
        // из них — это отдельный экран, который не окупается ради одной кнопки.
        int seat = this.automobile.seatOf(player);
        int next = Seats.nextFree(this.automobile, player, seat);
        entries.add(new Entry(
                () -> Component.translatable("screen.automobility.driverMenu.seat")
                        .append(Seats.name(this.automobile, this.automobile.seatOf(player))
                                .copy().withStyle(ChatFormatting.YELLOW)),
                () -> ClientPackets.sendSelectSeatPacket(this.automobile,
                        Seats.nextFree(this.automobile, player, this.automobile.seatOf(player))),
                next != Seats.NONE));

        // «Радио» открывает свой экран, а не переключает по кругу: станций у сервера бывает
        // десятки, и перебор по кругу превратил бы включение нужной в десять нажатий.
        entries.add(new Entry(
                () -> Component.translatable("screen.automobility.driverMenu.radio")
                        .append(radioValue().copy().withStyle(ChatFormatting.YELLOW)),
                () -> RadioScreen.open(this.automobile),
                true));

        boolean mayLock = VehicleLock.mayLock(this.automobile, player);
        entries.add(new Entry(
                () -> Component.translatable("screen.automobility.driverMenu.lock")
                        .append(Component.translatable(this.automobile.isLocked()
                                        ? "screen.automobility.driverMenu.lock.locked"
                                        : "screen.automobility.driverMenu.lock.unlocked")
                                .withStyle(this.automobile.isLocked()
                                        ? ChatFormatting.RED : ChatFormatting.GREEN)),
                () -> ClientPackets.sendToggleLockPacket(this.automobile),
                mayLock));

        return entries;
    }

    /**
     * Что играет прямо сейчас — коротко, одним словом.
     *
     * <p>Адрес показан словом «свой», а не самим адресом: в кнопку он не влезает, а знать его
     * тому, кто просто едет, незачем — целиком адрес виден на экране радио и в {@code info}.</p>
     */
    private Component radioValue() {
        if (ClientRadio.localFolderOn() && ClientRadio.currentTrack() != null) {
            return Component.translatable("radio.automobility.folder");
        }
        if (!this.automobile.getRadioUrl().isEmpty()) {
            return Component.translatable("radio.automobility.custom");
        }
        String station = this.automobile.getRadioStation();
        return station.isEmpty() ? Component.translatable("radio.automobility.off")
                : Component.literal(ClientRadio.nameOf(station));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        // Выпал из машины — меню больше не о чем: закрывается само, а не остаётся висеть с
        // кнопками, которые сервер всё равно отвергнет.
        var player = Minecraft.getInstance().player;
        if (player == null || player.getVehicle() != this.automobile) {
            this.onClose();
            return;
        }

        this.renderBackground(graphics);

        for (var row : this.rows) {
            row.button().setMessage(row.label().get());
        }

        graphics.drawCenteredString(this.font, this.title, this.width / 2,
                (this.height - this.rows.size() * (ROW_HEIGHT + ROW_GAP)) / 2 - 14, 0xFFFFFF);

        super.render(graphics, mouseX, mouseY, delta);
    }

    /**
     * Игра не встаёт на паузу: меню открывают на ходу, и остановленный посреди перекрёстка мир —
     * не то, чего ждёт водитель, потянувшийся к замку.
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * @param label   надпись пункта вместе с текущим значением; зовётся каждый кадр
     * @param action  что послать серверу по щелчку
     * @param enabled доступен ли пункт этому игроку прямо сейчас
     */
    private record Entry(Supplier<Component> label, Runnable action, boolean enabled) {
    }

    private record Row(Button button, Supplier<Component> label) {
    }
}
