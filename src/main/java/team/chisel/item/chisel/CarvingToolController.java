package team.chisel.item.chisel;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.cricketcraft.chisel.api.CarvingTool;
import com.cricketcraft.chisel.api.Statistics;
import com.cricketcraft.chisel.api.carving.ICarvingGroup;
import com.cricketcraft.chisel.api.carving.ICarvingVariation;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import team.chisel.carving.Carving;
import team.chisel.config.Configurations;
import team.chisel.network.PacketHandler;
import team.chisel.network.message.MessageChiselSound;
import team.chisel.utils.General;

/** World interactions for registered carving tools. */
public final class CarvingToolController {

    private boolean cycling;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        EntityPlayer player = event.entityPlayer;
        if (event.useItem == Event.Result.DENY || player.inventory.currentItem < 0
            || player.inventory.currentItem >= 9
            || player.openContainer != player.inventoryContainer) return;
        ItemStack held = player.getCurrentEquippedItem();
        CarvingTool tool = CarvingTool.find(held);
        if (tool == null) return;

        if (event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) {
            if (!event.world.isRemote && Configurations.ironChiselCanLeftClick) cycleBlock(event, held, tool);
            return;
        }
        if (!tool.canOpenGui(held, player)) return;

        // On the client cancel the block use, letting vanilla send its fallback air click.
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) event.setCanceled(true);
        if (!event.world.isRemote) ChiselController.INSTANCE.queueOpenGui(player, held.copy());
    }

    private void cycleBlock(PlayerInteractEvent event, ItemStack held, CarvingTool tool) {
        EntityPlayer player = event.entityPlayer;
        World world = event.world;
        int x = event.x, y = event.y, z = event.z;
        if (event.useBlock == Event.Result.DENY || event.face < 0
            || event.face >= 6
            || cycling
            || world.captureBlockSnapshots
            || world.restoringBlockSnapshots) return;
        Block before = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        if (before == Blocks.air || before.hasTileEntity(meta)
            || world.getTileEntity(x, y, z) != null
            || before.getBlockHardness(world, x, y, z) < 0) return;
        ICarvingGroup group = Carving.chisel.getGroup(before, meta);
        if (group == null) return;
        ItemStack target = tool.storesInput() ? General.getChiselTarget(held) : null;
        // A selected pattern locks the tool to that variation. Never cycle or mine on a mismatch.
        if (target != null) event.setCanceled(true);
        ICarvingVariation variation = target == null
            ? ChiselController.getAdjacentVariation(group, before, meta, player.isSneaking())
            : ChiselController.getTargetVariation(group, target);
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
        if (!player.capabilities.isCreativeMode)
            tool.carve(held, player, 1, Configurations.allowChiselDamage, CarvingTool.Use.MANUAL);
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

        cycling = true;
        boolean accepted = false;
        try {
            ForgeDirection face = ForgeDirection.VALID_DIRECTIONS[event.face];
            accepted = !ForgeEventFactory.onPlayerBlockPlace(event.entityPlayer, snapshot, face)
                .isCanceled() && event.entityPlayer.getCurrentEquippedItem() == held && CarvingTool.canUse(held);
        } finally {
            cycling = false;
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

}
