package io.github.foundationgames.automobility.automobile;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Optional;

/**
 * Состояние конкретной машины — всё, что отличает её от других машин того же состава.
 *
 * <p><b>Зачем отдельная запись.</b> До неё в предмете-машине жили только рама, колёса и двигатель,
 * и это означало, что машина, поднятая в инвентарь и поставленная обратно, — это уже другая машина:
 * новый ванильный UUID, новый номер, потерянные топливо и замок. Для ролевого сервера, где машину
 * привязывают к парковочному месту, такое обнуление недопустимо.</p>
 *
 * <p><b>Почему все поля необязательные.</b> Здесь, в отличие от датапаков, ломать совместимость
 * нельзя: предметы-машины лежат у игроков в сундуках, и чтение старого предмета обязано срабатывать.
 * Отсутствие поля — это «значение не сохранялось», а не ошибка разбора; в таком случае машина
 * получит номер заново, как получала до появления этой записи.</p>
 *
 * <p>Запись будет расти: по мере появления подсистем сюда добавятся прочность, замок и
 * радиостанция. Каждое новое поле — только через {@code optionalFieldOf}, по той же причине.</p>
 *
 * @param fuel остаток топлива в литрах. {@code Optional}, а не «ноль по умолчанию»: пустота здесь
 *             значит «предмет сделан до появления баков либо это заготовка из творческой вкладки»,
 *             и такая машина получает полный бак, а не сухой. Ноль же — честный сухой бак, и
 *             машина, брошенная без бензина и поднятая ломом, обязана остаться без бензина.
 * @param keyId привязка к ключу — строкой, а не {@code UUID}. Разбор строки снисходителен: мусор
 *              в этом поле значит «машина ничья», тогда как codec для UUID уронил бы разбор всей
 *              записи, и вместе с привязкой пропали бы номер и бензин.
 * @param locked заперта ли машина. Обязательно переживает сворачивание в предмет: иначе замок
 *               обходится ломом и постановкой заново, и весь замок сводится к неудобству.
 */
public record VehicleState(String plate, Optional<Float> fuel, Optional<String> keyId,
                           Optional<Boolean> locked) {

    public static final Codec<VehicleState> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.STRING.optionalFieldOf("plate", "").forGetter(VehicleState::plate),
            Codec.FLOAT.optionalFieldOf("fuel").forGetter(VehicleState::fuel),
            Codec.STRING.optionalFieldOf("key_id").forGetter(VehicleState::keyId),
            Codec.BOOL.optionalFieldOf("locked").forGetter(VehicleState::locked)
    ).apply(inst, VehicleState::new));

    public boolean hasPlate() {
        return plate != null && !plate.isEmpty();
    }
}
