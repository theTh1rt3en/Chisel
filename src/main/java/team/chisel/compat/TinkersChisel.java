package team.chisel.compat;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import tconstruct.library.crafting.ModifyBuilder;
import tconstruct.library.modifier.ItemModifier;
import tconstruct.library.tools.AbilityHelper;
import tconstruct.tools.TinkerTools;
import team.chisel.config.Configurations;
import team.chisel.init.ChiselItems;
import team.chisel.item.chisel.ChiselController;
import team.chisel.utils.General;

/** Manual carving only. The TiC tool must not become an IChiselItem (left click and Auto Chisel). */
public final class TinkersChisel {

    private static final String KEY = "ChiselCarving";
    private static Item tool;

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

    public static void damage(ItemStack stack, EntityPlayer player) {
        if (!player.worldObj.isRemote && Configurations.allowChiselDamage && canUse(stack)) {
            CarvingModifier.damage(stack, player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR || event.world.isRemote
            || event.useItem == Event.Result.DENY) return;
        EntityPlayer player = event.entityPlayer;
        ItemStack held = player.getCurrentEquippedItem();
        if (!canUse(held) || player.inventory.currentItem < 0
            || player.inventory.currentItem >= 9
            || player.openContainer != player.inventoryContainer) return;

        // A failed use on a block can also generate a RIGHT_CLICK_AIR packet.
        if (General.getMovingObjectPositionFromPlayer(event.world, player, false) == null) {
            ChiselController.INSTANCE.queueOpenGui(player, held.copy());
        }
    }

    // Only load TiC classes after Compatibility has checked the optional dependency.
    private static final class CarvingModifier extends ItemModifier {

        private static void register() {
            if (TinkerTools.chisel == null || ChiselItems.chisel == null) return;
            tool = TinkerTools.chisel;
            ModifyBuilder.registerModifier(new CarvingModifier());
            MinecraftForge.EVENT_BUS.register(new TinkersChisel());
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
