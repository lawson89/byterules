package io.byterules.agent.runtime;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

public final class TargetKeyOffsetMapping implements Advice.OffsetMapping {

    public static final TargetKeyOffsetMapping INSTANCE = new TargetKeyOffsetMapping();

    private TargetKeyOffsetMapping() {
    }

    @Override
    public Target resolve(
            TypeDescription instrumentedType,
            MethodDescription instrumentedMethod,
            Assigner assigner,
            Advice.ArgumentHandler argumentHandler,
            Sort sort) {
        String key = instrumentedType.getName() + "#" + instrumentedMethod.getInternalName();
        return Target.ForStackManipulation.of(key);
    }
}
