/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Instant;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.BookingType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.util.FlatLafDialog;
import com.microproject.undo.DataFactoryUndoController;

/** Dialogs follow the writing direction of the display language (#3960). */
class RightToLeftDialogGuiAcceptanceTest {
	private final Locale previous = Locale.getDefault();

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	@Test
	void genericDialogFollowsTheLanguageWhenShownAgain() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Locale.setDefault(Locale.forLanguageTag("ar-SA"));
			var dialog = new FlatLafDialog();
			try {
				var label = new JLabel("x");
				dialog.add(label);
				dialog.pack();
				assertFalse(label.getComponentOrientation().isLeftToRight());
				dialog.setVisible(true);
				dialog.setVisible(false);
				Locale.setDefault(Locale.US);
				dialog.setVisible(true);
				assertTrue(label.getComponentOrientation().isLeftToRight());
				assertTrue(dialog.getRootPane().getComponentOrientation().isLeftToRight());
			} finally {
				dialog.dispose();
			}
		});
	}

	@Test
	void arabicLevelingTableStartsAtTheRightAndKeepsClickSelectionAndFocus() throws Exception {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		var dialog = levelingDialog();
		try {
			JTable table = onEdt(() -> changeTable(dialog));
			onEdt(() -> {
				Rectangle first = table.getCellRect(0, 0, true);
				assertEquals(table.getWidth(), first.x + first.width, "first column sits at the right edge");
				assertEquals(first.x, table.getTableHeader().getHeaderRect(0).x, "header matches the column");
				click(table, table.getCellRect(1, 0, false));
				assertEquals(1, table.getSelectedRow());
				assertEquals(0, table.getColumnModel().getSelectionModel().getLeadSelectionIndex());
				dialog.setAlwaysOnTop(true);
				dialog.toFront();
				dialog.requestFocus();
				return null;
			});
			// The dialog has no owner, so it takes the focus only once its window is the focused one.
			await(dialog::isFocused, "the dialog window did not become focused");
			onEdt(() -> table.requestFocusInWindow());
			await(table::isFocusOwner, "the table did not take the focus");
			onEdt(() -> {
				dialog.repaint();
				dialog.revalidate();
				render(dialog, "rtl-leveling-ar.png");
				assertEquals(1, table.getSelectedRow());
				assertTrue(table.isFocusOwner());
				return null;
			});
		} finally {
			onEdt(() -> { dialog.dispose(); return null; });
		}
	}

	@Test
	void englishAndJapaneseLevelingTablesStartAtTheLeft() throws Exception {
		for (String tag : new String[] { "en-US", "ja-JP" }) {
			Locale.setDefault(Locale.forLanguageTag(tag));
			var dialog = levelingDialog();
			try {
				onEdt(() -> {
					JTable table = changeTable(dialog);
					assertEquals(0, table.getCellRect(0, 0, true).x, tag);
					assertEquals(0, table.getTableHeader().getHeaderRect(0).x, tag);
					render(dialog, "rtl-leveling-" + tag + ".png");
					return null;
				});
			} finally {
				onEdt(() -> { dialog.dispose(); return null; });
			}
		}
	}

	private ResourceLevelingDialogBox levelingDialog() throws Exception {
		return onEdt(() -> {
			var dialog = ResourceLevelingDialogBox.getInstance(null, sharedResourceProject());
			dialog.setModal(false);
			dialog.setVisible(true);
			dialog.validate();
			return dialog;
		});
	}

	private static JTable changeTable(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof JTable table && table.getModel() instanceof ResourceLevelingDialogBox.ChangeTableModel)
				return table;
			if (child instanceof Container container) {
				JTable found = changeTable(container);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static void click(JTable table, Rectangle cell) {
		for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED })
			table.dispatchEvent(new MouseEvent(table, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
				(int) cell.getCenterX(), (int) cell.getCenterY(), 1, false, MouseEvent.BUTTON1));
	}

	private static void await(Action<Boolean> condition, String message) throws Exception {
		for (int attempt = 0; attempt < 200; attempt++) {
			if (onEdt(condition)) return;
			Thread.sleep(50);
		}
		throw new AssertionError(message);
	}

	@Test
	void arabicPreferencesPagesAndCriticalChainStatusAreDrawnForReview() throws Exception {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		for (String category : new String[] { PreferencesDialogBox.CATEGORY_DISPLAY,
				PreferencesDialogBox.CATEGORY_CUSTOMIZE_RIBBON, PreferencesDialogBox.CATEGORY_QUICK_ACCESS }) {
			SwingUtilities.invokeLater(() -> PreferencesDialogBox.showDialog(null,
				new com.microproject.preference.GlobalPreferences(), null, null, category));
			renderAndClose(PreferencesDialogBox.class, "rtl-preferences-" + category + "-ar.png");
		}
		var project = onEdt(() -> {
			var planned = sharedResourceProject();
			var service = new com.microproject.schedule.ccpm.CriticalChainService();
			var settings = new com.microproject.schedule.ccpm.CriticalChainService.Settings();
			settings.setEnabled(true);
			service.apply(planned, null, settings);
			return planned;
		});
		SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(null, project,
			CriticalChainStatusDialogBox.Surface.BUFFER_STATUS));
		await(() -> showing(CriticalChainStatusDialogBox.class) instanceof Container dialog
			&& find(dialog, com.microproject.ui.view.views.CriticalChainBufferChartPanel.class) != null,
			"the buffer chart did not appear");
		renderAndClose(CriticalChainStatusDialogBox.class, "rtl-ccpm-status-ar.png");
	}

	private void renderAndClose(Class<? extends JDialog> type, String name) throws Exception {
		await(() -> showing(type) != null, type.getSimpleName() + " did not open");
		onEdt(() -> {
			JDialog dialog = showing(type);
			dialog.validate();
			assertFalse(dialog.getRootPane().getComponentOrientation().isLeftToRight());
			render(dialog, name);
			dialog.dispose();
			return null;
		});
	}

	private static JDialog showing(Class<? extends JDialog> type) {
		for (Window window : Window.getWindows())
			if (type.isInstance(window) && window.isShowing()) return (JDialog) window;
		return null;
	}

	private static <T> T find(Container root, Class<T> type) {
		for (Component child : root.getComponents()) {
			if (type.isInstance(child)) return type.cast(child);
			if (child instanceof Container container) {
				T found = find(container, type);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static void render(JDialog dialog, String name) {
		var content = dialog.getRootPane();
		var image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		content.printAll(graphics);
		graphics.dispose();
		String directory = System.getProperty("guiTestArtifactsDir", "build/reports/guiTest-artifacts");
		try {
			new File(directory).mkdirs();
			ImageIO.write(image, "png", new File(directory, name));
		} catch (java.io.IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}

	private interface Action<T> {
		T run() throws Exception;
	}

	private static <T> T onEdt(Action<T> action) throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<T>();
		var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				result.set(action.run());
			} catch (Throwable thrown) {
				failure.set(thrown);
			}
		});
		if (failure.get() instanceof Error error) throw error;
		if (failure.get() instanceof Exception exception) throw exception;
		return result.get();
	}

	private Project sharedResourceProject() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("rtl", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();
		project.setStartDate(start);
		var resource = pool.newResourceInstance();
		resource.setName("Shared");
		resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
		for (String name : new String[] { "First", "Second", "Third" }) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.getCurrentSchedule().setStart(start);
			task.setDuration(4L * 8L * 3_600_000L);
			if ("First".equals(name)) task.setPriority(900);
			AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, this);
		}
		project.recalculate();
		return project;
	}
}
