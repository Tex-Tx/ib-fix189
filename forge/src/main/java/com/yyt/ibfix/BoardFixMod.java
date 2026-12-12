package com.yyt.ibfix;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * AerMini给我打200块钱
 */

@Mod(modid = "fix189board", name = "Fix189Board", version = "1.0.0", clientSideOnly = true)
public class BoardFixMod {

    private static final int UNLOCK_DURATION_TICKS = 200;
    private static final int UNLOCK_INTERVAL_TICKS = 20;
    private int tickAfterJoin = -1;
    private boolean frameHintShown = false;

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void sendUnlock() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getNetHandler() == null || mc.thePlayer == null) {
            return;
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(bos);
            dos.writeUTF(mc.thePlayer.getGameProfile().getName());
            dos.writeInt(-1);
            mc.getNetHandler().addToSendQueue(
                    new C17PacketCustomPayload("ib:main", new PacketBuffer(Unpooled.wrappedBuffer(bos.toByteArray()))));
        } catch (Exception ignored) {
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null || mc.getNetHandler() == null) {
            tickAfterJoin = -1;
            frameHintShown = false;
            return;
        }
        if (tickAfterJoin < 0) {
            tickAfterJoin = 0;
        }
        if (tickAfterJoin <= UNLOCK_DURATION_TICKS && tickAfterJoin % UNLOCK_INTERVAL_TICKS == 0) {
            sendUnlock();
        }
        if (tickAfterJoin < Integer.MAX_VALUE) {
            tickAfterJoin++;
        }
    }

    @SubscribeEvent
    public void onPlayerJoinWorld(EntityJoinWorldEvent event) {
        if (event.world.isRemote
                && event.entity instanceof EntityPlayer
                && event.entity == Minecraft.getMinecraft().thePlayer) {
            tickAfterJoin = 0;
            sendUnlock();
        }
    }

    @SubscribeEvent
    public void onFrameJoin(EntityJoinWorldEvent event) {
        if (!event.world.isRemote || !(event.entity instanceof EntityItemFrame) || frameHintShown) {
            return;
        }
        EntityItemFrame frame = (EntityItemFrame) event.entity;
        net.minecraft.item.ItemStack shown = frame.getDisplayedItem();
        if (shown != null && shown.getItem() instanceof net.minecraft.item.ItemMap) {
            frameHintShown = true;
            Minecraft mc = Minecraft.getMinecraft();
        }
    }
}
