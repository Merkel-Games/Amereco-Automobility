package io.github.foundationgames.automobility.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.platform.Platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Настройки мода — {@code config/automobility.json}.
 *
 * <p>До этого класса конфига у мода не было вовсе: единственным обращением к файловой системе был
 * дамп встроенных ресурсов. Поэтому здесь заодно закладывается образец, которому будут следовать
 * все последующие подсистемы, а не только те поля, что нужны прямо сейчас.</p>
 *
 * <p>Три правила разбора, выбранные сознательно и одинаковые во всех модах Amereco:</p>
 * <ol>
 *   <li><b>Файла нет — он создаётся с умолчаниями.</b> Сервер не должен требовать, чтобы кто-то
 *       сначала руками положил конфиг.</li>
 *   <li><b>Файл битый — в лог уходит причина, в памяти остаются умолчания.</b> Лишняя запятая в
 *       настройках не повод не пустить игроков в мир.</li>
 *   <li><b>После разбора сразу {@link #save()}.</b> Так в файл дописываются поля, появившиеся в новой
 *       версии мода, и админ видит их значения, а не догадывается о существовании.</li>
 * </ol>
 *
 * <p>Поле {@link #instance} объявлено {@code volatile} и подменяется целиком: перезагрузка командой
 * идёт в потоке команды, а читают настройки игровой и сетевой потоки. Частичного обновления нет —
 * читатель либо видит старый конфиг целиком, либо новый целиком.</p>
 */
public final class AutomobilityConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "automobility.json";

    private static volatile AutomobilityConfig instance = new AutomobilityConfig();

    /**
     * Насколько быстро машины жгут топливо. Множитель поверх расхода, заданного двигателем:
     * единица — как задумано автором двигателя, ноль — топливо не тратится вовсе.
     */
    public float fuelUsageFactor = 1.0f;

    /**
     * На сколько блоков от бензоколонки машина считается «подъехавшей». Три — это вплотную,
     * и так задумано: у симуляторных модов радиус шланга доходит до шестнадцати, а в плотной
     * городской застройке такой радиус начинает заправлять чужую машину сквозь стену.
     */
    public double pumpRadius = 3.0;

    /**
     * Нужно ли колонке разрешение, чтобы налить конкретной машине. Выключено: пока снаружи нет
     * кассы, которая берёт деньги, колонка просто наливает любой стоящей рядом машине бесплатно.
     */
    public boolean pumpRequiresAuthorization = false;

    /**
     * Чужие блоки, которые тоже работают колонкой, — полными идентификаторами.
     *
     * <p>Это второй, независимый от датапака способ объявить колонку, и он здесь ровно потому, что
     * администратору сервера нужен первый: список правится на живом сервере и перечитывается
     * {@code /automobility reload}, тогда как тег {@code automobility:fuel_pumps} требует перезалить
     * датапак и перезагрузить ресурсы. Тег остаётся для аддонов, которые привозят свою колонку с
     * собой; список — для того, кто уже построил заправку из ванильных блоков и не хочет её
     * перестраивать.</p>
     *
     * <p>Пуст по умолчанию: молчаливо назначить колонкой какой-нибудь ванильный блок значило бы
     * менять поведение чужого мира без спроса.</p>
     */
    public List<String> fuelPumpBlocks = new ArrayList<>();

    /**
     * Чем заправляют саму колонку: идентификатор предмета — сколько литров он даёт.
     *
     * <p>Числа заданы по ванильному времени горения (уголь — мера, всё остальное — доля от него),
     * а не по здравому смыслу про бензин: у мода нет и не будет своей нефтепереработки, а
     * администратор, добавляющий сюда предмет чужого мода, будет прикидывать его ценность именно
     * как топлива для печки.</p>
     */
    public Map<String, Float> fuelItems = defaultFuelItems();

    /**
     * Получают ли машины урон от столкновений. Отдельный выключатель нужен затем, что урон —
     * самая пугающая для игроков часть: с ним машина, за которую платили, может исчезнуть.
     */
    public boolean damageEnabled = true;

    /**
     * Раз во сколько тиков серверный снимок машины уезжает следящему за ней игроку.
     *
     * <p>Пять — четыре посылки в секунду. Реже — и рассинхрон, ради которого снимок затевался,
     * успевает возникнуть и рассосаться между двумя посылками; чаще — и отладка сама начинает
     * влиять на то, что измеряет, потому что каждый снимок это пакет на каждого следящего каждый
     * тик. Единица допустима, но осмысленна только при разборе конкретного удара по тикам.</p>
     */
    public int debugSnapshotTicks = 5;

    /**
     * На сколько блоков от игрока рисуются отладочные хитбоксы. Отрисовка идёт по каждой машине в
     * кадре и стоит кадров: на стоянке из полусотни машин без предела картинка встанет.
     */
    public double debugRenderDistance = 48.0;

    /**
     * Писать ли каждый удар в журнал сервера. Выключено: на живом сервере это несколько строк в
     * секунду на оживлённом перекрёстке. Включают тогда, когда подбирают пороги урона, — на
     * выделенном сервере журнал единственный способ увидеть числа удара.
     */
    public boolean debugLogCollisions = false;

    private AutomobilityConfig() {
    }

    public static AutomobilityConfig get() {
        return instance;
    }

    private static Path path() {
        return Platform.get().getConfigDir().resolve(FILE_NAME);
    }

    /**
     * Читает конфиг с диска и подменяет текущий. Возвращает {@code true}, если файл разобрался;
     * {@code false} означает, что в памяти остались умолчания, а причина уже в логе.
     */
    public static boolean load() {
        var file = path();
        var loaded = new AutomobilityConfig();
        boolean ok = true;

        if (Files.exists(file)) {
            try {
                var json = Files.readString(file, StandardCharsets.UTF_8);
                var parsed = GSON.fromJson(json, AutomobilityConfig.class);
                if (parsed != null) {
                    loaded = parsed;
                } else {
                    Automobility.LOG.warn("Конфиг {} пуст, беру умолчания", file);
                    ok = false;
                }
            } catch (Exception e) {
                Automobility.LOG.error("Не удалось разобрать конфиг {} — беру умолчания", file, e);
                ok = false;
            }
        }

        loaded.clampInvariants();
        instance = loaded;
        save();
        return ok;
    }

    /**
     * Чинит значения, которые нельзя было ввести без опечатки. Это не вкусовщина, а защита от
     * падения в неожиданном месте: отрицательный радиус увёл бы поиск машин у колонки в пустоту,
     * а отрицательный расход топлива наливал бы бак вместо того, чтобы его опустошать.
     */
    private void clampInvariants() {
        if (!Float.isFinite(fuelUsageFactor) || fuelUsageFactor < 0) {
            fuelUsageFactor = 0;
        }
        if (!Double.isFinite(pumpRadius) || pumpRadius < 0) {
            pumpRadius = 0;
        }
        // Ноль здесь — не «выключить», а деление на ноль в остатке от деления тиков: снимок шлётся
        // по условию tick % период. Выключают отладку командой, а не периодом.
        if (debugSnapshotTicks < 1) {
            debugSnapshotTicks = 1;
        }
        if (!Double.isFinite(debugRenderDistance) || debugRenderDistance < 0) {
            debugRenderDistance = 0;
        }
        // Gson не зовёт конструктор: поле, которое в файле записано как null, приедет сюда null,
        // а не с умолчанием. Дальше по коду эти два поля обходят циклом без проверок, и одна
        // строчка «"fuelItems": null» в конфиге уронила бы всю подсистему колонок.
        if (fuelPumpBlocks == null) {
            fuelPumpBlocks = new ArrayList<>();
        }
        if (fuelItems == null) {
            fuelItems = defaultFuelItems();
        }
    }

    private static Map<String, Float> defaultFuelItems() {
        var items = new LinkedHashMap<String, Float>();
        items.put("minecraft:coal", 200f);
        items.put("minecraft:charcoal", 200f);
        items.put("minecraft:coal_block", 1800f);
        items.put("minecraft:blaze_rod", 300f);
        items.put("minecraft:lava_bucket", 1000f);
        return items;
    }

    public static void save() {
        var file = path();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(instance) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            Automobility.LOG.error("Не удалось записать конфиг {}", file, e);
        }
    }
}
