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
package com.microproject.ui.ribbon;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.nio.file.Path;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.KeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.function.Consumer;

import javax.swing.AbstractButton;
import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.InputMap;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.print.PrintService;
import javax.swing.SwingConstants;
import javax.swing.border.Border;

import com.formdev.flatlaf.FlatClientProperties;
import com.microproject.ribbon.RibbonCommandSource;
import com.microproject.ribbon.RibbonCommandInvocation;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ribbon.RibbonTheme;
import com.microproject.application.RecentProjectStore;
import com.microproject.ui.dialog.PageSetupDialog;
import com.microproject.ui.dialog.UpdateChecker;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.util.Alert;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.PDFPrintService;
import com.microproject.ui.print.PageSetup;
import com.microproject.ui.print.PrintDocument;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.ui.input.PopupTriggerController;
import com.microproject.ui.ribbon.backstage.BackstageAccountPage;
import com.microproject.ui.ribbon.backstage.BackstageExportPage;
import com.microproject.ui.ribbon.backstage.BackstageInfoPage;
import com.microproject.ui.ribbon.backstage.BackstageOpenPage;
import com.microproject.ui.ribbon.backstage.BackstageSaveAsPage;
import com.microproject.ui.ribbon.backstage.BackstagePrintPage;
import com.microproject.ui.ribbon.backstage.BackstageHomePage;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.util.VersionUtils;

public final class ModernRibbonPanel extends JPanel implements RibbonController {
	/** @deprecated Use {@link RibbonController#CONTEXTUAL_TABS_PROPERTY}. */
	@Deprecated(forRemoval = false)
	public static final String CONTEXTUAL_TABS_PROPERTY = RibbonController.CONTEXTUAL_TABS_PROPERTY;
	public static final String DISPLAY_MODE_POPUP_NAME = "microproject.ribbon.displayModePopup";
	static final String RIBBON_SURFACE_COMPONENT_NAME = "microProjectRibbonSurface";
	static final String RIBBON_BAND_COMPONENT_NAME = "microProjectRibbonBand";
	/** Name prefix of the group dialog launcher button; the group id follows. */
	static final String DIALOG_LAUNCHER_NAME_PREFIX = "microproject.ribbon.dialogLauncher.";
	private static final int DIALOG_LAUNCHER_SIZE = 16;
	public static final String COLLAPSED_POPUP_PROPERTY = "MicroProject.ribbonCollapsedPopup";
	public static final String TAB_OVERFLOW_POPUP_PROPERTY = "MicroProject.ribbonTabOverflowPopup";
	public static final String COLLAPSED_TAB_LAUNCHER_PROPERTY = "MicroProject.ribbonCollapsedTabLauncher";
	public static final String BAND_PROXY_PROPERTY = "MicroProject.ribbonBandProxy";
	public static final String TAB_ID_PROPERTY = "MicroProject.ribbonTabId";
	public static final String SCROLL_PREVIOUS_PROPERTY = "MicroProject.ribbonScrollPrevious";
	public static final String SCROLL_NEXT_PROPERTY = "MicroProject.ribbonScrollNext";
	public static final String TAB_OVERFLOW_PROPERTY = "MicroProject.ribbonTabOverflow";
	private static final int BAND_MIN_WIDTH = 72;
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
	private static final int BAND_GAP = 8;
	private static final int SURFACE_HORIZONTAL_INSET = 16;
	private static final int SURFACE_TOP_INSET = 0;
	private static final int SURFACE_BOTTOM_INSET = 6;
	private static final int BAND_ROW_HORIZONTAL_INSET = 8;
	// The standard desktop window is typically 1024-1200 px wide.  Treating
	// every width below 1200 as compact hides too many commands even when the
	// full band set still fits.  Reserve compact density for genuinely narrow
	// work areas and let the measured band widths handle the final fit decision.
	private enum RibbonDensity {
		FULL(Integer.MIN_VALUE, false),
		COMPACT(Integer.MIN_VALUE, true),
		/** Keeps primary commands direct while moving secondary commands into one band overflow. */
		PRIORITY_COMPACT(50, true),
		/** A proxy represents one command group; it never represents a whole tab. */
		COLLAPSED(Integer.MAX_VALUE, false);

		private final int collapsedPriority;
		private final boolean compacted;

		RibbonDensity(int collapsedPriority, boolean compacted) {
			this.collapsedPriority = collapsedPriority;
			this.compacted = compacted;
		}

		static RibbonDensity forWidth(int width) {
			// Width buckets are not an Office ribbon policy.  Locale, DPI and the
			// actual command set determine the required width, so buildTabBody()
			// selects the first presentation that measures within the client area.
			return FULL;
		}

		boolean isCompacted() {
			return compacted;
		}

		boolean collapses(int priority) {
			return priority <= collapsedPriority;
		}

	}
	private final SwingRibbonModel model;
	private final RibbonCommandSource commandSource;
	private final ResourceBundle[] bundles;
	private final JPanel cards;
	private final ButtonGroup tabGroup;
	private final Map<String, JPanel> tabBodies;
	private final Map<String, Integer> tabBodyBuildWidths;
	private final Map<String, JToggleButton> tabButtons;
	private final RibbonButtonStyler buttonStyler;
	private final RibbonTheme theme;
	private final Map<String, Integer> bandHeights;
	private final List<Consumer<RibbonDisplayMode>> displayModeListeners = new ArrayList<>();
	private final List<AbstractButton> taskBarProxies = new ArrayList<>();
	/** Set once the command controls were released; a retired ribbon must not rebuild its tab bodies on resize. */
	private boolean released;
	private final java.util.Set<String> visibleContextualTabs = new LinkedHashSet<>();
	private final Map<String, String> contextualTabTitles = new LinkedHashMap<>();
	private RibbonDensity density = RibbonDensity.FULL;
	private String activeTabId;
	private boolean rebuildingDensity;
	private JRootPane shortcutRoot;
	private boolean ownsAutoHideRevealShortcut;
	private AWTEventListener autoHideDismissalListener;
	private java.beans.PropertyChangeListener autoHideFocusListener;
	private boolean autoHideDismissalRegistered;
	private RibbonBackstageHost backstageHost;
	private JComponent backstageView;
	private final Map<String, JComponent> backstageDetailPages = new LinkedHashMap<>();
	private String tabBeforeBackstage;
	private boolean backstageOpen;
	private JComponent tabRow;
	private JPanel tabStrip;
	private AbstractButton tabOverflowButton;
	private boolean updatingTabOverflow;
	private RibbonDisplayMode displayMode = RibbonDisplayMode.ALWAYS_SHOW;
	private boolean autoHideRevealed;
	private BiConsumer<JPopupMenu, MouseEvent> displayModePopupPresenter =
		(popup, event) -> popup.show(event.getComponent(), event.getX(), event.getY());

	private Supplier<RibbonDropDownSource> dropDownSource = () -> null;
	private final RibbonKeyTipSession keyTipSession = new RibbonKeyTipSession(this::tabKeyTips, this::controlKeyTips,
		this::keyTipsChanged);
	private final RibbonKeyTipInput keyTipInput = new RibbonKeyTipInput(keyTipSession);
	private final RibbonKeyTipOverlay keyTipOverlay = new RibbonKeyTipOverlay(keyTipSession::visibleTargets);
	private final KeyEventDispatcher keyTipDispatcher = this::dispatchKeyTipEvent;
	private final AWTEventListener keyTipMouseListener = this::cancelKeyTipsOnMouse;
	private final java.beans.PropertyChangeListener keyTipWindowListener = event -> keyTipSession.cancel();

	ModernRibbonPanel(SwingRibbonModel model, RibbonCommandSource commandSource, ResourceBundle[] bundles, Runnable helpAction) {
		super(new BorderLayout());
		this.model = Objects.requireNonNull(model);
		this.commandSource = Objects.requireNonNull(commandSource);
		this.bundles = Objects.requireNonNull(bundles);
		this.cards = new JPanel(new BorderLayout());
		this.tabGroup = new ButtonGroup();
		this.tabBodies = new LinkedHashMap<>();
		this.tabBodyBuildWidths = new LinkedHashMap<>();
		this.tabButtons = new LinkedHashMap<>();
		this.theme = new FlatLafRibbonTheme();
		this.buttonStyler = new RibbonButtonStyler(theme);
		this.bandHeights = new LinkedHashMap<>();
		setOpaque(true);
		setBackground(theme.chromeBackground());
		this.cards.setOpaque(true);
		this.cards.setBackground(theme.chromeBackground());
		setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, theme.topLineColor()));
		setPreferredSize(new Dimension(0, theme.tabHeight() + theme.surfaceHeight() + 1));
	}

	/** Sets where drop-down controls read their value and choices; may be called after {@link #build()}. */
	void setDropDownSource(Supplier<RibbonDropDownSource> source) {
		this.dropDownSource = Objects.requireNonNull(source);
	}

	/**
	 * Re-reads the theme colours when the look and feel changes.  The colours set at
	 * build time are plain values, so nothing else would replace them.
	 */
	@Override
	public void updateUI() {
		super.updateUI();
		// JPanel's constructor calls updateUI() before this class has set its fields.
		if (theme != null) applyThemeColors();
	}

	private void applyThemeColors() {
		setBackground(theme.chromeBackground());
		cards.setBackground(theme.chromeBackground());
		setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, theme.topLineColor()));
		if (tabRow == null) return;
		tabRow.setBackground(theme.chromeBackground());
		for (JToggleButton button : tabButtons.values()) {
			updateTabButtonAppearance(button, button.isSelected());
		}
		// Bands, buttons and Backstage pages capture colours when they are created.
		discardBackstageView();
		rebuildTabBodies();
		if (backstageOpen && backstageHost != null) {
			backstageHost.show(backstageView(), this::closeBackstage);
		}
		applyDisplayMode();
	}

	private void discardBackstageView() {
		List<Component> views = new ArrayList<>(backstageDetailPages.values());
		if (backstageView != null) views.add(backstageView);
		unregisterButtons(views);
		// Navigation entries with an immediate command are also registered as command controls.
		List<AbstractButton> controls = new ArrayList<>();
		for (Component view : views) collectButtons(view, controls);
		commandSource.unregisterCommandControls(controls);
		backstageDetailPages.clear();
		backstageView = null;
	}

	private void rebuildTabBodies() {
		boolean wasRebuilding = rebuildingDensity;
		rebuildingDensity = true;
		try {
			unregisterButtons(new ArrayList<>(tabBodies.values()));
			tabBodies.clear();
			tabBodyBuildWidths.clear();
			bandHeights.clear();
			if (activeTabId != null) showTab(activeTabId);
		} finally {
			rebuildingDensity = wasRebuilding;
		}
	}

	void build() {
		// The ribbon owns only the tab strip and command bands.  Window chrome and
		// document/workspace navigation are deliberately outside this component.
		tabRow = buildTabRow();
		add(tabRow, BorderLayout.NORTH);
		add(cards, BorderLayout.CENTER);
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			// File remains in the model as the canonical command catalog, but its
			// buttons are rendered only by the window-level Backstage view.
			if (isBackstageTab(tab.getId())) continue;
			tabBodies.computeIfAbsent(tab.getId(), this::createTabBody);
		}
		// A customized order may start with a contextual tab that is not visible yet.
		firstVisibleTabId().ifPresent(this::showTab);
		addComponentListener(new java.awt.event.ComponentAdapter() {
			@Override
			public void componentResized(java.awt.event.ComponentEvent event) {
				updateResponsiveMode();
			}
		});
		updateResponsiveMode();
	}

	/** Changes only chrome visibility; commands, tab selection, and project data remain intact. */
	public void setRibbonDisplayMode(RibbonDisplayMode mode) {
		RibbonDisplayMode next = Objects.requireNonNull(mode);
		boolean changed = displayMode != next;
		displayMode = next;
		stopAutoHideReveal();
		applyDisplayMode();
		if (changed) displayModeListeners.forEach(listener -> listener.accept(next));
	}

	public RibbonDisplayMode getRibbonDisplayMode() {
		return displayMode;
	}

	/** Toggles the Office-style command band visibility used by Ctrl+F1. */
	public void toggleRibbonCollapseMode() {
		setRibbonDisplayMode(displayMode == RibbonDisplayMode.ALWAYS_SHOW
			? RibbonDisplayMode.TABS_ONLY : RibbonDisplayMode.ALWAYS_SHOW);
	}

	/** Whether command bands, rather than just tab navigation, are currently exposed. */
	public boolean isCommandSurfaceVisible() {
		return cards.isVisible();
	}

	/** Temporarily restores an auto-hidden ribbon without changing its saved mode. */
	public void revealAutoHiddenRibbon() {
		if (displayMode != RibbonDisplayMode.AUTO_HIDE) return;
		if (autoHideRevealed) return;
		autoHideRevealed = true;
		startAutoHideDismissal();
		applyDisplayMode();
	}

	void dismissAutoHiddenRibbon() {
		if (displayMode != RibbonDisplayMode.AUTO_HIDE || !autoHideRevealed) return;
		stopAutoHideReveal();
		applyDisplayMode();
	}

	public void addRibbonDisplayModeListener(Consumer<RibbonDisplayMode> listener) {
		displayModeListeners.add(Objects.requireNonNull(listener));
	}

	/**
	 * Public behavior entrance for an embedding host. It uses the same command
	 * action as a physical ribbon button and never reaches into menu internals.
	 */
	public RibbonCommandResult dispatchCommand(String commandId, RibbonCommandInvocation.Origin origin, Object source) {
		return commandSource.dispatch(new RibbonCommandInvocation(commandId, origin, source));
	}

	@Override
	public String getSelectedTabId() {
		return activeTabId;
	}

	@Override
	public boolean selectTab(String tabId) {
		if (tabId == null || isBackstageTab(tabId) || !isTabVisible(tabId)) return false;
		showTab(tabId);
		return true;
	}

	@Override
	public void releaseCommandControls() {
		released = true;
		// Hide the window-level overlay without dismissing it, which would restore a tab of this retired ribbon.
		if (backstageOpen && backstageHost != null) backstageHost.hide();
		backstageOpen = false;
		discardBackstageView();
		commandSource.unregisterButtons(new ArrayList<>(taskBarProxies));
		taskBarProxies.clear();
		unregisterButtons(new ArrayList<>(tabBodies.values()));
		tabBodies.clear();
		tabBodyBuildWidths.clear();
	}

	/** Selects the first document-oriented ribbon tab. */
	public void showProjectTab() {
		model.getTabs().stream()
			.filter(tab -> !"FileRibbonTask".equals(tab.getId()))
			.map(SwingRibbonModel.RibbonTab::getId)
			.findFirst()
			.ifPresent(this::showTab);
	}

	/**
	 * Shows only the supplied contextual tabs. Normal tabs are unaffected.
	 * Hiding a tab never unregisters commands: menu, shortcut and ribbon keep
	 * resolving to the same Action instance.
	 */
	public void setVisibleContextualTabs(Collection<String> tabIds) {
		visibleContextualTabs.clear();
		if (tabIds != null) visibleContextualTabs.addAll(tabIds);
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			if (!tab.isContextual()) continue;
			JToggleButton button = tabButtons.get(tab.getId());
			if (button != null) button.setVisible(visibleContextualTabs.contains(tab.getId()));
		}
		if (activeTabId != null && !isTabVisible(activeTabId)) firstVisibleTabId().ifPresent(this::showTab);
		updateTabOverflow();
		revalidate();
		repaint();
	}

	public boolean isContextualTabVisible(String tabId) {
		return visibleContextualTabs.contains(tabId);
	}

	/** Labels contextual tabs with the active view, for example Gantt Chart Format. */
	public void setContextualTabTitles(Map<String, String> titles) {
		contextualTabTitles.clear();
		if (titles != null) contextualTabTitles.putAll(titles);
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			if (!tab.isContextual()) continue;
			JToggleButton button = tabButtons.get(tab.getId());
			if (button != null) button.setText(tabTitle(tab));
		}
		updateTabOverflow();
		revalidate();
		repaint();
	}

	@Override
	public void addNotify() {
		super.addNotify();
		installTabAccessKeys();
		installKeyTips();
		applyDisplayMode();
		if (autoHideRevealed) startAutoHideDismissal();
		updateResponsiveMode();
	}

	@Override
	public void removeNotify() {
		stopAutoHideReveal();
		applyDisplayMode();
		uninstallKeyTips();
		uninstallTabAccessKeys();
		super.removeNotify();
	}

	@Override
	public void setBackstageHost(RibbonBackstageHost host) {
		backstageHost = host;
	}

	private void openBackstage() {
		if (backstageHost == null) return;
		if (backstageOpen) {
			closeBackstage();
			return;
		}
		tabBeforeBackstage = activeTabId;
		backstageOpen = true;
		backstageHost.show(backstageView(), this::closeBackstage);
	}

	private void closeBackstage() {
		closeBackstage(true);
	}

	private String closeBackstage(boolean restoreFocus) {
		if (!backstageOpen) return null;
		backstageOpen = false;
		if (backstageHost != null) backstageHost.hide();
		String restore = tabBeforeBackstage;
		tabBeforeBackstage = null;
		if (restore != null && isTabVisible(restore)) {
			showTab(restore);
			if (restoreFocus) requestTabFocusAfterBackstage(restore);
		}
		return restore;
	}

	private void requestTabFocusAfterBackstage(String tabId) {
		if (tabId == null || !isTabVisible(tabId)) return;
		JToggleButton tab = tabButtons.get(tabId);
		if (tab != null) SwingUtilities.invokeLater(() ->
			SwingUtilities.invokeLater(() -> {
				if (tab.isShowing() && tab.isEnabled()) tab.requestFocusInWindow();
			}));
	}

	/**
	 * Runs a Backstage command only after the overlay has closed. A command that
	 * opens a modal dialog would otherwise start its event loop while Backstage
	 * is still attached, and the deferred close would run inside that loop.
	 */
	private void closeBackstageBeforeCommand(AbstractButton button) {
		ActionListener[] commandListeners = button.getActionListeners();
		javax.swing.Action commandAction = button.getAction();
		String text = button.getText();
		javax.swing.Icon icon = button.getIcon();
		String toolTip = button.getToolTipText();
		int mnemonic = button.getMnemonic();
		String actionCommand = button.getActionCommand();
		String accessibleName = button.getAccessibleContext().getAccessibleName();
		for (ActionListener listener : commandListeners) {
			if (listener != commandAction) button.removeActionListener(listener);
		}
		AbstractAction deferredAction = new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event) {
				String restoreTab = closeBackstage(false);
				SwingUtilities.invokeLater(() -> {
					try {
						for (ActionListener listener : commandListeners) {
							listener.actionPerformed(event);
						}
					} finally {
						// A command may enter a modal event loop. Restore the tab only
						// after that command returns, when the dialog no longer owns focus.
						requestTabFocusAfterBackstage(restoreTab);
					}
				});
			}
		};
		if (commandAction != null) {
			for (String key : actionPropertyKeys(commandAction))
				deferredAction.putValue(key, commandAction.getValue(key));
			deferredAction.setEnabled(commandAction.isEnabled());
			commandAction.addPropertyChangeListener(new BackstageActionMirror(commandAction, deferredAction));
		}
		// Keep the button bound to an Action so property changes still update its
		// enabled state and presentation. The proxy defers the original listeners.
		button.setAction(deferredAction);
		// Some Office controls use a localized caption that intentionally differs
		// from the internal Action name. Preserve that presentation when rebinding.
		button.setText(text);
		button.setIcon(icon);
		button.setToolTipText(toolTip);
		button.setMnemonic(mnemonic);
		button.setActionCommand(actionCommand);
		button.getAccessibleContext().setAccessibleName(accessibleName);
	}

	private static String[] actionPropertyKeys(javax.swing.Action action) {
		java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>(List.of(
			javax.swing.Action.NAME, javax.swing.Action.SHORT_DESCRIPTION, javax.swing.Action.LONG_DESCRIPTION,
			javax.swing.Action.SMALL_ICON, javax.swing.Action.LARGE_ICON_KEY, javax.swing.Action.MNEMONIC_KEY,
			javax.swing.Action.ACCELERATOR_KEY, javax.swing.Action.ACTION_COMMAND_KEY,
			javax.swing.Action.SELECTED_KEY, javax.swing.Action.DISPLAYED_MNEMONIC_INDEX_KEY));
		if (action instanceof AbstractAction abstractAction) {
			Object[] customKeys = abstractAction.getKeys();
			if (customKeys != null) {
				for (Object key : customKeys) if (key instanceof String name) keys.add(name);
			}
		}
		return keys.toArray(String[]::new);
	}

	private static final class BackstageActionMirror implements java.beans.PropertyChangeListener {
		private final javax.swing.Action source;
		private final java.lang.ref.WeakReference<AbstractAction> target;

		private BackstageActionMirror(javax.swing.Action source, AbstractAction target) {
			this.source = source;
			this.target = new java.lang.ref.WeakReference<>(target);
		}

		@Override
		public void propertyChange(java.beans.PropertyChangeEvent event) {
			AbstractAction action = target.get();
			if (action == null) {
				source.removePropertyChangeListener(this);
			} else if ("enabled".equals(event.getPropertyName())) {
				action.setEnabled(source.isEnabled());
			} else {
				action.putValue(event.getPropertyName(), source.getValue(event.getPropertyName()));
			}
		}
	}

	private JComponent backstageView() {
		if (backstageView != null) return backstageView;
		backstageView = new JPanel(new BorderLayout());
		backstageView.setName("officeBackstageView");
		backstageView.setOpaque(true);
		backstageView.setBackground(theme.surfaceColor());
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		Color navigationBackground = tokens.backstageNavigationBackground();
		Color navigationForeground = tokens.backstageNavigationForeground();
		JPanel navigation = new JPanel(new BorderLayout());
		navigation.setName("officeBackstageNavigation");
		navigation.setOpaque(true);
		navigation.setBackground(navigationBackground);
		navigation.setPreferredSize(new Dimension(220, 0));
		String backLabel = localized("FileBackstage.back");
		JButton back = new JButton(new BackstageBackIcon(navigationForeground, tokens.backstageNavigationHoverBackground()));
		back.setName("officeBackstageBack");
		back.getAccessibleContext().setAccessibleName(backLabel);
		back.setToolTipText(backLabel);
		back.setHorizontalAlignment(SwingConstants.LEFT);
		back.setFocusable(true);
		back.setContentAreaFilled(false);
		back.setOpaque(false);
		back.setRolloverEnabled(true);
		back.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
		back.addActionListener(event -> closeBackstage());
		JPanel header = new JPanel(new BorderLayout());
		header.setOpaque(false);
		header.setBorder(BorderFactory.createEmptyBorder(14, 0, 10, 0));
		header.add(back, BorderLayout.WEST);
		navigation.add(header, BorderLayout.NORTH);
		JPanel destinations = new JPanel();
		destinations.setName("officeBackstageDestinations");
		destinations.setLayout(new javax.swing.BoxLayout(destinations, javax.swing.BoxLayout.Y_AXIS));
		destinations.setOpaque(true);
		destinations.setBackground(navigationBackground);
		// Only the destinations scroll when the window is short; Back and Options stay in view.
		JScrollPane destinationScroll = new JScrollPane(destinations,
			JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		destinationScroll.setName("officeBackstageDestinationScroll");
		destinationScroll.setBorder(BorderFactory.createEmptyBorder());
		destinationScroll.setOpaque(false);
		destinationScroll.getViewport().setBackground(navigationBackground);
		destinationScroll.getVerticalScrollBar().setUnitIncrement(16);
		navigation.add(destinationScroll, BorderLayout.CENTER);
		JPanel pinned = new JPanel();
		pinned.setName("officeBackstagePinned");
		pinned.setLayout(new javax.swing.BoxLayout(pinned, javax.swing.BoxLayout.Y_AXIS));
		pinned.setOpaque(false);
		pinned.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
		navigation.add(pinned, BorderLayout.SOUTH);
		java.util.List<BackstagePage> pages = backstagePages();
		BackstageLayout layout = BackstageLayout.read(pages.stream().map(BackstagePage::id).toList(),
			localized("FileBackstagePages.pinned"), localized("FileBackstagePages.separatorAfter"));
		ButtonGroup group = new ButtonGroup();
		JPanel details = new JPanel(new BorderLayout(0, 18));
		details.setName("officeBackstageDetails");
		details.setOpaque(false);
		details.setBorder(BorderFactory.createEmptyBorder(30, 42, 30, 42));
		backstageView.putClientProperty("microproject.backstage.initialFocus", back);
		List<AbstractButton> focusOrder = new ArrayList<>();
		focusOrder.add(back);
		String disabledText = String.format("#%06x",
			ColorLuminance.mix(navigationForeground, navigationBackground, 0.45f).getRGB() & 0xFFFFFF);
		for (BackstagePage page : pages) {
			boolean pinnedPage = page.id().equals(layout.pinnedPage());
			BackstageNavigationButton nav = new BackstageNavigationButton(localized(page.labelKey()), tokens);
			nav.setName("officeBackstageNav-" + page.id());
			nav.putClientProperty(FlatClientProperties.STYLE, "disabledText: " + disabledText);
			if (page.immediateCommand() != null) {
				nav.setAction(commandSource.createAction(page.immediateCommand()));
				nav.setActionCommand(page.immediateCommand());
				commandSource.registerCommandControl(page.immediateCommand(), nav);
				nav.setText(localized(page.labelKey()));
				nav.setName("officeBackstageNav-" + page.id());
				closeBackstageBeforeCommand(nav);
			}
			group.add(nav);
			focusOrder.add(nav);
			if (pinnedPage) {
				pinned.add(backstageNavigationSeparator(navigationForeground));
				pinned.add(nav);
			} else {
				destinations.add(nav);
				if (page.id().equals(layout.separatorAfterPage()))
					destinations.add(backstageNavigationSeparator(navigationForeground));
			}
			nav.addActionListener(event -> {
				if (page.immediateCommand() == null) showBackstagePage(details, page);
			});
			if (page == pages.get(0)) nav.doClick(0);
		}
		destinations.add(Box.createVerticalGlue());
		installBackstageNavigationKeys(focusOrder);
		backstageView.add(navigation, BorderLayout.WEST);
		backstageView.add(details, BorderLayout.CENTER);
		return backstageView;
	}

	private static JComponent backstageNavigationSeparator(Color foreground) {
		JPanel line = new JPanel();
		line.setOpaque(true);
		line.setBackground(ColorLuminance.mix(foreground, MicroProjectTheme.tokens().backstageNavigationBackground(), 0.65f));
		JPanel holder = new JPanel(new BorderLayout());
		holder.setOpaque(false);
		holder.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
		holder.setPreferredSize(new Dimension(1, 13));
		holder.setMaximumSize(new Dimension(Integer.MAX_VALUE, 13));
		holder.setAlignmentX(Component.LEFT_ALIGNMENT);
		holder.add(line, BorderLayout.CENTER);
		return holder;
	}

	/** Up/Down move between the Back button and the destinations; Enter activates the focused one. */
	private static void installBackstageNavigationKeys(List<AbstractButton> order) {
		for (int index = 0; index < order.size(); index++) {
			AbstractButton button = order.get(index);
			int position = index;
			bindBackstageKey(button, KeyEvent.VK_UP, "backstagePrevious", () -> focusBackstageEntry(order, position, -1));
			bindBackstageKey(button, KeyEvent.VK_DOWN, "backstageNext", () -> focusBackstageEntry(order, position, 1));
			bindBackstageKey(button, KeyEvent.VK_ENTER, "backstageActivate", () -> button.doClick(0));
			button.addFocusListener(new FocusAdapter() {
				@Override public void focusGained(FocusEvent event) {
					button.scrollRectToVisible(new java.awt.Rectangle(0, 0, button.getWidth(), button.getHeight()));
					button.repaint();
				}

				@Override public void focusLost(FocusEvent event) {
					button.repaint();
				}
			});
		}
	}

	private static void bindBackstageKey(AbstractButton button, int keyCode, String name, Runnable action) {
		button.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), name);
		button.getActionMap().put(name, new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) { action.run(); }
		});
	}

	private static void focusBackstageEntry(List<AbstractButton> order, int from, int step) {
		for (int index = from + step; index >= 0 && index < order.size(); index += step) {
			AbstractButton candidate = order.get(index);
			if (candidate.isEnabled() && candidate.isFocusable()) {
				candidate.requestFocusInWindow();
				return;
			}
		}
	}

	/** A Backstage destination: accent-coloured, lighter under the pointer, marked when selected. */
	private static final class BackstageNavigationButton extends JToggleButton {
		private final MicroProjectThemeTokens tokens;

		BackstageNavigationButton(String text, MicroProjectThemeTokens tokens) {
			super(text);
			this.tokens = tokens;
			setHorizontalAlignment(SwingConstants.LEFT);
			setAlignmentX(Component.LEFT_ALIGNMENT);
			setFocusable(true);
			setRolloverEnabled(true);
			setContentAreaFilled(false);
			setOpaque(false);
			setBorder(BorderFactory.createEmptyBorder(9, 20, 9, 12));
			setForeground(tokens.backstageNavigationForeground());
			setBackground(tokens.backstageNavigationBackground());
			getModel().addChangeListener(event -> {
				setBackground(stateBackground());
				repaint();
			});
		}

		private Color stateBackground() {
			if (isSelected()) return tokens.backstageNavigationSelectedBackground();
			if (isEnabled() && (getModel().isRollover() || getModel().isArmed()))
				return tokens.backstageNavigationHoverBackground();
			return tokens.backstageNavigationBackground();
		}

		@Override
		public Dimension getMaximumSize() {
			return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			graphics.setColor(getBackground());
			graphics.fillRect(0, 0, getWidth(), getHeight());
			graphics.setColor(tokens.backstageNavigationForeground());
			if (isSelected()) graphics.fillRect(0, 4, 4, Math.max(0, getHeight() - 8));
			if (isFocusOwner()) graphics.drawRect(6, 2, getWidth() - 10, getHeight() - 5);
			super.paintComponent(graphics);
		}
	}

	/** The Backstage "Back" control: a left arrow inside a circle. */
	private static final class BackstageBackIcon implements Icon {
		private static final int SIZE = 32;
		private final Color foreground;
		private final Color hover;

		BackstageBackIcon(Color foreground, Color hover) {
			this.foreground = foreground;
			this.hover = hover;
		}

		@Override public int getIconWidth() { return SIZE; }
		@Override public int getIconHeight() { return SIZE; }

		@Override
		public void paintIcon(Component component, Graphics graphics, int x, int y) {
			Graphics2D g = (Graphics2D) graphics.create();
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
				boolean active = component instanceof AbstractButton button
					&& (button.getModel().isRollover() || button.isFocusOwner());
				if (active) {
					g.setColor(hover);
					g.fillOval(x + 1, y + 1, SIZE - 2, SIZE - 2);
				}
				g.setColor(foreground);
				g.setStroke(new java.awt.BasicStroke(1.6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
				g.drawOval(x + 1, y + 1, SIZE - 3, SIZE - 3);
				int centerY = y + SIZE / 2;
				g.drawLine(x + 10, centerY, x + 22, centerY);
				g.drawLine(x + 10, centerY, x + 15, centerY - 5);
				g.drawLine(x + 10, centerY, x + 15, centerY + 5);
			} finally {
				g.dispose();
			}
		}
	}

	private java.util.List<BackstagePage> backstagePages() {
		SwingRibbonModel.RibbonTab fileTab = fileTab();
		Map<String, List<SwingRibbonModel.RibbonButton>> buttonsByPage = new LinkedHashMap<>();
		int declaredCommandCount = 0;
		for (SwingRibbonModel.RibbonBand band : fileTab.getBands()) {
			for (SwingRibbonModel.RibbonButton button : band.getButtons()) {
				declaredCommandCount++;
				if (button.getBackstagePage() != null && !button.getBackstagePage().isBlank()) {
					buttonsByPage.computeIfAbsent(button.getBackstagePage(), ignored -> new ArrayList<>()).add(button);
				}
			}
		}
		List<String> pageIds = resolveList("FileBackstagePages");
		List<BackstagePage> pages = new ArrayList<>();
		for (String pageId : pageIds) {
			List<SwingRibbonModel.RibbonButton> commands = buttonsByPage.getOrDefault(pageId, List.of());
			List<SwingRibbonModel.RibbonButton> immediate = commands.stream()
				.filter(SwingRibbonModel.RibbonButton::isBackstageImmediate).toList();
			if (immediate.size() > 1 || (!immediate.isEmpty() && commands.size() != 1)) {
				throw new IllegalStateException("A direct Backstage destination must contain exactly one immediate command: " + pageId);
			}
			pages.add(new BackstagePage(pageId, "FileBackstage." + pageId,
				immediate.isEmpty() ? null : immediate.getFirst().getId(), commands));
		}
		int backstageCommandCount = buttonsByPage.values().stream().mapToInt(List::size).sum();
		// Home and Account are product destinations rendered from application state,
		// not from File-tab command metadata. Every declared command must still have
		// a declared page, and no page may reference commands outside the File tab.
		if (backstageCommandCount != declaredCommandCount || !pageIds.containsAll(buttonsByPage.keySet())) {
			throw new IllegalStateException("File/Backstage command metadata has pages outside FileBackstagePages order");
		}
		return List.copyOf(pages);
	}

	private void showBackstagePage(JPanel details, BackstagePage page) {
		JComponent content = backstageDetailPages.computeIfAbsent(page.id(), ignored -> createBackstageDetailPage(page));
		details.removeAll();
		details.add(content, BorderLayout.CENTER);
		details.revalidate();
		details.repaint();
	}

	private JComponent createBackstageDetailPage(BackstagePage page) {
		JPanel content = new JPanel(new BorderLayout());
		content.setName("officeBackstagePage-" + page.id());
		content.setOpaque(false);
		JLabel title = new JLabel(localized(page.labelKey()));
		title.setFont(theme.tabFont().deriveFont(java.awt.Font.PLAIN, 30f));
		content.add(title, BorderLayout.NORTH);
		if ("open".equals(page.id())) {
			content.add(createBackstageOpenPage(page), BorderLayout.CENTER);
			return content;
		}
		if ("home".equals(page.id())) {
			content.add(createBackstageHomePage(page), BorderLayout.CENTER);
			return content;
		}
		if ("account".equals(page.id())) {
			content.add(createBackstageAccountPage(page), BorderLayout.CENTER);
			return content;
		}
		if ("info".equals(page.id())) {
			content.add(createBackstageInfoPage(page), BorderLayout.CENTER);
			return content;
		}
		if ("print".equals(page.id())) {
			content.add(createBackstagePrintPage(page), BorderLayout.CENTER);
			return content;
		}
		if ("saveAs".equals(page.id())) {
			content.add(createBackstageSaveAsPage(page), BorderLayout.CENTER);
			return content;
		}
		if ("export".equals(page.id())) {
			content.add(createBackstageExportPage(page), BorderLayout.CENTER);
			return content;
		}
		JPanel commands = new JPanel(new java.awt.GridBagLayout());
		commands.setOpaque(false);
		java.awt.GridBagConstraints constraints = new java.awt.GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = 0;
		constraints.weightx = 0;
		constraints.anchor = java.awt.GridBagConstraints.NORTHWEST;
		constraints.fill = java.awt.GridBagConstraints.HORIZONTAL;
		constraints.insets = new Insets(0, 0, 12, 16);
		for (SwingRibbonModel.RibbonButton specification : page.commands()) {
			commands.add(createLargeBackstageButton(specification), constraints);
			constraints.gridx++;
			if (constraints.gridx == 2) {
				constraints.gridx = 0;
				constraints.gridy++;
			}
		}
		constraints.gridx = 2;
		constraints.gridy = 0;
		constraints.gridheight = Math.max(1, (page.commands().size() + 1) / 2);
		constraints.weightx = 1;
		constraints.fill = java.awt.GridBagConstraints.HORIZONTAL;
		commands.add(Box.createHorizontalGlue(), constraints);
		constraints.gridx = 0;
		constraints.gridy = Math.max(1, (page.commands().size() + 1) / 2);
		constraints.gridheight = 1;
		constraints.gridwidth = 2;
		constraints.weighty = 1;
		constraints.fill = java.awt.GridBagConstraints.VERTICAL;
		commands.add(Box.createVerticalGlue(), constraints);
		content.add(commands, BorderLayout.CENTER);
		return content;
	}

	/** Builds the Office-style Open page: location actions left, recent files right. */
	private JComponent createBackstageOpenPage(BackstagePage page) {
		AbstractAction focusRecentList = new AbstractAction(localized("FileBackstage.open.recentItems")) {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				if (!(event.getSource() instanceof Component source)) return;
				for (Container parent = source.getParent(); parent != null; parent = parent.getParent()) {
					if (parent instanceof BackstageOpenPage openPage && openPage.getRecentList() != null) {
						openPage.getRecentList().requestFocusInWindow();
						return;
					}
				}
			}
		};
		AbstractButton recentItems = backstageRecentItemsButton(page, focusRecentList);
		AbstractButton browse = backstageCommandButton(page, "RibbonOpenProject", "FileBackstage.open.browse");
		BackstageOpenPage openPage = new BackstageOpenPage(new RecentProjectStore().entries(), recentItems, browse,
				this::openRecentFromBackstage, this::localized);
		return openPage;
	}

	/** The Open page's Recent Projects location focuses its list instead of launching Welcome. */
	private AbstractButton backstageRecentItemsButton(BackstagePage page, AbstractAction localAction) {
		SwingRibbonModel.RibbonButton specification = page.commands().stream()
				.filter(command -> "RibbonRecentProjects".equals(command.getId())).findFirst()
				.orElseThrow(() -> new IllegalStateException("Open page is missing command: RibbonRecentProjects"));
		AbstractButton button = createButton(specification, true, localAction);
		button.setName("officeBackstageCommand-RibbonRecentProjects");
		button.setText(localized("FileBackstage.open.recentItems"));
		button.getAccessibleContext().setAccessibleName(button.getText());
		commandSource.registerCommandControl("RibbonRecentProjects", button);
		return button;
	}

	/**
	 * Builds the Home page: the existing New project command above the same
	 * recent-files component the Open page uses. Home deliberately has no online
	 * templates or recommendations.
	 */
	private JComponent createBackstageHomePage(BackstagePage page) {
		AbstractButton newProject = backstageFileCommandButton("RibbonNewProject", "FileBackstage.home.newProject");
		return new BackstageHomePage(newProject, new RecentProjectStore().entries(),
				this::openRecentFromBackstage, this::localized);
	}

	/**
	 * Builds the sign-in-free Account page: product facts, the existing update and
	 * About actions and the application's theme switch. No account or cloud
	 * service control is created.
	 */
	private JComponent createBackstageAccountPage(BackstagePage page) {
		String version = VersionUtils.getVersion();
		BackstageAccountPage.ProductInfo product = new BackstageAccountPage.ProductInfo(
				Messages.getContextString("Text.ShortTitle"),
				version == null || version.isBlank() ? localized("FileBackstage.account.unknownVersion") : version,
				localized("FileBackstage.account.licenseValue"));
		Runnable checkForUpdates = () -> UpdateChecker.checkNow();
		Runnable about = () -> closeBackstageAndDispatch("RibbonAboutMicroProject");
		return new BackstageAccountPage(product, FlatUiSupport.isDarkTheme(), checkForUpdates, about,
				ThemeManager::applyTheme, this::localized);
	}

	/** Creates a fresh Backstage-safe control for an existing File-tab command. */
	private AbstractButton backstageFileCommandButton(String commandId, String textKey) {
		AbstractButton button = createLargeBackstageButton(fileCommand(commandId));
		button.setName("officeBackstageCommand-" + commandId);
		button.setText(localized(textKey));
		return button;
	}

	private SwingRibbonModel.RibbonButton fileCommand(String commandId) {
		return fileTab().getBands().stream().flatMap(band -> band.getButtons().stream())
				.filter(command -> commandId.equals(command.getId())).findFirst()
				.orElseThrow(() -> new IllegalStateException("File tab is missing command: " + commandId));
	}

	private SwingRibbonModel.RibbonTab fileTab() {
		return model.getTabs().stream().filter(tab -> isBackstageTab(tab.getId())).findFirst()
				.orElseThrow(() -> new IllegalStateException("The ribbon model has no File/Backstage tab"));
	}

	private void closeBackstageAndDispatch(String commandId) {
		String restoreTab = closeBackstage(false);
		SwingUtilities.invokeLater(() -> {
			try {
				commandSource.dispatch(new RibbonCommandInvocation(commandId,
						RibbonCommandInvocation.Origin.INPUT_CONTROL, this, null));
			} finally {
				requestTabFocusAfterBackstage(restoreTab);
			}
		});
	}

	/** Builds the Office-style Save As page from existing Save As commands and recent folders. */
	private JComponent createBackstageSaveAsPage(BackstagePage page) {
		Map<String, AbstractButton> commands = backstageCommands(page);
		AbstractButton mpo = backstageCommand(commands, "RibbonSaveMpoAs", "Save As page");
		AbstractButton other = backstageCommand(commands, "RibbonSaveProjectAs", "Save As page");
		Project project = currentBackstageProject();
		String fileName = project == null ? null : project.getFileName();
		String currentFolder = null;
		if (fileName != null && !fileName.isBlank()) {
			try {
				Path parent = Path.of(fileName).toAbsolutePath().getParent();
				if (parent != null) currentFolder = parent.toString();
			} catch (RuntimeException ignored) {
				// An unparseable location is treated like an unsaved project.
			}
		}
		List<Path> recentFolders = new RecentProjectStore().entries().stream()
				.map(entry -> entry.path().getParent()).filter(Objects::nonNull).distinct().toList();
		return new BackstageSaveAsPage(currentFolder, recentFolders, mpo, other,
				this::openSaveAsFromBackstage, this::localized);
	}

	/** Builds the Office-style Export page from the commands currently assigned to it. */
	private JComponent createBackstageExportPage(BackstagePage page) {
		Map<String, AbstractButton> commands = backstageCommands(page);
		AbstractButton pdf = backstageCommand(commands, "RibbonPDF", "Export page");
		AbstractButton export = backstageCommand(commands, "RibbonExportProject", "Export page");
		AbstractButton imported = backstageCommand(commands, "RibbonImportProject", "Export page");
		pdf.setText(localized("FileBackstage.export.pdfAction"));
		export.setText(localized("FileBackstage.export.exportAction"));
		imported.setText(localized("FileBackstage.export.importAction"));
		return new BackstageExportPage(pdf, export, imported, this::localized);
	}

	/** Creates one canonical, Backstage-safe control per command assigned to a page. */
	private Map<String, AbstractButton> backstageCommands(BackstagePage page) {
		Map<String, AbstractButton> commands = new LinkedHashMap<>();
		for (SwingRibbonModel.RibbonButton specification : page.commands()) {
			AbstractButton button = createButton(specification, true);
			button.setName("officeBackstageCommand-" + specification.getId());
			button.setHorizontalAlignment(SwingConstants.LEFT);
			button.setOpaque(true);
			button.setContentAreaFilled(true);
			button.setBorder(new com.formdev.flatlaf.ui.FlatLineBorder(
					new Insets(8, 12, 8, 12), theme.surfaceBorderColor(), 1f, 8));
			button.setPreferredSize(new Dimension(280, 38));
			closeBackstageBeforeCommand(button);
			commands.put(specification.getId(), button);
		}
		return commands;
	}

	private static AbstractButton backstageCommand(Map<String, AbstractButton> commands, String id, String page) {
		AbstractButton button = commands.get(id);
		if (button == null) throw new IllegalStateException(page + " is missing command " + id);
		return button;
	}

	/** Opens the existing Save As command, starting in the chosen folder when one was picked. */
	private void openSaveAsFromBackstage(Path folder) {
		String restoreTab = closeBackstage(false);
		SwingUtilities.invokeLater(() -> {
			try {
				commandSource.dispatch(new RibbonCommandInvocation("RibbonSaveProjectAs",
						RibbonCommandInvocation.Origin.INPUT_CONTROL, this,
						folder == null ? null : folder.toString()));
			} finally {
				requestTabFocusAfterBackstage(restoreTab);
			}
		});
	}

	/**
	 * Builds the Office-style Print page. The caller supplies every value and action;
	 * neither opening the page nor changing a setting creates a print job or mutates
	 * project data. The preview reuses the existing {@link GraphPageable} rendering.
	 *
	 * <p>The page is assembled before the print document exists: reading the printer list can
	 * block for a long time when a network printer answers slowly, so that lookup runs off the
	 * event thread and the document is created once the list arrives. Until then the page shows
	 * its loading text and a preview placeholder; the placeholder is replaced when it is ready.</p>
	 */
	private JComponent createBackstagePrintPage(BackstagePage page) {
		DocumentFrame frame = GraphicManager.getDocumentFrameInstance();
		String portrait = localized("FileBackstage.print.portrait");
		String landscape = localized("FileBackstage.print.landscape");
		List<String> paperSizes = List.of(localized("FileBackstage.print.paperA4"),
				localized("FileBackstage.print.paperLetter"), localized("FileBackstage.print.paperLegal"));
		BackstagePrintPage.Settings settings = new BackstagePrintPage.Settings(1, List.of(), "",
				List.of(localized("FileBackstage.print.all"), localized("FileBackstage.print.currentPage"),
						localized("FileBackstage.print.selection")),
				localized("FileBackstage.print.all"),
				List.of(portrait, landscape), portrait, paperSizes, paperSizes.getFirst());

		Map<String, AbstractButton> commands = new LinkedHashMap<>();
		for (SwingRibbonModel.RibbonButton specification : page.commands())
			commands.put(specification.getId(), createButton(specification, true));
		AbstractButton printButton = commands.get("RibbonPrint");
		if (printButton == null) throw new IllegalStateException("Print page is missing RibbonPrint command");
		printButton.setName("officeBackstageCommand-RibbonPrint");
		printButton.setText(localized("FileBackstage.print.print"));
		printButton.setPreferredSize(new Dimension(300, 34));
		printButton.setHorizontalAlignment(SwingConstants.LEFT);
		closeBackstageBeforeCommand(printButton);

		AbstractButton previewButton = commands.get("RibbonPrintPreview");
		if (previewButton == null) throw new IllegalStateException("Print page is missing RibbonPrintPreview command");
		previewButton.setName("officeBackstageCommand-RibbonPrintPreview");
		// Print Preview opens a separate, non-modal window, so it does not need
		// closeBackstageBeforeCommand. Keeping the Print page open behind it means
		// closing the preview returns to the same page and settings.

		GraphPageable[] document = new GraphPageable[1];
		BackstagePrintPage[] pageRef = new BackstagePrintPage[1];
		// Without a document the preview never arrives, so it shows the unavailable text right away.
		JComponent preview = createBackstagePrintPreview(null, previewButton, frame == null
				? "FileBackstage.print.previewUnavailable" : "FileBackstage.print.preparingPreview");
		BackstagePrintPage.Actions actions = new BackstagePrintPage.Actions() {
			@Override public void openPageSetup() {
				GraphPageable current = document[0];
				if (current == null) return;
				try {
					GraphicManager manager = GraphicManager.getInstance();
					java.awt.Frame owner = manager == null ? null : manager.getFrame();
					PageSetupDialog dialog = PageSetupDialog.getInstance(owner, PageSetup.getInstance(current));
					dialog.addComponentListener(new java.awt.event.ComponentAdapter() {
						@Override public void componentHidden(java.awt.event.ComponentEvent event) {
							settingsChanged();
						}
					});
					dialog.pack();
					dialog.setVisible(true);
				} catch (RuntimeException ignored) {
					// A preview-only settings failure must not surface as an error dialog.
				}
			}
			@Override public void settingsChanged() {
				if (document[0] != null) {
					try { document[0].update(); } catch (RuntimeException ignored) { }
				}
				// Refresh the preview that is installed now, not the placeholder it replaced.
				BackstagePrintPage current = pageRef[0];
				JComponent shown = current == null ? preview : current.getPreviewComponent();
				Object canvas = shown.getClientProperty("officeBackstagePrintPreviewCanvas");
				if (canvas instanceof BackstagePrintPreviewPanel panel) panel.refreshDocument();
				shown.revalidate();
				shown.repaint();
			}
		};
		BackstagePrintPage printPage = new BackstagePrintPage(settings, printButton, preview, actions,
				key -> localized("FileBackstage.print." + key));
		pageRef[0] = printPage;
		if (frame == null) {
			// Without an active document there are no print settings to evaluate.
			// Keep the canonical command enabled so it stays physically routable;
			// the existing print command itself is a no-op without a document.
			printButton.setEnabled(true);
			return printPage;
		}
		printPage.showPrintersLoading();
		new SwingWorker<PrinterLookup, Void>() {
			@Override protected PrinterLookup doInBackground() {
				// Off the event thread: a slow network printer must not freeze the ribbon.
				return new PrinterLookup(PrintDocument.lookupRealPrintServices(),
						PrintDocument.lookupDefaultRealPrintService());
			}
			@Override protected void done() {
				PrinterLookup lookup;
				try {
					lookup = get();
				} catch (Exception interrupted) {
					lookup = new PrinterLookup(new PrintService[0], null);
				}
				document[0] = installBackstagePrintDocument(printPage, frame, previewButton, lookup,
						portrait, landscape);
				// Enabled only after the assignment: openPageSetup() does nothing without a document.
				printPage.getPageSetupLink().setEnabled(document[0] != null);
			}
		}.execute();
		return printPage;
	}

	/** Printers read off the event thread, before the print document is built. */
	private record PrinterLookup(PrintService[] services, PrintService defaultService) { }

	/** Builds the document from the resolved printers, fills the waiting page, and returns it. */
	private GraphPageable installBackstagePrintDocument(BackstagePrintPage printPage, DocumentFrame frame,
			AbstractButton previewButton, PrinterLookup lookup, String portrait, String landscape) {
		GraphPageable document = createBackstagePrintDocument(frame, lookup);
		List<String> printers = new ArrayList<>();
		String activePrinter = "";
		if (document != null) {
			for (PrintService service : document.getPrintServices()) {
				if (!(service instanceof PDFPrintService)) printers.add(service.getName());
			}
			PrintService selected = document.getPrintService();
			if (selected != null && !(selected instanceof PDFPrintService)) activePrinter = selected.getName();
			java.awt.print.PageFormat format = document.getPageFormat();
			printPage.setOrientation(format != null && format.getOrientation() == java.awt.print.PageFormat.LANDSCAPE
					? landscape : portrait);
		}
		printPage.setPrinters(printers, activePrinter);
		printPage.setPreviewComponent(createBackstagePrintPreview(document, previewButton,
				"FileBackstage.print.previewUnavailable"));
		if (document == null) {
			// Without a document there are no print settings to evaluate; keep the command enabled so
			// it stays physically routable (the print command itself is a no-op).
			printPage.getPrintButton().setEnabled(true);
		}
		printPage.revalidate();
		printPage.repaint();
		return document;
	}

	/** Creates a preview-only pageable without a print job; null when no document is available. */
	private static GraphPageable createBackstagePrintDocument(DocumentFrame frame, PrinterLookup lookup) {
		if (frame == null) return null;
		try {
			return PrintDocumentFactory.getInstance().createDocument(frame, false, false,
					lookup.services(), lookup.defaultService());
		} catch (RuntimeException ignored) {
			return null; // show an empty preview instead of an error dialog
		}
	}

	/** Wraps the existing GraphPageable page renderer with Backstage page/zoom controls. */
	private JComponent createBackstagePrintPreview(GraphPageable document, AbstractButton previewButton,
			String placeholderKey) {
		JPanel root = new JPanel(new BorderLayout());
		root.setName("officeBackstagePrintPreview");
		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
		JButton previous = new JButton("<");
		JButton next = new JButton(">");
		JLabel pageLabel = new JLabel();
		JComboBox<String> zoom = new JComboBox<>(new String[] { "50%", "75%", "100%", "125%", "150%" });
		zoom.setSelectedItem("75%");
		previous.setName("officeBackstagePrintPreviousPage");
		next.setName("officeBackstagePrintNextPage");
		pageLabel.setName("officeBackstagePrintPageNumber");
		zoom.setName("officeBackstagePrintZoom");
		BackstagePrintPreviewPanel panel = document == null ? null : new BackstagePrintPreviewPanel(document, pageLabel);
		root.putClientProperty("officeBackstagePrintPreviewCanvas", panel);
		previous.addActionListener(event -> { if (panel != null) panel.previousPage(); });
		next.addActionListener(event -> { if (panel != null) panel.nextPage(); });
		zoom.addActionListener(event -> {
			if (panel == null) return;
			String value = String.valueOf(zoom.getSelectedItem());
			try { panel.setZoom(Integer.parseInt(value.replace("%", "")) / 100.0); }
			catch (NumberFormatException ignored) { }
		});
		controls.add(previous);
		controls.add(next);
		controls.add(pageLabel);
		controls.add(zoom);
		controls.add(previewButton);
		root.add(controls, BorderLayout.NORTH);
		root.add(panel == null
				? new JLabel(localized(placeholderKey))
				: new JScrollPane(panel), BorderLayout.CENTER);
		return root;
	}

	/** Renders the current GraphPageable page through the existing print pipeline. */
	private static final class BackstagePrintPreviewPanel extends JPanel {
		private static final long serialVersionUID = 1L;
		private final GraphPageable document;
		private final JLabel pageLabel;
		private int pageIndex;
		private double zoom = 0.75;

		BackstagePrintPreviewPanel(GraphPageable document, JLabel pageLabel) {
			this.document = document;
			this.pageLabel = pageLabel;
			setName("officeBackstagePrintPreviewCanvas");
			setPreferredSize(new Dimension(560, 720));
			updatePageLabel();
		}
		void previousPage() {
			if (pageIndex > 0) { pageIndex--; updatePageLabel(); repaint(); }
		}
		void nextPage() {
			if (pageIndex < Math.max(0, document.getNumberOfPages() - 1)) {
				pageIndex++; updatePageLabel(); repaint();
			}
		}
		void setZoom(double value) { zoom = value; revalidate(); repaint(); }
		void refreshDocument() {
			pageIndex = Math.min(pageIndex, Math.max(0, document.getNumberOfPages() - 1));
			updatePageLabel();
			repaint();
		}
		private void updatePageLabel() {
			pageLabel.setText((pageIndex + 1) + " / " + Math.max(1, document.getNumberOfPages()));
		}
		@Override protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			Graphics2D g2 = (Graphics2D) graphics.create();
			try {
				g2.setColor(Color.WHITE);
				g2.fillRect(0, 0, getWidth(), getHeight());
				double pageWidth = document.getPageFormat().getWidth();
				double pageHeight = document.getPageFormat().getHeight();
				double scale = Math.min((getWidth() - 24) / pageWidth, (getHeight() - 24) / pageHeight) * zoom;
				g2.translate((getWidth() - pageWidth * scale) / 2, (getHeight() - pageHeight * scale) / 2);
				g2.scale(scale, scale);
				g2.setColor(Color.WHITE);
				g2.fillRect(0, 0, (int) pageWidth, (int) pageHeight);
				document.printWithDefault(g2, pageIndex);
			} catch (Exception ignored) {
				// A failed render leaves the empty page visible; no error dialog is shown.
			} finally {
				g2.dispose();
			}
		}
	}

	/** Shared large Backstage card button, used by the card grid and the Info page. */
	private AbstractButton createLargeBackstageButton(SwingRibbonModel.RibbonButton specification) {
		AbstractButton button = createButton(specification, true);
		button.setName("officeBackstageCommand-" + specification.getId());
		buttonStyler.styleActionButton(button, "large");
		button.setHorizontalTextPosition(SwingConstants.CENTER);
		button.setVerticalTextPosition(SwingConstants.BOTTOM);
		button.setFont(theme.buttonFont().deriveFont(14f));
		button.setOpaque(true);
		button.setContentAreaFilled(true);
		button.setBackground(theme.chromeBackground());
		button.setBorder(new com.formdev.flatlaf.ui.FlatLineBorder(
			new Insets(12, 12, 12, 12), theme.surfaceBorderColor(), 1f, 8));
		button.setPreferredSize(new Dimension(220, 132));
		button.setMinimumSize(new Dimension(220, 132));
		button.putClientProperty(FlatClientProperties.STYLE,
			"arc: 8; borderWidth: 1; borderColor: " + colorHex(theme.surfaceBorderColor())
				+ "; background: " + colorHex(theme.surfaceColor()) + "; hoverBackground: " + colorHex(theme.chromeBackground()));
		closeBackstageBeforeCommand(button);
		return button;
	}

	/** Builds the Office-style Info page: assigned commands left, read-only properties right. */
	private JComponent createBackstageInfoPage(BackstagePage page) {
		Project project = currentBackstageProject();
		String projectName = project == null || project.getName() == null || project.getName().isBlank()
				? localized("FileBackstage.info.untitled") : project.getName();
		String projectPath = project == null || project.getFileName() == null ? "" : project.getFileName();
		List<BackstageInfoPage.Command> commands = new ArrayList<>();
		for (SwingRibbonModel.RibbonButton specification : page.commands()) {
			commands.add(new BackstageInfoPage.Command(createLargeBackstageButton(specification),
					localized("FileBackstage.info.description." + specification.getId())));
		}
		return new BackstageInfoPage(projectName, projectPath, commands,
				currentBackstageProperties(project), this::openProjectInformationFromBackstage,
				key -> localized("FileBackstage.info." + key));
	}

	/** Reads the active document's fields without changing the model. */
	private static Project currentBackstageProject() {
		DocumentFrame frame = GraphicManager.getDocumentFrameInstance();
		return frame == null ? null : frame.getProject();
	}

	private List<BackstageInfoPage.Property> currentBackstageProperties(Project project) {
		String dash = localized("FileBackstage.info.dash");
		List<BackstageInfoPage.Property> values = new ArrayList<>();
		if (project == null) {
			for (String key : List.of("startDate", "finishDate", "baseline", "currentDate",
					"statusDate", "calendar", "author", "lastModified"))
				values.add(infoProperty(key, dash));
			return values;
		}
		values.add(infoProperty("startDate", infoDate(project.getStartDate(), dash)));
		values.add(infoProperty("finishDate", infoDate(project.getFinishDate(), dash)));
		long baselineStart = project.getBaselineStart(0);
		long baselineFinish = project.getBaselineFinish(0);
		String baseline = baselineStart == 0 && baselineFinish == 0 ? dash
				: infoDate(baselineStart, dash) + " – " + infoDate(baselineFinish, dash);
		values.add(infoProperty("baseline", baseline));
		values.add(infoProperty("currentDate", infoDate(project.getCurrentDate(), dash)));
		values.add(infoProperty("statusDate", infoDate(project.getStatusDate(), dash)));
		WorkCalendar calendar = project.getBaseCalendar();
		values.add(infoProperty("calendar", calendar == null || calendar.getName() == null
				|| calendar.getName().isBlank() ? dash : calendar.getName()));
		String author = project.getManager();
		values.add(infoProperty("author", author == null || author.isBlank() ? dash : author));
		java.util.Date modified = project.getLastModificationDate();
		boolean unsaved = project.getFileName() == null || project.getFileName().isBlank();
		values.add(infoProperty("lastModified", unsaved || modified == null ? dash
				: new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm").format(modified)));
		return values;
	}

	private BackstageInfoPage.Property infoProperty(String key, String value) {
		return new BackstageInfoPage.Property(localized("FileBackstage.info." + key), value);
	}

	private static String infoDate(long millis, String dash) {
		return millis == 0 ? dash : new java.text.SimpleDateFormat("yyyy/MM/dd").format(new java.util.Date(millis));
	}

	/** Runs the existing Project Information command from the Info page heading link. */
	private void openProjectInformationFromBackstage() {
		String restoreTab = closeBackstage(false);
		SwingUtilities.invokeLater(() -> {
			try {
				commandSource.dispatch(new RibbonCommandInvocation("RibbonBackstageProjectInformation",
						RibbonCommandInvocation.Origin.INPUT_CONTROL, this));
			} finally {
				requestTabFocusAfterBackstage(restoreTab);
			}
		});
	}

	/** Reuses an existing File command as a Backstage location action. */
	private AbstractButton backstageCommandButton(BackstagePage page, String commandId, String textKey) {
		SwingRibbonModel.RibbonButton specification = page.commands().stream()
				.filter(command -> commandId.equals(command.getId())).findFirst()
				.orElseThrow(() -> new IllegalStateException("Open page is missing command: " + commandId));
		AbstractButton button = createButton(specification, true);
		button.setName("officeBackstageCommand-" + commandId);
		button.setText(localized(textKey));
		closeBackstageBeforeCommand(button);
		return button;
	}

	/** Opens the chosen recent file through the existing Recent Projects command. */
	private void openRecentFromBackstage(RecentProjectStore.Entry entry) {
		String restoreTab = closeBackstage(false);
		SwingUtilities.invokeLater(() -> {
			try {
				java.awt.Window owner = SwingUtilities.getWindowAncestor(this);
				GraphicManager manager = owner instanceof com.microproject.ui.frame.MainRibbonFrame mainFrame
						? mainFrame.getGraphicManager() : GraphicManager.getInstance();
				if (manager == null) return;
				Path path = entry.availableOpenPath();
				if (path == null) {
					Alert.warn(entry.path().getFileName() + ": " + UsabilityStrings.text("welcome.missing"), this);
					return;
				}
				manager.openRecentProject(path.toString());
			} finally {
				requestTabFocusAfterBackstage(restoreTab);
			}
		});
	}

	private String localized(String key) {
		for (int index = bundles.length - 1; index >= 0; index--) {
			try { return bundles[index].getString(key); }
			catch (MissingResourceException ignored) { }
		}
		return key;
	}

	private static String colorHex(java.awt.Color color) {
		return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
	}

	private List<String> resolveList(String key) {
		String value = localized(key);
		if (value == null || value.isBlank() || value.equals(key)) return List.of();
		return java.util.Arrays.stream(value.trim().split("\\s+"))
			.filter(token -> !token.isBlank()).toList();
	}

	private record BackstagePage(String id, String labelKey, String immediateCommand,
		List<SwingRibbonModel.RibbonButton> commands) { }

	/** Navigation placement declared next to the page order, so changing a page id cannot silently drop it. */
	record BackstageLayout(String pinnedPage, String separatorAfterPage) {
		static BackstageLayout read(List<String> pageIds, String pinned, String separatorAfter) {
			String pinnedPage = trim(pinned);
			String separator = trim(separatorAfter);
			if (pinnedPage != null && !pageIds.contains(pinnedPage))
				throw new IllegalStateException("Backstage pinned page is not in FileBackstagePages: " + pinnedPage);
			if (separator != null && !pageIds.contains(separator))
				throw new IllegalStateException("Backstage separator page is not in FileBackstagePages: " + separator);
			if (pinnedPage != null && pinnedPage.equals(separator))
				throw new IllegalStateException("Backstage separator cannot follow the pinned page: " + separator);
			return new BackstageLayout(pinnedPage, separator);
		}

		private static String trim(String value) {
			if (value == null || value.isBlank()) return null;
			return value.trim();
		}
	}

	private void startAutoHideDismissal() {
		if (!isDisplayable() || SwingUtilities.getWindowAncestor(this) == null || autoHideDismissalRegistered) return;
		if (autoHideDismissalListener == null) {
			autoHideDismissalListener = event -> {
				if (!(event instanceof MouseEvent mouseEvent) || mouseEvent.getID() != MouseEvent.MOUSE_PRESSED) return;
				if (!(mouseEvent.getSource() instanceof Component target)) return;
				runOnEdt(() -> dismissOnAutoHideOutsideInteraction(target));
			};
			autoHideFocusListener = event -> {
				Component focusOwner = event.getNewValue() instanceof Component target ? target : null;
				if (focusOwner == null) {
					// Swing can briefly publish a null focus owner between two ribbon
					// controls. Defer until the focus transition settles so an internal
					// tab click does not dismiss the temporary reveal.
					SwingUtilities.invokeLater(() -> dismissOnAutoHideOutsideInteraction(
						java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()));
					return;
				}
				runOnEdt(() -> dismissOnAutoHideOutsideInteraction(focusOwner));
			};
		}
		Toolkit.getDefaultToolkit().addAWTEventListener(autoHideDismissalListener, AWTEvent.MOUSE_EVENT_MASK);
		java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
			.addPropertyChangeListener("focusOwner", autoHideFocusListener);
		autoHideDismissalRegistered = true;
	}

	private void dismissOnAutoHideOutsideInteraction(Component target) {
		if (!autoHideDismissalRegistered || displayMode != RibbonDisplayMode.AUTO_HIDE || !autoHideRevealed) return;
		if (target != null && isRibbonInteraction(target)) return;
		dismissAutoHiddenRibbon();
	}

	private static void runOnEdt(Runnable action) {
		if (SwingUtilities.isEventDispatchThread()) action.run();
		else SwingUtilities.invokeLater(action);
	}

	private void stopAutoHideReveal() {
		if (autoHideDismissalRegistered) {
			Toolkit.getDefaultToolkit().removeAWTEventListener(autoHideDismissalListener);
			java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.removePropertyChangeListener("focusOwner", autoHideFocusListener);
			autoHideDismissalRegistered = false;
		}
		autoHideRevealed = false;
	}

	private boolean isRibbonInteraction(Component target) {
		if (SwingUtilities.isDescendingFrom(target, this)) return true;
		JPopupMenu popup = (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, target);
		if (popup != null && popup.getInvoker() != null) {
			Component invoker = popup.getInvoker();
			if (SwingUtilities.isDescendingFrom(invoker, this) || isAutoHideRevealControl(invoker)) return true;
		}
		return isAutoHideRevealControl(target);
	}

	private static boolean isAutoHideRevealControl(Component component) {
		for (Component current = component; current != null; current = current.getParent()) {
			if (current instanceof JComponent swingComponent
				&& Boolean.TRUE.equals(swingComponent.getClientProperty(RibbonController.AUTO_HIDE_REVEAL_CONTROL_PROPERTY))) return true;
		}
		return false;
	}

	private void installTabAccessKeys() {
		JRootPane root = SwingUtilities.getRootPane(this);
		if (root == null || root == shortcutRoot) return;
		uninstallTabAccessKeys();
		shortcutRoot = root;
		InputMap inputMap = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		ActionMap actionMap = root.getActionMap();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			String accessKey = tab.getAccessKey();
			if (accessKey == null || accessKey.length() != 1) continue;
			KeyStroke keyStroke = KeyStroke.getKeyStroke(Character.toUpperCase(accessKey.charAt(0)), InputEvent.ALT_DOWN_MASK);
			String actionId = accessActionId(tab.getId());
			inputMap.put(keyStroke, actionId);
				actionMap.put(actionId, new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) {
					showTab(tab.getId());
				}
			});
		}
		KeyStroke revealKey = KeyStroke.getKeyStroke("alt pressed ALT");
		if (inputMap.get(revealKey) == null) {
			inputMap.put(revealKey, "microproject.ribbon.revealAutoHidden");
			actionMap.put("microproject.ribbon.revealAutoHidden", new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) { revealAutoHiddenRibbon(); }
			});
			ownsAutoHideRevealShortcut = true;
		}
	}

	private void uninstallTabAccessKeys() {
		if (shortcutRoot == null) return;
		InputMap inputMap = shortcutRoot.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		ActionMap actionMap = shortcutRoot.getActionMap();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			String accessKey = tab.getAccessKey();
			if (accessKey != null && accessKey.length() == 1)
				inputMap.remove(KeyStroke.getKeyStroke(Character.toUpperCase(accessKey.charAt(0)), InputEvent.ALT_DOWN_MASK));
			actionMap.remove(accessActionId(tab.getId()));
		}
		if (ownsAutoHideRevealShortcut) {
			inputMap.remove(KeyStroke.getKeyStroke("alt pressed ALT"));
			actionMap.remove("microproject.ribbon.revealAutoHidden");
			ownsAutoHideRevealShortcut = false;
		}
		shortcutRoot = null;
	}

	/** The Alt key sequence of this ribbon; exposed so tests can drive it without a window. */
	RibbonKeyTipSession keyTipSession() {
		return keyTipSession;
	}

	RibbonKeyTipInput keyTipInput() {
		return keyTipInput;
	}

	private void installKeyTips() {
		KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		manager.removeKeyEventDispatcher(keyTipDispatcher);
		manager.addKeyEventDispatcher(keyTipDispatcher);
		manager.removePropertyChangeListener("activeWindow", keyTipWindowListener);
		manager.addPropertyChangeListener("activeWindow", keyTipWindowListener);
		Toolkit.getDefaultToolkit().removeAWTEventListener(keyTipMouseListener);
		Toolkit.getDefaultToolkit().addAWTEventListener(keyTipMouseListener, AWTEvent.MOUSE_EVENT_MASK);
	}

	private void uninstallKeyTips() {
		keyTipSession.cancel();
		KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		manager.removeKeyEventDispatcher(keyTipDispatcher);
		manager.removePropertyChangeListener("activeWindow", keyTipWindowListener);
		Toolkit.getDefaultToolkit().removeAWTEventListener(keyTipMouseListener);
	}

	private boolean dispatchKeyTipEvent(KeyEvent event) {
		Window window = SwingUtilities.getWindowAncestor(this);
		if (window == null || !(event.getSource() instanceof Component source)) return false;
		Window sourceWindow = source instanceof Window own ? own : SwingUtilities.getWindowAncestor(source);
		if (sourceWindow != window) return false;
		if (keyTipInput.dispatch(event.getID(), event.getKeyCode(), event.getModifiersEx())) {
			event.consume();
			return true;
		}
		return false;
	}

	private void cancelKeyTipsOnMouse(AWTEvent event) {
		if (event.getID() == MouseEvent.MOUSE_PRESSED && keyTipSession.isActive()) {
			keyTipSession.cancel();
		}
	}

	/** The tab KeyTips are the tab access keys of the visible tabs. */
	private Map<String, RibbonKeyTipSession.Target> tabKeyTips() {
		Map<String, RibbonKeyTipSession.Target> tips = new LinkedHashMap<>();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			String accessKey = tab.getAccessKey();
			JToggleButton button = tabButtons.get(tab.getId());
			if (accessKey == null || accessKey.isBlank() || button == null || !isTabVisible(tab.getId())) continue;
			tips.putIfAbsent(accessKey.trim(), new RibbonKeyTipSession.Target(tab.getId(), button, () -> showTab(tab.getId())));
		}
		return tips;
	}

	/** The KeyTips of the controls the selected tab shows: the ones that are visible and enabled. */
	private Map<String, RibbonKeyTipSession.Target> controlKeyTips(String tabId) {
		Map<String, RibbonKeyTipSession.Target> tips = new LinkedHashMap<>();
		JPanel body = tabBodies.get(tabId);
		if (body == null || !tabId.equals(activeTabId)) return tips;
		List<AbstractButton> buttons = new ArrayList<>();
		collectButtons(body, buttons);
		for (AbstractButton button : buttons) {
			if (!(button.getClientProperty(RibbonControlPopups.KEY_TIP_PROPERTY) instanceof String tip)
				|| !button.isEnabled() || !isVisibleWithin(button, body)) continue;
			tips.putIfAbsent(tip, new RibbonKeyTipSession.Target(button.getName() == null ? tip : button.getName(),
				button, () -> button.doClick(0)));
		}
		// A group collapsed at a narrow width keeps its commands in the proxy's popup.  Keep
		// their KeyTips working so a command's key sequence does not depend on the window
		// width.  They have no badge, because the popup is closed while the KeyTips show.
		for (AbstractButton button : buttons) {
			if (!(button.getClientProperty(COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup)
				|| !button.isEnabled() || !isVisibleWithin(button, body)) continue;
			List<AbstractButton> collapsed = new ArrayList<>();
			collectButtons(popup, collapsed);
			for (AbstractButton command : collapsed) {
				if (!(command.getClientProperty(RibbonControlPopups.KEY_TIP_PROPERTY) instanceof String tip)
					|| !command.isEnabled()) continue;
				// A popup-only control is a menu in the group's popup: open the group, then the menu.
				Runnable activate = command instanceof javax.swing.JMenu menu
					? () -> {
						button.doClick(0);
						SwingUtilities.invokeLater(() -> menu.doClick(0));
					}
					: () -> command.doClick(0);
				tips.putIfAbsent(tip, new RibbonKeyTipSession.Target(command.getName() == null ? tip : command.getName(),
					null, activate));
			}
		}
		return tips;
	}

	private static boolean isVisibleWithin(Component component, Component root) {
		for (Component current = component; current != null; current = current.getParent()) {
			if (!current.isVisible()) return false;
			if (current == root) return true;
		}
		return false;
	}

	private void keyTipsChanged() {
		JRootPane root = SwingUtilities.getRootPane(this);
		if (root == null) return;
		JLayeredPane layers = root.getLayeredPane();
		if (!keyTipSession.isActive()) {
			if (keyTipOverlay.getParent() != null) {
				layers.remove(keyTipOverlay);
				layers.repaint();
			}
			return;
		}
		if (keyTipOverlay.getParent() != layers) {
			layers.add(keyTipOverlay, JLayeredPane.POPUP_LAYER);
		}
		keyTipOverlay.setBounds(0, 0, layers.getWidth(), layers.getHeight());
		keyTipOverlay.repaint();
	}

	private static String accessActionId(String tabId) { return "microproject.ribbon.select." + tabId; }

	@Override
	public void doLayout() {
		super.doLayout();
		updateTabOverflow();
		// Off-screen rendering and first layout do not necessarily dispatch a
		// component-resized event.  Re-evaluate here so the visible density never
		// depends on the component having been realized first.
		updateResponsiveMode();
	}

	private JComponent buildTabRow() {
		JPanel row = new JPanel(new GridBagLayout());
		row.setName("microProjectRibbonTabRow");
		row.setOpaque(true);
		row.setBackground(theme.chromeBackground());
		row.setPreferredSize(new Dimension(0, theme.tabHeight()));
		row.setBorder(BorderFactory.createEmptyBorder(
			0,
			theme.horizontalInset(),
			0,
			theme.horizontalInset()));

		JPanel tabs = buildTabsStrip();
		GridBagConstraints rowConstraints = new GridBagConstraints();
		rowConstraints.gridx = 0;
		rowConstraints.gridy = 0;
		rowConstraints.weightx = 0.0;
		rowConstraints.fill = GridBagConstraints.NONE;
		rowConstraints.anchor = GridBagConstraints.WEST;
		row.add(tabs, rowConstraints);
		GridBagConstraints glueConstraints = new GridBagConstraints();
		glueConstraints.gridx = 1;
		glueConstraints.gridy = 0;
		glueConstraints.weightx = 1.0;
		glueConstraints.fill = GridBagConstraints.HORIZONTAL;
		row.add(Box.createHorizontalGlue(), glueConstraints);
		// Keep the command registrations owned by the ribbon factory for legacy
		// action-map consumers, but do not render a second QAT here.  The visible
		// QAT is owned by OfficeChromePanel, matching the MSP/Office title-bar
		// convention and preventing two competing locations.
		registerQuickAccessActions();

		return row;
	}

	private void registerQuickAccessActions() {
		for (SwingRibbonModel.RibbonButton specification : model.getTaskBarControls()) {
			// Keep the registered proxy styled like a ribbon command so shared
			// action-state tests and enablement propagation see the same contract.
			AbstractButton proxy = createButton(specification, true);
			buttonStyler.styleActionButton(proxy, "small");
			taskBarProxies.add(proxy);
		}
	}

	private JPanel buildTabsStrip() {
		JPanel tabs = new JPanel(new GridBagLayout());
		tabStrip = tabs;
		tabs.setOpaque(false);

		GridBagConstraints tabConstraints = new GridBagConstraints();
		tabConstraints.gridx = 0;
		tabConstraints.gridy = 0;
		tabConstraints.anchor = GridBagConstraints.WEST;
		tabConstraints.insets = new Insets(0, 0, 0, 0);
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			tabs.add(createTabButton(tab), tabConstraints);
			tabConstraints.gridx++;
		}
		tabOverflowButton = createTabOverflowButton();
		tabs.add(tabOverflowButton, tabConstraints);
		tabConstraints.gridx++;

		tabs.add(createTabTrailingGlue(), createTrailingGlueConstraints(tabConstraints.gridx));
		return tabs;
	}

	private AbstractButton createTabOverflowButton() {
		JButton button = new JButton("…");
		button.setName("microProjectRibbonTabOverflow");
		button.putClientProperty(TAB_OVERFLOW_PROPERTY, Boolean.TRUE);
		button.setFont(theme.tabFont());
		button.setToolTipText(UsabilityStrings.text("chrome.ribbonMoreTabs"));
		button.getAccessibleContext().setAccessibleName(UsabilityStrings.text("chrome.ribbonMoreTabs"));
		button.getAccessibleContext().setAccessibleDescription(UsabilityStrings.text("chrome.ribbonMoreTabsDescription"));
		theme.styleTabButton(button);
		button.setFont(theme.tabFont());
		button.setFocusable(true);
		button.setFocusPainted(true);
		button.addActionListener(event -> showTabOverflow(button));
		// Keep the control attached until the first allocated-width layout pass.
		// This also preserves the ribbon's construction-time component contract.
		button.setVisible(true);
		return button;
	}

	private void updateTabOverflow() {
		if (updatingTabOverflow || tabStrip == null || tabOverflowButton == null || getWidth() <= 0) return;
		updatingTabOverflow = true;
		try {
			boolean changed = false;
			List<SwingRibbonModel.RibbonTab> visibleTabs = model.getTabs().stream()
				.filter(tab -> !tab.isContextual() || visibleContextualTabs.contains(tab.getId()))
				.toList();
			int availableWidth = Math.max(0, getWidth() - theme.horizontalInset() * 2);
			int fullWidth = visibleTabs.stream()
				.mapToInt(tab -> tabButtons.get(tab.getId()).getPreferredSize().width).sum();
			boolean overflowNeeded = fullWidth > availableWidth;
			java.util.Set<String> shownIds = new LinkedHashSet<>();
			if (!overflowNeeded) {
				visibleTabs.forEach(tab -> shownIds.add(tab.getId()));
			} else {
				if (!tabOverflowButton.isVisible()) {
					tabOverflowButton.setVisible(true);
					changed = true;
				}
				int remainingWidth = Math.max(0, availableWidth - tabOverflowButton.getPreferredSize().width);
				SwingRibbonModel.RibbonTab fileTab = visibleTabs.stream()
					.filter(tab -> "FileRibbonTask".equals(tab.getId())).findFirst().orElse(null);
				SwingRibbonModel.RibbonTab activeTab = visibleTabs.stream()
					.filter(tab -> Objects.equals(activeTabId, tab.getId())).findFirst().orElse(null);
				for (SwingRibbonModel.RibbonTab pinned : new SwingRibbonModel.RibbonTab[] { fileTab, activeTab }) {
					if (pinned != null && shownIds.add(pinned.getId())) {
						remainingWidth -= tabButtons.get(pinned.getId()).getPreferredSize().width;
					}
				}
				for (SwingRibbonModel.RibbonTab tab : visibleTabs) {
					if (shownIds.contains(tab.getId())) continue;
					int width = tabButtons.get(tab.getId()).getPreferredSize().width;
					if (width <= remainingWidth) {
						shownIds.add(tab.getId());
						remainingWidth -= width;
					}
				}
			}
			if (!overflowNeeded && tabOverflowButton.isVisible()) {
				tabOverflowButton.setVisible(false);
				changed = true;
			}
			for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
				JToggleButton button = tabButtons.get(tab.getId());
				boolean visible = (!tab.isContextual() || visibleContextualTabs.contains(tab.getId()))
					&& shownIds.contains(tab.getId());
				if (button.isVisible() != visible) {
					button.setVisible(visible);
					changed = true;
				}
			}
			if (changed) {
				tabStrip.revalidate();
				tabStrip.repaint();
			}
		} finally {
			updatingTabOverflow = false;
		}
	}

	private void showTabOverflow(AbstractButton anchor) {
		JPopupMenu popup = new JPopupMenu();
		ButtonGroup hiddenTabs = new ButtonGroup();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			JToggleButton tabButton = tabButtons.get(tab.getId());
			if (isTabVisible(tab.getId()) && !tabButton.isVisible()) {
				JRadioButtonMenuItem item = new JRadioButtonMenuItem(tabTitle(tab), Objects.equals(activeTabId, tab.getId()));
				item.putClientProperty(TAB_ID_PROPERTY, tab.getId());
				item.addActionListener(event -> showTab(tab.getId()));
				hiddenTabs.add(item);
				popup.add(item);
			}
		}
		if (popup.getComponentCount() == 0) return;
		anchor.putClientProperty(TAB_OVERFLOW_POPUP_PROPERTY, popup);
		Dimension popupSize = popup.getPreferredSize();
		Point anchorInRibbon = SwingUtilities.convertPoint(anchor, 0, 0, this);
		int popupRight = Math.min(getWidth(), anchorInRibbon.x + anchor.getWidth());
		int popupLeft = Math.max(0, popupRight - popupSize.width);
		int popupX = popupLeft - anchorInRibbon.x;
		popup.show(anchor, popupX, anchor.getHeight());
	}

	private Component createTabTrailingGlue() {
		return Box.createHorizontalGlue();
	}

	private GridBagConstraints createTrailingGlueConstraints(int gridX) {
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = gridX;
		constraints.gridy = 0;
		constraints.weightx = 1.0;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		return constraints;
	}

	private AbstractButton createTabButton(SwingRibbonModel.RibbonTab tab) {
		JToggleButton button = new JToggleButton(tabTitle(tab));
		button.setName("microProjectRibbonTab-" + tab.getId());
		button.putClientProperty(TAB_ID_PROPERTY, tab.getId());
		button.putClientProperty("JComponent.titleBarCaption", Boolean.FALSE);
		tabButtons.put(tab.getId(), button);
		tabGroup.add(button);
		theme.styleTabButton(button);
		button.setFocusable(true);
		button.setFocusPainted(true);
		button.setHorizontalAlignment(SwingConstants.LEFT);
		button.getModel().addChangeListener(event -> updateTabButtonAppearance(button, button.isSelected()));
		button.addActionListener(e -> {
			if (isBackstageTab(tab.getId())) openBackstage();
			else showTab(tab.getId());
		});
		button.addMouseListener(new java.awt.event.MouseAdapter() {
			private final PopupTriggerController popupTriggers = new PopupTriggerController();
			@Override public void mousePressed(java.awt.event.MouseEvent event) {
				if (popupTriggers.mousePressed(event)) showDisplayModePopup(event);
			}
			@Override public void mouseReleased(java.awt.event.MouseEvent event) {
				if (popupTriggers.mouseReleased(event) == PopupTriggerController.ReleaseOutcome.SHOW) {
					showDisplayModePopup(event);
				}
			}
			@Override public void mouseClicked(java.awt.event.MouseEvent event) {
				if (event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event)) {
					toggleRibbonCollapseMode();
				}
			}
		});
		button.setVisible(!tab.isContextual() || visibleContextualTabs.contains(tab.getId()));
		if (tabBodies.isEmpty()) {
			button.setSelected(true);
		}
		updateTabButtonAppearance(button, button.isSelected());
		return button;
	}

	private void updateTabButtonAppearance(AbstractButton button, boolean selected) {
		button.setBackground(theme.chromeBackground());
		button.setForeground(selected ? theme.tabSelectedForeground() : theme.tabUnselectedForeground());
		button.setFont(theme.tabFont());
		button.setHorizontalAlignment(SwingConstants.LEFT);
	}

	private void showTab(String tabId) {
		if (isBackstageTab(tabId)) {
			openBackstage();
			return;
		}
		if (!isTabVisible(tabId)) return;
		activeTabId = tabId;
		JPanel tabBody = tabBodies.get(tabId);
		if (tabBody == null || needsWidthAwareRebuild(tabId)) {
			if (tabBody != null) {
				unregisterButtons(tabBody, commandSource);
			}
			tabBody = createTabBody(tabId);
			tabBodies.put(tabId, tabBody);
		}
		JToggleButton tabButton = tabButtons.get(tabId);
		if (tabButton != null && !tabButton.isSelected()) {
			tabButton.setSelected(true);
		}
		cards.removeAll();
		cards.add(tabBody, BorderLayout.CENTER);
		cards.revalidate();
		cards.repaint();
		updatePreferredHeight();
		updateTabOverflow();
	}

	private static boolean isBackstageTab(String tabId) {
		return "FileRibbonTask".equals(tabId);
	}

	private boolean isTabVisible(String tabId) {
		return model.getTabs().stream()
			.filter(tab -> tab.getId().equals(tabId))
			.findFirst()
			.map(tab -> !tab.isContextual() || visibleContextualTabs.contains(tabId))
			.orElse(false);
	}

	private String tabTitle(SwingRibbonModel.RibbonTab tab) {
		return contextualTabTitles.getOrDefault(tab.getId(), tab.getTitle());
	}

	private java.util.Optional<String> firstVisibleTabId() {
		return model.getTabs().stream().map(SwingRibbonModel.RibbonTab::getId)
			.filter(this::isTabVisible).filter(id -> !isBackstageTab(id)).findFirst();
	}

	private void updateResponsiveMode() {
		if (rebuildingDensity || released) {
			return;
		}
		RibbonDensity nextDensity = RibbonDensity.forWidth(getWidth());
		if (activeTabId == null) {
			return;
		}
		if (nextDensity == density) {
			if (needsWidthAwareRebuild(activeTabId)) {
				showTab(activeTabId);
			}
			return;
		}
		density = nextDensity;
		rebuildTabBodies();
	}

	private void unregisterButtons(Iterable<? extends Component> bodies) {
		List<AbstractButton> buttons = new ArrayList<>();
		for (Component body : bodies) {
			collectButtons(body, buttons);
		}
		commandSource.unregisterButtons(buttons);
	}

	private void unregisterButtons(Component component, RibbonCommandSource source) {
		List<AbstractButton> buttons = new ArrayList<>();
		collectButtons(component, buttons);
		source.unregisterButtons(buttons);
	}

	private void collectButtons(Component component, List<AbstractButton> buttons) {
		if (component instanceof AbstractButton button) {
			buttons.add(button);
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				collectButtons(child, buttons);
			}
		}
	}

	private JPanel buildTabBody(String tabId) {
		SwingRibbonModel.RibbonTab tab = model.getTabs().stream()
			.filter(candidate -> candidate.getId().equals(tabId))
			.findFirst()
			.orElseThrow();

		JPanel shell = new JPanel(new BorderLayout());
		shell.setOpaque(true);
		shell.setName("microProjectRibbonTabBody");
		shell.setBackground(theme.surfaceColor());
		// Use FlatLaf's rounded panel painter for the white Office ribbon surface.
		// Its gray chrome remains visible around the corners; commands stay in the
		// same single surface instead of acquiring individual card backgrounds.
		shell.putClientProperty(FlatClientProperties.STYLE, "arc: 18");
		// Keep the command surface visually compact.  The former asymmetric shell
		// padding made the ribbon look tall even when every band contained only
		// inline commands.
		shell.setBorder(BorderFactory.createEmptyBorder(1, BAND_ROW_HORIZONTAL_INSET, 2, BAND_ROW_HORIZONTAL_INSET));
		JPanel surfaceInset = new JPanel(new BorderLayout());
		surfaceInset.setOpaque(false);
		surfaceInset.setBorder(BorderFactory.createEmptyBorder(
			SURFACE_TOP_INSET,
			SURFACE_HORIZONTAL_INSET,
			SURFACE_BOTTOM_INSET,
			SURFACE_HORIZONTAL_INSET));

		JPanel bandRow = new OfficeRibbonSurfacePanel();
		bandRow.setLayout(new GridBagLayout());
		bandRow.setBackground(theme.surfaceColor());
		// The rounded shell supplies the row's horizontal gutter. A second inset
		// here repeated the same 8px on both sides, while the width calculation
		// accounted for only one layer. Keep the row flush inside its shell.
		bandRow.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
		int availableBandWidth = getWidth() > 0
			? Math.max(0, getWidth() - 2 * SURFACE_HORIZONTAL_INSET - 2 * BAND_ROW_HORIZONTAL_INSET)
			: 0;

		int tallestContent = 0;
		int tallestBand = 0;
		GridBagConstraints bandConstraints = new GridBagConstraints();
		bandConstraints.gridx = 0;
		bandConstraints.gridy = 0;
		bandConstraints.anchor = GridBagConstraints.NORTHWEST;
		// A ribbon is a left-to-right sequence of groups.  Do not give each group
		// elastic width: that was the source of the centred single-launcher cheat.
		// Height, however, belongs to the whole command surface: every band must
		// stretch to the common row height so its caption (BorderLayout.SOUTH)
		// lands on the same baseline in every tab, including after a responsive
		// rebuild that made this tab's bands shorter than another tab's.
		bandConstraints.fill = GridBagConstraints.VERTICAL;
		bandConstraints.weightx = 0.0;
		bandConstraints.weighty = 1.0;
		bandConstraints.insets = new Insets(0, 0, 0, BAND_GAP);
		List<RibbonDensity> presentations = uniformPresentation(tab.getBands().size(), RibbonDensity.FULL);
		List<RibbonBandPanel> bandPanels = addBands(bandRow, bandConstraints, tab.getBands(), presentations);
		for (RibbonDensity candidate : List.of(RibbonDensity.COMPACT)) {
			if (availableBandWidth <= 0 || fitsInWidth(bandPanels, availableBandWidth, bandRow)) break;
			presentations = uniformPresentation(tab.getBands().size(), candidate);
			bandPanels = rebuildBands(bandRow, bandConstraints, tab.getBands(), presentations, bandPanels);
		}
		// Office collapses only as many command groups as necessary.  Replacing
		// every group with a proxy wasted the available ribbon width and could leave
		// a single lonely button visible.  Preserve the left-hand groups and replace
		// trailing groups one at a time until the row fits.  A group that declares a
		// keep rank is kept on purpose, so before the first of them collapses, the
		// remaining groups shed their secondary commands; otherwise a wide kept group
		// would push another kept group's primary command off the ribbon.
		boolean secondaryCommandsReduced = false;
		for (int index : collapseOrder(tab.getBands())) {
			if (availableBandWidth <= 0 || fitsInWidth(bandPanels, availableBandWidth, bandRow)) break;
			if (!secondaryCommandsReduced && tab.getBands().get(index).getKeepRank() > 0) {
				secondaryCommandsReduced = true;
				bandPanels = reduceSecondaryCommands(bandRow, bandConstraints, tab.getBands(), presentations,
					bandPanels, availableBandWidth);
				if (fitsInWidth(bandPanels, availableBandWidth, bandRow)) break;
			}
			presentations.set(index, RibbonDensity.COLLAPSED);
			bandPanels = rebuildBands(bandRow, bandConstraints, tab.getBands(), presentations, bandPanels);
		}
		bandPanels = reduceSecondaryCommands(bandRow, bandConstraints, tab.getBands(), presentations,
			bandPanels, availableBandWidth);
		// At an extremely narrow width no direct group can remain usable.  Collapse
		// the left-most group only as the final fallback; RibbonBandViewport keeps
		// the resulting group menus reachable from the visible left edge.
		if (!tab.getBands().isEmpty() && availableBandWidth > 0 && !fitsInWidth(bandPanels, availableBandWidth, bandRow)) {
			presentations.set(0, RibbonDensity.COLLAPSED);
			bandPanels = rebuildBands(bandRow, bandConstraints, tab.getBands(), presentations, bandPanels);
		}
		for (RibbonBandPanel bandPanel : bandPanels) {
			tallestContent = Math.max(tallestContent, bandPanel.getContentPreferredHeight());
			tallestBand = Math.max(tallestBand, bandPanel.getPreferredSize().height);
		}
		for (RibbonBandPanel bandPanel : bandPanels) {
			bandPanel.applyContentHeight(tallestContent);
			tallestBand = Math.max(tallestBand, bandPanel.getPreferredSize().height);
		}
		for (int index = 0; index < bandPanels.size(); index++) {
			bandPanels.get(index).setShowSeparator(index < bandPanels.size() - 1);
		}
		int bandRowHeight = Math.max(
			theme.surfaceHeight(),
			tallestBand + 6);
		int shellHeight = bandRowHeight + 3;
		bandHeights.put(tabId, shellHeight + SURFACE_TOP_INSET + SURFACE_BOTTOM_INSET);
		int requiredWidth = requiredWidth(bandPanels, bandRow);
		bandRow.setPreferredSize(new Dimension(requiredWidth, bandRowHeight));
		JComponent commandSurface = availableBandWidth > 0 && requiredWidth > availableBandWidth
			? new RibbonBandViewport(bandRow)
			: bandRow;
		shell.add(commandSurface, BorderLayout.CENTER);
		shell.setPreferredSize(new Dimension(0, shellHeight));
		surfaceInset.add(shell, BorderLayout.CENTER);
		surfaceInset.setPreferredSize(new Dimension(0, shellHeight + SURFACE_TOP_INSET + SURFACE_BOTTOM_INSET));
		return surfaceInset;
	}

	private JPanel createTabBody(String tabId) {
		JPanel body = buildTabBody(tabId);
		tabBodyBuildWidths.put(tabId, getWidth());
		return body;
	}

	private boolean needsWidthAwareRebuild(String tabId) {
		return getWidth() > 0 && !Objects.equals(tabBodyBuildWidths.get(tabId), Integer.valueOf(getWidth()));
	}

	/**
	 * Band indices in the order they collapse: ascending keep rank, then right to left.
	 * The first band is normally kept, but a band that declares a positive keep rank
	 * outlasts it, so the first band collapses just before the ranked bands.
	 */
	static List<Integer> collapseOrder(List<SwingRibbonModel.RibbonBand> bands) {
		List<Integer> order = new ArrayList<>(bands.size());
		for (int index = bands.size() - 1; index > 0; index--) order.add(index);
		order.sort(java.util.Comparator.comparingInt(index -> bands.get(index).getKeepRank()));
		boolean rankedBandExists = order.stream().anyMatch(index -> bands.get(index).getKeepRank() > 0);
		if (rankedBandExists && !bands.isEmpty() && bands.get(0).getKeepRank() == 0) {
			int firstRanked = 0;
			while (bands.get(order.get(firstRanked)).getKeepRank() == 0) firstRanked++;
			order.add(firstRanked, 0);
		}
		return order;
	}

	/**
	 * If a remaining primary group is still too wide, reduce that group's secondary
	 * commands, right to left, only until the row fits.  Never apply this to every
	 * group at once: that was the source of the row of icon-and-ellipsis placeholders.
	 */
	private List<RibbonBandPanel> reduceSecondaryCommands(JPanel row, GridBagConstraints constraints,
		List<SwingRibbonModel.RibbonBand> bands, List<RibbonDensity> presentations,
		List<RibbonBandPanel> bandPanels, int availableWidth) {
		List<RibbonBandPanel> result = bandPanels;
		for (int index = bands.size() - 1;
			index >= 0 && availableWidth > 0 && !fitsInWidth(result, availableWidth, row);
			index--) {
			RibbonDensity current = presentations.get(index);
			if (current == RibbonDensity.COLLAPSED || current == RibbonDensity.PRIORITY_COMPACT) continue;
			presentations.set(index, RibbonDensity.PRIORITY_COMPACT);
			result = rebuildBands(row, constraints, bands, presentations, result);
		}
		return result;
	}

	private static boolean fitsInWidth(List<RibbonBandPanel> bandPanels, int availableWidth, Container container) {
		return requiredWidth(bandPanels, container) <= availableWidth;
	}

	private static int requiredWidth(List<RibbonBandPanel> bandPanels, Container container) {
		int result = container.getInsets().left + container.getInsets().right;
		for (int index = 0; index < bandPanels.size(); index++) {
			result += bandPanels.get(index).getPreferredSize().width;
			if (index > 0) result += BAND_GAP;
		}
		return result;
	}

	private static List<RibbonDensity> uniformPresentation(int bandCount, RibbonDensity presentation) {
		List<RibbonDensity> result = new ArrayList<>(bandCount);
		for (int index = 0; index < bandCount; index++) result.add(presentation);
		return result;
	}

	private List<RibbonBandPanel> rebuildBands(JPanel row, GridBagConstraints constraints,
		List<SwingRibbonModel.RibbonBand> bands, List<RibbonDensity> presentations, List<RibbonBandPanel> previous) {
		unregisterButtons(previous);
		row.removeAll();
		constraints.gridx = 0;
		return addBands(row, constraints, bands, presentations);
	}

	private List<RibbonBandPanel> addBands(Container row, GridBagConstraints constraints,
		List<SwingRibbonModel.RibbonBand> bands, List<RibbonDensity> presentations) {
		List<RibbonBandPanel> result = new ArrayList<>(bands.size());
		for (int index = 0; index < bands.size(); index++) {
			SwingRibbonModel.RibbonBand band = bands.get(index);
			RibbonBandPanel panel = buildBand(band, presentations.get(index));
			result.add(panel);
			row.add(panel, constraints);
			constraints.gridx++;
		}
		// GridBagLayout centres a grid with no weighted column.  A trailing glue
		// column consumes the unused width and keeps the complete band sequence at
		// the Office-style left origin as the window grows.
		GridBagConstraints glueConstraints = (GridBagConstraints)constraints.clone();
		glueConstraints.weightx = 1.0;
		// The glue owns only horizontal slack.  If it inherited weighty from the
		// band constraints it would absorb the vertical slack instead, leaving
		// the groups short and their captions above the common baseline.
		glueConstraints.weighty = 0.0;
		glueConstraints.fill = GridBagConstraints.HORIZONTAL;
		glueConstraints.insets = new Insets(0, 0, 0, 0);
		row.add(Box.createHorizontalGlue(), glueConstraints);
		return result;
	}

	private RibbonBandPanel buildBand(SwingRibbonModel.RibbonBand band, RibbonDensity ribbonDensity) {
		RibbonBandPanel panel = new RibbonBandPanel();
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
		String label = getStringOrNull(commandId + ".text");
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
		launcher.setName(DIALOG_LAUNCHER_NAME_PREFIX + band.getId());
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
		trigger.putClientProperty(COLLAPSED_POPUP_PROPERTY, popup);
		trigger.putClientProperty(BAND_PROXY_PROPERTY, Boolean.TRUE);
		trigger.addActionListener(event -> popup.show(trigger, 0, trigger.getHeight()));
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
	 * Builds commands used only while a responsive ribbon popup is open.  They
	 * must share the registered command Action without becoming another entry in
	 * the toolbar button registry.
	 */
	private void addTransientCommandButtons(Container popup, List<SwingRibbonModel.RibbonButton> specifications,
		boolean constrainWidth) {
		for (SwingRibbonModel.RibbonButton specification : specifications) {
			AbstractButton command = createButton(specification, false);
			if (popup instanceof JPopupMenu responsivePopup
					&& command.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) instanceof JPopupMenu commandPopup) {
				// A selected gallery item closes its own popup, but Swing keeps the
				// containing responsive group open. Dismiss that group only after a
				// gallery item commits, not when the user first opens the gallery.
				commandPopup.addPropertyChangeListener(RibbonControlPopups.GALLERY_SELECTION_PROPERTY, event -> {
					if (event.getNewValue() != null) {
						javax.swing.SwingUtilities.invokeLater(() -> responsivePopup.setVisible(false));
					}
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

	private int computeBandHeight(JComponent content, JLabel title) {
		int contentHeight = content.getPreferredSize().height;
		int titleHeight = Math.max(theme.bandTitleHeight(), title.getPreferredSize().height);
		int computedHeight = contentHeight + titleHeight + 1;
		return Math.max(theme.surfaceHeight(), computedHeight);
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
		overflow.setFocusable(false);
		overflow.setToolTipText(band.getTitle());
		overflow.getAccessibleContext().setAccessibleName(band.getTitle());
		theme.styleSmallButton(overflow);
		JPopupMenu popup = new JPopupMenu();
		addTransientCommandButtons(popup, specifications, false);
		overflow.putClientProperty(COLLAPSED_POPUP_PROPERTY, popup);
		overflow.addActionListener(event -> popup.show(overflow, 0, overflow.getHeight()));
		return overflow;
	}

	private AbstractButton createButton(SwingRibbonModel.RibbonButton specification, boolean register) {
		return createButton(specification, register, null);
	}

	private AbstractButton createButton(SwingRibbonModel.RibbonButton specification, boolean register,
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
		String text = getStringOrNull(buttonId + ".text");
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
		RibbonControlPopups.install(button, specification, commandSource, this::getStringOrNull, () -> dropDownSource.get());
		String description = getStringOrNull(buttonId + ".tooltip");
		if (text != null || description != null) {
			// The key shown is the one registered for the command, never a separately
			// maintained string, so the screen tip cannot disagree with the binding.
			button.setToolTipText(com.microproject.ui.menu.ShortcutHints.screenTip(text,
				commandSource.getShortcut(buttonId), description));
		}
		button.setAlignmentY(Component.TOP_ALIGNMENT);
		button.putClientProperty("JComponent.titleBarCaption", Boolean.FALSE);
		button.setActionCommand(buttonId);
		if (specification.getIconKey() != null) {
			button.putClientProperty(RibbonButtonStyler.ICON_KEY_PROPERTY, specification.getIconKey());
		}
		button.getAccessibleContext().setAccessibleName(button.getText() == null ? buttonId : button.getText());
		return button;
	}

	private void showDisplayModePopup(java.awt.event.MouseEvent event) {
		if (!event.isPopupTrigger()) return;
		JPopupMenu popup = new JPopupMenu();
		popup.setName(DISPLAY_MODE_POPUP_NAME);
		javax.swing.JMenuItem item = new javax.swing.JMenuItem(UsabilityStrings.text(displayMode == RibbonDisplayMode.TABS_ONLY
			? "chrome.ribbonShow" : "chrome.ribbonCollapse"));
		item.addActionListener(action -> toggleRibbonCollapseMode());
		popup.add(item);
		presentDisplayModePopup(popup, event);
	}

	void presentDisplayModePopup(JPopupMenu popup, java.awt.event.MouseEvent event) {
		displayModePopupPresenter.accept(popup, event);
	}

	void setDisplayModePopupPresenter(BiConsumer<JPopupMenu, MouseEvent> presenter) {
		displayModePopupPresenter = Objects.requireNonNull(presenter);
	}

	private String getStringOrNull(String key) {
		for (ResourceBundle bundle : bundles) {
			try {
				return bundle.getString(key);
			} catch (MissingResourceException ex) {
			}
		}
		return null;
	}

	private void updatePreferredHeight() {
		if (displayMode == RibbonDisplayMode.AUTO_HIDE && !autoHideRevealed) {
			setPreferredSize(new Dimension(0, 0));
			return;
		}
		if (displayMode == RibbonDisplayMode.TABS_ONLY) {
			setPreferredSize(new Dimension(0, theme.tabHeight() + 1));
			return;
		}
		int maxBodyHeight = bandHeights.values().stream().mapToInt(Integer::intValue).max().orElse(theme.surfaceHeight());
		setPreferredSize(new Dimension(0, theme.tabHeight() + maxBodyHeight + 1));
	}

	private void applyDisplayMode() {
		boolean visible = displayMode != RibbonDisplayMode.AUTO_HIDE || autoHideRevealed;
		setVisible(visible);
		if (tabRow != null) tabRow.setVisible(visible);
		cards.setVisible(visible && (displayMode == RibbonDisplayMode.ALWAYS_SHOW || autoHideRevealed));
		updatePreferredHeight();
		revalidate();
		repaint();
	}

	private final class OfficeRibbonSurfacePanel extends JPanel {
		private OfficeRibbonSurfacePanel() {
			setOpaque(true);
			setBackground(theme.surfaceColor());
			setName(RIBBON_SURFACE_COMPONENT_NAME);
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
		}
	}

	/** Keeps the final group-proxy row reachable instead of clipping it or replacing it with a tab launcher. */
	private final class RibbonBandViewport extends JPanel {
		private final JScrollPane scrollPane;

		private RibbonBandViewport(JComponent contents) {
			super(new BorderLayout(2, 0));
			setOpaque(false);
			scrollPane = new JScrollPane(contents, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
				JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
			scrollPane.setBorder(BorderFactory.createEmptyBorder());
			scrollPane.getViewport().setOpaque(false);
			JButton previous = scrollButton("‹", -1, SCROLL_PREVIOUS_PROPERTY);
			JButton next = scrollButton("›", 1, SCROLL_NEXT_PROPERTY);
			add(previous, BorderLayout.WEST);
			add(scrollPane, BorderLayout.CENTER);
			add(next, BorderLayout.EAST);
		}

		private JButton scrollButton(String label, int direction, String property) {
			JButton button = new JButton(label);
			button.setFocusable(false);
			button.putClientProperty(property, Boolean.TRUE);
			theme.styleSmallButton(button);
			button.addActionListener(event -> {
				int extent = scrollPane.getViewport().getExtentSize().width;
				java.awt.Point position = scrollPane.getViewport().getViewPosition();
				position.x = Math.max(0, position.x + direction * Math.max(48, extent * 3 / 4));
				scrollPane.getViewport().setViewPosition(position);
			});
			return button;
		}
	}

	private static final class RibbonBandContentPanel extends JPanel {
		@Override
		public Dimension getMaximumSize() {
			return getPreferredSize();
		}
	}

	private final class RibbonBandPanel extends JPanel {
		private JComponent content;
		private JComponent title;
		private int targetWidth;
		private int contentPreferredHeight;
		private boolean showSeparator;

		private RibbonBandPanel() {
			super(new BorderLayout());
			setOpaque(false);
			setName(RIBBON_BAND_COMPONENT_NAME);
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			if (!showSeparator) return;
			Graphics2D g2 = (Graphics2D) graphics.create();
			try {
				g2.setColor(theme.bandSeparatorColor());
				int x = getWidth() - 1;
				g2.drawLine(x, 5, x, Math.max(5, getHeight() - 18));
			} finally {
				g2.dispose();
			}
		}

		private void setShowSeparator(boolean showSeparator) {
			this.showSeparator = showSeparator;
		}

		private void bind(JComponent content, JComponent title, int targetWidth) {
			this.content = content;
			this.title = title;
			this.targetWidth = targetWidth;
			this.contentPreferredHeight = content.getPreferredSize().height;
			add(content, BorderLayout.CENTER);
			add(title, BorderLayout.SOUTH);
			updatePreferredSize(contentPreferredHeight);
		}

		private int getContentPreferredHeight() {
			return contentPreferredHeight;
		}

		private void applyContentHeight(int height) {
			if (content == null || title == null) {
				return;
			}
			contentPreferredHeight = Math.max(contentPreferredHeight, height);
			content.setPreferredSize(new Dimension(content.getPreferredSize().width, contentPreferredHeight));
			updatePreferredSize(contentPreferredHeight);
		}

		private void updatePreferredSize(int targetContentHeight) {
			int titleHeight = Math.max(theme.bandTitleHeight(), title == null ? 0 : title.getPreferredSize().height);
			int width = Math.max(BAND_MIN_WIDTH, targetWidth);
			// The outer ribbon owns the surface height.  A band only contributes its
			// content and caption; giving every band the full surface height caused
			// nested padding and the oversized card-strip appearance.
			int height = targetContentHeight + titleHeight + 2;
			setPreferredSize(new Dimension(width, height));
			setMinimumSize(new Dimension(width, height));
		}
	}
}
