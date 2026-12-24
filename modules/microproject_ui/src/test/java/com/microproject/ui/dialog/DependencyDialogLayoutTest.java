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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.HeadlessDialogPanels;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.undo.DataFactoryUndoController;

/** The form and the bottom buttons of the small dependency dialogs. */
class DependencyDialogLayoutTest {
	private static final String LONG_NAME = "基本設計書のレビュー指摘を反映した詳細設計書の作成と関係部署への説明および承認の取得";

	@Test
	void lagFieldFollowsItsLabelAndLongNamesAreShownInFull() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("dependency layout", undo), undo);
			project.initialize(false, false);
			var before = project.createScriptedTask();
			before.setName(LONG_NAME);
			var after = project.createScriptedTask();
			after.setName("次");
			var dialog = HeadlessDialogPanels.allocate(DependencyDialog.class);
			HeadlessDialogPanels.set(dialog, "dependencyTypeField",
				Configuration.getFieldFromId("Field.dependencyType"));
			HeadlessDialogPanels.set(dialog, "commandProject", project);
			HeadlessDialogPanels.set(dialog, "removeButton", new JButton());
			try {
				dialog.dependency = DependencyService.getInstance().newDependency(before, after, DependencyType.FS, 0, this);
			} catch (Exception exception) {
				throw new AssertionError(exception);
			}
			JComponent panel = dialog.createContentPanel();
			layout(panel);
			JLabel lag = label(panel, Messages.format("Format.label",
				Messages.getString("Text.Lag")));
			int gap = dialog.lagTextField.getX() - lag.getX() - lag.getWidth();
			assertTrue(gap >= 0 && gap <= 12, "gap between the lag label and its field: " + gap);
			for (JLabel name : new JLabel[] { dialog.preLabel, dialog.sucLabel }) {
				Dimension needed = name.getPreferredSize();
				assertTrue(name.getWidth() >= needed.width && name.getHeight() >= needed.height,
					"name is cut: " + name.getSize() + " needs " + needed);
			}
			assertEquals("次", dialog.sucLabel.getText().replaceAll(".*[.: ]", ""));
		});
	}

	@Test
	void everyBottomButtonHasTheSameHeightAndTheDialogButtonWidth() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ButtonPanel panel = new ButtonPanel();
			JButton remove = new JButton("削除");
			JButton ok = new JButton("OK");
			FlatUiSupport.styleDialogButton(ok, true);
			var accent = ok.getBackground();
			for (JButton button : new JButton[] { remove, ok, new JButton("キャンセル") }) panel.addButton(button);
			layout(panel);
			for (Component button : panel.getComponents()) {
				assertEquals(ok.getHeight(), button.getHeight());
				assertEquals(ok.getY(), button.getY());
				assertTrue(button.getWidth() >= 92, "width " + button.getWidth());
			}
			assertEquals(accent, ok.getBackground(), "the primary button keeps its color");
		});
	}

	@Test
	void licenseOffersOnlyClose() {
		var dialog = HeadlessDialogPanels.allocate(LicenseDialog.class);
		assertTrue(dialog.hasCloseButton());
		assertFalse(dialog.hasOkAndCancelButtons());
	}

	private static JLabel label(Container root, String text) {
		List<String> seen = new ArrayList<>();
		for (Component child : root.getComponents())
			if (child instanceof JLabel label) {
				if (text.equals(label.getText())) return label;
				seen.add(label.getText());
			}
		throw new AssertionError(text + " is not among " + seen);
	}

	private static void layout(Container container) {
		container.setSize(container.getPreferredSize());
		container.doLayout();
	}
}
