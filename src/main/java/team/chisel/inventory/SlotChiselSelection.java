package team.chisel.inventory;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;

import com.cricketcraft.chisel.api.CarvingTool;
import com.cricketcraft.chisel.api.IChiselItem;
import com.cricketcraft.chisel.api.Statistics;

import team.chisel.carving.Carving;
import team.chisel.config.Configurations;
import team.chisel.utils.General;
import team.chisel.utils.GeneralClient;

public class SlotChiselSelection extends Slot {

    private final ContainerChisel container;
    private final InventoryChiselSelection selInventory;

    public SlotChiselSelection(ContainerChisel container, InventoryChiselSelection inv, IInventory iinventory, int i,
        int j, int k) {
        super(iinventory, i, j, k);

        this.container = container;
        selInventory = inv;
    }

    @Override
    public boolean isItemValid(ItemStack itemstack) {
        return false;
    }

    @Override
    public boolean canTakeStack(EntityPlayer par1EntityPlayer) {
        if (container.finished || container.externalTool) return false;

        return par1EntityPlayer.inventory.getItemStack() == null;
    }

    void takeSelection(EntityPlayer player, boolean shift) {
        ItemStack input = selInventory.getStackInSpecialSlot();
        ItemStack preview = getStack();
        if (input == null || preview == null || input.isItemEqual(preview) || player.inventory.getItemStack() != null)
            return;
        if (player.worldObj.isRemote) {
            playSound(player, input);
            return;
        }

        ItemStack result = preview.copy();
        CarvingTool tool = CarvingTool.find(container.chisel);
        if (tool == null) return;
        int limit = Math.min(input.stackSize, result.getMaxStackSize());
        int count = tool
            .carve(container.chisel, player, limit, Configurations.allowChiselDamage, CarvingTool.Use.MANUAL);
        if (count <= 0 || count > limit) return;
        result.stackSize = count;
        selInventory.decrStackSize(InventoryChiselSelection.normalSlots, count);
        selInventory.updateItems();
        player.addStat(Statistics.blocksChiseled, count);

        // A broken tool closes the menu. Return output now and let onContainerClosed return unused input.
        boolean broken = !CarvingTool.canUse(container.chisel);
        if (shift || broken) {
            container.mergeItemStack(result, selInventory.getSizeInventory(), container.inventorySlots.size(), false);
        }
        if (result.stackSize > 0) {
            if (broken) player.dropPlayerItemWithRandomChoice(result, false);
            else player.inventory.setItemStack(result);
        }

        // Send the authoritative input, tool, inventory and cursor before vanilla suppresses predicted updates.
        container.detectAndSendChanges();
        if (player instanceof EntityPlayerMP && ((EntityPlayerMP) player).playerNetServerHandler != null) {
            ((EntityPlayerMP) player).updateHeldItem();
        }
    }

    @Override
    public void onPickupFromSlot(EntityPlayer player, ItemStack itemstack) {
        if (container.externalTool) return;
        ItemStack heldStack = player.inventory.getItemStack();
        ItemStack crafted = selInventory.inventory[InventoryChiselSelection.normalSlots];

        if (heldStack == null) {
            selInventory.decrStackSize(InventoryChiselSelection.normalSlots, 1);
        } else {
            putStack(itemstack.copy());

            player.inventory.setItemStack(null);

            if (selInventory.inventory[InventoryChiselSelection.normalSlots] == null) return;

            player.inventory.setItemStack(
                new ItemStack(
                    itemstack.getItem(),
                    selInventory.inventory[InventoryChiselSelection.normalSlots].stackSize,
                    itemstack.getItemDamage()));
            selInventory.setInventorySlotContents(InventoryChiselSelection.normalSlots, null);
        }

        selInventory.updateItems();

        if (((IChiselItem) container.chisel.getItem())
            .onChisel(player.worldObj, container.chisel, General.getVariation(crafted))) {
            container.chisel.damageItem(1, player);
            if (container.chisel.stackSize <= 0) {
                player.setCurrentItemOrArmor(0, null);
            }
        }

        if (player.worldObj.isRemote) {
            playSound(player, crafted);
        } else {
            container.playerInventory.player.addStat(Statistics.blocksChiseled, crafted.stackSize);
        }
    }

    private void playSound(EntityPlayer player, ItemStack crafted) {
        String sound = Carving.chisel.getVariationSound(crafted.getItem(), crafted.getItemDamage());
        GeneralClient.playChiselSound(
            player.worldObj,
            MathHelper.floor_double(player.posX),
            MathHelper.floor_double(player.posY),
            MathHelper.floor_double(player.posZ),
            sound);
    }
}
