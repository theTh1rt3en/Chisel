package team.chisel.inventory;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.cricketcraft.chisel.api.CarvingTool;
import com.cricketcraft.chisel.api.carving.ICarvingRegistry;

import team.chisel.carving.Carving;
import team.chisel.item.chisel.ItemChisel;
import team.chisel.utils.General;

public class ContainerChisel extends Container {

    public final InventoryChiselSelection inventory;
    public InventoryPlayer playerInventory;
    int chiselSlot;
    public ItemStack chisel;
    public boolean finished;
    final boolean externalTool;
    private final boolean storesInput;
    public ICarvingRegistry carving;

    public ContainerChisel(InventoryPlayer inventoryplayer, InventoryChiselSelection inv) {
        inventory = inv;
        playerInventory = inventoryplayer;
        chiselSlot = playerInventory.currentItem;
        inv.container = this;

        int top = 8, left = 62;

        // selection slots
        for (int i = 0; i < InventoryChiselSelection.normalSlots; i++) {
            addSlotToContainer(
                new SlotChiselSelection(this, inventory, inventory, i, left + ((i % 10) * 18), top + ((i / 10) * 18)));
        }

        // main slot
        addSlotToContainer(new SlotChiselInput(this, inventory, InventoryChiselSelection.normalSlots, 24, 24));

        top += 112;
        left += 9;
        // main inv
        for (int i = 0; i < 27; i++) {
            addSlotToContainer(new Slot(inventoryplayer, i + 9, left + ((i % 9) * 18), top + (i / 9) * 18));
        }

        top += 58;
        for (int i = 0; i < 9; i++) {
            addSlotToContainer(new Slot(inventoryplayer, i, left + ((i % 9) * 18), top + (i / 9) * 18));
        }

        chisel = inventoryplayer.getCurrentItem();
        CarvingTool tool = CarvingTool.find(chisel);
        externalTool = tool != null;
        storesInput = externalTool && tool.storesInput();
        if ((!externalTool || storesInput) && chisel != null && chisel.hasTagCompound()) {
            inventory.setInventorySlotContents(InventoryChiselSelection.normalSlots, General.getChiselTarget(chisel));
        }

        Item item = General.getItem(chisel);
        carving = item instanceof ItemChisel ? ItemChisel.carving : Carving.chisel;

        inventory.updateItems();
    }

    @Override
    public ItemStack slotClick(int par1, int par2, int par3, EntityPlayer par4EntityPlayer) {
        if (externalTool && !canInteractWith(par4EntityPlayer)) return null;
        // we need to subtract away all the other slots
        int clickedSlot = par1 - inventory.getSizeInventory() - 27;

        // if the player has clicked on the chisel or is trying to use a number key to force an itemstack into the slot
        // the chisel is in
        if (clickedSlot == chiselSlot || (par3 == 2 && par2 == chiselSlot)) return null;

        // Preview slots are not inventory. Only the server knows when a reinforced tool will break.
        if (externalTool && par1 >= 0 && par1 < InventoryChiselSelection.normalSlots) {
            if ((par3 == 0 || par3 == 1) && (par2 == 0 || par2 == 1)) {
                ((SlotChiselSelection) getSlot(par1)).takeSelection(par4EntityPlayer, par3 == 1);
            }
            return null;
        }
        ItemStack result = super.slotClick(par1, par2, par3, par4EntityPlayer);
        // Vanilla suppresses hotbar updates after an accepted click. Send the tool's NBT first.
        if (storesInput && !par4EntityPlayer.worldObj.isRemote) detectAndSendChanges();
        return result;
    }

    @Override
    public void onContainerClosed(EntityPlayer entityplayer) {
        if (externalTool) {
            finished = true;
            // A stored input already belongs to the tool, even if it moved or was dropped.
            // If it just broke in this menu, release the remainder before returning it.
            ItemStack remaining = inventory.getStackInSlotOnClosing(InventoryChiselSelection.normalSlots);
            if (!entityplayer.worldObj.isRemote && remaining != null
                && (!storesInput
                    || (playerInventory.getStackInSlot(chiselSlot) == chisel && !CarvingTool.canUse(chisel)))) {
                if (storesInput) chisel.getTagCompound()
                    .removeTag("chiselTarget");
                if (!entityplayer.inventory.addItemStackToInventory(remaining)) {
                    entityplayer.dropPlayerItemWithRandomChoice(remaining, false);
                }
            }
        }
        inventory.clearItems();
        super.onContainerClosed(entityplayer);
    }

    @Override
    public boolean canInteractWith(EntityPlayer entityplayer) {
        if (!externalTool) return inventory.isUseableByPlayer(entityplayer);
        ItemStack held = entityplayer.getCurrentEquippedItem();
        return !finished && entityplayer.inventory == playerInventory
            && playerInventory.currentItem == chiselSlot
            && (entityplayer.worldObj.isRemote || held == chisel)
            && CarvingTool.canUse(held);
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer entity, int slotIdx) {
        if (externalTool) {
            if (!canInteractWith(entity) || slotIdx < 0 || slotIdx >= inventorySlots.size()) return null;
            if (slotIdx < InventoryChiselSelection.normalSlots) {
                ((SlotChiselSelection) getSlot(slotIdx)).takeSelection(entity, true);
                return null;
            }
        }
        ItemStack itemstack = null;
        Slot slot = (Slot) this.inventorySlots.get(slotIdx);

        if (slot != null && slot.getHasStack()) {
            ItemStack itemstack1 = slot.getStack();
            itemstack = itemstack1.copy();

            if (slotIdx > InventoryChiselSelection.normalSlots) {
                // clicked in player inventory
                if (!this.mergeItemStack(
                    itemstack1,
                    InventoryChiselSelection.normalSlots,
                    InventoryChiselSelection.normalSlots + 1,
                    false)) {
                    return null;
                }
            } else {
                // only run this logic if a chisel selection slot was clicked (i.e. not the input slot)
                if (slotIdx != InventoryChiselSelection.normalSlots) {
                    entity.inventory.setItemStack(itemstack1.copy());
                    slot.onPickupFromSlot(entity, itemstack1);
                    itemstack1 = entity.inventory.getItemStack();
                    entity.inventory.setItemStack(null);
                }

                if (!this.mergeItemStack(
                    itemstack1,
                    InventoryChiselSelection.normalSlots + 1,
                    InventoryChiselSelection.normalSlots + 1 + 36,
                    false)) {
                    entity.inventory.setItemStack(itemstack1);
                    if (slotIdx == InventoryChiselSelection.normalSlots) {
                        slot.onPickupFromSlot(entity, itemstack1);
                        slot.putStack(null);
                    }
                    return null;
                }
            }
            slot.onSlotChange(itemstack1, itemstack);

            if (itemstack1.stackSize == 0) {
                slot.putStack(null);
            } else {
                slot.putStack(itemstack1);
                slot.onSlotChanged();
            }
            if (itemstack1.stackSize == itemstack.stackSize) {
                return null;
            }
            if (slotIdx >= InventoryChiselSelection.normalSlots) {
                slot.onPickupFromSlot(entity, itemstack1);
            }
            if (itemstack1.stackSize == 0) {
                slot.putStack(null);
                return null;
            }
        }
        return itemstack;
    }

    /**
     * Added validation of slot input Only Chiselable allowed
     *
     * @author Léa Gris
     */
    @Override
    protected boolean mergeItemStack(ItemStack par1ItemStack, int fromIndex, int toIndex, boolean reversOrder) {
        return ((Slot) this.inventorySlots.get(reversOrder ? toIndex - 1 : fromIndex)).isItemValid(par1ItemStack)
            && super.mergeItemStack(par1ItemStack, fromIndex, toIndex, reversOrder);
    }

    public void onChiselSlotChanged() {
        ItemStack stack = playerInventory.getStackInSlot(chiselSlot);
        if (externalTool) {
            if (!storesInput || finished || stack != chisel || playerInventory.player.worldObj.isRemote) return;
            ItemStack input = inventory.getStackInSpecialSlot();
            if (input == null || input.stackSize <= 0) chisel.getTagCompound()
                .removeTag("chiselTarget");
            else General.setChiselTarget(chisel, input);
            return;
        }
        if (stack == null || !stack.isItemEqual(chisel)) finished = true;

        if (finished) return;

        General.setChiselTarget(chisel, inventory.getStackInSpecialSlot());

        playerInventory.setInventorySlotContents(chiselSlot, chisel);
    }
}
