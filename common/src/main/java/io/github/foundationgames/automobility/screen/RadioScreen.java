package io.github.foundationgames.automobility.screen;

import io.github.foundationgames.automobility.entity.AutomobileEntity;
import io.github.foundationgames.automobility.platform.Platform;
import io.github.foundationgames.automobility.radio.ClientRadio;
import io.github.foundationgames.automobility.radio.RadioStation;
import io.github.foundationgames.automobility.util.network.ClientPackets;
import io.github.foundationgames.automobility.util.network.CommonPackets;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Экран радио — то, что открывается пунктом «Радио» в меню водителя.
 *
 * <p><b>Что тут показано и почему именно это.</b> Список станций — ровно тот, что прислал
 * сервер; собственного источника адресов у клиента нет вовсе. Строка состояния сверху отвечает
 * на единственный вопрос, который игрок задаёт первым: почему из машины не слышно вещания. Ответ
 * «декодера нет, играют звуковые события» обязан быть виден в игре, а не в журнале, — иначе
 * рабочая по замыслу деградация читается как поломка.</p>
 *
 * <p><b>Три разных пункта — три разных права, и это видно.</b> Станция переключается любым, кто
 * сидит в машине. Поле адреса появляется только у оператора — не как защита (защита на сервере),
 * а чтобы не предлагать кнопку, на которую придёт отказ. «Своя папка» не уходит на сервер вовсе:
 * её слышит только тот, кто её включил.</p>
 */
public class RadioScreen extends Screen {

    private static final int WIDTH = 200;
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_GAP = 2;
    /** Станций на странице. Больше не влезает в экран вместе с громкостью и адресом. */
    private static final int PER_PAGE = 6;

    private final AutomobileEntity automobile;

    private List<Entry> entries = List.of();
    private int page;
    private float volume;
    private String signature = "";

    private EditBox urlBox;

    private RadioScreen(AutomobileEntity automobile) {
        super(Component.translatable("screen.automobility.radio"));
        this.automobile = automobile;
        this.volume = automobile.getRadioVolume();
    }

    /** Открывает экран. Зовётся из меню водителя, то есть про сидящего в машине уже известно. */
    public static void open(AutomobileEntity automobile) {
        var client = Minecraft.getInstance();
        // Папка перечитывается при каждом открытии, а не один раз за игру: файлы туда кладут,
        // не выходя из игры, и «положил дорожку — не видно» выглядело бы поломкой.
        ClientRadio.rescan();
        client.setScreen(new RadioScreen(automobile));
    }

    @Override
    protected void init() {
        this.entries = buildEntries();
        this.signature = signature();
        int pages = Math.max(1, (this.entries.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.min(this.page, pages - 1);

        int left = (this.width - WIDTH) / 2;
        int top = 40;

        for (int i = 0; i < PER_PAGE; i++) {
            int index = this.page * PER_PAGE + i;
            if (index >= this.entries.size()) {
                break;
            }
            var entry = this.entries.get(index);
            this.addRenderableWidget(Button.builder(label(entry), b -> {
                entry.action().run();
                this.rebuild();
            }).bounds(left, top + i * (ROW_HEIGHT + ROW_GAP), WIDTH, ROW_HEIGHT).build());
        }

        int y = top + PER_PAGE * (ROW_HEIGHT + ROW_GAP) + 4;

        if (pages > 1) {
            this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
                this.page = Math.floorMod(this.page - 1, pages);
                this.rebuild();
            }).bounds(left, y, 20, ROW_HEIGHT).build());
            this.addRenderableWidget(Button.builder(
                    Component.translatable("screen.automobility.radio.page", this.page + 1, pages),
                    b -> { }).bounds(left + 24, y, WIDTH - 48, ROW_HEIGHT).build());
            this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
                this.page = (this.page + 1) % pages;
                this.rebuild();
            }).bounds(left + WIDTH - 20, y, 20, ROW_HEIGHT).build());
            y += ROW_HEIGHT + ROW_GAP;
        }

        if (ClientRadio.localFolderOn()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("screen.automobility.radio.nextTrack"), b -> {
                        ClientRadio.nextTrack();
                        this.rebuild();
                    }).bounds(left, y, WIDTH, ROW_HEIGHT).build());
            y += ROW_HEIGHT + ROW_GAP;
        }

        this.addRenderableWidget(new VolumeSlider(left, y, WIDTH, ROW_HEIGHT));
        y += ROW_HEIGHT + ROW_GAP;

        // Поле адреса — только оператору. Права приезжают тем же пакетом, что и станции; сервер
        // всё равно перепроверит, здесь речь только о том, чтобы не обещать невозможного.
        if (ClientRadio.maySetUrl()) {
            this.urlBox = new EditBox(this.font, left + 1, y + 1, WIDTH - 2, ROW_HEIGHT - 2,
                    Component.translatable("screen.automobility.radio.url"));
            this.urlBox.setMaxLength(RadioStation.MAX_URL);
            this.urlBox.setHint(Component.translatable("screen.automobility.radio.url")
                    .withStyle(ChatFormatting.DARK_GRAY));
            this.urlBox.setValue(this.automobile.getRadioUrl());
            this.addRenderableWidget(this.urlBox);
            y += ROW_HEIGHT + ROW_GAP;

            this.addRenderableWidget(Button.builder(
                    Component.translatable("screen.automobility.radio.setUrl"), b -> {
                        ClientPackets.sendSetRadioPacket(this.automobile, CommonPackets.RADIO_URL,
                                this.urlBox.getValue().trim(), this.volume);
                        this.rebuild();
                    }).bounds(left, y, WIDTH, ROW_HEIGHT).build());
            y += ROW_HEIGHT + ROW_GAP;
        }

        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> this.onClose())
                .bounds(left, y + 2, WIDTH, ROW_HEIGHT).build());
    }

    private void rebuild() {
        this.clearWidgets();
        this.init();
    }

    /**
     * Слепок того, от чего зависит содержимое списка.
     *
     * <p>Нужен затем, что настройка приёмника живёт на сервере: щелчок по станции — это просьба,
     * и до ответа отметка «▶» обязана стоять на прежней станции. Перерисовывать список каждый
     * кадр нельзя — под курсором менялись бы кнопки; поэтому список пересобирается ровно тогда,
     * когда пришёл ответ и слепок изменился.</p>
     */
    private String signature() {
        var track = ClientRadio.currentTrack();
        return this.automobile.getRadioStation() + ' ' + this.automobile.getRadioUrl()
                + ' ' + ClientRadio.localFolderOn() + ' ' + track
                + ' ' + ClientRadio.stations().size() + ' ' + ClientRadio.maySetUrl();
    }

    /**
     * Пункты списка: «выключено», станции сервера и — последним — своя папка. Порядок не
     * случайный: выключение ищут чаще всего, а своя папка есть не у всех.
     */
    private List<Entry> buildEntries() {
        var list = new ArrayList<Entry>();

        list.add(new Entry(Component.translatable("radio.automobility.off"),
                () -> ClientPackets.sendSetRadioPacket(this.automobile, CommonPackets.RADIO_OFF,
                        "", this.volume),
                this.automobile.getRadioStation().isEmpty() && this.automobile.getRadioUrl().isEmpty()
                        && !ClientRadio.localFolderOn()));

        for (var station : ClientRadio.stations()) {
            list.add(new Entry(Component.literal(station.name()),
                    () -> ClientPackets.sendSetRadioPacket(this.automobile,
                            CommonPackets.RADIO_STATION, station.id(), this.volume),
                    station.id().equals(this.automobile.getRadioStation())));
        }

        var track = ClientRadio.currentTrack();
        var folderLabel = ClientRadio.localFolderOn() && track != null
                ? Component.translatable("screen.automobility.radio.folder.playing",
                        track.getFileName().toString())
                : Component.translatable("screen.automobility.radio.folder",
                        ClientRadio.trackCount());
        list.add(new Entry(folderLabel, ClientRadio::toggleLocalFolder, ClientRadio.localFolderOn()));

        return list;
    }

    private static Component label(Entry entry) {
        return entry.current()
                ? Component.literal("▶ ").append(entry.label()).withStyle(ChatFormatting.YELLOW)
                : entry.label();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        // Выпал из машины — экран больше не о чем: сервер отвергнет любую кнопку.
        var player = Minecraft.getInstance().player;
        if (player == null || player.getVehicle() != this.automobile) {
            this.onClose();
            return;
        }

        // Ответ сервера пришёл — список пересобирается. Иначе отметка «▶» осталась бы на
        // прежней станции до закрытия экрана, и щелчок выглядел бы не сработавшим.
        if (!this.signature.equals(signature())) {
            this.rebuild();
        }

        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFFF);
        graphics.drawCenteredString(this.font, Platform.get().radioStreamStatus(),
                this.width / 2, 26, 0xA0A0A0);

        super.render(graphics, mouseX, mouseY, delta);
    }

    /** Игра не встаёт на паузу: радио переключают на ходу, как и всё остальное в меню водителя. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Громкость едет на сервер только по отпусканию ползунка: тащить его — это десятки значений
     * в секунду, и каждое из них было бы пакетом.
     */
    private final class VolumeSlider extends AbstractSliderButton {
        VolumeSlider(int x, int y, int width, int height) {
            super(x, y, width, height, Component.empty(), RadioScreen.this.volume);
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.translatable("screen.automobility.radio.volume",
                    Math.round(this.value * 100)));
        }

        @Override
        protected void applyValue() {
            RadioScreen.this.volume = (float) this.value;
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            ClientPackets.sendSetRadioPacket(RadioScreen.this.automobile,
                    CommonPackets.RADIO_VOLUME, "", RadioScreen.this.volume);
        }
    }

    /**
     * @param label   надпись пункта
     * @param action  что сделать по щелчку
     * @param current выбран ли он сейчас — от этого зависит только отметка
     */
    private record Entry(Component label, Runnable action, boolean current) {
    }
}
