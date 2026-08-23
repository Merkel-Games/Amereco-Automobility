package io.github.foundationgames.automobility.chassis;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.sound.AutomobilitySounds;
import io.github.foundationgames.automobility.util.DefaultRegistrar;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;

import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Род техники — профиль движения, общий у всех машин, собранных на одной раме.
 *
 * <p><b>Зачем понадобился отдельный реестр.</b> Велосипед, скейт и мотоцикл отличаются от машины не
 * числами, а самим устройством: у одного нет двигателя, другой не заводится сам, третий валится в
 * поворот. Перечисление в Java описало бы ровно те роды техники, которые мы придумали сами, и
 * закрыло бы дорогу аддону; россыпь булевых полей прямо в раме повторялась бы в каждой записи
 * датапака и не давала бы назвать род техники словом — а назвать его надо, потому что о нём говорят
 * («это велосипедное шасси»), и потому что два десятка рам велосипедов должны ссылаться на один и
 * тот же профиль, а не переписывать его двадцать раз.</p>
 *
 * <p><b>Почему все поля необязательные — в отличие от {@code fuel_capacity} и {@code integrity} у
 * рамы.</b> Там молчание автора датапака означало бы опасную неправду: рама без объявленного бака
 * притворилась бы вечной, а рама без прочности — неубиваемой. Здесь же умолчание одно и оно
 * известное — обычная машина, то есть ровно то поведение, которое мод вёл до появления шасси.
 * Пустой профиль {@code &#123;&#125;} — это законная запись, и значит она «машина как машина».</p>
 *
 * @param powered       нужен ли двигатель. Ложь означает мускульную технику: её собирают без
 *                      двигателя, и тягу ей даёт не он, а {@link #muscleTorque} с
 *                      {@link #muscleSpeed}.
 * @param consumesFuel  тратит ли топливо. Отдельно от {@link #powered} нарочно: электрическая
 *                      тележка приводится двигателем, но бензина не жжёт, и сводить эти два вопроса
 *                      в один значило бы закрыть ей дорогу.
 * @param lean          валится ли техника в поворот. {@link Optional#empty()} — «как раньше», то
 *                      есть по числу колёс: до этого реестра наклонялось всё, у чего колёс ровно
 *                      два, и вся уже стоящая в мирах двухколёсная техника обязана продолжать
 *                      наклоняться, хотя про шасси её автор ничего не писал.
 * @param driftAllowed  можно ли уходить в занос и буксовать. Занос — это игровой трюк с зарядом
 *                      турбо, а не физика; велосипеду он не идёт.
 * @param pushToStart   трогается ли техника только с толчка. Газ на стоящей доске не делает ничего,
 *                      пока её не оттолкнули ногой; дальше она едет как всё остальное.
 * @param maxSpeedScale во сколько раз этому роду техники поднять или срезать спокойную скорость.
 *                      Множитель, а не абсолютное число: скорость складывается из рамы, колёс и
 *                      двигателя, и абсолютный потолок в профиле стирал бы разницу между сборками.
 * @param silent        молчит ли двигатель. У мускульной техники его нет вовсе, и вместо ровного
 *                      гула играет {@link #rollingSound} — шелест колёс.
 * @param muscleTorque  разгон мускульного хода, в тех же единицах, что и момент двигателя.
 *                      Учитывается только при {@code powered = false}.
 * @param muscleSpeed   спокойная скорость мускульного хода, в тех же единицах, что и скорость
 *                      двигателя. Учитывается только при {@code powered = false}.
 * @param standing      стоит ли седок, а не сидит. Ваниль сгибает ноги любому пассажиру любой
 *                      сущности, и на доске это выглядит нелепо: на скейте стоят. Умолчание —
 *                      ложь, то есть ванильная посадка у всей уже существующей техники.
 * @param lockBodyForward держать ли корпус седока по ходу машины. У велосипедиста развёрнуто по
 *                      ходу движения тело, а не только руль, и вертеть им вслед за камерой
 *                      неестественно; голова при этом остаётся свободной в ванильных пределах.
 *                      Умолчание — ложь: в машине водитель волен развернуться к пассажиру.
 * @param steerableWheels поворачиваются ли передние колёса вслед за рулём. У доски руля в этом
 *                      смысле нет — она поворачивает наклоном, а не разворотом колеса, — и
 *                      дёргающиеся вбок колёсики выдают в ней машину. Умолчание — истина, то есть
 *                      ровно то, что мод делал до появления поля.
 * @param jumpStrength  с какой вертикальной скоростью техника подпрыгивает по пробелу. Ноль —
 *                      не прыгает вовсе, и это умолчание: машина по пробелу уходит в занос.
 *                      Занос и прыжок делят одну клавишу нарочно, потому что делят и смысл —
 *                      «трюк по пробелу», — а профиль всё равно разрешает что-то одно: заносит
 *                      машину, прыгает мускульная техника. Единицы те же, что у {@code vSpeed}:
 *                      блоков за тик при тяготении 0.08, так что 0.42 поднимает примерно на блок.
 * @param rollingSound  что играет вместо двигателя у молчаливой техники. Умолчание —
 *                      {@code automobility:entity.automobile.rolling}, шелест колёс; своего звукового
 *                      файла у него нет, подробности у {@code AutomobilitySounds#ROLLING}.
 */
public record ChassisKind(
        boolean powered,
        boolean consumesFuel,
        Optional<Boolean> lean,
        boolean driftAllowed,
        boolean pushToStart,
        float maxSpeedScale,
        boolean silent,
        float muscleTorque,
        float muscleSpeed,
        boolean standing,
        boolean lockBodyForward,
        boolean steerableWheels,
        float jumpStrength,
        Supplier<SoundEvent> rollingSound
) {
    public static final ResourceKey<Registry<ChassisKind>> REGISTRY =
            ResourceKey.createRegistryKey(Automobility.rl("chassis_kind"));
    public static final DefaultRegistrar<ChassisKind> BOOTSTRAP = new DefaultRegistrar<>(REGISTRY);

    public static final Codec<ChassisKind> DIRECT_CODEC = RecordCodecBuilder.create(inst -> inst.group(
            strict(Codec.BOOL, "powered", true).forGetter(ChassisKind::powered),
            strict(Codec.BOOL, "consumes_fuel", true).forGetter(ChassisKind::consumesFuel),
            strictOptional(Codec.BOOL, "lean").forGetter(ChassisKind::lean),
            strict(Codec.BOOL, "drift_allowed", true).forGetter(ChassisKind::driftAllowed),
            strict(Codec.BOOL, "push_to_start", false).forGetter(ChassisKind::pushToStart),
            strict(Codec.FLOAT, "max_speed_scale", 1f).forGetter(ChassisKind::maxSpeedScale),
            strict(Codec.BOOL, "silent", false).forGetter(ChassisKind::silent),
            strict(Codec.FLOAT, "muscle_torque", 0.35f).forGetter(ChassisKind::muscleTorque),
            strict(Codec.FLOAT, "muscle_speed", 0.45f).forGetter(ChassisKind::muscleSpeed),
            strict(Codec.BOOL, "standing", false).forGetter(ChassisKind::standing),
            strict(Codec.BOOL, "lock_body_forward", false).forGetter(ChassisKind::lockBodyForward),
            strict(Codec.BOOL, "steerable_wheels", true).forGetter(ChassisKind::steerableWheels),
            strict(Codec.FLOAT, "jump_strength", 0f).forGetter(ChassisKind::jumpStrength),
            strictLazy(SoundEvent.DIRECT_CODEC, "rolling_sound", AutomobilitySounds.ROLLING::require)
                    .forGetter(kind -> kind.rollingSound().get())
    ).apply(inst, ChassisKind::create));

    /** Ссылка на профиль из записи рамы. */
    public static final Codec<ResourceKey<ChassisKind>> CODEC = ResourceKey.codec(REGISTRY);

    /**
     * Профиль, которым подменяется ненайденный.
     *
     * <p>Именно обычная машина, а не отказ: рама, чей профиль не загрузился, уже стоит у кого-то во
     * дворе, и превращать её в неуправляемую подставку из-за чужой опечатки — худший из возможных
     * ответов.</p>
     */
    public static final ChassisKind DEFAULT = new ChassisKind(
            true, true, Optional.empty(), true, false, 1f, false,
            0.35f, 0.45f, false, false, true, 0f, AutomobilitySounds.ROLLING::require);

    public static final ResourceKey<ChassisKind> CAR = BOOTSTRAP.register(Automobility.rl("car"), DEFAULT);

    /**
     * Велосипед: педали вместо двигателя, наклон в поворотах, тишина, корпус по ходу движения.
     *
     * <p>Мускульная скорость подобрана так, чтобы спокойный ход вышел около 5,8 блока в секунду —
     * это два десятка километров в час, то есть настоящий велосипед, а не мопед.</p>
     *
     * <p>Прыжок 0.42 даёт замеренные 1,32 блока — ровно ванильный прыжок игрока. Это и есть смысл
     * числа: велосипед должен въезжать туда же, куда игрок заходит ногами, иначе бордюр посреди
     * дороги означает «слезь и веди руками».</p>
     */
    public static final ResourceKey<ChassisKind> BICYCLE = BOOTSTRAP.register(Automobility.rl("bicycle"),
            new ChassisKind(false, false, Optional.of(true), false, false, 1f, true,
                    0.4f, 0.45f, false, true, true, 0.42f, AutomobilitySounds.ROLLING::require));

    /**
     * Скейт: трогается с толчка, не наклоняется, медленнее велосипеда, седок стоит.
     *
     * <p>Наклон выключен явно, а не оставлен на усмотрение числа колёс: у доски их четыре, и
     * умолчание и так ответило бы «не наклоняется», — но ответило бы случайно, а профиль должен
     * говорить о доске то, что про неё известно.</p>
     *
     * <p>Прыжок ниже велосипедного: 0.38 против 0.42, замеренные 1,09 блока против 1,32. Так и
     * должно быть — олли это щелчок доской, а не подъём всем телом. Первым числом здесь стояло 0.5,
     * и живая проба его отвергла: 1,82 блока читаются не как трюк, а как выключенное тяготение.
     * Нынешнее число всё ещё перекрывает блок, то есть на бордюр доска заскакивает, — но впритык,
     * и это именно то ощущение, которого от олли и ждут.</p>
     */
    public static final ResourceKey<ChassisKind> SKATEBOARD = BOOTSTRAP.register(Automobility.rl("skateboard"),
            new ChassisKind(false, false, Optional.of(false), false, true, 0.8f, true,
                    0.5f, 0.38f, true, false, false, 0.38f, AutomobilitySounds.ROLLING::require));

    /**
     * Необязательное поле, которое всё-таки проверяется.
     *
     * <p>Ванильный {@code optionalFieldOf(имя, умолчание)} на непонятном значении молча подставляет
     * умолчание. Для профиля движения это худший из возможных ответов: {@code "powered": "да"}
     * превратилось бы в «двигатель нужен», автор датапака ничего бы не заметил, а игрок получил бы
     * велосипед, который не собирается без мотора. Здесь пропущенное поле — умолчание, а
     * <b>испорченное</b> — ошибка разбора всей записи, то есть строка в журнале и пропущенный
     * профиль. Это ровно то правило снисходительного разбора, которым живёт весь мод: ломается та
     * запись, в которой опечатка, а не всё вокруг.</p>
     */
    private static <T> MapCodec<T> strict(Codec<T> codec, String name, T fallback) {
        return strictLazy(codec, name, () -> fallback);
    }

    /**
     * То же с отложенным умолчанием — для полей, чьё значение по умолчанию само лежит в реестре.
     *
     * <p>Звук по умолчанию нельзя вычислить в тот момент, когда собирается кодек: кодеки строятся
     * при инициализации мода, а реестр звуков заполняется позже. Разбор же случается при загрузке
     * мира, когда всё на местах.</p>
     */
    private static <T> MapCodec<T> strictLazy(Codec<T> codec, String name, Supplier<T> fallback) {
        return new MapCodec<>() {
            @Override
            public <O> DataResult<T> decode(DynamicOps<O> ops, MapLike<O> input) {
                var raw = input.get(name);
                return raw == null ? DataResult.success(fallback.get()) : codec.parse(ops, raw);
            }

            @Override
            public <O> RecordBuilder<O> encode(T value, DynamicOps<O> ops, RecordBuilder<O> prefix) {
                return prefix.add(name, codec.encodeStart(ops, value));
            }

            @Override
            public <O> Stream<O> keys(DynamicOps<O> ops) {
                return Stream.of(ops.createString(name));
            }
        };
    }

    /**
     * То же для поля, у которого «не написано» — само по себе значимый ответ.
     *
     * <p>Отдельно от {@link #strict} потому, что пустое значение обязано <b>не попадать</b> в запись
     * при обратной записи. Профиль уезжает клиенту тем же кодеком, и подставленный вместо пустоты
     * {@code false} означал бы, что клиент считает наклон запрещённым там, где сервер оставил его на
     * усмотрение числа колёс, — и вся двухколёсная техника перестала бы наклоняться на экране.</p>
     */
    private static <T> MapCodec<Optional<T>> strictOptional(Codec<T> codec, String name) {
        return new MapCodec<>() {
            @Override
            public <O> DataResult<Optional<T>> decode(DynamicOps<O> ops, MapLike<O> input) {
                var raw = input.get(name);
                return raw == null ? DataResult.success(Optional.empty())
                        : codec.parse(ops, raw).map(Optional::of);
            }

            @Override
            public <O> RecordBuilder<O> encode(Optional<T> value, DynamicOps<O> ops, RecordBuilder<O> prefix) {
                return value.map(v -> prefix.add(name, codec.encodeStart(ops, v))).orElse(prefix);
            }

            @Override
            public <O> Stream<O> keys(DynamicOps<O> ops) {
                return Stream.of(ops.createString(name));
            }
        };
    }

    public static ChassisKind create(boolean powered, boolean consumesFuel, Optional<Boolean> lean,
                                     boolean driftAllowed, boolean pushToStart, float maxSpeedScale,
                                     boolean silent, float muscleTorque, float muscleSpeed,
                                     boolean standing, boolean lockBodyForward, boolean steerableWheels,
                                     float jumpStrength, SoundEvent rollingSound) {
        return new ChassisKind(powered, consumesFuel, lean, driftAllowed, pushToStart, maxSpeedScale,
                silent, muscleTorque, muscleSpeed, standing, lockBodyForward, steerableWheels,
                jumpStrength, () -> rollingSound);
    }

    /** Профиль по ключу; {@link #DEFAULT}, если такого в реестре мира нет. */
    public static ChassisKind get(ResourceKey<ChassisKind> key, HolderLookup.Provider registries) {
        return registries.lookupOrThrow(REGISTRY).get(key).map(Holder.Reference::value).orElse(DEFAULT);
    }
}
