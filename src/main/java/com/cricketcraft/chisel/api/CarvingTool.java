package com.cricketcraft.chisel.api;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * An adapter for tools which can carve only on certain stacks, manage their own durability
 * and keep their own NBT. By default the menu returns unused input on close.
 * Existing {@link IChiselItem} implementations keep their normal behavior.
 */
public abstract class CarvingTool {

    public enum Use {
        MANUAL,
        MACHINE
    }

    private static final Map<Item, CarvingTool> tools = new IdentityHashMap<>();

    /** Register on both sides during mod initialization. Only one adapter may own an item. */
    public static void register(Item item, CarvingTool adapter) {
        Objects.requireNonNull(item);
        Objects.requireNonNull(adapter);
        if (item instanceof IChiselItem || tools.putIfAbsent(item, adapter) != null) {
            throw new IllegalArgumentException("Chisel already handles this item: " + item);
        }
    }

    /** Returns null for native chisels and unusable or unregistered tools. */
    public static CarvingTool find(ItemStack stack) {
        if (stack == null || stack.stackSize != 1) return null;
        CarvingTool tool = tools.get(stack.getItem());
        return tool != null && tool.isUsable(stack) ? tool : null;
    }

    public static boolean canUse(ItemStack stack) {
        return find(stack) != null;
    }

    /**
     * Opt into Chisel's chiselTarget tag. The input stays in the tool and selects the
     * matching world variation on left click. Other adapters keep their original behavior.
     */
    public boolean storesInput() {
        return false;
    }

    /** Both predicates must be side-effect free. */
    public abstract boolean isUsable(ItemStack stack);

    public abstract boolean canOpenGui(ItemStack stack, EntityPlayer player);

    /**
     * Called on the server for a valid transformation. Return the number of blocks actually
     * processed, between zero and requested. A usable tool must process a single world edit.
     * The caller owns the transfer of blocks. The tool owns all changes to its stack.
     */
    public abstract int carve(ItemStack stack, EntityPlayer player, int requested, boolean damage, Use use);
}
