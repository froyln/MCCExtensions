package dev.mccextensions.adapter.kisde1122.bridge;

import dev.mccextensions.adapter.kisde1122.NotchMappings1122;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.BLOCK_POS;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.COMMAND_BASE;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.ICOMMAND_SENDER;
import static dev.mccextensions.adapter.kisde1122.NotchMappings1122.MINECRAFT_SERVER;

/**
 * Generates a single runtime subclass of Minecraft 1.12.2's CommandBase (bi) that forwards
 * all ICommand/CommandBase calls to a KisdeCommandDelegate.
 */
public final class KisdeCommandProxyFactory {
    private static final String PROXY_INTERNAL = "dev/mccextensions/adapter/kisde1122/bridge/GeneratedKisdeCommandProxy";
    private static final String DELEGATE_INTERNAL = "dev/mccextensions/adapter/kisde1122/bridge/KisdeCommandDelegate";
    private static final String DELEGATE_DESC = "L" + DELEGATE_INTERNAL + ";";

    private static volatile Constructor<?> cachedCtor;

    private KisdeCommandProxyFactory() {}

    public static Object createProxy(KisdeCommandDelegate delegate, ClassLoader serverClassLoader) throws Exception {
        Constructor<?> ctor = cachedCtor;
        if (ctor == null) {
            synchronized (KisdeCommandProxyFactory.class) {
                ctor = cachedCtor;
                if (ctor == null) {
                    byte[] bytes = generateProxyClassBytes();
                    Class<?> proxyClass = defineClass(serverClassLoader, PROXY_INTERNAL.replace('/', '.'), bytes);
                    ctor = proxyClass.getConstructor(KisdeCommandDelegate.class);
                    cachedCtor = ctor;
                }
            }
        }
        return ctor.newInstance(delegate);
    }

    private static Class<?> defineClass(ClassLoader loader, String name, byte[] bytes) throws Exception {
        Method define = ClassLoader.class.getDeclaredMethod("defineClass", String.class, byte[].class, int.class, int.class);
        define.setAccessible(true);
        return (Class<?>) define.invoke(loader, name, bytes, 0, bytes.length);
    }

    static byte[] generateProxyClassBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, PROXY_INTERNAL, null, COMMAND_BASE, null);

        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "delegate", DELEGATE_DESC, null, null).visitEnd();

        // Constructor: public GeneratedKisdeCommandProxy(KisdeCommandDelegate d)
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + DELEGATE_DESC + ")V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, COMMAND_BASE, "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // String c() -> getName()
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "c", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "getName", "()Ljava/lang/String;", true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // String b(ICommandSender) -> getUsage
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "b", "(L" + ICOMMAND_SENDER + ";)Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "getUsage", "(Ljava/lang/Object;)Ljava/lang/String;", true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // List b() -> getAliases
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "b", "()Ljava/util/List;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "getAliases", "()Ljava/util/List;", true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // int a() -> getRequiredPermissionLevel
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()I", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "getRequiredPermissionLevel", "()I", true);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // boolean a(MinecraftServer, ICommandSender) -> checkPermission
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "(L" + MINECRAFT_SERVER + ";L" + ICOMMAND_SENDER + ";)Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "checkPermission", "(Ljava/lang/Object;Ljava/lang/Object;)Z", true);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // void a(MinecraftServer, ICommandSender, String[]) -> execute
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "(L" + MINECRAFT_SERVER + ";L" + ICOMMAND_SENDER + ";[Ljava/lang/String;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "execute", "(Ljava/lang/Object;Ljava/lang/Object;[Ljava/lang/String;)V", true);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // List a(MinecraftServer, ICommandSender, String[], BlockPos) -> getTabCompletions
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "(L" + MINECRAFT_SERVER + ";L" + ICOMMAND_SENDER + ";[Ljava/lang/String;L" + BLOCK_POS + ";)Ljava/util/List;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, PROXY_INTERNAL, "delegate", DELEGATE_DESC);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, DELEGATE_INTERNAL, "getTabCompletions", "(Ljava/lang/Object;Ljava/lang/Object;[Ljava/lang/String;Ljava/lang/Object;)Ljava/util/List;", true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
