package com.javorax.guard;

import java.lang.classfile.*;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Modifier;
import java.security.ProtectionDomain;
import static java.lang.constant.ConstantDescs.*;

// Explicit startup agent for Folia only. No runtime attachment, no retransformation.
// The transformed class refers only to JDK classes and its own nullable callback.
public final class FoliaGuard implements ClassFileTransformer {
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String FIELD = "combatdx$denyV1";
    private static final ClassDesc POLICY = ClassDesc.of("java.util.function.Predicate");
    private static final String ASYNC = "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;"
        + "Ljava/lang/Float;Ljava/lang/Float;Lnet/minecraft/world/phys/Vec3;"
        + "Lorg/bukkit/event/player/PlayerTeleportEvent$TeleportCause;JLjava/util/function/Consumer;)Z";
    private static final String PORTAL = "(Lnet/minecraft/server/level/ServerLevel;ZZ)Z";

    public static void premain(String args, Instrumentation instrumentation) {
        instrumentation.addTransformer(new FoliaGuard(), false);
    }

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> old,
                                      ProtectionDomain domain, byte[] bytes) {
        if (!ENTITY.equals(name) || old != null) return null;
        try {
            ClassFile api = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.ofResourceParsing(loader)));
            ClassModel model = api.parse(bytes);
            if (model.methods().stream().filter(FoliaGuard::target).count() != 2) {
                System.err.println("[CombatDX] Missing Folia transfer methods. Guard inactive.");
                return null;
            }
            ClassDesc owner = model.thisClass().asSymbol();
            byte[] output = api.transformClass(model, new ClassTransform() {
                @Override public void atEnd(ClassBuilder b) {
                    b.withField(FIELD, POLICY, Modifier.PUBLIC | Modifier.STATIC | Modifier.VOLATILE);
                }

                @Override public void accept(ClassBuilder b, ClassElement item) {
                    if (item instanceof MethodModel m && target(m)) {
                        boolean portal = m.methodName().equalsString("canPortalAsync");
                        b.transformMethod(m, MethodTransform.transformingCode(new CodeTransform() {
                            @Override public void accept(CodeBuilder code, CodeElement element) { code.with(element); }

                            @Override public void atStart(CodeBuilder c) {
                                Label pass = c.newLabel(), absent = c.newLabel();
                                c.getstatic(owner, FIELD, POLICY).dup().ifnull(absent)
                                    .iconst_3().anewarray(CD_Object)
                                    .dup().iconst_0().aload(0).aastore()
                                    .dup().iconst_1().aload(1).aastore()
                                    .dup().iconst_2();
                                if (portal) c.aconst_null();
                                else c.aload(2);
                                c.aastore().invokeinterface(POLICY, "test", MethodTypeDesc.of(CD_boolean, CD_Object))
                                    .ifeq(pass).iconst_0().ireturn()
                                    .labelBinding(absent).pop().labelBinding(pass);
                            }
                        }));
                    } else b.with(item);
                }
            });
            System.out.println("[CombatDX] FoliaGuard installed on both transfer paths. Waiting for plugin.");
            return output;
        } catch (RuntimeException | LinkageError error) {
            System.err.println("[CombatDX] Guard inactive: " + error);
            return null;
        }
    }

    private static boolean target(MethodModel m) {
        return (m.methodName().equalsString("teleportAsync") && m.methodType().equalsString(ASYNC))
            || (m.methodName().equalsString("canPortalAsync") && m.methodType().equalsString(PORTAL));
    }
}
