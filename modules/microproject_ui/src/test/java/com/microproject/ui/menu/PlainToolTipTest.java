/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ActionEvent;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.ResourceBundle;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JToolTip;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.toolbar.TransformComboBox;
import com.microproject.ui.toolbar.TransformComboBoxModel;
import com.microproject.util.BrowserControl;

/** Issue #2960: every tooltip is an ordinary one with the defined text; help opens with F1. */
class PlainToolTipTest {
	private static final String TIP = "Show the Gantt chart";
	private static final String TOPIC = "Gantt_Chart";

	@Test
	void buttonWithAHelpTopicShowsOnlyItsDefinedText() {
		assertPlain(TIP, button());
	}

	@Test
	void filterSortAndGroupListsShowTheirDefinedText() {
		MenuManager menus = MenuManager.getInstance(actions());
		assertList(menus, MenuActionConstants.ACTION_CHOOSE_FILTER, TransformComboBoxModel.FILTER);
		assertList(menus, MenuActionConstants.ACTION_CHOOSE_SORT, TransformComboBoxModel.SORTER);
		assertList(menus, MenuActionConstants.ACTION_CHOOSE_GROUP, TransformComboBoxModel.GROUPER);
	}

	@Test
	@ResourceLock("BrowserControl")
	void helpTopicOfAButtonStillOpensItsPage() {
		List<String> opened = new ArrayList<>();
		JComponent button = button();
		JPanel elsewhere = new JPanel();
		BrowserControl.setBrowserLauncher(opened::add);
		try {
			assertTrue(HelpUtil.doHelp(button));
			assertFalse(HelpUtil.doHelp(elsewhere));
		} finally {
			BrowserControl.setBrowserLauncher(null);
		}
		assertEquals(List.of(HelpUtil.getHelpURL(TOPIC)), opened);
	}

	private static void assertList(MenuManager menus, String command, int type) {
		assertPlain(menus.getString(command + ".tooltip"), new TransformComboBox(menus, command, type));
	}

	private static void assertPlain(String text, JComponent component) {
		assertEquals(text, component.getToolTipText());
		assertSame(JToolTip.class, component.createToolTip().getClass());
	}

	private static JComponent button() {
		ResourceBundle texts = new ListResourceBundle() {
			@Override
			protected Object[][] getContents() {
				return new Object[][] { { "T.text", "Gantt" }, { "T.tooltip", TIP }, { "T.doc", TOPIC }, { "T.action", "T" } };
			}
		};
		return new ExtButtonFactory(actions(), texts).createJToolbarButton("T");
	}

	private static ProjectMenuActionMap actions() {
		Action action = new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event) {
			}
		};
		return (ProjectMenuActionMap) Proxy.newProxyInstance(PlainToolTipTest.class.getClassLoader(),
				new Class<?>[] { ProjectMenuActionMap.class },
				(proxy, method, arguments) -> method.getReturnType().isInstance(action) ? action : null);
	}
}
