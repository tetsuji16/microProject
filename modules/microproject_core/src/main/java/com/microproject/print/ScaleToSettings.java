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
package com.microproject.print;

/**
 * Scaling settings for "scale to fit" print mode (percentage-based width/height).
 * <p>
 * This class is serialized as part of {@link PrintSettings} via Java serialization
 * into the user preferences node. The {@code serialVersionUID} and field layout
 * must remain stable to preserve compatibility with previously saved settings.
 * </p>
 *
 * @see PrintSettings
 * @see ScalingSettings
 */
public class ScaleToSettings extends ScalingSettings {

    /** Serialization identifier; must not change. */
    static final long serialVersionUID = 568925444242451L;

    /** Whether the width/height proportions are constrained when scaling. */
    private boolean constrainProportions = true;

    /** Scaling width factor (1.0 = 100%). */
    private double width = 1.0;

    /** Scaling height factor (1.0 = 100%). */
    private double height = 1.0;

    /**
     * Returns whether width and height proportions are constrained.
     *
     * @return {@code true} if proportions are constrained, {@code false} otherwise
     */
    public boolean isConstrainProportions() {
        return constrainProportions;
    }

    /**
     * Sets whether width and height proportions are constrained when scaling.
     *
     * @param constrainProportions {@code true} to constrain proportions, {@code false} to allow independent scaling
     */
    public void setConstrainProportions(boolean constrainProportions) {
        this.constrainProportions = constrainProportions;
    }

    /**
     * Returns the height scaling factor.
     *
     * @return height factor (1.0 = 100%)
     */
    public double getHeight() {
        return height;
    }

    /**
     * Sets the height scaling factor.
     *
     * @param height height factor (1.0 = 100%)
     */
    public void setHeight(double height) {
        this.height = height;
    }

    /**
     * Returns the width scaling factor.
     *
     * @return width factor (1.0 = 100%)
     */
    public double getWidth() {
        return width;
    }

    /**
     * Sets the width scaling factor.
     *
     * @param width width factor (1.0 = 100%)
     */
    public void setWidth(double width) {
        this.width = width;
    }
}
