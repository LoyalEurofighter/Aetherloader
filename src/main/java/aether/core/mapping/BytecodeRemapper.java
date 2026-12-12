package aether.core.mapping;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class BytecodeRemapper {

    private final MappingTable mappings;
    private final ConcurrentHashMap<String, byte[]> cache = new ConcurrentHashMap<>();
    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong remappedCount = new AtomicLong();

    public BytecodeRemapper(MappingTable mappings) {
        this.mappings = mappings;
    }

    public byte[] remapClassBytes(String className, byte[] rawBytes) {
        if (mappings.isEmpty()) {
            return rawBytes;
        }
        byte[] cached = cache.get(className);
        if (cached != null) {
            cacheHits.incrementAndGet();
            return cached;
        }

        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(rawBytes);

        CodeTransform codeTransform = (builder, element) -> {
            switch (element) {
                case InvokeInstruction inv -> {
                    String oldOwner = inv.owner().asInternalName();
                    String newOwner = mappings.remapClass(oldOwner);
                    String oldDesc = inv.type().stringValue();
                    String newName = mappings.remapMethod(oldOwner, inv.name().stringValue(), oldDesc);
                    String newDesc = mappings.remapDescriptor(oldDesc);
                    builder.invoke(
                            inv.opcode(),
                            ClassDesc.ofInternalName(newOwner),
                            newName,
                            MethodTypeDesc.ofDescriptor(newDesc),
                            inv.isInterface()
                    );
                }
                case FieldInstruction fld -> {
                    String oldOwner = fld.owner().asInternalName();
                    String newOwner = mappings.remapClass(oldOwner);
                    String oldDesc = fld.type().stringValue();
                    String newName = mappings.remapField(oldOwner, fld.name().stringValue(), oldDesc);
                    String newDesc = mappings.remapDescriptor(oldDesc);
                    builder.fieldAccess(
                            fld.opcode(),
                            ClassDesc.ofInternalName(newOwner),
                            newName,
                            ClassDesc.ofDescriptor(newDesc)
                    );
                }
                case NewObjectInstruction newObj -> {
                    String oldType = newObj.className().asInternalName();
                    String newType = mappings.remapClass(oldType);
                    builder.new_(ClassDesc.ofInternalName(newType));
                }
                case TypeCheckInstruction tc -> {
                    String oldType = tc.type().asInternalName();
                    String newType = mappings.remapClass(oldType);
                    if (tc.opcode() == java.lang.classfile.Opcode.CHECKCAST) {
                        builder.checkcast(ClassDesc.ofInternalName(newType));
                    } else {
                        builder.instanceOf(ClassDesc.ofInternalName(newType));
                    }
                }
                case NewReferenceArrayInstruction arr -> {
                    String oldType = arr.componentType().asInternalName();
                    String newType = mappings.remapClass(oldType);
                    builder.anewarray(ClassDesc.ofInternalName(newType));
                }
                default -> builder.with(element);
            }
        };

        byte[] transformed = cf.transformClass(model, ClassTransform.transformingMethodBodies(codeTransform));
        cache.put(className, transformed);
        remappedCount.incrementAndGet();
        return transformed;
    }

    public long remappedCount() {
        return remappedCount.get();
    }

    public long cacheHits() {
        return cacheHits.get();
    }
}
