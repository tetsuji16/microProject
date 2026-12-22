/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;

import javax.swing.AbstractAction;
import javax.swing.ButtonGroup;
import javax.swing.DefaultButtonModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JColorChooser;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;

/** The theme/standard color palette shared by the ribbon galleries and the dialog color buttons. */
public final class ColorPalette {
	public static final String AUTOMATIC_VALUE = "__automatic__";
	public static final String MORE_COLORS_VALUE = "__more_colors__";
	/** Client property of the popup holding the last picked value. */
	public static final String SELECTION_PROPERTY = "MicroProject.ribbon.gallerySelection";
	/** Client property of the popup holding its theme color grid. */
	public static final String GRID_PROPERTY = "MicroProject.ribbon.galleryGrid";
	/** Action map key of the Escape action on {@link #content}; hosts replace it to restore their own focus. */
	public static final String DISMISS_ACTION = "dismissColorGallery";
	/** Client property marking the Automatic row as the current choice. */
	static final String CURRENT_PROPERTY = "MicroProject.colorPalette.current";
	private static final int COLUMNS = 10;
	private static final int[] THEME_COLORS = {
		0xFFFFFF, 0x000000, 0xE7E6E6, 0x44546A, 0x5B9BD5,
		0xED7D31, 0xA5A5A5, 0xFFC000, 0x4472C4, 0x70AD47
	};
	private static final String[] THEME_NAME_KEYS = {
		"RibbonColorGallery.Color.Light1.text", "RibbonColorGallery.Color.Dark1.text",
		"RibbonColorGallery.Color.Light2.text", "RibbonColorGallery.Color.Dark2.text",
		"RibbonColorGallery.Color.Accent1.text", "RibbonColorGallery.Color.Accent2.text",
		"RibbonColorGallery.Color.Accent3.text", "RibbonColorGallery.Color.Accent4.text",
		"RibbonColorGallery.Color.Accent5.text", "RibbonColorGallery.Color.Accent6.text"
	};
	private static final String[] SHADE_NAME_KEYS = { null, "RibbonColorGallery.Shade.Light20.text",
		"RibbonColorGallery.Shade.Light40.text", "RibbonColorGallery.Shade.Light60.text",
		"RibbonColorGallery.Shade.Light80.text", "RibbonColorGallery.Shade.Dark25.text" };
	private static final Swatch[] STANDARD_COLORS = {
		new Swatch("RibbonColorGallery.Color.Red.text", 0xFF0000, 0),
		new Swatch("RibbonColorGallery.Color.Orange.text", 0xED7D31, 0),
		new Swatch("RibbonColorGallery.Color.Yellow.text", 0xFFC000, 0),
		new Swatch("RibbonColorGallery.Color.LightGreen.text", 0x92D050, 0),
		new Swatch("RibbonColorGallery.Color.Green.text", 0x00B050, 0),
		new Swatch("RibbonColorGallery.Color.LightBlue.text", 0x00B0F0, 0),
		new Swatch("RibbonColorGallery.Color.Blue.text", 0x0070C0, 0),
		new Swatch("RibbonColorGallery.Color.DarkBlue.text", 0x002060, 0),
		new Swatch("RibbonColorGallery.Color.Purple.text", 0x7030A0, 0),
		new Swatch("RibbonColorGallery.Color.Pink.text", 0xE3008C, 0)
	};
	private static final List<Swatch> THEME_SWATCHES = buildThemeSwatches();

	private ColorPalette() {
	}

	/**
	 * Builds the palette popup. {@code onChoice} receives {@code #RRGGBB}, {@link #AUTOMATIC_VALUE} or
	 * {@link #MORE_COLORS_VALUE} and the pressed component after the popup has been hidden.
	 *
	 * @param rowActionCommand action command of the Automatic and More colors rows, or null
	 */
	public static JPopupMenu createPopup(String name, UnaryOperator<String> text, boolean allowAutomatic,
		String rowActionCommand, BiConsumer<String, JComponent> onChoice) {
		JPopupMenu popup = new JPopupMenu();
		popup.setName(name);
		popup.setFocusable(true);
		popup.setRequestFocusEnabled(true);
		JPanel content = new JPanel();
		content.setLayout(new javax.swing.BoxLayout(content, javax.swing.BoxLayout.Y_AXIS));
		content.setBorder(new EmptyBorder(8, 8, 8, 8));
		content.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
			.put(KeyStroke.getKeyStroke("ESCAPE"), DISMISS_ACTION);
		content.getActionMap().put(DISMISS_ACTION, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				MenuSelectionManager.defaultManager().clearSelectedPath();
				popup.setVisible(false);
			}
		});
		content.add(sectionTitle(text.apply("RibbonColorGallery.ThemeColors.text")));
		JPanel themeGrid = swatchGrid(THEME_SWATCHES, text, popup, onChoice);
		content.add(themeGrid);
		content.add(sectionTitle(text.apply("RibbonColorGallery.StandardColors.text")));
		content.add(swatchGrid(List.of(STANDARD_COLORS), text, popup, onChoice));
		content.add(javax.swing.Box.createVerticalStrut(5));
		if (allowAutomatic) {
			JButton automatic = actionRow(popup, "automatic", text.apply("RibbonColorGallery.Automatic.text"));
			automatic.setName(popup.getName() + ".automatic");
			// Address the row by its owning gallery command so it is a routable,
			// actionable popup item; the value it commits is still explicit below.
			automatic.setActionCommand(rowActionCommand);
			automatic.addActionListener(event -> {
				popup.putClientProperty(SELECTION_PROPERTY, AUTOMATIC_VALUE);
				popup.setVisible(false);
				onChoice.accept(AUTOMATIC_VALUE, automatic);
			});
			content.add(automatic);
		}
		JButton moreColors = actionRow(popup, "more-colors", text.apply("RibbonColorGallery.MoreColors.text"));
		moreColors.setName(popup.getName() + ".more-colors");
		// Same command-addressable routing as Automatic; the chooser value is
		// still committed explicitly by the listener below.
		moreColors.setActionCommand(rowActionCommand);
		moreColors.addActionListener(event -> {
			popup.setVisible(false);
			onChoice.accept(MORE_COLORS_VALUE, moreColors);
		});
		content.add(moreColors);
		popup.putClientProperty(GRID_PROPERTY, themeGrid);
		popup.add(content);
		return popup;
	}

	public static JComponent content(JPopupMenu popup) {
		return (JComponent) popup.getComponent(0);
	}

	/** Resolves the palette texts from the menu bundle, for hosts outside the ribbon. */
	public static UnaryOperator<String> menuText() {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu")::getString;
	}

	/** The full color chooser behind "More colors"; returns null when canceled. */
	public static Color chooseColor(Component parent, String title, Color initial) {
		return JColorChooser.showDialog(parent, title, initial);
	}

	/** The bordered color square used by the swatches and color buttons; a null color draws an empty square. */
	static Icon swatchIcon(Color color) {
		return new ColorIcon(color);
	}

	/**
	 * Shows {@code current} as selected: the first swatch of that color, or the Automatic row when null.
	 * Returns the selected control, or the first swatch when the palette does not offer the color.
	 */
	static JComponent markCurrent(JPopupMenu popup, Color current) {
		String value = current == null ? null : String.format(java.util.Locale.ROOT, "#%06X", current.getRGB() & 0xFFFFFF);
		JComponent selected = null;
		JComponent first = null;
		for (List<JComponent> row : rows(popup)) {
			for (JComponent control : row) {
				if (first == null) first = control;
				if (control instanceof JToggleButton swatch) {
					if (swatch.getModel() instanceof DefaultButtonModel model && model.getGroup() != null)
						model.getGroup().clearSelection();
				} else if (control instanceof JButton button && button.getName().endsWith(".automatic")) {
					button.putClientProperty(CURRENT_PROPERTY, current == null);
					button.setContentAreaFilled(current == null);
					button.setBorderPainted(current == null);
					if (current == null) selected = button;
				}
			}
		}
		for (List<JComponent> row : rows(popup)) {
			for (JComponent control : row) {
				if (selected == null && control instanceof JToggleButton swatch && swatch.getActionCommand().equals(value)) {
					swatch.setSelected(true);
					selected = swatch;
				}
			}
		}
		return selected == null ? first : selected;
	}

	/** Arrow keys move between the palette controls and Enter presses the focused one. */
	static void installKeyboardNavigation(JPopupMenu popup) {
		List<List<JComponent>> rows = rows(popup);
		for (int row = 0; row < rows.size(); row++) {
			for (int column = 0; column < rows.get(row).size(); column++) {
				JComponent control = rows.get(row).get(column);
				bindMove(control, "LEFT", rows, row, column - 1);
				bindMove(control, "RIGHT", rows, row, column + 1);
				bindMove(control, "UP", rows, row - 1, column);
				bindMove(control, "DOWN", rows, row + 1, column);
				control.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "pressColor");
				control.getActionMap().put("pressColor", new AbstractAction() {
					private static final long serialVersionUID = 1L;
					@Override public void actionPerformed(java.awt.event.ActionEvent event) {
						((javax.swing.AbstractButton) control).doClick(0);
					}
				});
			}
		}
	}

	private static void bindMove(JComponent control, String key, List<List<JComponent>> rows, int row, int column) {
		control.getInputMap().put(KeyStroke.getKeyStroke(key), "moveColor" + key);
		control.getActionMap().put("moveColor" + key, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				if (row < 0 || row >= rows.size()) return;
				List<JComponent> target = rows.get(row);
				target.get(Math.max(0, Math.min(column, target.size() - 1))).requestFocusInWindow();
			}
		});
	}

	/** The focusable controls in visual rows. */
	static List<List<JComponent>> rows(JPopupMenu popup) {
		List<List<JComponent>> rows = new ArrayList<>();
		for (Component child : content(popup).getComponents()) {
			if (child instanceof JButton button) {
				rows.add(List.of(button));
			} else if (child instanceof JPanel grid) {
				for (int index = 0; index < grid.getComponentCount(); index += COLUMNS) {
					List<JComponent> row = new ArrayList<>(COLUMNS);
					for (int column = index; column < Math.min(index + COLUMNS, grid.getComponentCount()); column++)
						row.add((JComponent) grid.getComponent(column));
					rows.add(row);
				}
			}
		}
		return rows;
	}

	private static JButton actionRow(JPopupMenu popup, String id, String label) {
		JButton button = new JButton(label == null ? "" : label);
		button.setName(popup.getName() + "." + id);
		button.setHorizontalAlignment(SwingConstants.LEFT);
		button.setFocusable(true);
		button.getAccessibleContext().setAccessibleName(button.getText());
		button.setBorderPainted(false);
		button.setContentAreaFilled(false);
		button.setOpaque(false);
		button.setMargin(new java.awt.Insets(4, 8, 4, 8));
		button.setAlignmentX(Component.LEFT_ALIGNMENT);
		return button;
	}

	private static JLabel sectionTitle(String title) {
		JLabel label = new JLabel(title == null ? "" : title);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		label.setFont(FlatUiSupport.ribbonBandTitleFont());
		label.setBorder(new EmptyBorder(4, 2, 4, 2));
		return label;
	}

	private static JPanel swatchGrid(List<Swatch> swatches, UnaryOperator<String> text, JPopupMenu popup,
		BiConsumer<String, JComponent> onChoice) {
		JPanel grid = new JPanel(new java.awt.GridLayout(0, COLUMNS, 3, 3));
		grid.setOpaque(false);
		ButtonGroup selection = new ButtonGroup();
		for (Swatch swatch : swatches) {
			String value = String.format(java.util.Locale.ROOT, "#%06X", swatch.rgb());
			String accessible = localizedName(swatch, text) + " " + value;
			JToggleButton button = new JToggleButton(new ColorIcon(new Color(swatch.rgb())));
			button.setName(popup.getName() + ".color." + value.substring(1));
			button.setActionCommand(value);
			button.setToolTipText(accessible);
			button.getAccessibleContext().setAccessibleName(accessible);
			button.setFocusable(true);
			button.setMargin(new java.awt.Insets(2, 2, 2, 2));
			button.setPreferredSize(new Dimension(24, 22));
			button.setHorizontalAlignment(SwingConstants.CENTER);
			button.addActionListener(event -> {
				popup.putClientProperty(SELECTION_PROPERTY, value);
				popup.setVisible(false);
				onChoice.accept(value, button);
			});
			selection.add(button);
			grid.add(button);
		}
		grid.setAlignmentX(Component.LEFT_ALIGNMENT);
		grid.putClientProperty("MicroProject.ribbon.colorGallery", Boolean.TRUE);
		return grid;
	}

	private static List<Swatch> buildThemeSwatches() {
		List<Swatch> swatches = new ArrayList<>(THEME_COLORS.length * 6);
		for (int row = 0; row < 6; row++) {
			for (int column = 0; column < THEME_COLORS.length; column++) {
				int base = THEME_COLORS[column];
				int rgb = row == 0 ? base : row < 5 ? blend(base, 0xFFFFFF, 0.20 * row) : blend(base, 0x000000, 0.25);
				swatches.add(new Swatch(THEME_NAME_KEYS[column], rgb, row));
			}
		}
		return List.copyOf(swatches);
	}

	private static int blend(int foreground, int background, double backgroundRatio) {
		double foregroundRatio = 1d - backgroundRatio;
		int red = (int) Math.round(((foreground >> 16) & 0xFF) * foregroundRatio
			+ ((background >> 16) & 0xFF) * backgroundRatio);
		int green = (int) Math.round(((foreground >> 8) & 0xFF) * foregroundRatio
			+ ((background >> 8) & 0xFF) * backgroundRatio);
		int blue = (int) Math.round((foreground & 0xFF) * foregroundRatio + (background & 0xFF) * backgroundRatio);
		return (red << 16) | (green << 8) | blue;
	}

	private static String localizedName(Swatch swatch, UnaryOperator<String> text) {
		String name = text.apply(swatch.nameKey());
		int shade = swatch.shadeRow();
		return shade == 0 ? name : name + " " + text.apply(SHADE_NAME_KEYS[shade]);
	}

	private record Swatch(String nameKey, int rgb, int shadeRow) { }

	private record ColorIcon(Color color) implements Icon {
		@Override public int getIconWidth() { return 16; }
		@Override public int getIconHeight() { return 14; }
		@Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
			Graphics2D g = (Graphics2D) graphics.create();
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setColor(color);
				g.fillRoundRect(x, y, getIconWidth(), getIconHeight(), 2, 2);
				Color border = UIManager.getColor("Component.borderColor");
				g.setColor(border == null ? Color.GRAY : border);
				g.drawRoundRect(x, y, getIconWidth(), getIconHeight(), 2, 2);
			} finally {
				g.dispose();
			}
		}
	}
}
