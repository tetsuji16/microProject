/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.AbstractButton;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.options.CalendarOption;
import com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogBox;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;

class CalendarOptionsParityGuiAcceptanceTest {
	@Test
	void bothRoutesApplyToTheSameProjectAndCancelLeavesItAlone() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		CalendarOption previousGlobal = CalendarOption.getInstance();
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		CalendarOption saved = defaults.copy();
		Project project = fixture("Edited");
		Project other = fixture("Independent");
		project.setCalendarOption(defaults);
		other.setCalendarOption(defaults);
		ProjectFactory.getInstance().addProject(project, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			CalendarDialogBox form = direct(app);
			hours(app.robot(), form, 6);
			clocks(app.robot(), form, 9, 16);
			button(app.robot(), form, true);
			assertEquals(360, edt(() -> project.getDurationDefaults().minutesPerDay()),
				"direct Calendar Options OK must update the target project's duration defaults");
			assertCurrent(project, 360, LocalTime.of(9, 0), LocalTime.of(16, 0));
			CalendarOption edited = edt(project::getCalendarOption);
			assertNotSame(defaults, edited);
			edt(() -> { edited.setAddedCalendarTimeIsNonStop(true); return null; });

			form = direct(app);
			hours(app.robot(), form, 4);
			button(app.robot(), form, false);
			assertSame(edited, edt(project::getCalendarOption));
			assertCurrent(project, 360, LocalTime.of(9, 0), LocalTime.of(16, 0));

			command(app, "RibbonChangeWorkingTime");
			ChangeWorkingTimeDialogBox working = awaitDialog(ChangeWorkingTimeDialogBox.class);
			form = nested(app, working);
			hours(app.robot(), form, 5);
			button(app.robot(), form, false);
			assertSame(edited, edt(project::getCalendarOption));
			assertCurrent(project, 360, LocalTime.of(9, 0), LocalTime.of(16, 0));
			form = nested(app, working);
			hours(app.robot(), form, 7);
			clocks(app.robot(), form, 10, 18);
			button(app.robot(), form, true);
			button(app.robot(), working, false);
			assertCurrent(project, 420, LocalTime.of(10, 0), LocalTime.of(18, 0));
			assertTrue(edt(() -> project.getCalendarOption().isAddedCalendarTimeIsNonStop()),
				"the child and direct routes must not discard option fields absent from the form");
			assertSame(defaults, edt(other::getCalendarOption));
			assertEquals(saved.getHoursPerDay(), defaults.getHoursPerDay());
			assertEquals(saved.getDefaultStartTime(), defaults.getDefaultStartTime());
			assertEquals(saved.getDefaultEndTime(), defaults.getDefaultEndTime());
			assertEquals(saved.getHoursPerDay() * 60, edt(() -> other.getDurationDefaults().minutesPerDay()));
			form = direct(app);
			hours(app.robot(), form, 5);
			click(app.robot(), GuiAcceptanceSupport.findShowingButtonByText(form,
				Messages.getString("CalendarDialogBox.SetAsDefault")));
			GuiAcceptanceSupport.await(() -> edt(() -> CalendarOption.getDefaultInstance().getHoursPerDay() == 5),
				"setting the default must replace the session default");
			button(app.robot(), form, false);
			assertCurrent(project, 420, LocalTime.of(10, 0), LocalTime.of(18, 0));
			assertSame(defaults, edt(other::getCalendarOption));
			assertEquals(saved.getHoursPerDay(), defaults.getHoursPerDay());
		} finally {
			// The baseline's bad direct OK mutates the shared default before the failing assertion.
			defaults.setHoursPerDay(saved.getHoursPerDay());
			defaults.setDefaultStartTime(saved.getDefaultStartTime());
			defaults.setDefaultEndTime(saved.getDefaultEndTime());
			CalendarOption.setDefaultInstance(defaults);
			CalendarOption.setInstance(previousGlobal);
		}
	}

	@Test
	void readonlyOrClosingTargetIsRejectedAndNoProjectEditsOnlyDefaults() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		CalendarOption previous = CalendarOption.getInstance();
		CalendarOption defaults = CalendarOption.getDefaultInstance();
		Project project = fixture("Options admission");
		ProjectFactory factory = ProjectFactory.getInstance();
		factory.addProject(project, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			CalendarOption original = edt(project::getCalendarOption);
			edt(() -> { project.setReadOnly(true); return null; });
			command(app, "RibbonCalendarOptions");
			awaitRejected(app);
			assertNull(edt(() -> showing(CalendarDialogBox.class)), "read-only must not become a no-project edit");
			assertSame(original, edt(project::getCalendarOption));
			assertSame(defaults, CalendarOption.getDefaultInstance());

			edt(() -> { project.setReadOnly(false); return null; });
			Project.DirtyState dirty = edt(project::captureDirtyState);
			CalendarDialogBox modal = direct(app);
			hours(app.robot(), modal, 5);
			edt(() -> {
				app.manager().getCurrentFrame().statusBar.setMessage(null);
				factory.addClosingProject(project.getUniqueId());
				return null;
			});
			try {
				button(app.robot(), modal, true);
				awaitRejected(app);
				assertSame(original, edt(project::getCalendarOption));
				assertSame(defaults, CalendarOption.getDefaultInstance());
				assertEquals(dirty, edt(project::captureDirtyState));
			} finally {
				factory.removeClosingProject(project.getUniqueId());
			}

			edt(() -> { project.setDirty(false); project.setGroupDirty(false); return null; });
			close(app.manager(), project);
			assertNull(edt(app.manager()::getCurrentFrame));
			// Call the production direct route on the empty window (it may not render a Project ribbon).
			SwingUtilities.invokeLater(app.manager()::doCalendarOptionsDialog);
			modal = awaitDialog(CalendarDialogBox.class);
			assertEquals(Messages.getString("CalendarDialogBox.SessionDefaultsTitle"), edt(modal::getTitle));
			hours(app.robot(), modal, 5);
			button(app.robot(), modal, true);
			GuiAcceptanceSupport.await(() -> edt(() -> CalendarOption.getDefaultInstance().getHoursPerDay() == 5),
				"no-project OK must apply the session defaults");
			assertNotSame(defaults, CalendarOption.getDefaultInstance());
			assertSame(CalendarOption.getDefaultInstance(), CalendarOption.getInstance());
		} finally {
			if (factory.isProjectClosing(project.getUniqueId())) factory.removeClosingProject(project.getUniqueId());
			CalendarOption.setDefaultInstance(defaults);
			CalendarOption.setInstance(previous);
		}
	}

	private static void awaitRejected(GuiProjectWindow app) throws Exception {
		String warning = Messages.getString("CalendarDialogBox.ProjectNotEditable");
		GuiAcceptanceSupport.await(() -> edt(() ->
			UiComponentWalker.flatten(app.manager().getCurrentFrame().statusBar).stream()
				.anyMatch(c -> c instanceof JLabel label && warning.equals(label.getText()))),
			"the existing document should report the rejected edit");
	}

	@Test
	void importedExactClockAndUnitsSurviveHoursOnlyEditAndNativeReopen(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		CalendarOption previousGlobal = CalendarOption.getInstance();
		LocalTime start = LocalTime.of(8, 30);
		LocalTime finish = LocalTime.of(17, 15);
		DurationDefaults before = new DurationDefaults(450, 2250, 21, TimeUnit.WEEKS, TimeUnit.MINUTES);
		DurationDefaults after = new DurationDefaults(420, 2250, 21, TimeUnit.WEEKS, TimeUnit.MINUTES);
		Project source = fixture("Imported");
		source.setDurationDefaults(before);
		source.setDefaultTimes(start, finish);
		Path original = temp.resolve("original.mpo");
		try (var out = Files.newOutputStream(original)) {
			assertTrue(new MpoFileImporter().saveProject(source, out));
		}
		Project project;
		try (var in = Files.newInputStream(original)) {
			project = new MpoFileImporter().loadProject(in);
		}
		assertEquals(before, project.getDurationDefaults());
		assertEquals(start, project.getDefaultStartTime());
		assertEquals(finish, project.getDefaultFinishTime());

		ProjectFactory.getInstance().addProject(project, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			CalendarDialogBox form = direct(app);
			assertVisibleForm(form, 7.5, "08:30", "17:15");
			hours(app.robot(), form, 7);
			button(app.robot(), form, true);
			assertCurrent(project, 420, start, finish);
			assertEquals(after, edt(project::getDurationDefaults));

			GraphicManager manager = app.manager();
			Path target = temp.resolve("edited.mpo");
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String old, Object parent) {
					return save ? target.toString() : null;
				}
			});
			assertTrue(edt(() -> manager.saveLocalProject(true)));
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(target)
				&& edt(() -> !project.isDirty() && !manager.getJobQueue().hasExecutingJobs()),
				"desktop Save As did not complete");
			close(manager, project);
			edt(() -> { manager.openLocalProjectsSequentially(new String[] { target.toString() }); return null; });
			GuiAcceptanceSupport.await(() -> edt(() -> {
				DocumentFrame frame = manager.findFrameForProjectFile(target.toString());
				return frame != null && frame == manager.getCurrentFrame() && !manager.getJobQueue().hasExecutingJobs();
			}), "desktop reopen of the saved native document did not complete");
			Project reopened = edt(() -> manager.getCurrentFrame().getProject());
			assertNotSame(project, reopened);
			assertEquals(after, edt(reopened::getDurationDefaults));
			assertEquals(start, edt(reopened::getDefaultStartTime));
			assertEquals(finish, edt(reopened::getDefaultFinishTime));
			form = direct(app);
			assertVisibleForm(form, 7, "08:30", "17:15");
			button(app.robot(), form, false);
			close(manager, reopened);
		} finally {
			CalendarOption.setInstance(previousGlobal);
		}
	}

	private static void assertVisibleForm(CalendarDialogBox form, double daily, String start, String end) {
		edt(() -> {
			assertEquals(daily, form.getForm().getHoursPerDay().doubleValue());
			assertEquals(37.5, form.getForm().getHoursPerWeek().doubleValue());
			assertEquals(start, form.getForm().getStartTime());
			assertEquals(end, form.getForm().getEndTime());
			return null;
		});
	}

	private static void assertCurrent(Project project, double minutes, LocalTime start, LocalTime end) {
		edt(() -> {
			assertEquals(minutes, project.getDurationDefaults().minutesPerDay());
			assertEquals(minutes / 60, project.getCalendarOption().getHoursPerDay());
			assertEquals(start, project.getDefaultStartTime());
			assertEquals(end, project.getDefaultFinishTime());
			assertSame(project.getCalendarOption(), CalendarOption.getInstance());
			return null;
		});
	}

	private static Project fixture(String name) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setName(name);
		project.initialize(false, false);
		project.createScriptedTask().setName("Calendar options fixture");
		return project;
	}

	private static CalendarDialogBox direct(GuiProjectWindow app) throws Exception {
		command(app, "RibbonCalendarOptions");
		return awaitDialog(CalendarDialogBox.class);
	}

	private static CalendarDialogBox nested(GuiProjectWindow app, ChangeWorkingTimeDialogBox outer) throws Exception {
		click(app.robot(), GuiAcceptanceSupport.findShowingButtonByText(outer,
			Messages.getString("ChangeWorkingTimeDialogBox.Options")));
		return awaitDialog(CalendarDialogBox.class);
	}

	private static void command(GuiProjectWindow app, String id) throws Exception {
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(app.window(),
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ProjectRibbonTask.title"));
		if (!edt(tab::isSelected)) click(app.robot(), tab);
		GuiAcceptanceSupport.await(() -> edt(tab::isSelected), "the Project ribbon did not select");
		AbstractButton item = RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), id);
		assertNotNull(item, "the command was not visible: " + id);
		click(app.robot(), item);
	}

	private static <T extends Window> T awaitDialog(Class<T> type) throws Exception {
		GuiAcceptanceSupport.await(() -> edt(() -> showing(type) != null), type.getSimpleName() + " did not show");
		return edt(() -> showing(type));
	}

	private static <T extends Window> T showing(Class<T> type) {
		return Arrays.stream(Window.getWindows()).filter(type::isInstance).map(type::cast)
			.filter(Window::isShowing).findFirst().orElse(null);
	}

	private static void hours(Robot robot, CalendarDialogBox form, int value) throws Exception {
		JSpinner field = edt(() -> UiComponentWalker.flatten(form).stream()
			.filter(JSpinner.class::isInstance).map(JSpinner.class::cast)
			.filter(spinner -> spinner.isShowing()
				&& ((Number) ((SpinnerNumberModel) spinner.getModel()).getMaximum()).intValue() == 24)
			.findFirst().orElseThrow());
		editNumber(robot, edt(() -> ((JSpinner.DefaultEditor) field.getEditor()).getTextField()), value);
		key(robot, KeyEvent.VK_TAB);
		GuiAcceptanceSupport.await(() -> edt(() -> ((Number) field.getValue()).doubleValue() == value),
			"the hours spinner did not commit typed digits");
	}

	private static void clocks(Robot robot, CalendarDialogBox form, int start, int end) throws Exception {
		var clocks = edt(() -> UiComponentWalker.flatten(form).stream()
			.filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> field.isShowing() && !(field instanceof JFormattedTextField)).toList());
		assertEquals(2, clocks.size());
		editNumber(robot, clocks.get(0), start);
		editNumber(robot, clocks.get(1), end);
	}

	private static void editNumber(Robot robot, JTextField field, int value) throws Exception {
		click(robot, field);
		GuiAcceptanceSupport.await(() -> edt(field::isFocusOwner), "the clicked editor did not focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		try {
			key(robot, KeyEvent.VK_A);
		} finally {
			robot.keyRelease(KeyEvent.VK_CONTROL);
		}
		String digits = Integer.toString(value);
		for (char digit : digits.toCharArray()) key(robot, KeyEvent.VK_0 + digit - '0');
		GuiAcceptanceSupport.await(() -> edt(() -> digits.equals(field.getText())), "the editor did not receive typed digits");
	}

	private static void click(Robot robot, java.awt.Component component) throws Exception {
		// An X11 sync on the whole desktop can stall with two application-modal loops open.
		GuiAcceptanceSupport.await(() -> edt(() -> component.isShowing() && component.isEnabled()),
			"the physical control is not ready");
		var bounds = WindowAcceptanceAssertions.boundsOnScreen(component);
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		GuiAcceptanceSupport.await(() -> edt(() -> {
			var point = component.getMousePosition();
			return point != null && component.contains(point);
		}), "the physical pointer did not reach the control: " + component.getClass().getSimpleName());
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void key(Robot robot, int code) {
		robot.keyPress(code);
		robot.keyRelease(code);
	}

	private static void button(Robot robot, Window modal, boolean ok) throws Exception {
		click(robot, GuiAcceptanceSupport.findShowingButtonByText(modal,
			Messages.getString(ok ? "ButtonText.OK" : "ButtonText.Cancel")));
		GuiAcceptanceSupport.await(() -> edt(() -> !modal.isShowing()), "the modal did not close");
	}

	private static void close(GraphicManager manager, Project project) throws Exception {
		edt(() -> { manager.closeProject(project); return null; });
		GuiAcceptanceSupport.await(() -> edt(() -> manager.getFrameForProject(project) == null), "the project did not close");
	}

	private static <T> T edt(Callable<T> action) {
		FutureTask<T> task = new FutureTask<>(action);
		try {
			SwingUtilities.invokeAndWait(task);
			return task.get();
		} catch (ExecutionException e) {
			if (e.getCause() instanceof Error error) throw error;
			throw new IllegalStateException(e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		} catch (java.lang.reflect.InvocationTargetException e) {
			throw new IllegalStateException(e.getCause());
		}
	}
}
