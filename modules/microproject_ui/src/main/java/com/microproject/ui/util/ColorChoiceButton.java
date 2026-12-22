/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.util.function.Consumer;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/**
 * A dialog color button: the current color as a small square, the caption in the normal button color and a
 * drop-down arrow. Pressing it opens the shared {@link ColorPalette} below the button.
 */
public final class ColorChoiceButton extends JButton {
	private static final long serialVersionUID = 1L;
	public static final String POPUP_NAME_PREFIX = "microproject.colorPalette.";
	private static final int ARROW_SPACE = 14;
	private final JPopupMenu palette;
	private Color color;
	private Color shownColor;

	/**
	 * @param chooserParent parent of the "More colors" chooser; this button when null
	 * @param onChosen receives the picked color, or null for Automatic
	 */
	public ColorChoiceButton(String name, String caption, String chooserTitle, Component chooserParent,
		boolean allowAutomatic, Consumer<Color> onChosen) {
		super(caption);
		setName(name);
		getAccessibleContext().setAccessibleName(chooserTitle);
		setIconTextGap(6);
		Insets margin = getMargin() == null ? new Insets(2, 14, 2, 14) : getMargin();
		int side = Math.min(margin.left, 8);
		setMargin(new Insets(margin.top, side, margin.bottom, side + ARROW_SPACE));
		palette = ColorPalette.createPopup(POPUP_NAME_PREFIX + name, ColorPalette.menuText(), allowAutomatic, null,
			(value, source) -> {
				requestFocusInWindow();
				if (ColorPalette.AUTOMATIC_VALUE.equals(value)) {
					onChosen.accept(null);
				} else if (ColorPalette.MORE_COLORS_VALUE.equals(value)) {
					Color chosen = ColorPalette.chooseColor(chooserParent == null ? this : chooserParent, chooserTitle,
						shownColor == null ? Color.WHITE : shownColor);
					if (chosen != null) onChosen.accept(chosen);
				} else {
					onChosen.accept(Color.decode(value));
				}
			});
		// Lets a dialog which closes on Escape dismiss this palette first.
		palette.putClientProperty("microproject.directDialogMenu", Boolean.TRUE);
		ColorPalette.content(palette).getActionMap().put(ColorPalette.DISMISS_ACTION, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				MenuSelectionManager.defaultManager().clearSelectedPath();
				palette.setVisible(false);
				requestFocusInWindow();
			}
		});
		ColorPalette.installKeyboardNavigation(palette);
		palette.addPopupMenuListener(new PopupMenuListener() {
			@Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
				JComponent current = ColorPalette.markCurrent(palette, color);
				SwingUtilities.invokeLater(current::requestFocusInWindow);
			}
			@Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) { }
			@Override public void popupMenuCanceled(PopupMenuEvent event) { }
		});
		addActionListener(com.microproject.ui.ribbon.SwingRibbonFactory.createPopupToggle(this, palette,
			() -> palette.show(this, 0, getHeight())));
		getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "openPalette");
		getInputMap().put(KeyStroke.getKeyStroke("DOWN"), "openPalette");
		getActionMap().put("openPalette", new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				doClick(0);
			}
		});
		showColor(null, null);
	}

	/** Sets the current color (null for Automatic) and the color painted in the square. */
	public void showColor(Color current, Color shown) {
		color = current;
		shownColor = shown;
		javax.swing.Icon icon = ColorPalette.swatchIcon(shown);
		setIcon(icon);
		setDisabledIcon(icon);
	}

	public void showColor(Color current) {
		showColor(current, current);
	}

	/** The palette opened by this button. */
	public JPopupMenu getPalette() {
		return palette;
	}

	@Override
	protected void paintComponent(Graphics graphics) {
		super.paintComponent(graphics);
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			Color arrow = isEnabled() ? getForeground() : UIManager.getColor("Button.disabledText");
			g.setColor(arrow == null ? Color.GRAY : arrow);
			g.setStroke(new BasicStroke(1.2f));
			int x = getWidth() - ARROW_SPACE - 2;
			int y = getHeight() / 2 - 2;
			g.drawPolyline(new int[] { x, x + 4, x + 8 }, new int[] { y, y + 4, y }, 3);
		} finally {
			g.dispose();
		}
	}
}
