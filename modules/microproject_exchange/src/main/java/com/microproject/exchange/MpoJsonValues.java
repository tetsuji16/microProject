/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import tools.jackson.databind.JsonNode;

/** Typed reads of MPO sidecar JSON values; each rejects a missing, mistyped or out-of-range value (#1873). */
final class MpoJsonValues {
	private MpoJsonValues() {
	}

	static long integralLong(JsonNode value, String name) throws IOException {
		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong())
			throw new IOException("Invalid MPO integer value: " + name);
		return value.longValue();
	}

	static int integralInt(JsonNode value, String name) throws IOException {
		long integral = integralLong(value, name);
		if (integral < Integer.MIN_VALUE || integral > Integer.MAX_VALUE)
			throw new IOException("Out-of-range MPO integer value: " + name);
		return (int) integral;
	}

	static long requiredLong(JsonNode node, String name) throws IOException {
		return integralLong(node.path(name), name);
	}

	static int requiredInt(JsonNode node, String name) throws IOException {
		return integralInt(node.path(name), name);
	}

	static long requiredPositiveLong(JsonNode node, String name) throws IOException {
		long value = requiredLong(node, name);
		if (value <= 0L) throw new IOException("Invalid positive MPO baseline value: " + name);
		return value;
	}

	static long requiredNonZeroLong(JsonNode node, String name) throws IOException {
		long value = requiredLong(node, name);
		if (value == 0L) throw new IOException("Invalid nonzero MPO baseline value: " + name);
		return value;
	}

	static double requiredFiniteDouble(JsonNode node, String name) throws IOException {
		JsonNode value = node.path(name);
		if (!value.isNumber() || !Double.isFinite(value.doubleValue()))
			throw new IOException("Invalid MPO baseline value: " + name);
		return value.doubleValue();
	}

	static String requiredText(JsonNode node, String name) throws IOException {
		JsonNode value = node.path(name);
		if (!value.isTextual()) throw new IOException("Invalid MPO baseline value: " + name);
		return value.textValue();
	}

	static boolean requiredBoolean(JsonNode node, String name) throws IOException {
		JsonNode value = node.path(name);
		if (!value.isBoolean()) throw new IOException("Invalid MPO baseline value: " + name);
		return value.booleanValue();
	}
}
