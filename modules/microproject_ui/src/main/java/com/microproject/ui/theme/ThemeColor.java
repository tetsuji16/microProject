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
package com.microproject.ui.theme;

import java.awt.Color;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * A color that a component or border keeps by its role instead of by its value.
 *
 * <p>Every read asks the current theme, so the owner never holds the color of an
 * earlier theme, also while no window shows it. It is not a {@code UIResource}:
 * a look and feel must not replace a role that was chosen on purpose.
 *
 * <p>Use a plain getter such as {@code FlatUiSupport.panelBackground()} to paint,
 * and {@code ThemeColor.of(FlatUiSupport::panelBackground)} for anything that is kept.
 */
public final class ThemeColor extends Color {
	private static final long serialVersionUID = 1L;

	private final transient Supplier<Color> role;

	private ThemeColor(Supplier<Color> role) {
		super(role.get().getRGB(), true);
		this.role = role;
	}

	public static Color of(Supplier<Color> role) {
		return new ThemeColor(Objects.requireNonNull(role));
	}

	@Override
	public int getRGB() {
		// Null while the superclass constructor runs and after deserialization.
		return role == null ? super.getRGB() : role.get().getRGB();
	}

	/** Matches {@link Color#equals}, which compares the current values. */
	@Override
	public int hashCode() {
		return getRGB();
	}
}
