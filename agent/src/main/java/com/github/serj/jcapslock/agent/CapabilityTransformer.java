package com.github.serj.jcapslock.agent;

import com.github.serj.jcapslock.capability.CapabilityMapper;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.AdviceAdapter;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * ASM-based class transformer that instruments JDK capability methods
 * to log when they are called, including the full call stack.
 *
 * Capability mappings are loaded from java-interesting.cm via CapabilityMapper.
 */
public class CapabilityTransformer implements ClassFileTransformer {

    // Map of internal class name -> (method name -> capability name)
    private static final Map<String, Map<String, String>> CAPABILITY_METHODS = buildCapabilityMethods();

    private static Map<String, Map<String, String>> buildCapabilityMethods() {
        Map<String, Map<String, String>> result = new HashMap<>();

        CapabilityMapper.getAllMappings().forEach((fullMethod, capabilities) -> {
            int lastDot = fullMethod.lastIndexOf('.');
            if (lastDot <= 0) return;

            String internalClassName = fullMethod.substring(0, lastDot).replace('.', '/');
            String methodName = fullMethod.substring(lastDot + 1);
            String capabilityName = capabilities.iterator().next().name();

            result.computeIfAbsent(internalClassName, k -> new HashMap<>())
                  .put(methodName, capabilityName);
        });

        return result;
    }

    /**
     * Get all internal class names that have capability mappings.
     */
    public static Set<String> getInstrumentedClassNames() {
        return Collections.unmodifiableSet(CAPABILITY_METHODS.keySet());
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (className == null || !CAPABILITY_METHODS.containsKey(className)) {
            return null;
        }

        try {
            ClassReader cr = new ClassReader(classfileBuffer);
            ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_FRAMES);
            ClassVisitor cv = new CapabilityClassVisitor(cw, className);
            cr.accept(cv, ClassReader.EXPAND_FRAMES);
            return cw.toByteArray();
        } catch (Exception e) {
            Log.error("Failed to transform " + className + ": " + e.getMessage());
            return null;
        }
    }

    private static class CapabilityClassVisitor extends ClassVisitor {
        private final String className;

        CapabilityClassVisitor(ClassVisitor cv, String className) {
            super(Opcodes.ASM9, cv);
            this.className = className;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                                         String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            Map<String, String> methods = CAPABILITY_METHODS.get(className);
            if (methods != null && methods.containsKey(name)) {
                String capability = methods.get(name);
                return new CapabilityMethodVisitor(mv, access, name, descriptor, capability);
            }
            return mv;
        }
    }

    private static class CapabilityMethodVisitor extends AdviceAdapter {
        private final String capability;

        CapabilityMethodVisitor(MethodVisitor mv, int access, String name, String descriptor,
                                String capability) {
            super(Opcodes.ASM9, mv, access, name, descriptor);
            this.capability = capability;
        }

        @Override
        protected void onMethodEnter() {
            // Call PolicyChecker.check(capability)
            mv.visitLdcInsn(capability);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                    "com/github/serj/jcapslock/agent/PolicyChecker",
                    "check",
                    "(Ljava/lang/String;)V",
                    false);
        }
    }
}
