package io.github.foundationgames.automobility.platform;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.brigadier.CommandDispatcher;
import io.github.foundationgames.automobility.controller.AutomobileController;
import io.github.foundationgames.automobility.radio.PcmSource;
import io.github.foundationgames.automobility.util.HexCons;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.item.ItemPropertyFunction;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public interface Platform {
    static void init(Platform instance) {
        GlobalPlatformInstance.INSTANCE = instance;
    }

    static Platform get() {
        if (GlobalPlatformInstance.INSTANCE == null) {
            throw new RuntimeException("Automobility's load order was disrupted!");
        }

        return GlobalPlatformInstance.INSTANCE;
    }

    CreativeModeTab creativeTab(ResourceLocation rl, Supplier<ItemStack> icon, CreativeModeTab.DisplayItemsGenerator displayItemsGenerator);

    void builtinItemRenderer(Item item, HexCons<ItemStack, ItemDisplayContext, PoseStack, MultiBufferSource, Integer, Integer> renderer);

    void itemModelPredicate(Item item, ResourceLocation id, ItemPropertyFunction predicate);

    <T extends AbstractContainerMenu> MenuType<T> menuType(BiFunction<Integer, Inventory, T> factory);

    @Nullable BlockColor blockColor(BlockState state);

    <T extends BlockEntity> BlockEntityType<T> blockEntity(BiFunction<BlockPos, BlockState, T> factory, Block... blocks);

    <T extends BlockEntity> void blockEntityRenderer(BlockEntityType<T> type, Function<BlockEntityRendererProvider.Context, BlockEntityRenderer<T>> provider);

    void serverSendPacket(ServerPlayer player, ResourceLocation rl, FriendlyByteBuf buf);

    void clientSendPacket(ResourceLocation rl, FriendlyByteBuf buf);

    <T extends Entity> EntityType<T> entityType(MobCategory category, BiFunction<EntityType<?>, Level, T> factory, EntityDimensions size, int updateRate, int updateRange, boolean internal, String key);

    <T extends Entity> void entityRenderer(EntityType<T> entity, Function<EntityRendererProvider.Context, EntityRenderer<T>> factory);

    void registerDataSerializer(ResourceLocation id, EntityDataSerializer<?> serializer);

    void registerClientCommand(BiConsumer<CommandDispatcher<SharedSuggestionProvider>, CommandBuildContext> callback);

    /**
     * Серверный близнец {@link #registerClientCommand}. Клиентский вариант существовал с самого
     * начала, серверного не было вовсе — поэтому у мода до сих пор нет ни одной команды, которой
     * можно было бы что-то проверить на выделенном сервере.
     *
     * <p>Обратный вызов зовётся один раз за поднятие сервера, до того как в мир зайдёт первый игрок.</p>
     */
    void registerServerCommand(BiConsumer<CommandDispatcher<CommandSourceStack>, CommandBuildContext> callback);

    /**
     * Даёт моду вклиниться в нажатие правой кнопкой по блоку — до собственного поведения блока.
     *
     * <p>Нужно ровно для одного: бензоколонкой может работать чужой блок, назначенный конфигом или
     * тегом, а подменить чужому блоку метод {@code use} нельзя. Обработчик обязан отвечать
     * {@code PASS} всюду, где он не берёт нажатие себе, иначе мод молча сломает поведение чужих
     * блоков по всему миру.</p>
     */
    void registerBlockUseCallback(BlockUseCallback callback);

    @FunctionalInterface
    interface BlockUseCallback {
        InteractionResult use(Player player, Level level, InteractionHand hand, BlockHitResult hit);
    }

    /**
     * Заводит клавишу мода и зовёт обработчик на каждое нажатие.
     *
     * <p>Клавиша у мода ровно одна, и это решение, а не недоделка. Замок, выбор места и радио —
     * три разные фичи, но все три спрашивают у водителя одно и то же: «что сделать с машиной, в
     * которой я сижу». Три бинда на три вопроса отняли бы у игрока три клавиши и заставили бы его
     * помнить, какая из них про что; одна открывает меню, в котором пункты видны и подписаны.</p>
     *
     * <p><b>Почему через платформу.</b> {@code KeyMapping} регистрируется по-разному: в Fabric это
     * {@code KeyBindingHelper} плюс опрос в клиентском тике, в других загрузчиках — своё. В
     * {@code common/} этого быть не может по тому же правилу, по которому там нет Fabric API.</p>
     *
     * <p>Зовётся только на клиенте; на выделенном сервере эта ветка мода не выполняется вовсе.</p>
     *
     * @param name       ключ перевода названия клавиши
     * @param category   ключ перевода раздела в настройках управления
     * @param defaultKey код GLFW клавиши по умолчанию
     * @param onPress    зовётся один раз на каждое нажатие, в игровом потоке клиента
     */
    void registerKeyMapping(String name, String category, int defaultKey, Runnable onPress);

    /**
     * Даёт моду нарисовать что-то поверх мира — после сущностей, но до интерфейса.
     *
     * <p>Своя отрисовка появилась ради отладки: ванильный F3+B рисует осепараллельные рамки, а
     * хитбоксы машины повёрнуты вслед за кузовом и наклонены вслед за подвеской, и ванильная рамка
     * вокруг наклонённой машины не совпадает ни с одной её гранью. Отладкой дело не кончилось —
     * подсветка мест рисуется тем же способом и без всякого флага отладки, — поэтому «debug» из
     * имени убран, а обработчиков разрешается несколько.</p>
     *
     * <p>Зовётся только с клиента; на выделенном сервере эта ветка мода не выполняется вовсе.</p>
     */
    void registerWorldRenderer(WorldRenderer renderer);

    /**
     * @param cameraPos положение камеры — начало координат отрисовки; координаты мира надо
     *                  сдвигать на него, иначе далеко от нуля рамки поплывут от нехватки точности
     */
    @FunctionalInterface
    interface WorldRenderer {
        void render(PoseStack pose, MultiBufferSource buffers, Vec3 cameraPos, float tickDelta);
    }

    /**
     * Зовёт обработчик на каждого игрока, вошедшего на сервер, — уже после того, как мир ему
     * отправлен.
     *
     * <p>Нужен ровно затем, чтобы отдать клиенту список радиостанций: адреса потоков живут в
     * серверном конфиге, а играет их клиент, и узнать о них он может только с сервера. Просить
     * список самому клиент не может — на входе он ещё не знает, есть ли этот мод на той
     * стороне.</p>
     */
    void registerPlayerJoinCallback(Consumer<ServerPlayer> callback);

    /**
     * Есть ли в этой сборке чем играть интернет-поток.
     *
     * <p>Ложь — не поломка, а обычное состояние публичной сборки: свой декодер мод не везёт (это
     * десятки мегабайт нативных библиотек и вторая копия подсистемы, которая уже есть у нас в
     * {@code Amereco-TV}), а чужой подключается необязательным коннектором. Радио при этом
     * работает: станции играют ванильными звуковыми событиями, а экран объясняет, почему
     * вещания нет.</p>
     */
    boolean radioStreamsAvailable();

    /**
     * Открывает поток на воспроизведение или отдаёт {@code null}, если играть его нечем.
     *
     * @param key    по чему склеиваются слушатели одного и того же — для журнала декодера
     * @param source сетевой адрес {@code http(s)} либо абсолютный путь к файлу на диске игрока.
     *               Путь допустим здесь и <b>только</b> здесь: его выбрал сам игрок в своей
     *               папке, у себя. Адрес из конфига сервера уезжает на чужие клиенты, и там путь
     *               к файлу означал бы чтение чужого диска — поэтому конфиг его и не принимает
     */
    @Nullable PcmSource openRadioStream(String key, String source);

    /**
     * Одной строкой: чем играются интернет-станции и играются ли вообще. Показывается на экране
     * радио — игрок обязан узнать причину молчания из игры, а не из журнала.
     */
    Component radioStreamStatus();

    SimpleParticleType simpleParticleType(boolean z);

    AutomobileController controller();

    Path getGameDir();

    /**
     * Каталог настроек игры. {@link #getGameDir()} для этого не годится: он указывает на корень
     * {@code .minecraft}, куда конфиги класть не принято, и до сих пор использовался ровно один раз —
     * для дампа встроенных ресурсов.
     */
    Path getConfigDir();
}
