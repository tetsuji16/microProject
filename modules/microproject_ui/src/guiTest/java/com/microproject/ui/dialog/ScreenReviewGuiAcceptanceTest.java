/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.node.NodeFactory;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ui.testsupport.WithoutDesktop;
import com.microproject.ui.testsupport.review.ReviewProject;
import com.microproject.ui.testsupport.review.ScreenChecks;
import com.microproject.ui.testsupport.review.ScreenChecks.Finding;
import com.microproject.ui.testsupport.review.ScreenPicture;
import com.microproject.ui.theme.ThemeManager;

/**
 * Shows the main screens with one project, checks each for the defects a program can find, and keeps the pictures
 * for the review by a person ({@code docs/design-review.md}). The Gradle task {@code guiScreenReview} runs it.
 */
@WithoutDesktop
class ScreenReviewGuiAcceptanceTest {
	/** The pictures a person looks at; more would make the review too long. */
	private static final int MOST_SCREENS = 60;
	private static final String VARIANT = System.getProperty("microproject.gui.review.variant", "review");
	private static final double SCALE = Double.parseDouble(System.getProperty("microproject.gui.review.scale", "1"));
	private static final boolean DARK = Boolean.getBoolean("microproject.gui.review.dark");

	private final Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir",
		"build/reports/guiTest-artifacts"), "screen-review", VARIANT);
	private final Set<String> known = new HashSet<>();
	private final Set<String> screens = new HashSet<>();
	private final List<String> found = new ArrayList<>();
	private final List<String> unknown = new ArrayList<>();
	private MainRibbonFrame window;
	private GraphicManager manager;

	@Test
	@Timeout(value = 10, unit = TimeUnit.MINUTES)
	void noScreenHasANewDefect() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Files.createDirectories(directory);
		try (var lines = new java.io.BufferedReader(new java.io.InputStreamReader(
				getClass().getResourceAsStream("/screen-review/known-findings.tsv"), StandardCharsets.UTF_8))) {
			lines.lines().filter(line -> !line.isBlank() && !line.startsWith("#"))
				.forEach(line -> known.add(line.substring(0, line.lastIndexOf('\t'))));
		}
		ReviewProject[] data = new ReviewProject[1];
		SwingUtilities.invokeAndWait(() -> data[0] = ReviewProject.create());
		boolean newLook = Environment.isNewLook();
		try {
			SwingUtilities.invokeAndWait(() -> openWindow(data[0]));
			SwingUtilities.invokeAndWait(() -> {
				if (DARK) ThemeManager.applyTheme(true);
				window.validate();
			});
			showViews();
			showRibbonTabs();
			showLowerViews();
			showDialogs(data[0]);
			showFileScreen();
		} finally {
			Files.write(directory.resolve("findings.tsv"), found, StandardCharsets.UTF_8);
			SwingUtilities.invokeAndWait(() -> {
				if (DARK) ThemeManager.applyTheme(false);
				if (manager != null) manager.cleanUp();
				if (window != null) window.dispose();
			});
			Environment.setNewLook(newLook);
			UiDispatch.setDispatcher(null);
		}
		assertTrue(screens.size() <= MOST_SCREENS, screens.size() + " screens are too many for one review");
		assertEquals(List.of(), unknown, "defects that known-findings.tsv does not list; see " + directory);
	}

	/** The text of a print preview is drawn in the colors of paper, which only hold while it is being drawn (#3253). */
	@Test
	void textKeepsTheColorItWasPaintedIn() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Color[] theme = { java.awt.Color.BLACK };
			JComponent sheet = new JComponent() {
				@Override protected void paintComponent(java.awt.Graphics g) {
					g.setColor(com.microproject.ui.theme.ThemeColor.of(() -> theme[0]));
					g.drawString("5", 10, 20);
				}
			};
			sheet.setFont(new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 12));
			sheet.setSize(40, 30);
			ScreenPicture picture = ScreenPicture.of(sheet, 1);
			theme[0] = java.awt.Color.LIGHT_GRAY;
			assertEquals(List.of(java.awt.Color.BLACK), picture.texts().stream().map(ScreenPicture.Text::color).toList());
		});
	}

	/** Opens the main window without taking the focus or the mouse, because the pictures need neither. */
	private void openWindow(ReviewProject data) {
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Environment.setNewLook(true);
		window = new MainRibbonFrame("microProject", null);
		window.setAutoRequestFocus(false);
		manager = new GraphicManager(window);
		window.setGraphicManager(manager);
		manager.initView();
		manager.addProjectFrame(data.project());
		// The first view fits the project to the size that the window has when it opens.
		// The display of the hosted runner has no room for a larger window.
		window.setSize(1024, 720);
		window.setVisible(true);
	}

	private void showViews() throws Exception {
		DocumentFrame frame = manager.getCurrentFrame();
		for (String view : List.of(MenuActionConstants.ACTION_TRACKING_GANTT, MenuActionConstants.ACTION_TASK_SHEET,
				MenuActionConstants.ACTION_TASK_USAGE_DETAIL, MenuActionConstants.ACTION_NETWORK, MenuActionConstants.ACTION_WBS,
				MenuActionConstants.ACTION_CALENDAR_VIEW, MenuActionConstants.ACTION_RESOURCES,
				MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, MenuActionConstants.ACTION_RBS,
				MenuActionConstants.ACTION_DELEGATE_TASKS, MenuActionConstants.ACTION_REPORT, MenuActionConstants.ACTION_GANTT)) {
			SwingUtilities.invokeAndWait(() -> assertTrue(frame.activateView(view), "the view " + view + " did not open"));
			record("view-" + view, window);
		}
		SwingUtilities.invokeAndWait(() -> {
			var sheet = frame.getTopSpreadSheet();
			sheet.clearSelection();
			sheet.setRowSelectionInterval(1, 3);
		});
		record("view-Gantt-selected-rows", window);
		SwingUtilities.invokeAndWait(() -> {
			frame.getTopSpreadSheet().setRowSelectionInterval(1, 1);
			frame.showTaskInspector(true);
		});
		record("view-Gantt-task-inspector", window);
		SwingUtilities.invokeAndWait(() -> frame.showTaskInspector(false));
		JPopupMenu[] popup = new JPopupMenu[1];
		SwingUtilities.invokeAndWait(() -> {
			popup[0] = frame.getTopSpreadSheet().getPopup();
			popup[0].show(frame.getTopSpreadSheet(), 60, 40);
		});
		record("menu-task", popup[0]);
		SwingUtilities.invokeAndWait(() -> popup[0].setVisible(false));
	}

	private void showRibbonTabs() throws Exception {
		ModernRibbonPanel ribbon = find(window, ModernRibbonPanel.class, panel -> true);
		for (String tab : List.of("TaskRibbonTask", "ResourceRibbonTask", "ReportRibbonTask", "ProjectRibbonTask",
				"ViewRibbonTask", "FormatRibbonTask")) {
			SwingUtilities.invokeAndWait(() -> assertTrue(ribbon.selectTab(tab), "the tab " + tab + " did not open"));
			record("ribbon-" + tab.replace("RibbonTask", ""), ribbon);
		}
	}

	private void showLowerViews() throws Exception {
		DocumentFrame frame = manager.getCurrentFrame();
		// These open below the Gantt chart, one after the other; false says that the upper view stays.
		for (String view : List.of(MenuActionConstants.ACTION_HISTOGRAM, MenuActionConstants.ACTION_CHARTS)) {
			SwingUtilities.invokeAndWait(() -> assertFalse(frame.activateView(view), "the view " + view + " did not open below"));
			record("view-" + view, window);
		}
	}

	private void showDialogs(ReviewProject data) throws Exception {
		var task = data.tasks().get(1);
		for (AuditedWindows.WindowCase windowCase : AuditedWindows.of(window, manager, data.project(), task,
				data.resources().get(1), List.of(NodeFactory.getInstance().createNode(task)), data.undo())) {
			Window[] shown = new Window[1];
			SwingUtilities.invokeAndWait(() -> {
				shown[0] = windowCase.factory().get();
				if (shown[0] instanceof Dialog dialog) dialog.setModal(false);
				shown[0].setAutoRequestFocus(false);
				if (shown[0].getWidth() <= 0 || shown[0].getHeight() <= 0) shown[0].pack();
				shown[0].setVisible(true);
			});
			try {
				record("dialog-" + windowCase.name(), shown[0]);
			} finally {
				SwingUtilities.invokeAndWait(shown[0]::dispose);
			}
		}
	}

	private void showFileScreen() throws Exception {
		SwingUtilities.invokeAndWait(() -> find(window, JToggleButton.class,
			button -> Set.of("ファイル", "File").contains(String.valueOf(button.getText()))).doClick());
		for (String page : List.of("home", "new", "open", "info", "saveas", "print", "export", "account")) {
			AbstractButton button = find(window, AbstractButton.class,
				candidate -> ("officeBackstageNav-" + page).equalsIgnoreCase(candidate.getName()));
			if (button == null) continue;
			SwingUtilities.invokeAndWait(button::doClick);
			record("file-" + page, find(window, JComponent.class, view -> "officeBackstageView".equals(view.getName())));
		}
	}

	/** Lets pending painting and background work finish, then paints, checks and keeps the screen. */
	private void record(String name, Component screen) throws Exception {
		for (int i = 0; i < 3; i++) {
			Thread.sleep(100);
			SwingUtilities.invokeAndWait(() -> { });
		}
		SwingUtilities.invokeAndWait(() -> {
			screens.add(name);
			ScreenPicture picture = ScreenPicture.of(screen, SCALE);
			List<Finding> fresh = new ArrayList<>();
			Set<String> seen = new HashSet<>();
			for (Finding finding : ScreenChecks.check(screen, picture)) {
				String text = finding.text().replaceAll("[\\s\\h]+", " ").strip();
				// A date or time in a text must not make the same defect look new on another day.
				if (!finding.kind().equals("contrast")) text = text.replaceAll("\\d+", "0");
				String key = String.join("\t", VARIANT, name, finding.kind(), text);
				if (!seen.add(key)) continue;
				boolean listed = known.stream().anyMatch(line -> matches(line, key));
				found.add(key + "\t" + finding.detail() + "\t" + (listed ? "known" : "new"));
				if (listed) continue;
				fresh.add(finding);
				unknown.add(key.replace('\t', ' ') + " (" + finding.detail() + ")");
			}
			try {
				if (VARIANT.equals("review")) ImageIO.write(picture.image(), "png", directory.resolve(name + ".png").toFile());
				if (!fresh.isEmpty()) {
					Graphics2D graphics = picture.image().createGraphics();
					graphics.setColor(Color.RED);
					graphics.setStroke(new BasicStroke(2));
					for (Finding finding : fresh)
						graphics.drawRect(finding.area().x - 4, finding.area().y - 4, finding.area().width + 8, finding.area().height + 8);
					graphics.dispose();
					Path marked = Files.createDirectories(directory.resolveSibling("defects"));
					ImageIO.write(picture.image(), "png", marked.resolve(VARIANT + "-" + name + ".png").toFile());
				}
			} catch (java.io.IOException failure) {
				throw new java.io.UncheckedIOException(failure);
			}
		});
	}

	/** Whether a line of the list of known defects covers the defect; "*" covers everything in its column. */
	private static boolean matches(String line, String key) {
		String[] pattern = line.split("\t", 4), columns = key.split("\t", 4);
		for (int i = 0; i < columns.length; i++) if (!pattern[i].equals("*") && !pattern[i].equals(columns[i])) return false;
		return true;
	}

	private static <T extends Component> T find(Container parent, Class<T> type, Predicate<T> wanted) {
		for (Component child : parent.getComponents()) {
			if (type.isInstance(child) && wanted.test(type.cast(child))) return type.cast(child);
			if (child instanceof Container container && find(container, type, wanted) != null) return find((Container) child, type, wanted);
		}
		return null;
	}
}
