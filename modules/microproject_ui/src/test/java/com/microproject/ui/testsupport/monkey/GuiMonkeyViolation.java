/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

/**
 * A broken invariant. {@code step} is the 1-based number of the generated step after which it was
 * seen, or 0 for a check made after all steps.
 */
public record GuiMonkeyViolation(String id, int step, String detail) {
}
