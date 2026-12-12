package cn.pig.runtime;

import cn.pig.agent.NamespaceDetector;
import cn.pig.asm.ns.MappingKind;
import cn.pig.asm.ns.NamespaceRegistry;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufOutputStream;
import io.netty.buffer.Unpooled;
import org.objectweb.asm.commons.Remapper;

import java.io.DataOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class BoardRuntime {

    private static volatile boolean started;

    private BoardRuntime() {
    }

    public static synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        Thread t = new Thread(BoardRuntime::run, "Fix189Board-Inject");
        t.setDaemon(true);
        t.start();
    }

    private static void run() {
        MappingKind[] order = preferredKinds();
        while (true) {
            for (MappingKind kind : order) {
                try {
                    loop(setup(kind));
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable ignored) {
                }
            }
            try {
                Thread.sleep(5000L);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static MappingKind[] preferredKinds() {
        MappingKind detect;
        try {
            detect = NamespaceDetector.detect(BoardRuntime.class.getClassLoader());
        } catch (Throwable t) {
            detect = MappingKind.NOTCH;
        }
        MappingKind[] all = {MappingKind.NOTCH, MappingKind.SRG, MappingKind.MCP};
        MappingKind[] order = new MappingKind[3];
        int idx = 0;
        for (MappingKind k : all) {
            if (k != detect) {
                order[idx++] = k;
            }
        }
        order[2] = detect;
        return order;
    }

    private static final class Context {
        Method getMinecraft;
        Method getNetHandler;
        Field thePlayer;
        Method getSession;
        Method getUsername;
        Method addToSendQueue;
        Constructor<?> packetBufferCtor;
        Constructor<?> c17Ctor;
    }

    private static Context setup(MappingKind kind) throws Exception {
        ClassLoader loader = BoardRuntime.class.getClassLoader();
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        NamespaceRegistry reg = NamespaceRegistry.fromMcp(kind);
        Remapper rem = reg.remapper();

        String mcInternal = "net/minecraft/client/Minecraft";
        Class<?> mcClass = load(loader, ctx, reg.mapClassName(mcInternal));
        String packetInternal = "net/minecraft/network/Packet";
        Class<?> packetClass = load(loader, ctx, reg.mapClassName(packetInternal));
        String nhInternal = "net/minecraft/client/network/NetHandlerPlayClient";
        Class<?> nhClass = load(loader, ctx, reg.mapClassName(nhInternal));
        String pbInternal = "net/minecraft/network/PacketBuffer";
        Class<?> pbClass = load(loader, ctx, reg.mapClassName(pbInternal));
        String c17Internal = "net/minecraft/network/play/client/C17PacketCustomPayload";
        Class<?> c17Class = load(loader, ctx, reg.mapClassName(c17Internal));
        String sessionInternal = "net/minecraft/util/Session";
        Class<?> sessionClass = load(loader, ctx, reg.mapClassName(sessionInternal));

        Context ctxOut = new Context();
        ctxOut.getMinecraft = mcClass.getMethod(rem.mapMethodName(mcInternal, "getMinecraft", "()Lnet/minecraft/client/Minecraft;"));
        ctxOut.getNetHandler = mcClass.getMethod(rem.mapMethodName(mcInternal, "getNetHandler", "()Lnet/minecraft/client/network/NetHandlerPlayClient;"));
        ctxOut.thePlayer = mcClass.getField(rem.mapFieldName(mcInternal, "thePlayer", "Lnet/minecraft/client/entity/EntityPlayerSP;"));
        ctxOut.getSession = mcClass.getMethod(rem.mapMethodName(mcInternal, "getSession", "()Lnet/minecraft/util/Session;"));
        ctxOut.getUsername = sessionClass.getMethod(rem.mapMethodName(sessionInternal, "getUsername", "()Ljava/lang/String;"));
        ctxOut.addToSendQueue = nhClass.getMethod(rem.mapMethodName(nhInternal, "addToSendQueue", "(Lnet/minecraft/network/Packet;)V"), packetClass);
        ctxOut.packetBufferCtor = pbClass.getConstructor(ByteBuf.class);
        ctxOut.c17Ctor = c17Class.getConstructor(String.class, pbClass);
        return ctxOut;
    }

    private static void loop(Context ctx) throws Exception {
        Object lastPlayer = null;
        int burst = 0;
        while (true) {
            Thread.sleep(1000L);
            Object mc = ctx.getMinecraft.invoke(null);
            if (mc == null) {
                lastPlayer = null;
                continue;
            }
            Object nh = ctx.getNetHandler.invoke(mc);
            Object player = ctx.thePlayer.get(mc);
            if (nh == null || player == null) {
                lastPlayer = null;
                continue;
            }
            boolean newPlayer = player != lastPlayer;
            if (newPlayer) {
                lastPlayer = player;
                burst = 10;
            }
            if (burst <= 0) {
                continue;
            }
            burst--;
            String name = (String) ctx.getUsername.invoke(ctx.getSession.invoke(mc));
            ByteBuf buf = Unpooled.buffer();
            DataOutputStream out = new DataOutputStream(new ByteBufOutputStream(buf));
            out.writeUTF(name);
            out.writeInt(-1);
            out.flush();
            Object packet = ctx.c17Ctor.newInstance("ib:main", ctx.packetBufferCtor.newInstance(buf));
            ctx.addToSendQueue.invoke(nh, packet);
        }
    }

    private static Class<?> load(ClassLoader a, ClassLoader b, String dotted) throws Exception {
        for (ClassLoader l : new ClassLoader[]{a, b, ClassLoader.getSystemClassLoader()}) {
            if (l == null) {
                continue;
            }
            try {
                return Class.forName(dotted, false, l);
            } catch (Throwable ignored) {
            }
        }
        throw new ClassNotFoundException(dotted);
    }
}
