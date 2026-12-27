/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.Objects;

import javax.swing.LookAndFeel;
import javax.swing.UIManager;

import com.microproject.preference.ConfigurationFile;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.util.UiLinkTargets;
import com.microproject.util.BrowserControl;

/** Registers the commands of the application itself: options, language, appearance, help and exit. */
final class ApplicationCommandActions {
	private final GraphicManager manager;

	ApplicationCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_EXIT, new ExitAction());
		manager.actionsMap.addHandler(ACTION_ABOUT_MICROPROJECT, new AboutAction());
		manager.actionsMap.addHandler(ACTION_MICROPROJECT, new MicroProjectAction());
		manager.actionsMap.addHandler(ACTION_MICROPROJECT_DOCUMENTATION, new HelpAction());
		manager.actionsMap.addHandler(ACTION_CALENDAR_OPTIONS, new CalendarOptionsAction());
		manager.actionsMap.addHandler("GeneralOptions", new GeneralOptionsAction());
		manager.actionsMap.addHandler(ACTION_LOCALE, new LocaleAction());
		manager.actionsMap.addHandler(ACTION_PALETTE, new PaletteAction());
		manager.actionsMap.addHandler(ACTION_LOOK_AND_FEEL, new LookAndFeelAction());
		manager.actionsMap.addHandler(ACTION_FULL_SCREEN, new FullScreenAction());
		manager.actionsMap.addHandler(ACTION_REFRESH, new RefreshAction());
	}

	final class ExitAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.closeApplication();
		}
	}

	private final class AboutAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("about", manager::showAboutDialog);
		}
	}

	private final class MicroProjectAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("microProject",
				() -> BrowserControl.displayURL(UiLinkTargets.PROJECT_HOME));
		}
	}

	private final class HelpAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("help", manager::showHelpDialog);
		}
	}

	private final class CalendarOptionsAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeCalendarOptionsRoute()) return;
			manager.doCalendarOptionsDialog();
		}
	}

	private final class GeneralOptionsAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			// The Quick Access Toolbar menu asks for its own category through the action command.
			showPreferences(arg0 != null && PreferencesDialogBox.CATEGORY_QUICK_ACCESS.equals(arg0.getActionCommand())
				? PreferencesDialogBox.CATEGORY_QUICK_ACCESS : PreferencesDialogBox.CATEGORY_GENERAL);
		}
	}

	final class LocaleAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("locale", () -> showLocaleDialog());
		}
	}

	private void showLocaleDialog() {
		showPreferences(PreferencesDialogBox.CATEGORY_LANGUAGE);
	}

	private void showPreferences(String categoryId) {
		String previousLocale = ConfigurationFile.getLocaleChoice();
		// Applying the dialog changes how dates and numbers read, so take what was typed before it.
		FormDrafts[] drafts = { FormDrafts.take(manager) };
		PreferencesDialogBox.showDialog(manager.getFrame(), manager.getPreferences(),
			() -> {
				if (!manager.closeInformationDialogsBeforeRebuild()) return false;
				drafts[0] = FormDrafts.take(manager); // an information dialog may have changed what the forms show
				return true;
			},
			() -> applyLocaleChange(previousLocale, drafts[0]),
			manager.autoRecoveryManager, categoryId);
	}

	private void applyLocaleChange(String previousLocale, FormDrafts drafts) {
		if (Objects.equals(previousLocale, ConfigurationFile.getLocaleChoice())) {
			return;
		}
		manager.getPreferences().applyLocalePreferences();
		manager.restartApplication(drafts);
	}

	private final class PaletteAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();

			manager.getLafManager().changePalette();
		}
		protected boolean allowed(boolean enable){
			LookAndFeel lookAndFeel = UIManager.getLookAndFeel();
			return manager.getLafManager().isChangePaletteAllowed(lookAndFeel);
		}
	}

	private final class LookAndFeelAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
		}
	}

	private final class FullScreenAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
		}
	}

	private final class RefreshAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.closeInformationDialogsBeforeRebuild())
				manager.restartApplication(FormDrafts.take(manager));
		}
	}
}
