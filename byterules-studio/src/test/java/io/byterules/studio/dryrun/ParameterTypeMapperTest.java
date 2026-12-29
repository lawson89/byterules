package io.byterules.studio.dryrun;

import io.byterules.agent.config.TargetMatcherSpec;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParameterTypeMapperTest {

    @Test
    void mapsPrimitivesWrappersStringsAndComplexTypes() {
        assertEquals(TypedValueSpec.ValueType.INT, ParameterTypeMapper.mapJavaType("int"));
        assertEquals(TypedValueSpec.ValueType.INT, ParameterTypeMapper.mapJavaType("java.lang.Integer"));
        assertEquals(TypedValueSpec.ValueType.INT, ParameterTypeMapper.mapJavaType("short"));
        assertEquals(TypedValueSpec.ValueType.INT, ParameterTypeMapper.mapJavaType("Byte"));

        assertEquals(TypedValueSpec.ValueType.LONG, ParameterTypeMapper.mapJavaType("long"));
        assertEquals(TypedValueSpec.ValueType.LONG, ParameterTypeMapper.mapJavaType("java.lang.Long"));

        assertEquals(TypedValueSpec.ValueType.DOUBLE, ParameterTypeMapper.mapJavaType("double"));
        assertEquals(TypedValueSpec.ValueType.DOUBLE, ParameterTypeMapper.mapJavaType("java.lang.Float"));

        assertEquals(TypedValueSpec.ValueType.BOOLEAN, ParameterTypeMapper.mapJavaType("boolean"));
        assertEquals(TypedValueSpec.ValueType.BOOLEAN, ParameterTypeMapper.mapJavaType("java.lang.Boolean"));

        assertEquals(TypedValueSpec.ValueType.STRING, ParameterTypeMapper.mapJavaType("java.lang.String"));
        assertEquals(TypedValueSpec.ValueType.STRING, ParameterTypeMapper.mapJavaType("CharSequence"));
        assertEquals(TypedValueSpec.ValueType.STRING, ParameterTypeMapper.mapJavaType("char"));

        assertEquals(TypedValueSpec.ValueType.JSON, ParameterTypeMapper.mapJavaType("java.lang.String[]"));
        assertEquals(TypedValueSpec.ValueType.JSON, ParameterTypeMapper.mapJavaType("java.util.List<String>"));
        assertEquals(TypedValueSpec.ValueType.JSON, ParameterTypeMapper.mapJavaType("java.util.Map<String, Object>"));
        assertEquals(TypedValueSpec.ValueType.JSON, ParameterTypeMapper.mapJavaType("com.acme.Order"));
    }

    @Test
    void defaultSpecsParseCleanly() {
        assertEquals(Integer.valueOf(0), ParameterTypeMapper.defaultSpecForJavaType("int").parse());
        assertEquals(Long.valueOf(0L), ParameterTypeMapper.defaultSpecForJavaType("long").parse());
        assertEquals(Double.valueOf(0.0), ParameterTypeMapper.defaultSpecForJavaType("double").parse());
        assertEquals(Boolean.FALSE, ParameterTypeMapper.defaultSpecForJavaType("boolean").parse());
        assertEquals("", ParameterTypeMapper.defaultSpecForJavaType("java.lang.String").parse());
        assertTrue(ParameterTypeMapper.defaultSpecForJavaType("java.util.List<String>").parse() instanceof List);
        assertEquals("{}", ParameterTypeMapper.defaultSpecForJavaType("com.acme.Order").getRawValue());
        assertEquals("[]", ParameterTypeMapper.defaultSpecForJavaType("java.lang.String[]").getRawValue());
    }

    @Test
    void suggestArgumentsFromTargetMatcherSpec() {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.acme.PaymentService"),
                null,
                null,
                null,
                Collections.singletonList("transfer"),
                Arrays.asList("double", "java.lang.String", "java.util.List<String>"));

        List<TypedValueSpec> args = ParameterTypeMapper.suggestArguments(target);
        assertEquals(3, args.size());
        assertEquals(TypedValueSpec.ValueType.DOUBLE, args.get(0).getType());
        assertEquals(TypedValueSpec.ValueType.STRING, args.get(1).getType());
        assertEquals(TypedValueSpec.ValueType.JSON, args.get(2).getType());
        assertEquals("[]", args.get(2).getRawValue());

        assertTrue(ParameterTypeMapper.suggestArguments(null).isEmpty());
    }
}
