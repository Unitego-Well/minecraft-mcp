package org.unitego.mcp.agent;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Consumer;

/** Matches the unobfuscated Java Edition 26.1.2 client. Never rewrites unrelated application classes. */
final class GameTransformer implements ClassFileTransformer {
    private static final String CLIENT = "net/minecraft/client/Minecraft";
    private static final String GLFW = "org/lwjgl/glfw/GLFW";
    private static final ClassDesc HOOK = ClassDesc.of(MinecraftAgent.class.getName());
    private static final MethodTypeDesc EVENT = MethodTypeDesc.ofDescriptor("(Ljava/lang/Object;I)V");
    private static final MethodTypeDesc TEST = MethodTypeDesc.ofDescriptor("()Z");
    private static final Set<String> DESKTOP_CALLS = Set.of("glfwShowWindow", "glfwFocusWindow",
            "glfwRequestWindowAttention", "glfwRestoreWindow", "glfwSetWindowMonitor", "glfwSetCursorPos",
            "glfwSetInputMode", "glfwSetClipboardString", "glfwMaximizeWindow");
    private final boolean hidden;

    GameTransformer(boolean hidden) {
        this.hidden = hidden;
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
        if (name == null) return null;
        if (!name.equals(CLIENT) && !name.equals(GLFW) && !name.equals("net/minecraft/client/MouseHandler")
                && !name.equals("com/mojang/blaze3d/platform/Window") && !name.equals("net/minecraft/util/Util$OS")
                && !name.equals("net/minecraft/client/KeyboardHandler")) return null;
        try {
            ClassTransform transform = (builder, element) -> {
                if (element instanceof MethodModel method) {
                    var hook = hook(name, method.methodName().stringValue(), method.methodType().stringValue());
                    if (hook != null) {
                        builder.transformMethod(method, MethodTransform.transformingCode(hook));
                        return;
                    }
                }
                builder.with(element);
            };
            var resolver = ClassHierarchyResolver.ofResourceParsing(loader);
            var classFile = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver));
            byte[] output = classFile.transformClass(classFile.parse(bytes), transform);
            if (Arrays.equals(bytes, output)) throw new IllegalStateException("Unsupported client bytecode");
            return output;
        } catch (RuntimeException | LinkageError failure) {
            // Instrumentation ignores a thrown exception and would run the unguarded original class.
            System.err.println("[Minecraft MCP] Cannot install required hooks in " + name + ": " + failure);
            return new byte[0];
        }
    }

    private CodeTransform hook(String owner, String method, String descriptor) {
        if (owner.equals(CLIENT)) {
            return switch (method + descriptor) {
                case "tick()V" -> new CodeTransform() {
                    @Override public void atStart(CodeBuilder code) { event(code, 0); }
                    @Override public void accept(CodeBuilder code, CodeElement element) {
                        if (element instanceof ReturnInstruction) event(code, 1);
                        code.with(element);
                    }
                };
                case "runTick(Z)V" -> atReturn(2);
                case "close()V" -> atEntry(code -> event(code, 3));
                default -> null;
            };
        }
        if (owner.equals(GLFW) && hidden && method.equals("glfwCreateWindow")) {
            // Run after the GL profile was chosen, before GLFW can create a visible window.
            return atEntry(code -> {
                for (int hint : new int[]{0x20004, 0x20001, 0x2000C}) { // visible, focused, focus on show
                    code.ldc(hint).iconst_0().invokestatic(ClassDesc.ofInternalName(GLFW), "glfwWindowHint",
                            MethodTypeDesc.ofDescriptor("(II)V"));
                }
                code.lconst_0().lstore(3); // never request exclusive fullscreen on a physical monitor
            });
        }
        if (method.equals("getClipboard") && descriptor.equals("()Ljava/lang/String;")) {
            return atEntry(code -> test(code).ifThen(block -> block.ldc("").areturn()));
        }
        boolean desktop = switch (method) {
            case "setClipboard", "grabMouse", "releaseMouse", "toggleFullScreen", "changeFullscreenVideoMode",
                    "openUri", "openPath", "openFile" -> true;
            default -> DESKTOP_CALLS.contains(method);
        };
        return desktop && descriptor.endsWith(")V")
                ? atEntry(code -> test(code).ifThen(block -> block.return_())) : null;
    }

    private CodeBuilder test(CodeBuilder code) {
        return hidden ? code.iconst_1() : code.invokestatic(HOOK, "isSynthetic", TEST);
    }

    private static void event(CodeBuilder code, int phase) {
        code.aload(0).ldc(phase).invokestatic(HOOK, "onEvent", EVENT);
    }

    private static CodeTransform atReturn(int phase) {
        return (code, element) -> {
            if (element instanceof ReturnInstruction instruction && instruction.opcode() == Opcode.RETURN) event(code, phase);
            code.with(element);
        };
    }

    private static CodeTransform atEntry(Consumer<CodeBuilder> hook) {
        return new CodeTransform() {
            @Override public void atStart(CodeBuilder code) { hook.accept(code); }
            @Override public void accept(CodeBuilder code, CodeElement element) { code.with(element); }
        };
    }
}
