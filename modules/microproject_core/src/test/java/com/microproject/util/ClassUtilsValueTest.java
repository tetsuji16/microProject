/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Rate;

class ClassUtilsValueTest {
	@Test
	void preservesSentinelIdentityAcrossPrimitiveAndBoxedFields() {
		checkValues(double.class, ClassUtils.defaultDouble, ClassUtils.DOUBLE_MULTIPLE_VALUES);
		checkValues(float.class, ClassUtils.defaultFloat, ClassUtils.FLOAT_MULTIPLE_VALUES);
		checkValues(long.class, ClassUtils.defaultLong, ClassUtils.LONG_MULTIPLE_VALUES);
		checkValues(int.class, ClassUtils.defaultInteger, ClassUtils.INTEGER_MULTIPLE_VALUES);
		checkValues(Boolean.class, ClassUtils.defaultBoolean, ClassUtils.BOOLEAN_MULTIPLE_VALUES);
		checkValues(String.class, ClassUtils.defaultString, ClassUtils.STRING_MULTIPLE_VALUES);
		checkValues(Rate.class, ClassUtils.defaultRate, ClassUtils.RATE_MULTIPLE_VALUES);
	}

	private void checkValues(Class<?> type, Object initial, Object multiple) {
		assertSame(initial, ClassUtils.getDefaultValueForType(type));
		assertSame(multiple, ClassUtils.getMultipleValueForType(type));
		if (type.isPrimitive())
			checkValues(ClassUtils.primitiveToObjectClass(type), initial, multiple);
	}

	@Test
	void constructsFreshFallbacksAndKeepsUnsupportedPrimitivesUnset() {
		assertNotSame(ClassUtils.getDefaultValueForType(Object.class), ClassUtils.getMultipleValueForType(Object.class));
		assertNull(ClassUtils.getMultipleValueForType(boolean.class));
		assertNull(ClassUtils.getDefaultValueForType(short.class));
		assertThrows(ClassCastException.class, () -> ClassUtils.primitiveToObjectClass(void.class));
	}

	@Test
	void separatesNullableFieldOrderingFromGenericOrdering() {
		assertTrue(ClassUtils.getComparator(Integer.class).compare(null, 1) < 0);
		assertTrue(ClassUtils.getComparator(Character.class).compare('b', 'a') > 0);
		assertEquals(0, ClassUtils.getComparator(null).compare(null, "null"));
	}

	@Test
	void resolvesOverloadedMembersAndCachesSuccessfulLookups() throws Exception {
		String type = String.class.getName();
		assertEquals(String.class.getDeclaredMethod("substring", int.class),
				ClassUtils.staticMethodFromFullName(type + ".substring", new Class<?>[] { int.class }));
		assertSame(ClassUtils.staticVoidMethodFromFullName(type + ".length"),
				ClassUtils.staticMethodFromFullName(type + ".length", new Class<?>[0]));
		assertSame(ClassUtils.staticFieldFromFullName("java.lang.Integer.MAX_VALUE"),
				ClassUtils.staticFieldFromFullName("java.lang.Integer.MAX_VALUE"));
	}
}
