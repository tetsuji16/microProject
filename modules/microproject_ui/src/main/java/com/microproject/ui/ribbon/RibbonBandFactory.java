/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingConstants;

import com.microproject.ribbon.RibbonCommandSource;
import com.microproject.ribbon.RibbonTheme;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ui.dialog.UsabilityStrings;

/**
 * Builds the command groups of a ribbon tab and the command buttons that every
 * ribbon surface shares.  {@link ModernRibbonPanel} decides which presentation
 * each group gets; this class only turns a group and a presentation into
 * components, so the measuring loop and the component recipe stay apart.
 */
final class RibbonBandFactory {
	static final int BAND_MIN_WIDTH = 72;
	private static final int BAND_INNER_GAP = 4;
	private static final int BAND_SIDE_PADDING = 4;
	// A band has both its content padding and the extra breathing room that
	// separates command groups.  Keep this value shared by the border and the
	// width calculation: using only BAND_SIDE_PADDING in the calculation gave a
	// 64px large Gantt button just 56px of usable width, clipping its icon.
	private static final int BAND_HORIZONTAL_INSET = BAND_SIDE_PADDING + 4;
	private static final int BAND_HORIZONTAL_INSETS = BAND_HORIZONTAL_INSET * 2;
	private static final int INLINE_COLUMN_GAP = 4;
	private static final int LARGE_BUTTON_GAP = 2;
	private static final int DIALOG_LAUNCHER_SIZE = 16;

	private final RibbonTheme theme;
	private final RibbonButtonStyler buttonStyler;
	private final RibbonCommandSource commandSource;
	private final UnaryOperator<String> strings;
	private final Supplier<RibbonDropDownSource> dropDownSource;
	private final java.util.Map<AbstractButton, TransientValue> visibleTransientValues = new java.util.IdentityHashMap<>();

	private record TransientValue(String commandId, JPopupMenu owner, Runnable readCurrentValue) { }

	void refreshVisibleTransientValues(String commandId) {
		for (TransientValue value : List.copyOf(visibleTransientValues.values())) {
			if (value.commandId().equals(commandId) && value.owner().isVisible())
				value.readCurrentValue().run();
		}
	}

	void unregisterTransientValuesWithin(Component retired) {
		visibleTransientValues.values().removeIf(value -> {
			Component invoker = value.owner().getInvoker();
			return invoker == retired || invoker != null && javax.swing.SwingUtilities.isDescendingFrom(invoker, retired);
		});
	}

	void clearVisibleTransientValues() {
		visibleTransientValues.clear();
	}

	RibbonBandFactory(RibbonTheme theme, RibbonButtonStyler buttonStyler, RibbonCommandSource commandSource,
		UnaryOperator<String> strings, Supplier<RibbonDropDownSource> dropDownSource) {
		this.theme = Objects.requireNonNull(theme);
		this.buttonStyler = Objects.requireNonNull(buttonStyler);
		this.commandSource = Objects.requireNonNull(commandSource);
		this.strings = Objects.requireNonNull(strings);
		this.dropDownSource = Objects.requireNonNull(dropDownSource);
	}

	RibbonBandPanel buildBand(SwingRibbonModel.RibbonBand band, RibbonDensity ribbonDensity) {
		RibbonBandPanel panel = new RibbonBandPanel(theme);
		panel.setOpaque(false);
		panel.setBorder(BorderFactory.createEmptyBorder(1, BAND_HORIZONTAL_INSET, 0, BAND_HORIZONTAL_INSET));
		if (ribbonDensity == RibbonDensity.COLLAPSED) {
			return buildBandProxy(panel, band);
		}

		if (band.isCustomBand()) {
			return buildCustomBand(panel, band);
		}

		// The band's content occupies BorderLayout.CENTER and must expand with
		// the band.  A preferred-size-capped content panel would center the whole
		// command group when the band is widened.
		JPanel content = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
		content.setOpaque(false);

		int buttonCount = band.getButtons().size();
		List<AbstractButton> smallButtonList = new ArrayList<>(buttonCount);
		List<AbstractButton> largeButtonList = new ArrayList<>(buttonCount);
		List<SwingRibbonModel.RibbonButton> overflowButtonSpecs = new ArrayList<>(buttonCount);
		for (SwingRibbonModel.RibbonButton buttonSpec : band.getButtons()) {
			if (ribbonDensity.collapses(buttonSpec.getCollapsePriority())) {
				overflowButtonSpecs.add(buttonSpec);
				continue;
			}
			AbstractButton button = createButton(buttonSpec, true);
			// The compact presentation keeps every command's label and target.  Only
			// its geometry changes: primary commands become inline controls before a
			// whole trailing group is replaced by a proxy.
			boolean keepLargePresentation = buttonSpec.getButtonSize() == SwingRibbonModel.ButtonSize.LARGE
				&& ribbonDensity == RibbonDensity.FULL;
			if (keepLargePresentation) {
				// Office keeps the primary command prominent while secondary commands
				// compress first.  At TIGHT density the same primary commands remain
				// direct targets, but use inline icons so the default desktop does not
				// collapse into a single tab launcher at high DPI.
				largeButtonList.add(buttonStyler.styleActionButton(button, "large"));
			} else if (ribbonDensity.isCompacted() || buttonSpec.getButtonSize() == SwingRibbonModel.ButtonSize.SMALL) {
				smallButtonList.add(buttonStyler.styleActionButton(button, "small"));
			} else {
				smallButtonList.add(buttonStyler.styleActionButton(button, "medium"));
			}
		}
		if (!overflowButtonSpecs.isEmpty()) {
			smallButtonList.add(buildOverflowButton(band, overflowButtonSpecs));
		}
		GridBagConstraints contentConstraints = new GridBagConstraints();
		contentConstraints.gridx = 0;
		contentConstraints.gridy = 0;
		contentConstraints.anchor = GridBagConstraints.NORTHWEST;
		contentConstraints.fill = GridBagConstraints.NONE;
		contentConstraints.insets = new Insets(0, 0, 0, 0);
		int referenceContentHeight = 0;

		if (!largeButtonList.isEmpty()) {
			JComponent largeButtonsSection = buildLargeButtonsSection(largeButtonList);
			referenceContentHeight = Math.max(referenceContentHeight, largeButtonsSection.getPreferredSize().height);
			content.add(largeButtonsSection, contentConstraints);
			contentConstraints.gridx++;
			contentConstraints.insets = new Insets(0, BAND_INNER_GAP, 0, 0);
		}
		if (!smallButtonList.isEmpty()) {
			content.add(buildSmallButtonColumns(smallButtonList, referenceContentHeight), contentConstraints);
		}
		if (largeButtonList.isEmpty() && smallButtonList.isEmpty()) {
			content.add(Box.createRigidArea(new Dimension(8, theme.largeButtonHeight())), contentConstraints);
		}

		JComponent titleRow = createBandTitleRow(band, createBandTitle(band));
		panel.bind(content, titleRow, computeBandWidth(content, titleRow));
		return panel;
	}

	/**
	 * Creates a band caption with the one canonical top inset.  Every presentation
	 * (full, custom and collapsed proxy) must use this so captions share a single
	 * height inside the same command surface.
	 */
	private JLabel createBandTitle(SwingRibbonModel.RibbonBand band) {
		JLabel title = new JLabel(band.getTitle(), SwingConstants.CENTER);
		title.setOpaque(false);
		title.setForeground(theme.bandTitleForeground());
		title.setFont(theme.bandTitleFont());
		title.setBorder(BorderFactory.createEmptyBorder(1, 0, 0, 0));
		return title;
	}

	/**
	 * The caption of a group. A group that declares a dialog launcher gets the small
	 * launcher button at the right end of the caption row, as in Office; the caption
	 * stays centered because the left end reserves the same width.
	 */
	private JComponent createBandTitleRow(SwingRibbonModel.RibbonBand band, JLabel title) {
		if (band.getDialogLauncherId() == null) {
			return title;
		}
		JButton launcher = createDialogLauncher(band);
		JPanel row = new JPanel(new BorderLayout());
		row.setOpaque(false);
		row.add(Box.createRigidArea(launcher.getPreferredSize()), BorderLayout.WEST);
		row.add(title, BorderLayout.CENTER);
		row.add(launcher, BorderLayout.EAST);
		return row;
	}

	private JButton createDialogLauncher(SwingRibbonModel.RibbonBand band) {
		String commandId = band.getDialogLauncherId();
		String label = strings.apply(commandId + ".text");
		String tip = label == null ? commandId : label;
		// The command Action fires a ShortDescription change (null) once it is bound, which makes the button
		// clear its tooltip; the launcher keeps its label-derived tip independent of the Action.
		JButton launcher = new JButton(commandSource.createAction(commandId)) {
			private static final long serialVersionUID = 1L;

			@Override
			public String getToolTipText() {
				String own = super.getToolTipText();
				return own == null ? tip : own;
			}
		};
		launcher.setHideActionText(true);
		launcher.setText(null);
		launcher.setIcon(new DialogLauncherIcon());
		launcher.setName(ModernRibbonPanel.DIALOG_LAUNCHER_NAME_PREFIX + band.getId());
		launcher.setToolTipText(tip);
		javax.swing.ToolTipManager.sharedInstance().registerComponent(launcher); // stays registered when the Action clears the tip
		launcher.getAccessibleContext().setAccessibleName(tip);
		launcher.setActionCommand(commandId);
		launcher.setBorderPainted(false);
		launcher.setContentAreaFilled(false);
		launcher.setFocusPainted(false);
		launcher.setFocusable(false);
		launcher.setMargin(new Insets(0, 0, 0, 0));
		launcher.putClientProperty("JComponent.titleBarCaption", Boolean.FALSE);
		Dimension size = new Dimension(DIALOG_LAUNCHER_SIZE, DIALOG_LAUNCHER_SIZE);
		launcher.setPreferredSize(size);
		launcher.setMinimumSize(size);
		launcher.setMaximumSize(size);
		return launcher;
	}

	/** The diagonal arrow of the group dialog launcher, drawn in the caption color of the theme. */
	private final class DialogLauncherIcon implements javax.swing.Icon {
		@Override
		public int getIconWidth() {
			return DIALOG_LAUNCHER_SIZE;
		}

		@Override
		public int getIconHeight() {
			return DIALOG_LAUNCHER_SIZE;
		}

		@Override
		public void paintIcon(Component component, Graphics graphics, int x, int y) {
			Graphics2D g2 = (Graphics2D) graphics.create();
			try {
				g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
				Color color = theme.bandTitleForeground();
				boolean enabled = component == null || component.isEnabled();
				g2.setColor(enabled ? color : new Color(color.getRed(), color.getGreen(), color.getBlue(), 90));
				int left = x + 4;
				int top = y + 4;
				int right = x + DIALOG_LAUNCHER_SIZE - 5;
				int bottom = y + DIALOG_LAUNCHER_SIZE - 5;
				// Corner bracket of the group frame, then the arrow pointing to its lower right.
				g2.drawLine(left, top, right - 2, top);
				g2.drawLine(left, top, left, bottom - 2);
				g2.drawLine(left + 2, top + 2, right, bottom);
				g2.drawLine(right, bottom - 3, right, bottom);
				g2.drawLine(right - 3, bottom, right, bottom);
			} finally {
				g2.dispose();
			}
		}
	}

	private RibbonBandPanel buildCustomBand(RibbonBandPanel panel, SwingRibbonModel.RibbonBand band) {
		JPanel content = new JPanel(new BorderLayout());
		content.setOpaque(false);
		JComponent customComponent = band.getCustomBandProvider() == null ? null : band.getCustomBandProvider().createComponent();
		if (customComponent != null) {
			content.add(customComponent, BorderLayout.CENTER);
		} else {
			content.add(Box.createRigidArea(new Dimension(8, 42)), BorderLayout.CENTER);
		}

		JLabel title = createBandTitle(band);

		int preferredWidth = content.getPreferredSize().width;
		if (band.getPreferredWidthHint() > 0) {
			preferredWidth = Math.max(preferredWidth, band.getPreferredWidthHint());
		}
		preferredWidth = Math.max(preferredWidth, title.getPreferredSize().width + 6);
		panel.bind(content, title, Math.max(BAND_MIN_WIDTH, preferredWidth + BAND_HORIZONTAL_INSETS));
		return panel;
	}

	/**
	 * The final responsive representation is deliberately a proxy for one band,
	 * never for the selected tab.  All commands remain reachable from its popup.
	 */
	private RibbonBandPanel buildBandProxy(RibbonBandPanel panel, SwingRibbonModel.RibbonBand band) {
		// Represent a collapsed group with its leading command icon and the full
		// group caption below. Keep the disclosure target mouse and keyboard
		// accessible and identify the complete group to assistive technology.
		JButton trigger = new JButton();
		trigger.setText("\u25BC");
		String showGroupCommands = java.text.MessageFormat.format(
			UsabilityStrings.text("chrome.ribbonShowGroupCommands"), band.getTitle());
		trigger.setToolTipText(showGroupCommands);
		trigger.getAccessibleContext().setAccessibleName(band.getTitle());
		trigger.getAccessibleContext().setAccessibleDescription(showGroupCommands);
		band.getButtons().stream()
			.map(SwingRibbonModel.RibbonButton::getIconKey)
			.filter(iconKey -> iconKey != null && !iconKey.isBlank())
			.findFirst().ifPresent(iconKey -> trigger.putClientProperty(RibbonButtonStyler.ICON_KEY_PROPERTY, iconKey));
		buttonStyler.styleActionButton(trigger, "large");
		// The shared large-button styler defaults ribbon commands to mouse-first
		// focus behavior; this proxy is a navigation control and must be tabbable.
		trigger.setFocusable(true);
		trigger.setFocusPainted(true);
		// A collapsed group previously looked exactly like its first command (for
		// example, Delete in Editing), so users had no visible clue that it opened
		// a menu. Keep the representative icon and add a standard disclosure mark.
		trigger.setHorizontalTextPosition(SwingConstants.RIGHT);
		trigger.setVerticalTextPosition(SwingConstants.CENTER);
		trigger.setIconTextGap(2);
		Dimension proxySize = trigger.getPreferredSize();
		Dimension disclosedProxySize = new Dimension(proxySize.width + 12, proxySize.height);
		trigger.setPreferredSize(disclosedProxySize);
		trigger.setMinimumSize(disclosedProxySize);
		JPopupMenu popup = new JPopupMenu();
		if (band.isCustomBand()) {
			JComponent custom = band.getCustomBandProvider() == null ? null : band.getCustomBandProvider().createComponent();
			if (custom != null) popup.add(custom);
		} else {
			addTransientCommandButtons(popup, band.getButtons(), true);
		}
		trigger.putClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY, popup);
		trigger.putClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY, Boolean.TRUE);
		trigger.addActionListener(RibbonControlPopups.popupToggle(trigger, popup,
			() -> showGroupPopupAfterMouseFocus(trigger, popup)));
		JPanel content = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
		content.setOpaque(false);
		content.add(trigger);
		JLabel title = createBandTitle(band);
		panel.bind(content, title, Math.max(BAND_MIN_WIDTH,
			Math.max(content.getPreferredSize().width, title.getPreferredSize().width) + BAND_HORIZONTAL_INSETS));
		return panel;
	}

	private int computeBandWidth(JComponent content, JComponent title) {
		int contentWidth = content.getPreferredSize().width;
		int titleWidth = title.getPreferredSize().width;
		return Math.max(BAND_MIN_WIDTH, Math.max(
			contentWidth + BAND_HORIZONTAL_INSETS,
			titleWidth + BAND_HORIZONTAL_INSETS));
	}

	/**
	 * A physical release can run before Swing handles the group button's queued
	 * FocusEvent. Opening a focusable popup then makes Swing remember the *other*
	 * ribbon control. For a mouse release in this owner, open after the actual
	 * focus transfer; ignore an abandoned press rather than restoring stale focus.
	 */
	private static void showGroupPopupAfterMouseFocus(JButton trigger, JPopupMenu popup) {
		Runnable open = () -> popup.show(trigger, 0, trigger.getHeight());
		var current = java.awt.EventQueue.getCurrentEvent();
		var owner = javax.swing.SwingUtilities.getWindowAncestor(trigger);
		var manager = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
		if (!(current instanceof java.awt.event.MouseEvent release)
				|| release.getID() != java.awt.event.MouseEvent.MOUSE_RELEASED
				|| release.getComponent() != trigger || trigger.isFocusOwner()
				|| !trigger.isFocusable() || owner == null || owner != manager.getFocusedWindow()) {
			open.run();
			return;
		}
		final class PendingGroupOpen extends java.awt.event.FocusAdapter
				implements java.awt.event.AWTEventListener, java.awt.event.HierarchyListener {
			private boolean pending = true;
			void detach() {
				if (!pending) return;
				pending = false;
				trigger.removeFocusListener(this);
				trigger.removeHierarchyListener(this);
				java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(this);
			}
			@Override public void focusGained(java.awt.event.FocusEvent event) {
				if (!pending || event.isTemporary()) return;
				detach();
				if (trigger.isShowing() && trigger.isEnabled() && trigger.isFocusOwner()
						&& !trigger.getVisibleRect().isEmpty()
						&& javax.swing.SwingUtilities.getWindowAncestor(trigger) == owner && manager.getFocusedWindow() == owner
						&& !popup.isShowing() && javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length == 0)
					open.run();
			}
			@Override public void hierarchyChanged(java.awt.event.HierarchyEvent event) {
				if (!trigger.isShowing() || javax.swing.SwingUtilities.getWindowAncestor(trigger) != owner) detach();
			}
			@Override public void eventDispatched(java.awt.AWTEvent event) {
				if (event instanceof java.awt.event.MouseEvent mouse && mouse.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED
						|| event instanceof java.awt.event.KeyEvent key && key.getID() == java.awt.event.KeyEvent.KEY_PRESSED
						|| event instanceof java.awt.event.WindowEvent window && window.getWindow() == owner
							&& window.getID() == java.awt.event.WindowEvent.WINDOW_LOST_FOCUS)
					detach();
			}
		}
		var pending = new PendingGroupOpen();
		trigger.addFocusListener(pending);
		trigger.addHierarchyListener(pending);
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(pending,
			java.awt.AWTEvent.MOUSE_EVENT_MASK | java.awt.AWTEvent.KEY_EVENT_MASK | java.awt.AWTEvent.WINDOW_FOCUS_EVENT_MASK);
		if (!trigger.requestFocusInWindow()) {
			pending.detach();
			open.run();
		}
	}

	/**
	 * Builds commands used only while a responsive ribbon popup is open.  They
	 * must share the registered command Action without becoming another entry in
	 * the toolbar button registry.
	 */
	private void addTransientCommandButtons(JPopupMenu popup, List<SwingRibbonModel.RibbonButton> specifications,
		boolean constrainWidth) {
		for (SwingRibbonModel.RibbonButton specification : specifications) {
			AbstractButton command = createButton(specification, false);
			// Transient overflow controls deliberately do not belong to the shared command
			// registry. Refresh their live dropdown label before exposing the group.
			if (command.getClientProperty(RibbonControlPopups.REFRESH_PROPERTY) instanceof Runnable refresh) {
				popup.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
					@Override public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent event) {
						visibleTransientValues.put(command, new TransientValue(specification.getId(), popup, refresh));
						refresh.run();
					}
					@Override public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent event) {
						visibleTransientValues.remove(command);
					}
					@Override public void popupMenuCanceled(javax.swing.event.PopupMenuEvent event) {
						visibleTransientValues.remove(command);
					}
				});
			}
			if (command.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) instanceof JPopupMenu commandPopup) {
				// A selected gallery item closes its own popup, but Swing keeps the
				// containing responsive group open. Dismiss that group only after a
				// gallery item commits, not when the user first opens the gallery.
				commandPopup.addPropertyChangeListener(RibbonControlPopups.GALLERY_SELECTION_PROPERTY, event -> {
					if (event.getNewValue() != null) {
						javax.swing.SwingUtilities.invokeLater(() -> popup.setVisible(false));
					}
				});
			} else if (specification.getControlKind() == com.microproject.ribbon.RibbonControlKind.BUTTON) {
				// Do not dismiss toggles such as Format Painter: a second click enters continuous mode.
				// These are plain buttons, not JMenuItems: Swing does not dismiss
				// their owner on activation. Close just this responsive popup before
				// the existing command runs (it may focus a chart or open a dialog).
				command.addActionListener(event -> {
					if (command.getParent() == popup && popup.isVisible()) popup.setVisible(false);
				});
			}
			buttonStyler.styleActionButton(command, "small");
			if (constrainWidth) {
				command.setMaximumSize(new Dimension(260, command.getPreferredSize().height));
			}
			JMenu nestedMenu = RibbonControlPopups.createNestedMenu(command);
			JMenu nestedSplitMenu = nestedMenu == null ? RibbonControlPopups.createNestedSplitMenu(command) : null;
			popup.add(nestedMenu != null ? nestedMenu : nestedSplitMenu != null ? nestedSplitMenu : command);
		}
	}

	private JComponent buildSmallButtonColumns(List<AbstractButton> buttons, int referenceHeight) {
		// This wrapper is placed in the band BorderLayout.CENTER.  It must be
		// allowed to expand so GridBagLayout's WEST anchor can keep the command
		// columns at the band's left edge instead of BorderLayout centering the
		// preferred-size wrapper.
		JPanel wrapper = new JPanel(new GridBagLayout());
		wrapper.setOpaque(false);

		JPanel columns = new RibbonBandContentPanel();
		columns.setOpaque(false);
		columns.setLayout(new GridBagLayout());
		GridBagConstraints columnConstraints = new GridBagConstraints();
		columnConstraints.gridx = 0;
		columnConstraints.gridy = 0;
		columnConstraints.anchor = GridBagConstraints.NORTHWEST;
		columnConstraints.insets = new Insets(0, 0, 0, 0);

		for (int start = 0; start < buttons.size(); start += 3) {
			columns.add(buildInlineButtonColumn(buttons.subList(start, Math.min(start + 3, buttons.size()))), columnConstraints);
			columnConstraints.gridx++;
			columnConstraints.insets = new Insets(0, INLINE_COLUMN_GAP, 0, 0);
		}

		int preferredHeight = Math.max(referenceHeight, columns.getPreferredSize().height);

		GridBagConstraints wrapperConstraints = new GridBagConstraints();
		wrapperConstraints.gridx = 0;
		wrapperConstraints.gridy = 0;
		// Bands may expand to consume the ribbon width, but their command columns
		// must remain left-aligned.  Centering here makes a sparse ribbon look as
		// if the commands were detached from the left-aligned ribbon origin.
		wrapperConstraints.anchor = GridBagConstraints.WEST;
		wrapper.add(columns, wrapperConstraints);
		if (preferredHeight > 0) {
			wrapper.setPreferredSize(new Dimension(columns.getPreferredSize().width, preferredHeight));
			wrapper.setMinimumSize(new Dimension(columns.getPreferredSize().width, preferredHeight));
		}
		return wrapper;
	}

	private JComponent buildInlineButtonColumn(List<AbstractButton> buttons) {
		JPanel column = new RibbonBandContentPanel();
		column.setOpaque(false);
		column.setLayout(new GridBagLayout());
		GridBagConstraints rowConstraints = new GridBagConstraints();
		rowConstraints.gridx = 0;
		rowConstraints.gridy = 0;
		rowConstraints.anchor = GridBagConstraints.NORTHWEST;
		rowConstraints.fill = GridBagConstraints.HORIZONTAL;
		rowConstraints.insets = new Insets(0, 0, 0, 0);
		for (int index = 0; index < buttons.size(); index++) {
			AbstractButton button = buttons.get(index);
			if (buttons.size() == 1) {
				emphasizeSingleButtonColumn(button);
			}
			column.add(button, rowConstraints);
			rowConstraints.gridy++;
		}
		return column;
	}

	private JComponent buildLargeButtonsSection(List<AbstractButton> buttons) {
		JPanel section = new RibbonBandContentPanel();
		section.setOpaque(false);
		section.setLayout(new GridBagLayout());
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = 0;
		constraints.anchor = GridBagConstraints.NORTHWEST;
		constraints.insets = new Insets(0, 0, 0, LARGE_BUTTON_GAP);
		for (AbstractButton button : buttons) {
			section.add(button, constraints);
			constraints.gridx++;
		}
		return section;
	}

	private void emphasizeSingleButtonColumn(AbstractButton button) {
		if (button == null) {
			return;
		}
		Object sizeProperty = button.getClientProperty(RibbonButtonStyler.SIZE_PROPERTY);
		if (!"small".equals(sizeProperty)) {
			return;
		}
		buttonStyler.styleActionButton(button, "medium");
	}

	private AbstractButton buildOverflowButton(SwingRibbonModel.RibbonBand band, List<SwingRibbonModel.RibbonButton> specifications) {
		JButton overflow = new JButton("…");
		overflow.setToolTipText(band.getTitle());
		overflow.getAccessibleContext().setAccessibleName(band.getTitle());
		theme.styleSmallButton(overflow);
		// This disclosure is a navigation stop, even when its commands no longer fit.
		overflow.setFocusable(true);
		overflow.setFocusPainted(true);
		JPopupMenu popup = new JPopupMenu();
		addTransientCommandButtons(popup, specifications, false);
		overflow.putClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY, popup);
		overflow.addActionListener(RibbonControlPopups.popupToggle(overflow, popup));
		return overflow;
	}

	AbstractButton createButton(SwingRibbonModel.RibbonButton specification, boolean register) {
		return createButton(specification, register, null);
	}

	AbstractButton createButton(SwingRibbonModel.RibbonButton specification, boolean register,
			javax.swing.Action actionOverride) {
		String buttonId = specification.getId();
		AbstractButton button;
		if (actionOverride != null) {
			button = new JButton(actionOverride);
		} else {
			try {
				button = register
					? commandSource.createButton(buttonId)
					: commandSource.createTransientButton(buttonId);
			} catch (RuntimeException ex) {
				throw ex;
			} catch (Exception ex) {
				throw new IllegalStateException("Unable to create ribbon button " + buttonId, ex);
			}
		}
		String text = strings.apply(buttonId + ".text");
		Object dynamicName = button.getAction() == null ? null : button.getAction().getValue(javax.swing.Action.NAME);
		// Before a document supplies its live date, legacy actions expose their
		// identifier as Action.NAME ("StatusDate"). Keep the localized caption in
		// that case; only use Action.NAME after the updater has supplied a real
		// value such as "NA 状況報告日:".
		if ("RibbonStatusDate".equals(buttonId) && dynamicName instanceof String name && !name.isBlank()
			&& !com.microproject.ui.menu.MenuActionConstants.ACTION_STATUS_DATE.equals(name))
			text = name;
		if (text != null) {
			button.setText(text);
		}
		if (specification.getPresentation() == SwingRibbonModel.ButtonPresentation.SPLIT && text != null) {
			// The action already opens its chooser.  Painting the chevron in its own
			// hit-area keeps the label clean and matches Office split-button geometry.
			button.putClientProperty("MicroProject.ribbonSplit", Boolean.TRUE);
		}
		RibbonControlPopups.install(button, specification, commandSource, strings, dropDownSource);
		String description = strings.apply(buttonId + ".tooltip");
		if (text != null || description != null) {
			// The key shown is the one registered for the command, never a separately
			// maintained string, so the screen tip cannot disagree with the binding.
			button.setToolTipText(com.microproject.ui.menu.ShortcutHints.screenTip(text,
				commandSource.getShortcut(buttonId), description));
		}
		button.setAlignmentY(Component.TOP_ALIGNMENT);
		button.putClientProperty("JComponent.titleBarCaption", Boolean.FALSE);
		button.setActionCommand(buttonId);
		ReportChartPaneToggle.mark(button, buttonId);
		if (specification.getIconKey() != null) {
			button.putClientProperty(RibbonButtonStyler.ICON_KEY_PROPERTY, specification.getIconKey());
		}
		button.getAccessibleContext().setAccessibleName(button.getText() == null ? buttonId : button.getText());
		return button;
	}

	private static final class RibbonBandContentPanel extends JPanel {
		private static final long serialVersionUID = 1L;

		@Override
		public Dimension getMaximumSize() {
			return getPreferredSize();
		}
	}
}
