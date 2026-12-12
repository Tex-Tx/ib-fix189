package cn.pig.agent;

import cn.pig.asm.ns.MappingKind;
import cn.pig.asm.ns.NamespaceRegistry;

import java.io.File;
import java.lang.reflect.Method;

public final class NativeBridge {

    private static volatile String selfJarPath;
    private static volatile MappingKind kind;
    private static volatile ClassLoader gameLoader;
    private static volatile boolean mcMissLogged;

    private NativeBridge() {
    }

    public static Object bridge() {
        return null;
    }

    public static String selfJarPath() {
        return selfJarPath;
    }

    public static void setGameLoader(ClassLoader loader) {
        gameLoader = loader;
        PigLog.log("[Pig] 收到游戏类加载器: " + loader);
    }

    public static synchronized void install(String jarPath, String options) {
        PigLog.useJar(jarPath);
        selfJarPath = jarPath;
        MappingKind k = parseKind(options);
        if (k == null) {
            ClassLoader loader = gameLoader != null ? gameLoader : NativeBridge.class.getClassLoader();
            k = NamespaceDetector.detect(loader);
            if (k == MappingKind.NOTCH) {
                MappingKind ctxKind = NamespaceDetector.detect(Thread.currentThread().getContextClassLoader());
                if (ctxKind != MappingKind.NOTCH) {
                    k = ctxKind;
                }
            }
            PigLog.log("[Pig] 自动探测命名空间 = " + k);
        }
        kind = k;
        try {
            NamespaceRegistry.fromMcp(k);
            NamespaceRegistry.toMcp(k);
        } catch (Throwable ignored) {
        }
        PigLog.log("[Pig] NativeBridge 安装完成，namespace=" + k + "，jar=" + jarPath + "，loader=" + loader());
    }

    public static byte[] transform(String className, byte[] classBytes) {
        return null;
    }

    public static boolean isTarget(String internalName) {
        return false;
    }

    public static String mcpName(String internalName) {
        return internalName;
    }

    public static void bootstrap() {
        PigLog.log("[Pig] bootstrap 开始，查找注入入口");
        final String entry = locateEntry();
        if (entry == null || entry.isEmpty()) {
            PigLog.err("[Pig] 未发现注入入口：清单无 Pig-Entry 且未扫描到 @PigEntry（jar=" + selfJarPath + "）——注入不会生效");
            InjectProgress.fail("Injection failed");
            return;
        }
        PigLog.log("[Pig] 自动发现注入入口: " + entry);
        PigLog.log("[Pig] 检查游戏实例是否就绪");
        if (minecraftReady()) {
            PigLog.log("[Pig] 游戏已就绪，直接启动入口");
            startEntry(entry);
            return;
        }
        PigLog.log("[Pig] 游戏尚未就绪，等待 Minecraft 初始化后再启动注入入口");
        Thread wait = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 900; i++) {
                    if (minecraftReady()) {
                        break;
                    }
                    if (i == 75) {
                        PigLog.err("[Pig] 15s 仍拿不到 Minecraft 实例，直接尝试启动入口");
                        startEntry(entry);
                        return;
                    }
                    if (i > 0 && i % 25 == 0) {
                        PigLog.log("[Pig] 仍在等待 Minecraft 实例（" + (i / 5) + "s）");
                    }
                    try {
                        Thread.sleep(200L);
                    } catch (InterruptedException ignored) {
                    }
                }
                startEntry(entry);
            }
        }, "Pig-BootstrapWait");
        wait.setDaemon(true);
        wait.start();
    }

    private static String locateEntry() {
        String entry = null;
        if (selfJarPath != null && !selfJarPath.isEmpty()) {
            entry = EntryLocator.locateIn(new File(selfJarPath));
            if (entry == null || entry.isEmpty()) {
                PigLog.err("[Pig] 在 DLL 指定 jar 中未发现入口，回退自省定位: " + selfJarPath);
                entry = null;
            }
        }
        if (entry == null || entry.isEmpty()) {
            entry = EntryLocator.locate();
        }
        return entry;
    }

    private static void startEntry(String entry) {
        try {
            PigLog.log("[Pig] 正在启动注入入口: " + entry);
            Class<?> rt = Class.forName(entry, true, NativeBridge.class.getClassLoader());
            rt.getMethod("start").invoke(null);
            PigLog.log("[Pig] 注入入口已启动: " + entry);
        } catch (Throwable t) {
            PigLog.err("[Pig] 启动注入入口失败", t);
            InjectProgress.fail("Injection failed");
        }
    }

    private static boolean minecraftReady() {
        try {
            MappingKind k = kind != null ? kind : NamespaceDetector.detect(loader());
            NamespaceRegistry reg = NamespaceRegistry.fromMcp(k);
            String internal = "net/minecraft/client/Minecraft";
            String dotted = reg.mapClassName(internal).replace('/', '.');
            ClassLoader[] roots = new ClassLoader[]{gameLoader, loader(), Thread.currentThread().getContextClassLoader()};
            Class<?> mcClass = null;
            for (ClassLoader root : roots) {
                if (root == null) {
                    continue;
                }
                try {
                    mcClass = Class.forName(dotted, false, root);
                } catch (Throwable ignored) {
                }
                if (mcClass != null) {
                    break;
                }
            }
            if (mcClass == null) {
                if (!mcMissLogged) {
                    mcMissLogged = true;
                    PigLog.err("[Pig] 未在任何类加载器里找到 " + dotted + "（gameLoader=" + gameLoader + "）");
                }
                return false;
            }
            String getMinecraft = reg.remapper().mapMethodName(internal, "getMinecraft", "()Lnet/minecraft/client/Minecraft;");
            String[] names = new String[]{getMinecraft, "getMinecraft", "func_71410_x"};
            for (String name : names) {
                try {
                    Object mc = mcClass.getMethod(name).invoke(null);
                    if (mc != null) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (!mcMissLogged) {
                mcMissLogged = true;
                PigLog.err("[Pig] 找到 Minecraft 类但取不到实例，候选方法=" + names[0] + "/" + names[1] + "/" + names[2]);
            }
            return false;
        } catch (Throwable t) {
            if (!mcMissLogged) {
                mcMissLogged = true;
                PigLog.err("[Pig] minecraftReady 异常", t);
            }
            return false;
        }
    }

    private static MappingKind parseKind(String options) {
        if (options == null) {
            return null;
        }
        String value = options.trim().toLowerCase();
        if (value.isEmpty() || value.contains("auto")) {
            return null;
        }
        if (value.contains("srg")) {
            return MappingKind.SRG;
        }
        if (value.contains("notch")) {
            return MappingKind.NOTCH;
        }
        if (value.contains("mcp")) {
            return MappingKind.MCP;
        }
        return null;
    }

    private static ClassLoader loader() {
        return NativeBridge.class.getClassLoader();
    }
}
