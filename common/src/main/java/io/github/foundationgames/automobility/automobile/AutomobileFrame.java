package io.github.foundationgames.automobility.automobile;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.chassis.ChassisKind;
import io.github.foundationgames.automobility.util.DefaultRegistrar;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Consumer;

/**
 * @param chassis      род техники: {@code automobility:car}, {@code automobility:bicycle} и всё, что
 *                     заведут датапаки. Свойство рамы, а не сборки: велосипедом машину делает не
 *                     двигатель и не колёса, а сама рама — на неё нельзя поставить руль от автобуса
 *                     и перестать быть велосипедом. Поле обязательное по той же причине, что
 *                     {@code fuel_capacity}: молчание автора датапака означало бы «пусть это будет
 *                     машина», а с рамой велосипеда это молчание превратилось бы в велосипед,
 *                     который требует двигателя и жрёт бензин.
 * @param fuelCapacity ёмкость бака в литрах. Свойство рамы, а не двигателя: бак — это место в
 *                     кузове, и городской автобус возит его на порядок больше, чем рикша, с каким
 *                     бы мотором их ни собрали. Поле обязательное: рама без объявленного бака —
 *                     это не «бак по умолчанию», а недописанная запись, и лучше узнать об этом при
 *                     загрузке датапака, чем от игрока, у которого машина не завелась.
 * @param integrity    полная прочность кузова в очках. Точка отсчёта — стандартная рама, у неё
 *                     сотня; удар о стену на полном ходу снимает около трети от этой сотни, и по
 *                     ней же соразмеряются остальные рамы. Свойство рамы, а не сводная величина от
 *                     веса: тяжёлый трактор и тяжёлая же самоцветная машина мнутся по-разному, а
 *                     вес в моде уже занят инерцией удара.
 *                     <p>Ноль — законное значение и значит «прочности у этой рамы нет вовсе»: такая
 *                     машина не получает урона и не разрушается. Так живёт пустая рама, то есть
 *                     недособранная машина, — ронять её на первом же ухабе было бы издевательством
 *                     над тем, кто ещё не довёз до стола колёса.
 *                     <p>Поле обязательное по той же причине, что и {@code fuel_capacity}: молчаливое
 *                     умолчание превратило бы забытую строчку в датапаке в неубиваемую машину.
 */
public record AutomobileFrame(
        boolean empty,
        ResourceKey<ChassisKind> chassis,
        float weight,
        float width,
        float fuelCapacity,
        float integrity,
        List<Hitbox> hitboxes,
        HornSoundDefinition horn,
        FrameModel model
) implements AutomobileComponent<AutomobileFrame> {
    public static final ResourceLocation ID = Automobility.rl("frame");

    public static final ResourceKey<Registry<AutomobileFrame>> REGISTRY = ResourceKey.createRegistryKey(Automobility.rl("automobile_frame"));
    public static final DefaultRegistrar<AutomobileFrame> BOOTSTRAP = new DefaultRegistrar<>(REGISTRY);

    public static final Codec<AutomobileFrame> DIRECT_CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.BOOL.optionalFieldOf("_empty", false).forGetter(AutomobileFrame::empty),
            ChassisKind.CODEC.fieldOf("chassis").forGetter(AutomobileFrame::chassis),
            Codec.FLOAT.fieldOf("weight").forGetter(AutomobileFrame::weight),
            Codec.FLOAT.optionalFieldOf("width", 1f).forGetter(AutomobileFrame::width),
            Codec.FLOAT.fieldOf("fuel_capacity").forGetter(AutomobileFrame::fuelCapacity),
            Codec.FLOAT.fieldOf("integrity").forGetter(AutomobileFrame::integrity),
            Codec.list(Hitbox.CODEC).optionalFieldOf("hitboxes", List.of()).forGetter(AutomobileFrame::hitboxes),
            HornSoundDefinition.CODEC.optionalFieldOf("horn", HornSoundDefinition.DEFAULT).forGetter(AutomobileFrame::horn),
            FrameModel.CODEC.fieldOf("display").forGetter(AutomobileFrame::model)
    ).apply(inst, AutomobileFrame::new));
    public static final Codec<ResourceKey<AutomobileFrame>> CODEC = ResourceKey.codec(REGISTRY);

    public static final EntityDataSerializer<ResourceKey<AutomobileFrame>> SERIALIZER = EntityDataSerializer.simple(
            (buf, key) -> buf.writeResourceLocation(key.location()),
            buf -> ResourceKey.create(REGISTRY, buf.readResourceLocation()));

    public static final AutomobileFrame EMPTY = new AutomobileFrame(
            true,
            // Недособранная машина считается машиной: с пустой рамы её достроят до чего угодно, а
            // до тех пор она стоит на столе и никуда не едет.
            ChassisKind.CAR,
            0.25f,
            1f,
            0,
            // Прочности у пустой рамы нет: это не машина, а заготовка на сборочном столе, и
            // разбиваться ей нечем. Подробности — в javadoc записи.
            0,
            List.of(),
            HornSoundDefinition.DEFAULT,
            FrameModel.legacy(
                    new ResourceLocation("empty"),
                    Automobility.rl("empty"),
                    WheelBase.basic(16, 16),
                    16, 8, 8, 4, 8, 8
            )
    );

    public static final ResourceKey<AutomobileFrame> EMPTY_KEY = BOOTSTRAP.register(
            Automobility.rl("empty"), EMPTY
    );

    /**
     * Рама обычной машины. Отдельная короткая форма нужна затем, чтобы два десятка встроенных рам
     * не повторяли {@code ChassisKind.CAR} двадцать раз: род техники у них у всех один и тот же, а
     * различаются они весом и кузовом.
     */
    public static AutomobileFrame of(float weight, float width, float fuelCapacity, float integrity, List<Hitbox> hitboxes, HornSoundDefinition horn, FrameModel model) {
        return of(ChassisKind.CAR, weight, width, fuelCapacity, integrity, hitboxes, horn, model);
    }

    public static AutomobileFrame of(float weight, float fuelCapacity, float integrity, List<Hitbox> hitboxes, HornSoundDefinition horn, FrameModel model) {
        return of(weight, 1f, fuelCapacity, integrity, hitboxes, horn, model);
    }

    public static AutomobileFrame of(ResourceKey<ChassisKind> chassis, float weight, float width, float fuelCapacity, float integrity, List<Hitbox> hitboxes, HornSoundDefinition horn, FrameModel model) {
        return new AutomobileFrame(false, chassis, weight, width, fuelCapacity, integrity, hitboxes, horn, model);
    }

    public static AutomobileFrame get(ResourceKey<AutomobileFrame> key, HolderLookup.Provider registries) {
        return registries.lookupOrThrow(REGISTRY).get(key).map(Holder.Reference::value).orElse(EMPTY);
    }

    public EntityDimensions makeBounds() {
        return EntityDimensions.scalable(this.width(), 0.66f);
    }

    // Прочность у машинок идёт по материалу, а не по весу: золото тяжелее стали, но мнётся легче,
    // и разводить эти две величины — единственный способ дать игроку выбор между «быстрая» и
    // «переживёт столб».
    public static final ResourceKey<AutomobileFrame> WOODEN_MOTORCAR = BOOTSTRAP.register(motorcar("wooden", 0.3f, 70f, HornSoundDefinition.klaxon(11)));
    public static final ResourceKey<AutomobileFrame> COPPER_MOTORCAR = BOOTSTRAP.register(motorcar("copper", 0.4f, 85f, HornSoundDefinition.disc(20, 23)));
    public static final ResourceKey<AutomobileFrame> STEEL_MOTORCAR = BOOTSTRAP.register(motorcar("steel", 0.475f, 115f, HornSoundDefinition.brass(16, 19)));
    public static final ResourceKey<AutomobileFrame> GOLDEN_MOTORCAR = BOOTSTRAP.register(motorcar("golden", 0.525f, 95f, HornSoundDefinition.trumpet(14, 17)));
    public static final ResourceKey<AutomobileFrame> BEJEWELED_MOTORCAR = BOOTSTRAP.register(motorcar("bejeweled", 0.555f, 130f, HornSoundDefinition.trumpet(10, 13, 18)));

    public static final ResourceKey<AutomobileFrame> STANDARD_WHITE = BOOTSTRAP.register(standard("white", 1, 13));
    public static final ResourceKey<AutomobileFrame> STANDARD_ORANGE = BOOTSTRAP.register(standard("orange", 7, 8, 11));
    public static final ResourceKey<AutomobileFrame> STANDARD_MAGENTA = BOOTSTRAP.register(standard("magenta", 8, 10, 12));
    public static final ResourceKey<AutomobileFrame> STANDARD_LIGHT_BLUE = BOOTSTRAP.register(standard("light_blue", 11, 13, 17));
    public static final ResourceKey<AutomobileFrame> STANDARD_YELLOW = BOOTSTRAP.register(standard("yellow", 9, 12, 14));
    public static final ResourceKey<AutomobileFrame> STANDARD_LIME = BOOTSTRAP.register(standard("lime", 10, 14, 17, 19));
    public static final ResourceKey<AutomobileFrame> STANDARD_PINK = BOOTSTRAP.register(standard("pink", 5, 7, 12));
    public static final ResourceKey<AutomobileFrame> STANDARD_GRAY = BOOTSTRAP.register(standard("gray", 0, 6));
    public static final ResourceKey<AutomobileFrame> STANDARD_LIGHT_GRAY = BOOTSTRAP.register(standard("light_gray", 12, 18));
    public static final ResourceKey<AutomobileFrame> STANDARD_CYAN = BOOTSTRAP.register(standard("cyan", 8, 12, 15));
    public static final ResourceKey<AutomobileFrame> STANDARD_PURPLE = BOOTSTRAP.register(standard("purple", 4, 6, 11));
    public static final ResourceKey<AutomobileFrame> STANDARD_BLUE = BOOTSTRAP.register(standard("blue", 10, 13));
    public static final ResourceKey<AutomobileFrame> STANDARD_BROWN = BOOTSTRAP.register(standard("brown", 0, 4));
    public static final ResourceKey<AutomobileFrame> STANDARD_GREEN = BOOTSTRAP.register(standard("green", 7, 10, 13, 15));
    public static final ResourceKey<AutomobileFrame> STANDARD_RED = BOOTSTRAP.register(standard("red", 3, 6));
    public static final ResourceKey<AutomobileFrame> STANDARD_BLACK = BOOTSTRAP.register(standard("black", 1, 4, 7, 9));

    public static final ResourceKey<AutomobileFrame> AMETHYST_RICKSHAW = BOOTSTRAP.register(rickshaw("amethyst", 0.2f, HornSoundDefinition.klaxon(18)));
    public static final ResourceKey<AutomobileFrame> QUARTZ_RICKSHAW = BOOTSTRAP.register(rickshaw("quartz", 0.25f, HornSoundDefinition.trumpet(10, 13)));
    public static final ResourceKey<AutomobileFrame> PRISMARINE_RICKSHAW = BOOTSTRAP.register(rickshaw("prismarine", 0.14f, HornSoundDefinition.trumpet(18, 21)));
    public static final ResourceKey<AutomobileFrame> ECHO_RICKSHAW = BOOTSTRAP.register(rickshaw("echo", 0.1f, HornSoundDefinition.trumpet(8, 18)));

    public static final ResourceKey<AutomobileFrame> RED_TRACTOR = BOOTSTRAP.register(tractor("red", 13, 16));
    public static final ResourceKey<AutomobileFrame> YELLOW_TRACTOR = BOOTSTRAP.register(tractor("yellow", 9, 12));
    public static final ResourceKey<AutomobileFrame> GREEN_TRACTOR = BOOTSTRAP.register(tractor("green", 7, 13, 15));
    public static final ResourceKey<AutomobileFrame> BLUE_TRACTOR = BOOTSTRAP.register(tractor("blue", 10, 13));

    public static final ResourceKey<AutomobileFrame> SHOPPING_CART = BOOTSTRAP.register(
            Automobility.rl("shopping_cart"),
            of(
                    0.25f,
                    // Тележке хватает канистры: она и задумана как средство доехать до угла, а не
                    // как машина. Ноль сюда ставить нельзя — на пустом баке она вовсе не поедет.
                    6f,
                    // Проволочная корзина на колёсиках складывается от первого же столба.
                    20f,
                    List.of(
                            new Hitbox(new Vec3(0, 0.8, 0), 1.1f, 1.6f)
                    ),
                    HornSoundDefinition.disc(19),
                    FrameModel.legacy(
                            Automobility.rl("textures/entity/automobile/frame/shopping_cart.png"),
                            Automobility.rl("frame/shopping_cart"),
                            WheelBase.basic(17, 12.05f),
                            25,
                            11,
                            7,
                            17,
                            11,
                            11
                    )
            )
    );

    public static final ResourceKey<AutomobileFrame> C_ARR = BOOTSTRAP.register(
            Automobility.rl("c_arr"),
            of(
                    0.85f,
                    1.5f,
                    150f,
                    220f,
                    List.of(
                            new Hitbox(new Vec3(0, 1.1, 0), 1.3f, 0.9f),
                            new Hitbox(new Vec3(0, 0.4, 1.5), 1.1f, 0.8f),
                            new Hitbox(new Vec3(0, 0.4, -1.5), 1.1f, 0.8f)
                    ),
                    HornSoundDefinition.brass(6),
                    FrameModel.legacy(
                            Automobility.rl("textures/entity/automobile/frame/c_arr.png"),
                            Automobility.rl("frame/c_arr"),
                            WheelBase.basic(44.5f, 16),
                            44f,
                            6f,
                            19.5f,
                            10.5f,
                            23,
                            23
                    )
            )
    );

    /**
     * Велосипед — встроенная рама, а не пример в датапаке.
     *
     * <p>Причина ровно одна и она не про удобство: датапак не умеет привозить модели и текстуры,
     * это дело набора ресурсов. Рама велосипеда, отданная датапаку, у всех, кто не поставил себе
     * ещё и набор ресурсов, выглядела бы фиолетово-чёрным кубом — то есть половина сервера видела
     * бы поломку. Модель и текстура всё равно должны лежать в моде; тогда и записи рамы место
     * рядом с ними.</p>
     *
     * <p>Это не отменяет главного: {@code chassis} — обычное поле датапака, и свой велосипед чужой
     * набор данных заводит без единой строчки Java, хоть на этой модели, хоть на своей.</p>
     */
    public static final ResourceKey<AutomobileFrame> BICYCLE = BOOTSTRAP.register(
            Automobility.rl("bicycle"),
            of(
                    ChassisKind.BICYCLE,
                    // Легче любой машины и уже её: велосипед протискивается там, где машина не
                    // проедет, и это половина смысла заводить его на ролевом сервере.
                    0.08f,
                    0.6f,
                    // Бака нет вовсе — не «маленький», а именно нет: профиль велосипеда топлива не
                    // просит, и полоса бака у него в HUD не рисуется.
                    0f,
                    // Прочность велосипедная: столб он не переживёт, но и не рассыпается от кочки.
                    20f,
                    List.of(
                            new Hitbox(new Vec3(0, 0.6, 0), 0.6f, 1.2f)
                    ),
                    // Звонок, а не клаксон: высокая нота диска — ближайшее, что у мода есть на звонок.
                    HornSoundDefinition.disc(24),
                    new FrameModel(
                            Automobility.rl("textures/entity/automobile/frame/bicycle.png"),
                            Automobility.rl("frame/bicycle"),
                            new WheelBase(List.of(
                                    new WheelBase.WheelPos(9, 0, 1, 0, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.CENTER),
                                    new WheelBase.WheelPos(-9, 0, 1, 0, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.CENTER)
                            )),
                            22f,
                            new Vec3(0, 12, -2),
                            List.of(),
                            new Vec3(0, 0, 0),
                            10f, 10f
                    )
            )
    );

    /**
     * Скейт: доска на четырёх колёсиках, посадка почти в ноль.
     *
     * <p>Колёс именно четыре, как у настоящей доски. Это стоит сказать вслух, потому что до седьмой
     * фазы «двухколёсный» и «наклоняется» были одним и тем же, и доска попала бы в машины по числу
     * колёс; теперь про наклон отвечает профиль, и доска не наклоняется потому, что так написано в
     * её шасси, а не потому, что колёс у неё оказалось не два.</p>
     */
    public static final ResourceKey<AutomobileFrame> SKATEBOARD = BOOTSTRAP.register(
            Automobility.rl("skateboard"),
            of(
                    ChassisKind.SKATEBOARD,
                    0.05f,
                    0.5f,
                    0f,
                    12f,
                    List.of(
                            new Hitbox(new Vec3(0, 0.25, 0), 0.5f, 0.5f)
                    ),
                    HornSoundDefinition.disc(22),
                    new FrameModel(
                            Automobility.rl("textures/entity/automobile/frame/skateboard.png"),
                            Automobility.rl("frame/skateboard"),
                            new WheelBase(List.of(
                                    new WheelBase.WheelPos(6, -3, 0.4f, 0, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.LEFT),
                                    new WheelBase.WheelPos(6, 3, 0.4f, 180, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.RIGHT),
                                    new WheelBase.WheelPos(-6, -3, 0.4f, 0, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.LEFT),
                                    new WheelBase.WheelPos(-6, 3, 0.4f, 180, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.RIGHT)
                            )),
                            20f,
                            // Стоящему на доске сиденье не нужно: ноль по высоте — это и есть сама
                            // доска, а не «забыли поставить».
                            new Vec3(0, 1, 0),
                            List.of(),
                            new Vec3(0, 0, 0),
                            8f, 8f
                    )
            )
    );

    public static final ResourceKey<AutomobileFrame> PINEAPPLE = BOOTSTRAP.register(
            Automobility.rl("pineapple"),
            of(
                    0.75f,
                    25f,
                    60f,
                    List.of(
                            new Hitbox(new Vec3(0, 0.6, 0), 1.1f, 1.2f)
                    ),
                    HornSoundDefinition.party(12),
                    FrameModel.legacy(
                            Automobility.rl("textures/entity/automobile/frame/pineapple.png"),
                            Automobility.rl("frame/pineapple"),
                            WheelBase.basic(10, 18),
                            20,
                            16,
                            8,
                            6,
                            9,
                            9
                    )
            )
    );

    private static DefaultRegistrar.Candidate<AutomobileFrame> standard(String color, int... hornNotes) {
        return DefaultRegistrar.cand(Automobility.rl("standard_"+color), of(
                0.6f,
                40f,
                // Сотня — точка отсчёта всей шкалы прочности; остальные рамы соразмеряются с ней.
                100f,
                List.of(
                        new Hitbox(new Vec3(0, 0.35, 0), 1.05f, 0.7f),
                        new Hitbox(new Vec3(0, 0.3, 0.8), 1f, 0.6f),
                        new Hitbox(new Vec3(0, 0.45, -0.65), 0.8f, 0.85f)
                ),
                HornSoundDefinition.disc(hornNotes),
                FrameModel.legacy(
                        Automobility.rl("textures/entity/automobile/frame/standard_"+color+".png"),
                        Automobility.rl("frame/standard"),
                        WheelBase.basic(26, 10),
                        26,
                        5,
                        13,
                        3,
                        18,
                        22
                )
        ));
    }

    private static DefaultRegistrar.Candidate<AutomobileFrame> motorcar(String variant, float weight, float integrity, HornSoundDefinition horn) {
        return DefaultRegistrar.cand(Automobility.rl(variant+"_motorcar"), of(
                weight,
                30f,
                integrity,
                List.of(
                        new Hitbox(new Vec3(0, 0.4, 0), 1.2f, 0.8f),
                        new Hitbox(new Vec3(0, 0.45, 1), 0.9f, 0.9f),
                        new Hitbox(new Vec3(0, 0.45, -1), 0.9f, 1f)
                ),
                horn,
                FrameModel.legacy(
                        Automobility.rl("textures/entity/automobile/frame/"+variant+"_motorcar.png"),
                        Automobility.rl("frame/motorcar"),
                        WheelBase.basic(32, 12),
                        28,
                        3,
                        18,
                        2,
                        23,
                        22
                )
        ));
    }

    private static DefaultRegistrar.Candidate<AutomobileFrame> tractor(String color, int... hornNotes) {
        return DefaultRegistrar.cand(Automobility.rl(color+"_tractor"), of(
                0.9f,
                70f,
                160f,
                List.of(
                        new Hitbox(new Vec3(0, 0.4, 0), 1.1f, 0.8f),
                        new Hitbox(new Vec3(0, 0.6, 0.7), 0.9f, 1.2f)
                ),
                HornSoundDefinition.brass(hornNotes),
                FrameModel.legacy(
                        Automobility.rl("textures/entity/automobile/frame/"+color+"_tractor.png"),
                        Automobility.rl("frame/tractor"),
                        new WheelBase(List.of(
                                new WheelBase.WheelPos(-2, -7, 1.8f, 0, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.LEFT),
                                new WheelBase.WheelPos(-2, 7, 1.8f, 180, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.RIGHT),
                                new WheelBase.WheelPos(15, -1, 1, 0, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.LEFT),
                                new WheelBase.WheelPos(15, 1, 1, 180, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.RIGHT)
                        )),
                        24,
                        9,
                        9,
                        8,
                        12,
                        19
                )
        ));
    }

    private static DefaultRegistrar.Candidate<AutomobileFrame> rickshaw(String prefix, float weight, HornSoundDefinition horn) {
        return DefaultRegistrar.cand(Automobility.rl(prefix+"_rickshaw"), of(
                weight,
                10f,
                40f,
                List.of(
                        new Hitbox(new Vec3(0, 0.4, -0.2), 0.6f, 0.3f),
                        new Hitbox(new Vec3(0, 0.4, 0.6), 0.7f, 0.8f),
                        new Hitbox(new Vec3(0, 0.8, -0.8), 0.9f, 1.6f)
                ),
                horn,
                FrameModel.legacy(
                        Automobility.rl("textures/entity/automobile/frame/"+prefix+"_rickshaw.png"),
                        Automobility.rl("frame/rickshaw"),
                        new WheelBase(List.of(
                                new WheelBase.WheelPos(-11, -7.5f, 1, 0, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.LEFT),
                                new WheelBase.WheelPos(-11, 7.5f, 1, 180, WheelBase.WheelEnd.BACK, WheelBase.WheelSide.RIGHT),
                                new WheelBase.WheelPos(11, -0.1f, 1, 0, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.LEFT),
                                new WheelBase.WheelPos(11, 0.1f, 1, 180, WheelBase.WheelEnd.FRONT, WheelBase.WheelSide.RIGHT)
                        )),
                        26,
                        2.5f,
                        13,
                        3,
                        17.5f,
                        14.5f
                )
        ));
    }

    public static final DisplayStat<AutomobileFrame> STAT_WEIGHT = new DisplayStat<>("weight", AutomobileFrame::weight);
    public static final DisplayStat<AutomobileFrame> STAT_FUEL_CAPACITY = new DisplayStat<>("fuel_capacity", AutomobileFrame::fuelCapacity);
    public static final DisplayStat<AutomobileFrame> STAT_INTEGRITY = new DisplayStat<>("integrity", AutomobileFrame::integrity);

    @Override
    public boolean isEmpty() {
        return empty();
    }

    @Override
    public ResourceLocation containerId() {
        return ID;
    }

    @Override
    public void forEachStat(Consumer<DisplayStat<AutomobileFrame>> action) {
        action.accept(STAT_WEIGHT);
        action.accept(STAT_FUEL_CAPACITY);
        action.accept(STAT_INTEGRITY);
    }

    public static String getTranslationKey(ResourceLocation id) {
        return "frame."+id.getNamespace()+"."+id.getPath();
    }

    @Override
    public ResourceLocation getId() {
        return Automobility.rl("invalid");
    }

    public record Hitbox(
            Vec3 origin,
            float width,
            float height
    ) {
        public static final Codec<Hitbox> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                Vec3.CODEC.fieldOf("origin").forGetter(Hitbox::origin),
                Codec.FLOAT.fieldOf("width").forGetter(Hitbox::width),
                Codec.FLOAT.fieldOf("height").forGetter(Hitbox::height)
        ).apply(inst, Hitbox::new));

        public static final Hitbox DEFAULT = new Hitbox(
                new Vec3(0, 0.35, 0), 1.1f, 0.7f
        );
    }

    public record FrameModel(
            ResourceLocation texture,
            ResourceLocation modelId,
            WheelBase wheelBase,
            float lengthPx,
            Vec3 driverSeatPos,
            List<Vec3> passengerSeats,
            Vec3 enginePos,
            float rearAttachmentPos,
            float frontAttachmentPos
    ) {
        public static final Codec<FrameModel> CODEC = RecordCodecBuilder.create(inst -> inst.group(
                ResourceLocation.CODEC.fieldOf("texture").forGetter(FrameModel::texture),
                ResourceLocation.CODEC.fieldOf("model").forGetter(FrameModel::modelId),
                WheelBase.CODEC.fieldOf("wheels").forGetter(FrameModel::wheelBase),
                Codec.FLOAT.fieldOf("length_pixels").forGetter(FrameModel::lengthPx),
                Vec3.CODEC.fieldOf("driver_seat").forGetter(FrameModel::driverSeatPos),
                Codec.list(Vec3.CODEC).optionalFieldOf("passenger_seats", List.of()).forGetter(FrameModel::passengerSeats),
                Vec3.CODEC.fieldOf("engine_position").forGetter(FrameModel::enginePos),
                Codec.FLOAT.fieldOf("rear_attachment_offset").forGetter(FrameModel::rearAttachmentPos),
                Codec.FLOAT.fieldOf("front_attachment_offset").forGetter(FrameModel::frontAttachmentPos)
        ).apply(inst, FrameModel::new));

        public static FrameModel legacy(ResourceLocation texture,
                                        ResourceLocation modelId,
                                        WheelBase wheelBase,
                                        float lengthPx,
                                        float seatHeight,
                                        float enginePosBack,
                                        float enginePosUp,
                                        float rearAttachmentPos,
                                        float frontAttachmentPos) {
            return new FrameModel(
                    texture, modelId, wheelBase, lengthPx,
                    new Vec3(0, seatHeight, 0),
                    List.of(),
                    new Vec3(0, enginePosUp, -enginePosBack),
                    rearAttachmentPos, frontAttachmentPos
            );
        }
    }
}
