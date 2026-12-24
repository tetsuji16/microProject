/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import javax.swing.AbstractButton;
import com.microproject.ribbon.RibbonTheme;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FlatUiSupport;

/** FlatLaf-backed adapter; all look-and-feel details stay in the UI module. */
final class FlatLafRibbonTheme implements RibbonTheme {
	/**
	 * The ribbon sets these colours itself.  A UIResource colour would be replaced by
	 * the look-and-feel default the next time a component's UI is updated.
	 */
	public Color chromeBackground() { return ThemeColor.of(FlatUiSupport::ribbonChromeBackground); }
	public Color topLineColor() { return ThemeColor.of(FlatUiSupport::ribbonTopLineColor); }
	public Color surfaceColor() { return ThemeColor.of(FlatUiSupport::ribbonSurfaceColor); }
	public Color surfaceBorderColor() { return ThemeColor.of(FlatUiSupport::ribbonSurfaceBorderColor); }
	public Color bandSeparatorColor() { return ThemeColor.of(FlatUiSupport::ribbonBandSeparatorColor); }
	public Color panelBackground() { return ThemeColor.of(FlatUiSupport::panelBackground); }
	public Color tabSelectedForeground() { return ThemeColor.of(FlatUiSupport::tabSelectedForeground); }
	public Color tabUnselectedForeground() { return ThemeColor.of(FlatUiSupport::tabUnselectedForeground); }
	public Color bandTitleForeground() { return ThemeColor.of(FlatUiSupport::ribbonBandTitleForeground); }
	public Font buttonFont() { return FlatUiSupport.ribbonButtonFont(); }
	public Font tabFont() { return FlatUiSupport.ribbonTabFont(); }
	public Font bandTitleFont() { return FlatUiSupport.ribbonBandTitleFont(); }
	public int tabHeight() { return FlatUiSupport.ribbonTabHeight(); }
	public int surfaceHeight() { return FlatUiSupport.ribbonSurfaceHeight(); }
	public int bandTitleHeight() { return FlatUiSupport.ribbonBandTitleHeight(); }
	public int largeButtonHeight() { return FlatUiSupport.ribbonLargeButtonHeight(); }
	public int largeButtonMinWidth() { return FlatUiSupport.ribbonLargeButtonMinWidth(); }
	public int inlineButtonHeight() { return FlatUiSupport.ribbonInlineButtonHeight(); }
	public int inlineButtonSmallMinWidth() { return FlatUiSupport.ribbonInlineButtonSmallMinWidth(); }
	public int inlineButtonMediumMinWidth() { return FlatUiSupport.ribbonInlineButtonMediumMinWidth(); }
	public int buttonVerticalInset() { return FlatUiSupport.ribbonButtonVerticalInset(); }
	public int horizontalInset() { return FlatUiSupport.ribbonHorizontalInset(); }
	public int cornerRadius() { return FlatUiSupport.ribbonCornerRadius(); }
	public void styleLargeButton(AbstractButton button) { FlatUiSupport.styleRibbonLargeButton(button); }
	public void styleSmallButton(AbstractButton button) { FlatUiSupport.styleRibbonSmallButton(button); }
	public void styleTabButton(AbstractButton button) { FlatUiSupport.styleRibbonTabButton(button); }
	public void enableAntialiasing(Graphics2D graphics) { FlatUiSupport.enableAntialiasing(graphics); }
}
