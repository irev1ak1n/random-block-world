package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.BlockInfo;
import dev.blockshuffle.rbw.core.Trait;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.CoralBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Immutable snapshot of the block registry, indexed by raw registry id. Built on
 * the server thread after tags are bound and then only read.
 */
public final class BlockCatalog {
    private static final Set<Block> TECHNICAL = Set.of(
            Blocks.BARRIER, Blocks.STRUCTURE_VOID, Blocks.STRUCTURE_BLOCK, Blocks.JIGSAW, Blocks.COMMAND_BLOCK,
            Blocks.CHAIN_COMMAND_BLOCK, Blocks.REPEATING_COMMAND_BLOCK, Blocks.LIGHT, Blocks.MOVING_PISTON,
            Blocks.PISTON_HEAD, Blocks.END_PORTAL, Blocks.END_PORTAL_FRAME, Blocks.END_GATEWAY,
            Blocks.NETHER_PORTAL, Blocks.SPAWNER, Blocks.TRIAL_SPAWNER, Blocks.VAULT, Blocks.FROSTED_ICE,
            Blocks.TEST_BLOCK, Blocks.TEST_INSTANCE_BLOCK);

    private static final Set<Block> HAZARDS = Set.of(
            Blocks.MAGMA_BLOCK, Blocks.TNT, Blocks.CACTUS, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.FIRE,
            Blocks.SOUL_FIRE, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE, Blocks.POWDER_SNOW, Blocks.LAVA,
            Blocks.LAVA_CAULDRON, Blocks.POINTED_DRIPSTONE, Blocks.COBWEB,
            // Melts into new water next to a light source.
            Blocks.ICE,
            // Soaks up the water around it.
            Blocks.SPONGE);

    private final List<BlockInfo> infos;
    private final BlockState[][] states;
    private final boolean[] tall;

    private BlockCatalog(List<BlockInfo> infos, BlockState[][] states, boolean[] tall) {
        this.infos = List.copyOf(infos);
        this.states = states;
        this.tall = tall;
    }

    public static BlockCatalog snapshot() {
        int size = BuiltInRegistries.BLOCK.size();
        List<BlockInfo> infos = new ArrayList<>(size);
        BlockState[][] states = new BlockState[size][];
        boolean[] tall = new boolean[size];
        for (int id = 0; id < size; id++) {
            Block block = BuiltInRegistries.BLOCK.byId(id);
            BlockState state = safeState(block);
            Set<String> tags = state.getTags()
                    .map(tag -> tag.location().toString())
                    .collect(Collectors.toSet());
            infos.add(new BlockInfo(BuiltInRegistries.BLOCK.getKey(block).toString(), traits(block, state), tags));
            states[id] = variants(state);
            tall[id] = state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF);
        }
        return new BlockCatalog(infos, states, tall);
    }

    /** A state that stays valid wherever it is put. */
    private static BlockState safeState(Block block) {
        BlockState state = block.defaultBlockState();
        // Leaves placed by worldgen without a trunk would otherwise decay.
        if (state.hasProperty(BlockStateProperties.PERSISTENT)) {
            state = state.setValue(BlockStateProperties.PERSISTENT, true);
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return state;
    }

    private static BlockState[] variants(BlockState state) {
        if (state.hasProperty(RotatedPillarBlock.AXIS)) {
            return RotatedPillarBlock.AXIS.getPossibleValues().stream()
                    .map(axis -> state.setValue(RotatedPillarBlock.AXIS, axis))
                    .toArray(BlockState[]::new);
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return BlockStateProperties.HORIZONTAL_FACING.getPossibleValues().stream()
                    .map(facing -> state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing))
                    .toArray(BlockState[]::new);
        }
        return new BlockState[]{state};
    }

    private static Set<Trait> traits(Block block, BlockState state) {
        Set<Trait> traits = EnumSet.noneOf(Trait.class);
        boolean air = state.isAir();
        boolean liquid = block instanceof LiquidBlock || block == Blocks.BUBBLE_COLUMN;
        if (air) {
            traits.add(Trait.AIR);
        }
        if (liquid) {
            traits.add(Trait.FLUID);
        }
        if (block instanceof Fallable) {
            traits.add(Trait.FALLING);
        }
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                || state.hasProperty(BlockStateProperties.BED_PART)
                || block == Blocks.PISTON_HEAD || block == Blocks.MOVING_PISTON) {
            traits.add(Trait.MULTIBLOCK);
        }
        if (state.isSignalSource() || block instanceof PistonBaseBlock || block instanceof RedstoneLampBlock
                || block instanceof CopperBulbBlock || block instanceof NoteBlock) {
            traits.add(Trait.REDSTONE);
        }
        if (state.hasBlockEntity()) {
            traits.add(Trait.BLOCK_ENTITY);
        }
        if (TECHNICAL.contains(block)) {
            traits.add(Trait.TECHNICAL);
        }
        if (!air && !liquid && block.defaultDestroyTime() < 0) {
            traits.add(Trait.UNBREAKABLE);
        }
        if (state.getLightEmission() > 0) {
            traits.add(Trait.LIGHT_EMITTING);
        }
        if (block instanceof VegetationBlock || block instanceof LeavesBlock) {
            traits.add(Trait.PLANT);
        }
        if (!air && !liquid && !state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
            traits.add(Trait.NON_FULL);
            // Only shapes known to stand on their own are exempt; everything
            // else is assumed to need a supporting neighbour.
            if (!(block instanceof SlabBlock || block instanceof StairBlock || block instanceof FenceBlock
                    || block instanceof FenceGateBlock || block instanceof WallBlock
                    || block instanceof IronBarsBlock || state.hasBlockEntity())) {
                traits.add(Trait.SUPPORT_DEPENDENT);
            }
        }
        // Live coral turns into dead coral unless it touches water.
        if (block instanceof CoralBlock) {
            traits.add(Trait.SUPPORT_DEPENDENT);
        }
        if (HAZARDS.contains(block) || block instanceof InfestedBlock) {
            traits.add(Trait.HAZARD);
        }
        if (state.isRandomlyTicking()) {
            traits.add(Trait.TICKING);
        }
        if (block.getStateDefinition().getPossibleStates().stream().anyMatch(PoiTypes::hasPoi)) {
            traits.add(Trait.POINT_OF_INTEREST);
        }
        return traits;
    }

    public List<BlockInfo> infos() {
        return infos;
    }

    public boolean isUpperHalf(int id, BlockState state) {
        return tall[id] && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
    }

    /** The state to place for a block, picking an orientation from {@code variantHash} if requested. */
    public BlockState stateFor(int id, boolean randomizeOrientation, long variantHash) {
        BlockState[] options = states[id];
        if (!randomizeOrientation || options.length == 1) {
            return options[0];
        }
        return options[(int) Math.unsignedMultiplyHigh(variantHash, options.length)];
    }
}
