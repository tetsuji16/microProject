/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.print;

/**
 * Keeps the serialized helper class referenced by the immutable legacy print-settings fixture available to core tests.
 */
public final class PrintSettingsFixtureGenerator {
	private PrintSettingsFixtureGenerator() { }

	public static class ConcreteScalingSettings extends ScalingSettings {
		private static final long serialVersionUID = 1L;
	}
}
