package team.chisel.block.tileentity;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.world.WorldEvent;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** Reuse one machine actor per server world, including for a batch that breaks its tool. */
public final class AutoChiselPlayer extends FakePlayer {

    private static final Map<WorldServer, AutoChiselPlayer> players = new IdentityHashMap<>();
    private static final GameProfile PROFILE = new GameProfile(
        UUID.fromString("c6e5d08e-36ce-4a56-a997-1ddaf28c5913"),
        "[AutoChisel]");

    static AutoChiselPlayer at(TileEntity machine) {
        AutoChiselPlayer player = players.computeIfAbsent((WorldServer) machine.getWorldObj(), AutoChiselPlayer::new);
        player.setPosition(machine.xCoord + 0.5, machine.yCoord + 0.5, machine.zCoord + 0.5);
        return player;
    }

    private AutoChiselPlayer(WorldServer world) {
        super(world, PROFILE);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world == worldObj) {
            players.remove(event.world);
            MinecraftForge.EVENT_BUS.unregister(this);
        }
    }

    @Override
    public void addChatMessage(IChatComponent message) {
        // A machine has no chat connection.
    }
}
