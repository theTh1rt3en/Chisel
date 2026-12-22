package team.chisel.compat;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;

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
import team.chisel.config.Configurations;
import team.chisel.init.ChiselItems;
import team.chisel.item.chisel.ChiselController;
import team.chisel.utils.General;

/** Manual carving only. The TiC tool must not become an IChiselItem (left click and Auto Chisel). */
public final class TinkersChisel {

    private static final String KEY = "ChiselCarving";
    private static Item tool;
    private static boolean leveling;
    private static final Map<EntityPlayer, PendingDetail> pending = new IdentityHashMap<>();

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
        int completed = 0;
        while (completed < requested && canUse(stack)) {
            if (Configurations.allowChiselDamage) CarvingModifier.damage(stack, player);
            if (leveling) Iguana.addXp(stack, player);
            completed++;
        }
        return completed;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR
            && event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        EntityPlayer player = event.entityPlayer;
        // Several use packets can arrive in one server tick. Settle the prior use before TiC edits the copy.
        if (!event.world.isRemote && !pending.isEmpty()) {
            PendingDetail previous = pending.remove(player);
            if (previous != null) previous.finish();
        }
        if (!player.isSneaking() || event.useItem == Event.Result.DENY
            || player.inventory.currentItem < 0
            || player.inventory.currentItem >= 9
            || player.openContainer != player.inventoryContainer) return;
        ItemStack held = player.getCurrentEquippedItem();
        if (!canUse(held)) return;

        // On the client cancel the block use, letting vanilla send its fallback air click.
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) event.setCanceled(true);
        if (!event.world.isRemote) ChiselController.INSTANCE.queueOpenGui(player, held.copy());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDetail(BlockEvent.PlaceEvent event) {
        if (!leveling || event.world.isRemote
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
