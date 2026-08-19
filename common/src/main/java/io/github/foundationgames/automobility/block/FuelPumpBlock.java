package io.github.foundationgames.automobility.block;

import io.github.foundationgames.automobility.block.entity.FuelPumpBlockEntity;
import io.github.foundationgames.automobility.config.AutomobilityConfig;
import io.github.foundationgames.automobility.fuel.FuelPumps;
import io.github.foundationgames.automobility.fuel.FuelValues;
import io.github.foundationgames.automobility.fuel.PumpAuthorizations;
import io.github.foundationgames.automobility.item.FuelCanisterItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Бензоколонка мода.
 *
 * <p>Тычок по ней делает одно из трёх, в зависимости от того, что в руке: топливом из
 * {@code fuelItems} её заправляют саму, канистрой — переливают из неё в канистру, пустой рукой или
 * чем угодно ещё — наливают стоящей рядом машине. Порядок проверок именно такой, потому что уголь
 * в руке однозначнее намерения «налей машине»: с полными руками угля к колонке подходят, чтобы её
 * снабдить.</p>
 *
 * <p><b>Почему свой блок, если колонкой может работать любой.</b> Список в конфиге и тег назначают
 * колонкой чужой блок, но такой колонке негде хранить буфер — она льёт из ниоткуда. Собственный
 * блок нужен затем, чтобы заправка была хозяйством: её надо снабжать, и её запас можно кончить.</p>
 */
public class FuelPumpBlock extends HorizontalDirectionalBlock implements EntityBlock {

    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(2, 0, 2, 14, 2, 14),
            Block.box(3, 2, 3, 13, 16, 13));

    public FuelPumpBlock(Properties settings) {
        super(settings);
        this.registerDefaultState(this.defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hitResult) {
        // Клиент не знает ни буфера колонки, ни выданных разрешений: и то и другое живёт только на
        // сервере. Поэтому он лишь машет рукой, а решение целиком за сервером.
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        var stack = player.getItemInHand(hand);

        if (stack.getItem() instanceof FuelCanisterItem) {
            return fillCanister(serverLevel, pos, player, stack);
        }

        float litres = FuelValues.litresOf(stack);
        if (litres > 0) {
            return acceptFuel(serverLevel, pos, player, stack, litres);
        }

        FuelPumps.serve(serverLevel, pos, player).tell(player);
        return InteractionResult.CONSUME;
    }

    /**
     * Принимает предмет-топливо в буфер — целиком или никак.
     *
     * <p>Частичный приём означал бы, что остаток куска угля исчезает в округлении, и заметить это
     * можно было бы только по числам в {@code pump scan}. Лучше отказать.</p>
     */
    private InteractionResult acceptFuel(ServerLevel level, BlockPos pos, Player player,
                                         ItemStack stack, float litres) {
        if (!(level.getBlockEntity(pos) instanceof FuelPumpBlockEntity pump)) {
            return InteractionResult.CONSUME;
        }

        if (pump.getFuel() + litres > FuelPumpBlockEntity.CAPACITY) {
            say(player, "dialog.automobility.pump.bufferFull", false,
                    String.format(Locale.ROOT, "%.0f", pump.getFuel()),
                    String.format(Locale.ROOT, "%.0f", FuelPumpBlockEntity.CAPACITY));
            return InteractionResult.CONSUME;
        }

        pump.insert(litres);

        if (!player.isCreative()) {
            var remainder = stack.getItem().getCraftingRemainingItem();
            stack.shrink(1);
            if (remainder != null && !player.getInventory().add(new ItemStack(remainder))) {
                player.drop(new ItemStack(remainder), false);
            }
        }

        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8f, 1.1f);
        say(player, "dialog.automobility.pump.filled", true,
                String.format(Locale.ROOT, "%.0f", pump.getFuel()),
                String.format(Locale.ROOT, "%.0f", FuelPumpBlockEntity.CAPACITY));
        return InteractionResult.CONSUME;
    }

    /**
     * Переливает из колонки в канистру.
     *
     * <p>При включённых разрешениях колонка канистру не наливает вовсе: разрешение выдаётся на номер
     * машины, а у канистры номера нет — налив в неё был бы дырой, через которую топливо утекает
     * мимо всякой кассы.</p>
     */
    private InteractionResult fillCanister(ServerLevel level, BlockPos pos, Player player, ItemStack stack) {
        if (AutomobilityConfig.get().pumpRequiresAuthorization) {
            say(player, "dialog.automobility.pump.noCanister", false);
            return InteractionResult.CONSUME;
        }

        if (!(level.getBlockEntity(pos) instanceof FuelPumpBlockEntity pump)) {
            return InteractionResult.CONSUME;
        }

        float room = FuelCanisterItem.room(stack);
        if (room <= 0) {
            say(player, "dialog.automobility.pump.canisterFull", false);
            return InteractionResult.CONSUME;
        }

        float taken = pump.drain(room);
        if (taken <= 0) {
            say(player, "dialog.automobility.pump.empty", false);
            return InteractionResult.CONSUME;
        }

        FuelCanisterItem.setFuel(stack, FuelCanisterItem.fuelOf(stack) + taken);
        level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.8f, 1.1f);
        say(player, "dialog.automobility.pump.canisterFilled", true,
                String.format(Locale.ROOT, "%.1f", FuelCanisterItem.fuelOf(stack)));
        return InteractionResult.CONSUME;
    }

    private static void say(Player player, String key, boolean good, Object... args) {
        player.displayClientMessage(Component.translatable(key, args)
                .withStyle(good ? ChatFormatting.GOLD : ChatFormatting.RED), true);
    }

    /**
     * Снесённая колонка забирает с собой свои разрешения. Ждать общей уборки здесь нельзя: место
     * освободилось, и следующая постройка на нём не должна унаследовать чужие оплаченные литры.
     */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!newState.is(this) && level instanceof ServerLevel serverLevel) {
            PumpAuthorizations.get(serverLevel).forget(pos);
        }

        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return this.defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FuelPumpBlockEntity(pos, state);
    }
}
