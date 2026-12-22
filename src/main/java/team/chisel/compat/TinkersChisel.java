package team.chisel.compat;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.WorldEvent;

import com.cricketcraft.chisel.api.Statistics;
import com.cricketcraft.chisel.api.carving.ICarvingGroup;
import com.cricketcraft.chisel.api.carving.ICarvingVariation;
import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import iguanaman.iguanatweakstconstruct.IguanaTweaksTConstruct;
import iguanaman.iguanatweakstconstruct.leveling.LevelingLogic;
import iguanaman.iguanatweakstconstruct.reference.Config;
import iguanaman.iguanatweakstconstruct.reference.Reference;
import tconstruct.TConstruct;
import tconstruct.library.crafting.Detailing.DetailInput;
import tconstruct.library.crafting.ModifyBuilder;
import tconstruct.library.modifier.ItemModifier;
import tconstruct.library.tools.AbilityHelper;
import tconstruct.tools.TinkerTools;
import team.chisel.Chisel;
import team.chisel.carving.Carving;
import team.chisel.config.Configurations;
import team.chisel.init.ChiselItems;
import team.chisel.item.chisel.ChiselController;
import team.chisel.network.PacketHandler;
import team.chisel.network.message.MessageChiselSound;
import team.chisel.utils.General;

/** Chisel Carving for TiC chisels, including the Auto Chisel. */
public final class TinkersChisel {

    private static final String KEY = "ChiselCarving";
    private static Item tool;
    private static boolean leveling;
    private static final Map<EntityPlayer, PendingDetail> pending = new IdentityHashMap<>();
    private static final Map<WorldServer, MachinePlayer> machinePlayers = new IdentityHashMap<>();
    private BlockSnapshot cycling;

    static void register() {
        CarvingModifier.register();
    }

    private static boolean isTool(ItemStack stack) {
        return tool != null && stack != null
            && stack.getItem() == tool
            && stack.stackSize == 1
            && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey("InfiTool", 10);
    }

    public static boolean canUse(ItemStack stack) {
        if (!isTool(stack)) return false;
        NBTTagCompound tags = stack.getTagCompound()
            .getCompoundTag("InfiTool");
        return tags.getBoolean(KEY) && !tags.getBoolean("Broken");
    }

    /** One native use per converted block. A level-up resets Iguana's counter, so award XP one at a time. */
    public static int carve(ItemStack stack, EntityPlayer player, int requested) {
        if (player.worldObj.isRemote || !canUse(stack)) return 0;
        if (player.capabilities.isCreativeMode) return requested;
        return carve(stack, player, requested, false);
    }

    /** A machine pays for each converted block, but earns at most one XP per batch. */
    public static int carveInMachine(ItemStack stack, TileEntity machine, int requested) {
        if (!(machine.getWorldObj() instanceof WorldServer world) || requested <= 0 || !canUse(stack)) return 0;
        MachinePlayer player = machinePlayers.computeIfAbsent(world, MachinePlayer::new);
        player.setPosition(machine.xCoord + 0.5, machine.yCoord + 0.5, machine.zCoord + 0.5);
        return carve(stack, player, requested, true);
    }

    private static int carve(ItemStack stack, EntityPlayer player, int requested, boolean automated) {
        int completed = 0;
        while (completed < requested && canUse(stack)) {
            if (Configurations.allowChiselDamage) CarvingModifier.damage(stack, player);
            if (leveling && !automated) Iguana.addXp(stack, player);
            completed++;
        }
        if (leveling && automated && completed > 0) Iguana.addXp(stack, player);
        return completed;
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world instanceof WorldServer) machinePlayers.remove(event.world);
    }

    private static final class MachinePlayer extends FakePlayer {

        private static final GameProfile PROFILE = new GameProfile(
            UUID.fromString("c6e5d08e-36ce-4a56-a997-1ddaf28c5913"),
            "[AutoChisel]");

        private MachinePlayer(WorldServer world) {
            super(world, PROFILE);
        }

        @Override
        public void addChatMessage(IChatComponent message) {
            // Iguana sends level-up messages, but a machine has no client connection.
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        EntityPlayer player = event.entityPlayer;
        // Several use packets can arrive in one server tick. Settle the prior use before TiC edits the copy.
        if (!event.world.isRemote && !pending.isEmpty()) {
            PendingDetail previous = pending.remove(player);
            if (previous != null) previous.finish();
        }
        if (event.useItem == Event.Result.DENY || player.inventory.currentItem < 0
            || player.inventory.currentItem >= 9
            || player.openContainer != player.inventoryContainer) return;
        ItemStack held = player.getCurrentEquippedItem();
        if (!canUse(held)) return;

        if (event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) {
            if (!event.world.isRemote && Configurations.ironChiselCanLeftClick) cycleBlock(event, held);
            return;
        }
        if (!player.isSneaking()) return;

        // On the client cancel the block use, letting vanilla send its fallback air click.
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) event.setCanceled(true);
        if (!event.world.isRemote) ChiselController.INSTANCE.queueOpenGui(player, held.copy());
    }

    private void cycleBlock(PlayerInteractEvent event, ItemStack held) {
        EntityPlayer player = event.entityPlayer;
        World world = event.world;
        int x = event.x, y = event.y, z = event.z;
        if (event.useBlock == Event.Result.DENY || event.face < 0
            || event.face >= 6
            || cycling != null
            || world.captureBlockSnapshots
            || world.restoringBlockSnapshots) return;
        Block before = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        if (before == Blocks.air || before.hasTileEntity(meta)
            || world.getTileEntity(x, y, z) != null
            || before.getBlockHardness(world, x, y, z) < 0) return;
        ICarvingGroup group = Carving.chisel.getGroup(before, meta);
        if (group == null) return;
        ICarvingVariation variation = ChiselController.getAdjacentVariation(group, before, meta, player.isSneaking());
        if (variation == null) return;
        Block after = variation.getBlock();
        int next = variation.getBlockMeta();
        if (after == null || after == Blocks.air
            || next < 0
            || next > 15
            || after.hasTileEntity(next)
            || (before == after && meta == next)) return;

        // Consume this swing before vanilla starts mining (or instantly removes the block in creative).
        event.setCanceled(true);
        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, event.face, held)) return;

        if (!replaceBlock(event, held, before, after, next)) return;
        carve(held, player, 1);
        player.addStat(Statistics.blocksChiseled, 1);
        if (player instanceof EntityPlayerMP && !(player instanceof FakePlayer)) {
            PacketHandler.INSTANCE.sendTo(new MessageChiselSound(x, y, z, variation, false), (EntityPlayerMP) player);
        }
    }

    // Stage the edit so protection handlers can reject it before any costs, effects or neighbor updates.
    private boolean replaceBlock(PlayerInteractEvent event, ItemStack held, Block before, Block after, int next) {
        World world = event.world;
        int x = event.x, y = event.y, z = event.z;
        BlockSnapshot snapshot = BlockSnapshot.getBlockSnapshot(world, x, y, z, 3);
        boolean changed = before == after ? world.setBlockMetadataWithNotify(x, y, z, next, 0)
            : world.setBlock(x, y, z, after, next, 0);
        if (!changed) return false;

        // This PlaceEvent is ours, not a second use of TiC's right-click detailing recipe.
        cycling = snapshot;
        boolean accepted = false;
        try {
            ForgeDirection face = ForgeDirection.VALID_DIRECTIONS[event.face];
            accepted = !ForgeEventFactory.onPlayerBlockPlace(event.entityPlayer, snapshot, face)
                .isCanceled() && event.entityPlayer.getCurrentEquippedItem() == held && canUse(held);
        } finally {
            cycling = null;
            if (!accepted) {
                world.restoringBlockSnapshots = true;
                try {
                    snapshot.restore(true, false);
                } finally {
                    world.restoringBlockSnapshots = false;
                }
            }
        }
        if (!accepted || world.getBlock(x, y, z) != after || world.getBlockMetadata(x, y, z) != next) return false;
        world.markAndNotifyBlock(x, y, z, null, before, after, 3);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDetail(BlockEvent.PlaceEvent event) {
        if (!leveling || event.world.isRemote
            || event.blockSnapshot == cycling
            || event.player.capabilities.isCreativeMode
            || !canUse(event.itemInHand)
            || !CarvingModifier.matchesDetail(event)) return;
        pending.put(event.player, new PendingDetail(event));
    }

    // Forge restores the post-use tool NBT *after* PlaceEvent. Wait for that and the final cancellation state.
    public static void finishDetails() {
        if (pending.isEmpty()) return;
        for (PendingDetail detail : pending.values()) detail.finish();
        pending.clear();
    }

    private static final class PendingDetail {

        private final BlockEvent.PlaceEvent event;
        private final int slot;

        private PendingDetail(BlockEvent.PlaceEvent event) {
            this.event = event;
            slot = event.player.inventory.currentItem;
        }

        private void finish() {
            if (event.isCanceled()) return;
            // The vanilla packet handler can replace the held stack with a copy after use.
            ItemStack stack = event.player.inventory.getStackInSlot(slot);
            if (ItemStack.areItemStacksEqual(stack, event.itemInHand)) Iguana.addXp(stack, event.player);
        }
    }

    private static final class Iguana {

        private static boolean enabled() {
            return IguanaTweaksTConstruct.pulsar.isPulseLoaded(Reference.PULSE_LEVELING);
        }

        private static void addXp(ItemStack stack, EntityPlayer player) {
            if (!(player instanceof FakePlayer) || Config.allowFakePlayerLeveling) {
                LevelingLogic.addXP(stack, player, 1);
            }
        }
    }

    // Only load TiC classes after Compatibility has checked the optional dependency.
    private static final class CarvingModifier extends ItemModifier {

        private static void register() {
            if (TinkerTools.chisel == null || ChiselItems.chisel == null) return;
            tool = TinkerTools.chisel;
            leveling = Chisel.iguanaTweaksLoaded && Iguana.enabled();
            ModifyBuilder.registerModifier(new CarvingModifier());
            MinecraftForge.EVENT_BUS.register(new TinkersChisel());
        }

        private static boolean matchesDetail(BlockEvent.PlaceEvent event) {
            Block before = event.blockSnapshot.getReplacedBlock();
            int meta = event.blockSnapshot.meta;
            int afterMeta = event.world.getBlockMetadata(event.x, event.y, event.z);
            if (before == event.placedBlock && meta == afterMeta) return false;
            DetailInput detail = TConstruct.chiselDetailing.getDetailing(before, meta);
            return detail != null && detail.outputMeta == afterMeta
                && event.placedBlock == Block.getBlockFromItem(detail.output.getItem());
        }

        private static void damage(ItemStack stack, EntityPlayer player) {
            AbilityHelper.damageTool(stack, 1, player, false);
        }

        private CarvingModifier() {
            super(new ItemStack[] { new ItemStack(ChiselItems.chisel) }, -1, KEY);
        }

        @Override
        protected boolean canModify(ItemStack input, ItemStack[] recipe) {
            if (!isTool(input)) return false;
            NBTTagCompound tags = getModifierTag(input);
            if (tags.hasKey(key) || tags.getBoolean("Broken")) return false;
            for (ItemStack donor : recipe) {
                if (donor != null && (donor.getItem() != ChiselItems.chisel || donor.isItemEnchanted()
                    || General.getChiselTarget(donor) != null)) return false;
            }
            return true;
        }

        @Override
        public void addMatchingEffect(ItemStack input) {
            // No render layer or modifier slot is needed.
        }

        @Override
        public void modify(ItemStack[] recipe, ItemStack input) {
            getModifierTag(input).setBoolean(key, true);
            addToolTip(input, "Chisel Carving", "Chisel Carving");
        }
    }
}
