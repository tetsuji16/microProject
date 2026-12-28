/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.util;

import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.datatype.Duration;
import com.microproject.datatype.Money;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.datatype.Work;


/**
 * Utility functions for manipulating primitive types
 */
public class ClassUtils {
	private static final Logger logger = Logger.getLogger(ClassUtils.class.getName());
	private static final Map<String, java.lang.reflect.Field> STATIC_FIELDS = new ConcurrentHashMap<>();
	private static final Map<String, Method> STATIC_METHODS = new ConcurrentHashMap<>();

	public static final Long defaultLong = Long.valueOf(0L);
	public static final Double defaultDouble = Double.valueOf(0.0);
	public static final Integer defaultInteger = Integer.valueOf(0);
	public static final Float defaultFloat = Float.valueOf(0.0f);
	public static final Boolean defaultBoolean = Boolean.valueOf(false);
	public static final String defaultString = "";
	public static final Rate defaultRate = new Rate(1.0D);
	public static final Rate defaultUnitlessRate = new Rate(1, TimeUnit.NON_TEMPORAL);

	public static boolean isDefaultValue(Object value) {
		return (value == defaultLong
			|| value == defaultDouble
			|| value == defaultInteger
			|| value == defaultFloat
			|| value == defaultString
			|| value == Duration.ZERO
			|| value == defaultRate
			|| value == DateTime.getZeroDate());
	}

	public static final Long LONG_MULTIPLE_VALUES = Long.valueOf(0L);
	public static final Double DOUBLE_MULTIPLE_VALUES = Double.valueOf(0.0);
	public static final Integer INTEGER_MULTIPLE_VALUES = Integer.valueOf(0);
	public static final Float FLOAT_MULTIPLE_VALUES = Float.valueOf(0.0f);
	public static final Boolean BOOLEAN_MULTIPLE_VALUES = Boolean.valueOf(false);
	public static final String STRING_MULTIPLE_VALUES = "";
	public static final Double PERCENT_MULTIPLE_VALUES = Double.valueOf(-9876543.21); // a never used value used as flag to indicate multiple values
	public static final Rate RATE_MULTIPLE_VALUES = new Rate();
	// Selection markers are compared by identity, even when their numeric values coincide.
	private record FieldValues(Object initial, Object multiple) {}

	private static final Map<Class<?>, FieldValues> FIELD_VALUES = Map.of(
			String.class, new FieldValues(defaultString, STRING_MULTIPLE_VALUES),
			Double.class, new FieldValues(defaultDouble, DOUBLE_MULTIPLE_VALUES),
			Integer.class, new FieldValues(defaultInteger, INTEGER_MULTIPLE_VALUES),
			Long.class, new FieldValues(defaultLong, LONG_MULTIPLE_VALUES),
			Float.class, new FieldValues(defaultFloat, FLOAT_MULTIPLE_VALUES),
			Boolean.class, new FieldValues(defaultBoolean, BOOLEAN_MULTIPLE_VALUES),
			Rate.class, new FieldValues(defaultRate, RATE_MULTIPLE_VALUES));

	private static FieldValues fieldValues(Class<?> type) {
		// Only numeric field primitives have predefined values.
		if (type == double.class || type == int.class || type == long.class || type == float.class)
			type = primitiveToObjectClass(type);
		return FIELD_VALUES.get(type);
	}

	public static Object getDefaultValueForType(Class<?> type) {
		FieldValues values = fieldValues(type);
		if (values != null)
			return values.initial();
		logger.info("making default for class " + type);
		return instantiate(type, true);
	}

	public static Object getMultipleValueForType(Class<?> type) {
		FieldValues values = fieldValues(type);
		return values == null ? instantiate(type, false) : values.multiple();
	}

	private static Object instantiate(Class<?> type, boolean reportFailure) {
		try {
			return type.getDeclaredConstructor().newInstance();
		} catch (ReflectiveOperationException e) {
			if (reportFailure)
				logger.log(Level.WARNING, "Failed to instantiate default value for " + type, e);
			return null;
		}
	}

	public static boolean isMultipleValue(Object value) {
		if (value == null)
			return false;
		return (value == LONG_MULTIPLE_VALUES
			|| value == DOUBLE_MULTIPLE_VALUES
			|| value == INTEGER_MULTIPLE_VALUES
			|| value == FLOAT_MULTIPLE_VALUES
			|| value == STRING_MULTIPLE_VALUES
			|| value.equals(PERCENT_MULTIPLE_VALUES)
			|| value == RATE_MULTIPLE_VALUES
			|| value == Duration.ZERO
			|| value == DateTime.getZeroDate());
	}

	private static final Map<Class<?>, Class<?>> BOXED_TYPES = Map.of(
			boolean.class, Boolean.class, char.class, Character.class, byte.class, Byte.class,
			short.class, Short.class, int.class, Integer.class, long.class, Long.class,
			float.class, Float.class, double.class, Double.class);

	public static Class<?> primitiveToObjectClass(Class<?> type) {
		Class<?> boxed = type == null ? null : BOXED_TYPES.get(type);
		if (boxed == null)
			throw new ClassCastException("Cannot convert class" + type + " to an object class");
		return boxed;
	}

	/** Convert a numeric field to its configured object type. */
	public static Object doubleToObject(Double value, Class<?> clazz) {
		if (clazz == Boolean.class)
			return Boolean.valueOf(value.doubleValue() != 0.0);
		else if (clazz == Byte.class)
			return Byte.valueOf(value.byteValue());
		else if (clazz == Short.class)
			return Short.valueOf(value.shortValue());
		else if (clazz == Integer.class)
			return Integer.valueOf(value.intValue());
		else if (clazz == Long.class)
			return Long.valueOf(value.longValue());
		else if (clazz == Float.class)
			return Float.valueOf(value.floatValue());			
		else if (clazz == Double.class)
			return value;
		else if (clazz == Money.class)
			return Money.getInstance(value.doubleValue());
		else if (clazz == Duration.class)
			return Duration.getInstanceFromDouble(value);
		else if (clazz == Work.class)
			return Work.getWorkInstanceFromDouble(value);
		

		
		throw new IllegalArgumentException("Class " + clazz + " cannot be converted from a Double");
	}
 
	private record MemberName(String owner, String name) {
		static MemberName parse(String qualifiedName) {
			int dot = qualifiedName.lastIndexOf('.');
			return new MemberName(qualifiedName.substring(0, dot), qualifiedName.substring(dot + 1));
		}

		Class<?> declaringClass() throws ClassNotFoundException {
			return ClassUtils.forName(owner);
		}
	}

	public static java.lang.reflect.Field staticFieldFromFullName(String qualifiedName) {
		var cached = STATIC_FIELDS.get(qualifiedName);
		if (cached != null)
			return cached;
		MemberName member = MemberName.parse(qualifiedName);
		try {
			var field = member.declaringClass().getDeclaredField(member.name());
			STATIC_FIELDS.putIfAbsent(qualifiedName, field);
			return field;
		} catch (ReflectiveOperationException | SecurityException e) {
			logger.log(Level.WARNING, "Failed to resolve static field " + qualifiedName, e);
			return null;
		}
	}

	public static Method staticVoidMethodFromFullName(String qualifiedName) {
		return staticMethodFromFullName(qualifiedName, null);
	}

	public static Method staticMethodFromFullName(String qualifiedName, Class<?>[] args) {
		Class<?>[] parameters = args == null ? new Class<?>[0] : args;
		String key = qualifiedName + Arrays.toString(parameters);
		Method cached = STATIC_METHODS.get(key);
		if (cached != null)
			return cached;
		MemberName member = MemberName.parse(qualifiedName);
		try {
			Method method = member.declaringClass().getDeclaredMethod(member.name(), parameters);
			STATIC_METHODS.putIfAbsent(key, method);
			return method;
		} catch (ReflectiveOperationException | SecurityException e) {
			logger.log(Level.WARNING, "Failed to resolve static method " + qualifiedName, e);
			return null;
		}
	}

	public static void setStaticField(String field, int value) {
		try {
			staticFieldFromFullName(field).setInt(null, value);
		} catch (IllegalArgumentException | IllegalAccessException e) {
			logger.log(Level.WARNING, "Failed to set static int field " + field, e);
		}
	}

	public static void setStaticField(String field, String value) {
		try {
			staticFieldFromFullName(field).set(null, value);
		} catch (IllegalArgumentException | IllegalAccessException e) {
			logger.log(Level.WARNING, "Failed to set static field " + field, e);
		}
	}

	public static Class<?> forName(String className) throws ClassNotFoundException {
		try {
			return Class.forName(className, true, Thread.currentThread().getContextClassLoader());
		} catch (ClassNotFoundException e) {
			return Class.forName(className);
		}
	}

		public static boolean setSimpleProperty(Object bean, String name, Object value) {
			try {
				if (bean == null || name == null || name.isEmpty())
					throw new IllegalArgumentException("Bean and simple property name are required");
				for (PropertyDescriptor descriptor : Introspector.getBeanInfo(bean.getClass()).getPropertyDescriptors()) {
					if (name.equals(descriptor.getName()) && descriptor.getWriteMethod() != null) {
						descriptor.getWriteMethod().invoke(bean, value);
						return true;
					}
				}
				throw new IllegalArgumentException("No writable JavaBean property named " + name);
			} catch (Exception e) { //claur
				logger.log(Level.WARNING, "Failed to set property " + name + " on " + bean, e);
			}
			return false;
		}

		/** Resolves a public method through an accessible type in the class hierarchy. */
		public static Method getAccessibleMethod(Class<?> type, String name, Class<?>... parameterTypes) {
			if (type == null || name == null)
				return null;
			try {
				Method method = type.getMethod(name, parameterTypes);
				if (Modifier.isPublic(method.getDeclaringClass().getModifiers()))
					return method;
			} catch (NoSuchMethodException e) {
				// Search accessible interfaces and superclasses below.
			}
			for (Class<?> interfaceType : type.getInterfaces()) {
				Method method = getAccessibleMethod(interfaceType, name, parameterTypes);
				if (method != null)
					return method;
			}
			return getAccessibleMethod(type.getSuperclass(), name, parameterTypes);
		}

		/** Reads a simple JavaBean property without accepting nested or indexed paths. */
		public static Object getSimpleProperty(Object bean, String name)
				throws java.beans.IntrospectionException, ReflectiveOperationException {
			if (bean == null || name == null || name.isEmpty() || name.indexOf('.') >= 0
					|| name.indexOf('[') >= 0 || name.indexOf('(') >= 0)
				throw new IllegalArgumentException("Bean and simple property name are required");
			for (PropertyDescriptor descriptor : Introspector.getBeanInfo(bean.getClass()).getPropertyDescriptors()) {
				if (name.equals(descriptor.getName()) && descriptor.getReadMethod() != null)
					return descriptor.getReadMethod().invoke(bean);
			}
			throw new IllegalArgumentException("No readable JavaBean property named " + name);
		}

		public static boolean isObjectReadOnly(Object object){
			return invokeReadOnly(object, new Class<?>[0]);
		}
		/**
		 * Calls {@code isReadOnly(argumentType)} on the object when it declares one.
		 */
		public static boolean isObjectReadOnly(Object object, Class<?> argumentType, Object argument){
			return invokeReadOnly(object, new Class<?>[] {argumentType}, argument);
		}

		private static boolean invokeReadOnly(Object object, Class<?>[] parameterTypes, Object... arguments) {
			if (object == null)
				return false;
			try {
				Method method = object.getClass().getMethod("isReadOnly", parameterTypes);
				return Boolean.TRUE.equals(method.invoke(object, arguments));
			} catch (NoSuchMethodException e) {
				return false;
			} catch (ReflectiveOperationException | IllegalArgumentException | ClassCastException e) {
				logger.log(Level.FINE, "Failed to evaluate read-only state for " + object.getClass().getName(), e);
				return false;
			}
		}
		
	private static final Set<Class<?>> NULLABLE_TYPES = Set.of(
			String.class, Date.class, Integer.class, Long.class, Short.class, Float.class, Double.class,
			Byte.class, Boolean.class, Money.class, Duration.class, Work.class, Rate.class);
	private static final Comparator<Object> NULLABLE_ORDER = Comparator.nullsFirst(naturalComparator());
	private static final Comparator<Object> TEXT_ORDER = Comparator.comparing(String::valueOf);

	@SuppressWarnings("unchecked")
	public static Comparator<Object> naturalComparator() {
		return (Comparator<Object>) (Comparator<?>) Comparator.naturalOrder();
	}

	public static Comparator<Object> getComparator(Class<?> type) {
		if (type != null && NULLABLE_TYPES.contains(type))
			return NULLABLE_ORDER;
		if (type != null && Comparable.class.isAssignableFrom(type))
			return naturalComparator();
		return TEXT_ORDER;
	}
}
