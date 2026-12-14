package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.BlockInfo;
import dev.blockshuffle.rbw.core.Hashing;
import dev.blockshuffle.rbw.core.Trait;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CoralBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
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

/** Indexed by raw registry id; built on the server thread after tags bind, then only read. */
public final class BlockCatalog {
    // Matched by id because some of these do not exist in older versions.
    private static final Set<String> TECHNICAL = Set.of(
            "barrier", "structure_void", "structure_block", "jigsaw", "command_block", "chain_command_block",
            "repeating_command_block", "light", "moving_piston", "piston_head", "end_portal",
            "end_portal_frame", "end_gateway", "nether_portal", "spawner", "trial_spawner", "vault",
            "frosted_ice", "test_block", "test_instance_block");

    private static final Set<String> HAZARDS = Set.of(
            "magma_block", "tnt", "cactus", "campfire", "soul_campfire", "fire", "soul_fire",
            "sweet_berry_bush", "wither_rose", "powder_snow", "lava", "lava_cauldron", "pointed_dripstone",
            "cobweb",
            // Shatters under whoever steps on it.
            "brittle_ice",
            // Melts into new water next to a light source.
            "ice",
            // Soaks up the water around it.
            "sponge");

    private final List<BlockInfo> infos;
    private final BlockState[][] states;
    private final boolean[] tall;

    private BlockCatalog(List<BlockInfo> infos, BlockState[][] states, boolean[] tall) {
        this.infos = List.copyOf(infos);
        this.states = states;
        this.tall = tall;
    }

    public static BlockCatalog snapshot(FeatureFlagSet features) {
        int size = BuiltInRegistries.BLOCK.size();
        List<BlockInfo> infos = new ArrayList<>(size);
        BlockState[][] states = new BlockState[size][];
        boolean[] tall = new boolean[size];
        for (int id = 0; id < size; id++) {
            Block block = BuiltInRegistries.BLOCK.byId(id);
            BlockState state = safeState(block);
            Set<String> tags = BuiltInRegistries.BLOCK.wrapAsHolder(block).tags()
                    .map(tag -> tag.location().toString())
                    .collect(Collectors.toSet());
            String name = BuiltInRegistries.BLOCK.getKey(block).toString();
            Set<Trait> traits = traits(block, state, name);
            // Experimental blocks this world has not switched on.
            if (!block.isEnabled(features)) {
                traits.add(Trait.TECHNICAL);
            }
            infos.add(new BlockInfo(name, traits, tags));
            states[id] = variants(state);
            tall[id] = state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF);
        }
        RandomBlockWorld.LOGGER.info("Blocks with the container category: {}", infos.stream()
                .filter(info -> info.has(Trait.CONTAINER)).map(BlockInfo::id).sorted().toList());
        return new BlockCatalog(infos, states, tall);
    }

    private static BlockState safeState(Block block) {
        BlockState state = block.defaultBlockState();
        // Generated leaves with no trunk would otherwise decay.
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

    private static Set<Trait> traits(Block block, BlockState state, String name) {
        String vanillaName = name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : "";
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
                || block instanceof NoteBlock || vanillaName.endsWith("copper_bulb")) {
            traits.add(Trait.REDSTONE);
        }
        if (state.hasBlockEntity()) {
            traits.add(Trait.BLOCK_ENTITY);
            if (isContainer(block, state)) {
                traits.add(Trait.CONTAINER);
            }
        }
        if (TECHNICAL.contains(vanillaName)) {
            traits.add(Trait.TECHNICAL);
        }
        if (!air && !liquid && block.defaultDestroyTime() < 0) {
            traits.add(Trait.UNBREAKABLE);
        }
        if (state.getLightEmission() > 0) {
            traits.add(Trait.LIGHT_EMITTING);
        }
        if (Plants.isPlant(block)) {
            traits.add(Trait.PLANT);
        }
        if (!air && !liquid && !state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
            traits.add(Trait.NON_FULL);
            // Unknown shapes are assumed to need a supporting neighbour.
            if (!(block instanceof SlabBlock || block instanceof StairBlock || block instanceof FenceBlock
                    || block instanceof FenceGateBlock || block instanceof WallBlock
                    || block instanceof IronBarsBlock || state.hasBlockEntity())) {
                traits.add(Trait.SUPPORT_DEPENDENT);
            }
        }
        // Full cubes, but coral dies without water and chorus flowers pop off without support.
        if (block instanceof CoralBlock || block == Blocks.CHORUS_FLOWER) {
            traits.add(Trait.SUPPORT_DEPENDENT);
        }
        if (HAZARDS.contains(vanillaName) || block instanceof InfestedBlock) {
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

    // Anything that stores items, plus the ender chest, whose contents live on the player.
    private static boolean isContainer(Block block, BlockState state) {
        if (block == Blocks.ENDER_CHEST) {
            return true;
        }
        if (block instanceof EntityBlock entityBlock) {
            try {
                return entityBlock.newBlockEntity(BlockPos.ZERO, state) instanceof Container;
            } catch (RuntimeException e) {
                return false;
            }
        }
        return false;
    }

    public List<BlockInfo> infos() {
        return infos;
    }

    public boolean isUpperHalf(int id, BlockState state) {
        return tall[id] && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
    }

    public BlockState stateFor(int id, boolean randomizeOrientation, long variantHash) {
        BlockState[] options = states[id];
        if (!randomizeOrientation || options.length == 1) {
            return options[0];
        }
        return options[Hashing.bounded(variantHash, options.length)];
    }
}
