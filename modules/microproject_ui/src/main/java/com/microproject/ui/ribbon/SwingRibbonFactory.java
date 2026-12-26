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
import java.util.ArrayList;
import java.util.List;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;

import javax.swing.JComponent;
import javax.swing.JPanel;

import com.microproject.ribbon.CustomRibbonBandGenerator;
import com.microproject.ribbon.RibbonActivation;
import com.microproject.ribbon.RibbonCommandSource;
import com.microproject.ribbon.RibbonControlKind;
import com.microproject.ribbon.RibbonIconRegistry;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ribbon.SwingRibbonModel.CustomBandProvider;

public final class SwingRibbonFactory {
	private static final java.util.logging.Logger logger = java.util.logging.Logger.getLogger(SwingRibbonFactory.class.getName());
	private final RibbonCommandSource commandSource;
	private final ResourceBundle[] bundles;
	private volatile RibbonDropDownSource dropDownSource;
	private final RibbonIconRegistry iconRegistry;
	private final java.util.List<java.lang.ref.WeakReference<ModernRibbonPanel>> panels =
		new java.util.concurrent.CopyOnWriteArrayList<>();

	public SwingRibbonFactory(RibbonCommandSource commandSource, ResourceBundle... bundles) {
		this.commandSource = Objects.requireNonNull(commandSource);
		this.bundles = Objects.requireNonNull(bundles);
		this.iconRegistry = new RibbonIconRegistry(bundles);
	}

	public SwingRibbonModel createModel(String ribbonId) {
		return createModel(ribbonId, null);
	}

	public SwingRibbonModel createModel(String ribbonId, CustomRibbonBandGenerator customBandsGenerator) {
		return createModel(ribbonId, customBandsGenerator, RibbonDisplayPreferences.loadRibbonCustomization());
	}

	/**
	 * Creates the default model and then applies {@code customization} to it. The default model is validated
	 * first; the customization only reorders, hides and adds, so it never changes what the catalog guarantees.
	 */
	public SwingRibbonModel createModel(String ribbonId, CustomRibbonBandGenerator customBandsGenerator,
		RibbonCustomization customization) {
		Objects.requireNonNull(ribbonId);
		Objects.requireNonNull(customization);
		List<String> tabIds = resolveList(ribbonId);
		List<SwingRibbonModel.RibbonTab> tabs = new ArrayList<>(tabIds.size());
		for (String tabId : tabIds) {
			tabs.add(createTab(tabId, customBandsGenerator));
		}
		List<String> taskBarButtons = resolveList(ribbonId + ".TaskBar");
		List<SwingRibbonModel.RibbonButton> taskBarControls = new ArrayList<>(taskBarButtons.size());
		for (String buttonId : taskBarButtons) {
			taskBarControls.add(applyActivation(applyControlContract(
				new SwingRibbonModel.RibbonButton(buttonId, SwingRibbonModel.ButtonPriority.LOW))));
		}
		SwingRibbonModel model = new SwingRibbonModel(ribbonId, tabs, taskBarButtons).withTaskBarControls(taskBarControls);
		RibbonCommandCatalog.validate(model, bundles);
		if (customization.isEmpty()) {
			return model;
		}
		try {
			return applyCustomization(model, customization);
		} catch (RuntimeException ex) {
			logger.log(java.util.logging.Level.WARNING, "Ribbon customization could not be applied; using the default ribbon", ex);
			return model;
		}
	}

	/**
	 * The one place that merges a {@link RibbonCustomization} into the default model. Display order is: File
	 * first; then the default tabs, where the tabs listed in {@code defaultTabOrder} take, in the listed order,
	 * the positions the listed tabs hold by default and unlisted tabs keep their place; then the custom tabs in
	 * list order. Hidden default tabs are dropped, so the tab row and the overflow menu both omit them. Custom
	 * groups are appended after the default groups of their tab.
	 */
	private SwingRibbonModel applyCustomization(SwingRibbonModel model, RibbonCustomization customization) {
		List<SwingRibbonModel.RibbonTab> file = new ArrayList<>();
		java.util.Map<String, SwingRibbonModel.RibbonTab> movable = new java.util.LinkedHashMap<>();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			if (RibbonCustomization.FILE_TAB_ID.equals(tab.getId())) file.add(tab);
			else movable.put(tab.getId(), tab);
		}
		java.util.Iterator<String> listed = customization.defaultTabOrder().stream()
			.filter(movable::containsKey).iterator();
		java.util.Set<String> listedIds = new java.util.HashSet<>(customization.defaultTabOrder());
		List<SwingRibbonModel.RibbonTab> tabs = new ArrayList<>(file);
		for (String slot : movable.keySet()) {
			String tabId = listedIds.contains(slot) && listed.hasNext() ? listed.next() : slot;
			if (customization.hiddenDefaultTabs().contains(tabId)) {
				continue;
			}
			SwingRibbonModel.RibbonTab tab = movable.get(tabId);
			List<RibbonCustomization.CustomGroup> groups = customization.defaultTabGroups().getOrDefault(tabId, List.of());
			if (groups.isEmpty()) {
				tabs.add(tab);
				continue;
			}
			List<SwingRibbonModel.RibbonBand> bands = new ArrayList<>(tab.getBands());
			groups.forEach(group -> bands.add(createCustomGroupBand(group)));
			tabs.add(new SwingRibbonModel.RibbonTab(tab.getId(), tab.getTitle(), bands, tab.isContextual(), tab.getAccessKey()));
		}
		java.util.Set<String> usedTabKeyTips = new java.util.HashSet<>();
		for (SwingRibbonModel.RibbonTab tab : tabs) {
			String accessKey = tab.getAccessKey();
			if (accessKey != null && !accessKey.isBlank()) {
				usedTabKeyTips.add(accessKey.trim().toUpperCase(java.util.Locale.ROOT));
			}
		}
		for (RibbonCustomization.CustomTab custom : customization.customTabs()) {
			List<SwingRibbonModel.RibbonBand> bands = new ArrayList<>();
			custom.groups().forEach(group -> bands.add(createCustomGroupBand(group)));
			tabs.add(new SwingRibbonModel.RibbonTab(custom.id(), custom.name(), bands, false,
				nextCustomTabAccessKey(usedTabKeyTips)));
		}
		return new SwingRibbonModel(model.getId(), tabs, model.getTaskBarButtons())
			.withTaskBarControls(model.getTaskBarControls());
	}

	/**
	 * Lead letters of the custom-tab KeyTips, in assignment order. Each lead carries the numbers 1-9, so a
	 * KeyTip is always <lead><digit>: two KeyTips are then either equal or differ in a position, and none can be
	 * a prefix of another (typing a KeyTip that prefixes another only narrows the sequence instead of running it).
	 * The standard bundles use none of these letters, so a default tab never loses its own KeyTip.
	 */
	private static final char[] CUSTOM_TAB_KEYTIP_LEADS = { 'Y', 'Z', 'J', 'K', 'Q', 'X' };
	private static final int CUSTOM_TAB_KEYTIPS = CUSTOM_TAB_KEYTIP_LEADS.length * 9;

	/**
	 * The keyboard KeyTip of a user-defined tab. Office assigns a fallback key built from a "Y" and a number
	 * when the preferred KeyTips are already taken (Custom KeyTips for Office Add-ins,
	 * https://learn.microsoft.com/en-us/office/dev/add-ins/design/add-custom-key-tips). Tabs are numbered in
	 * display order, so the same customization always produces the same KeyTips.
	 */
	static String nextCustomTabAccessKey(java.util.Set<String> usedKeyTips) {
		for (char lead : CUSTOM_TAB_KEYTIP_LEADS) {
			for (int number = 1; number <= 9; number++) {
				String keyTip = lead + Integer.toString(number);
				if (!conflicts(usedKeyTips, keyTip)) {
					usedKeyTips.add(keyTip);
					return keyTip;
				}
			}
		}
		throw new IllegalStateException("More custom tabs than the " + CUSTOM_TAB_KEYTIPS + " KeyTips available");
	}

	/** Two KeyTips must differ in a position: an exact match or a prefix of either one is ambiguous. */
	private static boolean conflicts(java.util.Set<String> usedKeyTips, String keyTip) {
		for (String used : usedKeyTips) {
			if (used.startsWith(keyTip) || keyTip.startsWith(used)) {
				return true;
			}
		}
		return false;
	}

	/** A custom group holds canonical command IDs, so its buttons come from the same path as the default ones. */
	private SwingRibbonModel.RibbonBand createCustomGroupBand(RibbonCustomization.CustomGroup group) {
		return new SwingRibbonModel.RibbonBand(group.id(), group.name(), createButtons(group.commandIds()));
	}

	public JPanel createPanel(String ribbonId, Runnable helpAction) {
		return createPanel(createModel(ribbonId), helpAction);
	}

	public JPanel createPanel(String ribbonId, CustomRibbonBandGenerator customBandsGenerator, Runnable helpAction) {
		return createPanel(createModel(ribbonId, customBandsGenerator), helpAction);
	}

	public JPanel createPanel(SwingRibbonModel model, Runnable helpAction) {
		Objects.requireNonNull(model);
		ModernRibbonPanel panel = new ModernRibbonPanel(model, commandSource, bundles, helpAction);
		panel.setDropDownSource(() -> dropDownSource);
		panel.build();
		panels.removeIf(reference -> reference.get() == null);
		panels.add(new java.lang.ref.WeakReference<>(panel));
		JPanel host = new JPanel(new BorderLayout());
		host.setOpaque(true);
		host.setBackground(new FlatLafRibbonTheme().chromeBackground());
		host.add(panel, BorderLayout.CENTER);
		host.putClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY, panel);
		return host;
	}

	/** Sets where the drop-down controls of every ribbon built by this factory read their values. */
	public void setDropDownSource(RibbonDropDownSource source) {
		this.dropDownSource = source;
	}

	/**
	 * Re-reads the label of the drop-downs of {@code id} on the event dispatch thread. The ribbon of another
	 * document window keeps its label: the value read now belongs to the given window.
	 */
	public void refreshDropDowns(String id, java.awt.Window window) {
		Runnable refresh = () -> {
			for (javax.swing.AbstractButton button : commandSource.getButtons(id)) {
				if (!inOtherWindow(button, window) && button.getClientProperty(RibbonControlPopups.REFRESH_PROPERTY) instanceof Runnable action) {
					action.run();
				}
			}
			for (var reference : panels) {
				ModernRibbonPanel panel = reference.get();
				if (panel != null && !inOtherWindow(panel, window))
					panel.refreshVisibleTransientValues(id);
			}
		};
		if (javax.swing.SwingUtilities.isEventDispatchThread()) {
			refresh.run();
		} else {
			javax.swing.SwingUtilities.invokeLater(refresh);
		}
	}

	private static boolean inOtherWindow(java.awt.Component control, java.awt.Window window) {
		java.awt.Window owner = javax.swing.SwingUtilities.getWindowAncestor(control);
		if (window == null || owner == null) return false;
		while (owner != window && owner.getOwner() != null) owner = owner.getOwner(); // an open ribbon group
		return owner != window;
	}

	/** A fresh shell-owned Undo/Redo menu using this window's current history source, never a borrowed ribbon popup. */
	public javax.swing.JPopupMenu createQuickAccessHistory(String id) {
		return RibbonControlPopups.createQuickAccessHistory(id, () -> dropDownSource);
	}

	/**
	 * The popup of the split button or menu registered for {@code id}, or {@code null}
	 * when the command has none. For the quick access bar, whose buttons are drawn by
	 * the window chrome.
	 */
	public javax.swing.JPopupMenu getControlPopup(String id) {
		for (JComponent control : commandSource.getCommandControls(id)) {
			if (control.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) instanceof javax.swing.JPopupMenu popup) {
				return popup;
			}
		}
		return null;
	}

	/** Creates one opener for a menu anchored outside the ribbon, using the same dismissal rules. */
	public static java.awt.event.ActionListener createPopupToggle(javax.swing.AbstractButton trigger,
		javax.swing.JPopupMenu popup, Runnable show) {
		return RibbonControlPopups.popupToggle(trigger, popup, show);
	}

	/** Re-reads the dynamic entries of {@code popup}; false when it then has nothing to show. */
	public static boolean prepareControlPopup(javax.swing.JPopupMenu popup) {
		return RibbonControlPopups.prepareForShow(popup);
	}

	public String getActionStringFromId(String id) {
		return commandSource.getActionId(id);
	}

	public List<?> getButtonsFromId(String id) {
		return commandSource.getButtons(id);
	}

	public List<JComponent> getRibbonControlsFromId(String id) {
		return commandSource.getCommandControls(id);
	}

	public void registerRibbonControl(String id, JComponent component) {
		commandSource.registerCommandControl(id, component);
	}

	public void unregisterRibbonControls(List<? extends JComponent> controls) {
		commandSource.unregisterCommandControls(controls);
	}

	private SwingRibbonModel.RibbonTab createTab(String tabId, CustomRibbonBandGenerator customBandsGenerator) {
		List<String> bandIds = resolveList(tabId);
		List<SwingRibbonModel.RibbonBand> bands = new ArrayList<>(bandIds.size());
		for (String bandId : bandIds) {
			bands.add(createBand(bandId, customBandsGenerator));
		}
		rejectDuplicateKeyTips(tabId, bands);
		return new SwingRibbonModel.RibbonTab(tabId, resolveString(tabId + ".title"), bands,
			Boolean.parseBoolean(resolveStringOrNull(tabId + ".contextual")), resolveStringOrNull(tabId + ".accessKey"));
	}

	/** A KeyTip names one control of a tab; two controls of the same tab must not share it or be a prefix of each other. */
	private static void rejectDuplicateKeyTips(String tabId, List<SwingRibbonModel.RibbonBand> bands) {
		java.util.Map<String, String> owners = new java.util.HashMap<>();
		for (SwingRibbonModel.RibbonBand band : bands) {
			for (SwingRibbonModel.RibbonButton button : band.getButtons()) {
				String keyTip = button.getKeyTip();
				if (keyTip == null) {
					continue;
				}
				String tip = keyTip.toUpperCase(java.util.Locale.ROOT);
				for (java.util.Map.Entry<String, String> owner : owners.entrySet()) {
					boolean clash = owner.getKey().startsWith(tip) || tip.startsWith(owner.getKey());
					if (clash && !owner.getValue().equals(button.getId())) {
						throw new IllegalStateException("Duplicate KeyTip " + keyTip + " in tab " + tabId + ": "
							+ owner.getValue() + " and " + button.getId());
					}
				}
				owners.put(tip, button.getId());
			}
		}
	}

	private SwingRibbonModel.RibbonBand createBand(String bandId, CustomRibbonBandGenerator customBandsGenerator) {
		if (customBandsGenerator != null) {
			JComponent sampleComponent = customBandsGenerator.createRibbonComponent(bandId);
			if (sampleComponent != null) {
				return new SwingRibbonModel.RibbonBand(
					bandId,
					resolveString(bandId + ".title"),
					createCustomBandProvider(bandId, customBandsGenerator, sampleComponent));
			}
		}

		List<SwingRibbonModel.RibbonButton> buttons = createButtons(resolveList(bandId));
		SwingRibbonModel.RibbonBand band = new SwingRibbonModel.RibbonBand(bandId, resolveString(bandId + ".title"), buttons);
		String keepRank = resolveStringOrNull(bandId + ".keepRank");
		if (keepRank != null && !keepRank.isBlank()) {
			try {
				band = band.withKeepRank(Integer.parseInt(keepRank.trim()));
			} catch (NumberFormatException ex) {
				throw new IllegalStateException("Invalid " + bandId + ".keepRank: " + keepRank, ex);
			}
		}
		String dialogLauncher = resolveStringOrNull(bandId + ".dialogLauncher");
		if (dialogLauncher == null || dialogLauncher.isBlank()) {
			return band;
		}
		String launcherId = dialogLauncher.trim();
		try {
			commandSource.createAction(launcherId);
		} catch (RuntimeException ex) {
			throw new IllegalStateException(bandId + ".dialogLauncher " + launcherId + " is not a command with an Action", ex);
		}
		return band.withDialogLauncher(launcherId);
	}

	/** Builds the buttons of a group from resource tokens; the single path for default and custom groups. */
	private List<SwingRibbonModel.RibbonButton> createButtons(List<String> tokens) {
		List<SwingRibbonModel.RibbonButton> buttons = new ArrayList<>(tokens.size());
		for (String token : tokens) {
			if ("-".equals(token)) {
				continue;
			}
			SwingRibbonModel.ButtonPriority priority = SwingRibbonModel.ButtonPriority.MEDIUM;
			String buttonId = token;
			if (token.endsWith(".TOP")) {
				priority = SwingRibbonModel.ButtonPriority.TOP;
				buttonId = token.substring(0, token.length() - 4);
			} else if (token.endsWith(".LOW")) {
				priority = SwingRibbonModel.ButtonPriority.LOW;
				buttonId = token.substring(0, token.length() - 4);
			}
			String type = resolveStringOrNull(buttonId + ".type");
			String presentationValue = resolveStringOrNull(buttonId + ".presentation");
			SwingRibbonModel.ButtonPresentation presentation = "SPLIT".equalsIgnoreCase(presentationValue)
				? SwingRibbonModel.ButtonPresentation.SPLIT
				: SwingRibbonModel.ButtonPresentation.COMMAND;
			SwingRibbonModel.ButtonSize size = resolveButtonSize(buttonId, priority);
			int collapsePriority = resolveCollapsePriority(buttonId, priority);
			String text = resolveStringOrNull(buttonId + ".text");
			buttons.add(applyActivation(applyControlContract(new SwingRibbonModel.RibbonButton(
				buttonId,
				text == null ? buttonId : text,
				priority,
				size,
				iconRegistry.resolve(buttonId),
				"TOGGLE".equalsIgnoreCase(type),
				presentation,
				collapsePriority,
				resolveStringOrNull(buttonId + ".backstagePage"),
				Boolean.parseBoolean(resolveStringOrNull(buttonId + ".backstageImmediate"))))));
		}
		return buttons;
	}

	/**
	 * Reads the Office control contract of a command: {@code X.control} (a
	 * {@link RibbonControlKind}), {@code X.items} (popup command ids, {@code -} is a
	 * separator) and {@code X.keytip}. Commands that declare none of them keep the
	 * kind implied by {@code X.type} / {@code X.presentation}.
	 */
	private SwingRibbonModel.RibbonButton applyControlContract(SwingRibbonModel.RibbonButton button) {
		String buttonId = button.getId();
		String controlValue = resolveStringOrNull(buttonId + ".control");
		List<String> items = resolveList(buttonId + ".items");
		String keyTip = resolveStringOrNull(buttonId + ".keytip");
		if (controlValue == null && items.isEmpty() && keyTip == null) {
			return button;
		}
		RibbonControlKind kind = button.getControlKind();
		if (controlValue != null) {
			try {
				kind = RibbonControlKind.parse(controlValue);
			} catch (IllegalArgumentException ex) {
				throw new IllegalStateException("Invalid " + buttonId + ".control: " + ex.getMessage(), ex);
			}
		}
		if (kind == RibbonControlKind.DIALOG_LAUNCHER) {
			throw new IllegalStateException(buttonId + ".control: a dialog launcher belongs to a group; declare <band>.dialogLauncher instead");
		}
		if (!items.isEmpty() && !kind.hasPopup()) {
			throw new IllegalStateException(buttonId + ".items is declared but control kind " + kind + " has no popup");
		}
		return button.withControl(kind, items, keyTip == null || keyTip.isBlank() ? null : keyTip.trim());
	}

	/**
	 * Reads {@code X.activation} (a {@link RibbonActivation}): what a click on the
	 * control body does. Commands that declare none keep the activation implied by
	 * their kind, {@code X.type} and Backstage metadata. A declaration that
	 * contradicts that metadata fails model creation.
	 */
	private SwingRibbonModel.RibbonButton applyActivation(SwingRibbonModel.RibbonButton button) {
		String buttonId = button.getId();
		String value = resolveStringOrNull(buttonId + ".activation");
		if (value == null) {
			return button;
		}
		RibbonActivation activation;
		try {
			activation = RibbonActivation.parse(value);
		} catch (IllegalArgumentException ex) {
			throw new IllegalStateException("Invalid " + buttonId + ".activation: " + ex.getMessage(), ex);
		}
		RibbonControlKind kind = button.getControlKind();
		boolean popupOnly = kind.hasPopup() && !kind.invokesOnClick();
		if ((activation == RibbonActivation.POPUP) != popupOnly) {
			throw new IllegalStateException(buttonId + ".activation " + activation + " contradicts control kind " + kind
				+ ": exactly the kinds whose click only opens their popup are POPUP");
		}
		if (activation.keepsPressedState() != button.isToggle() && !popupOnly) {
			throw new IllegalStateException(buttonId + ".activation " + activation + " contradicts " + buttonId
				+ ".type: exactly the activations that keep a pressed state need type=TOGGLE");
		}
		boolean backstagePage = button.getBackstagePage() != null && !button.isBackstageImmediate();
		if ((activation == RibbonActivation.BACKSTAGE) != backstagePage) {
			throw new IllegalStateException(buttonId + ".activation " + activation + " contradicts " + buttonId
				+ ".backstagePage: exactly the commands that open a Backstage page are BACKSTAGE");
		}
		return button.withActivation(activation);
	}

	private SwingRibbonModel.ButtonSize resolveButtonSize(String buttonId, SwingRibbonModel.ButtonPriority priority) {
		String value = resolveStringOrNull(buttonId + ".size");
		if (value != null) {
			try {
				return SwingRibbonModel.ButtonSize.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
			} catch (IllegalArgumentException ignored) {
				// Preserve compatibility with older resource bundles.
			}
		}
		return switch (priority) {
			case TOP -> SwingRibbonModel.ButtonSize.LARGE;
			case MEDIUM -> SwingRibbonModel.ButtonSize.MEDIUM;
			case LOW -> SwingRibbonModel.ButtonSize.SMALL;
		};
	}

	private int resolveCollapsePriority(String buttonId, SwingRibbonModel.ButtonPriority priority) {
		String value = resolveStringOrNull(buttonId + ".collapsePriority");
		if (value != null) {
			try {
				return Integer.parseInt(value.trim());
			} catch (NumberFormatException ignored) {
				// Preserve compatibility with older resource bundles.
			}
		}
		return switch (priority) {
			case TOP -> 100;
			case MEDIUM -> 50;
			case LOW -> 0;
		};
	}

	private CustomBandProvider createCustomBandProvider(String bandId, CustomRibbonBandGenerator customBandsGenerator, JComponent sampleComponent) {
		int preferredWidth = sampleComponent == null || sampleComponent.getPreferredSize() == null
			? -1
			: sampleComponent.getPreferredSize().width;
		return new CustomBandProvider() {
			@Override
			public JComponent createComponent() {
				return customBandsGenerator.createRibbonComponent(bandId);
			}

			@Override
			public int getPreferredWidthHint() {
				return preferredWidth;
			}
		};
	}

	private List<String> resolveList(String key) {
		String value = resolveStringOrNull(key);
		if (value == null || value.isBlank()) {
			return List.of();
		}
		String[] tokens = value.trim().split("\\s+", -1);
		List<String> result = new ArrayList<>(tokens.length);
		for (String token : tokens) {
			if (!token.isBlank()) {
				result.add(token);
			}
		}
		return result;
	}

	private String resolveString(String key) {
		String value = resolveStringOrNull(key);
		if (value != null) {
			return value;
		}
		throw new MissingResourceException("Missing ribbon resource: " + key,
				SwingRibbonFactory.class.getName(), key);
	}

	private String resolveStringOrNull(String key) {
		for (ResourceBundle bundle : bundles) {
			try {
				return bundle.getString(key);
			} catch (MissingResourceException ex) {
				// keep searching the fallback chain
			}
		}
		return null;
	}
}
