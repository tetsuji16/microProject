package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import javax.swing.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.ResourceInformationDialog;
import com.microproject.ui.testsupport.*;
import com.microproject.ui.view.views.ResourceView;

class ResourceInformationCancelGuiAcceptanceTest {
	@Test @GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void notesCancelPreservesCanonicalResourceAndMpoThenOkHasOneUndo(@TempDir Path dir) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		try(var fixture=RibbonCommandGuiFixture.open(2)) {
			var project=fixture.manager.getCurrentFrame().getProject();
			Resource resource=project.getResourcePool().getResourceList().stream().filter(r -> r.getName().equals("Ribbon acceptance resource 1")).findFirst().orElseThrow();
			resource.setNotes("prior notes"); resource.setInitials("original");
			var original=dir.resolve("original.mpo"); try(var os=Files.newOutputStream(original)){assertTrue(new MpoFileImporter().saveProject(project,os));}
			byte[] originalBytes=Files.readAllBytes(original);
			SwingUtilities.invokeAndWait(() -> { project.setGroupDirty(false); project.getUndoController().discardAllEdits(); });
			var resources=fixture.showCommand("RibbonResources");
			if(!fixture.isSelected(resources)) RibbonGuiSupport.clickSplitPrimary(fixture.robot,resources);
			GuiAcceptanceSupport.await(() -> fixture.manager.getCurrentFrame().getActiveTopView() instanceof ResourceView,"resource sheet did not activate");
			fixture.clickRow(0);
			var dialog=open(fixture); var tabs=find(dialog,JTabbedPane.class,null);
			select(fixture.robot,tabs,tabs.indexOfTab(Messages.getString("ResourceInformationDialog.Notes")));
			var area=find(tabs.getSelectedComponent(),JTextArea.class,null); assertEquals("prior notes",area.getText());
			replace(fixture,area,"cancelled"); fixture.click(GuiAcceptanceSupport.findShowingButtonByText(dialog,Messages.getString("ButtonText.Cancel")));
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(),"Resource Information did not close");
			assertEquals("prior notes",resource.getNotes(),"Cancel altered the actual resource");
			assertFalse(project.getUndoController().canUndo(),"Cancel left a resource edit in undo history");
			assertFalse(project.needsSaving(),"Cancel must not mark a previously clean project dirty");
			assertFalse(project.getUndoController().canRedo(),"Cancel left a resource edit to redo");
			assertEquals("prior notes",reload(project).getResourcePool().getResourceList().stream().filter(r -> r.getName().equals(resource.getName())).findFirst().orElseThrow().getNotes());
			assertArrayEquals(originalBytes,Files.readAllBytes(original));
			var accepted=open(fixture); var tabs2=find(accepted,JTabbedPane.class,null);
			select(fixture.robot,tabs2,tabs2.indexOfTab(Messages.getString("ResourceInformationDialog.General")));
			var initials=find(tabs2.getSelectedComponent(),JTextField.class,"original"); assertNotNull(initials);
			replace(fixture,initials,"accepted"); fixture.click(GuiAcceptanceSupport.findShowingButtonByText(accepted,Messages.getString("ButtonText.OK")));
			GuiAcceptanceSupport.await(() -> !accepted.isShowing(),"OK did not close"); assertEquals("accepted",resource.getInitials());
			var undo=findNamedButton(fixture.window,"RibbonTopBarUndo"); assertNotNull(undo); fixture.click(undo); GuiAcceptanceSupport.await(() -> "original".equals(resource.getInitials()),"Undo did not restore initials");
			assertFalse(project.getUndoController().canUndo(),"one acceptance should create one edit");
			var redo=findNamedButton(fixture.window,"RibbonTopBarRedo"); assertNotNull(redo); fixture.click(redo);
			GuiAcceptanceSupport.await(() -> "accepted".equals(resource.getInitials()),"Redo did not restore accepted initials");
			assertEquals("accepted",reload(project).getResourcePool().getResourceList().stream().filter(r -> r.getName().equals(resource.getName())).findFirst().orElseThrow().getInitials());
			Path saved=dir.resolve("confirmed.mpo");
			try(var stream=Files.newOutputStream(saved)){assertTrue(new MpoFileImporter().saveProject(project,stream));}
			checkInIndependentJvm(dir,saved,resource.getName(),"prior notes","accepted");
		}
	}
	@Test @GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void typingSurvivesAnotherWindowsEditAndClosingTheWindowDiscardsTheDraft() throws Exception {
		// #2492: an edit of the same resource elsewhere must not wipe the memo being typed, and closing the
		// window (Alt+F4, the title bar) discards a staged memo just like Cancel.
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		try(var fixture=RibbonCommandGuiFixture.open(2)) {
			var project=fixture.manager.getCurrentFrame().getProject();
			Resource resource=project.getResourcePool().getResourceList().stream().filter(r -> r.getName().equals("Ribbon acceptance resource 1")).findFirst().orElseThrow();
			resource.setNotes("prior notes");
			SwingUtilities.invokeAndWait(() -> { project.setGroupDirty(false); project.getUndoController().discardAllEdits(); });
			var resources=fixture.showCommand("RibbonResources");
			if(!fixture.isSelected(resources)) RibbonGuiSupport.clickSplitPrimary(fixture.robot,resources);
			GuiAcceptanceSupport.await(() -> fixture.manager.getCurrentFrame().getActiveTopView() instanceof ResourceView,"resource sheet did not activate");
			fixture.clickRow(0);
			var dialog=open(fixture); var tabs=find(dialog,JTabbedPane.class,null);
			select(fixture.robot,tabs,tabs.indexOfTab(Messages.getString("ResourceInformationDialog.Notes")));
			var area=find(tabs.getSelectedComponent(),JTextArea.class,null); assertEquals("prior notes",area.getText());
			replace(fixture,area,"typed draft");
			// The resource sheet edits the same resource while the memo is still being typed.
			SwingUtilities.invokeAndWait(() -> {
				var outline=project.getResourcePool().getResourceOutline();
				try { outline.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.group"),outline.search(resource),
					this,"elsewhere",null,com.microproject.node.model.NodeModel.NORMAL); }
				catch (com.microproject.field.FieldParseException e) { throw new AssertionError(e); }
			});
			fixture.robot.waitForIdle();
			assertEquals("elsewhere",resource.getGroup());
			assertEquals("typed draft",area.getText(),"an edit elsewhere wiped the memo being typed");
			select(fixture.robot,tabs,tabs.indexOfTab(Messages.getString("ResourceInformationDialog.General")));
			assertEquals("prior notes",resource.getNotes(),"a staged memo escaped before OK");
			SwingUtilities.invokeAndWait(() -> dialog.dispatchEvent(new WindowEvent(dialog,WindowEvent.WINDOW_CLOSING)));
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(),"closing the window did not hide Resource Information");
			assertEquals("prior notes",resource.getNotes(),"closing the window applied the memo");
			var reopened=open(fixture); var tabs2=find(reopened,JTabbedPane.class,null);
			select(fixture.robot,tabs2,tabs2.indexOfTab(Messages.getString("ResourceInformationDialog.Notes")));
			assertEquals("prior notes",find(tabs2.getSelectedComponent(),JTextArea.class,null).getText(),"the discarded memo came back");
			fixture.click(GuiAcceptanceSupport.findShowingButtonByText(reopened,Messages.getString("ButtonText.OK")));
			GuiAcceptanceSupport.await(() -> !reopened.isShowing(),"OK did not close");
			assertEquals("prior notes",resource.getNotes(),"OK after reopening applied the discarded memo");
			assertEquals("elsewhere",resource.getGroup());
		}
	}
	private static AbstractButton findNamedButton(Component root,String name) {
		if(root instanceof AbstractButton b && name.equals(b.getName()) && b.isShowing()) return b;
		if(root instanceof Container c) for(Component ch:c.getComponents()){var b=findNamedButton(ch,name); if(b!=null)return b;}
		return null;
	}
	@org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void simultaneousResourceDialogsDoNotCancelPeerWork(boolean sharedPool) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		try(var fixture=RibbonCommandGuiFixture.open(2)) {
			var firstProject=fixture.manager.getCurrentFrame().getProject();
			var first=firstProject.getResourcePool().getResourceList().stream().filter(r -> "Ribbon acceptance resource 1".equals(r.getName())).findFirst().orElseThrow();
			var peerUndo=new com.microproject.undo.DataFactoryUndoController();
			var projectB=sharedPool ? firstProject : Project.createProject(com.microproject.model.resource.ResourcePool.createRourcePool("independent",peerUndo),peerUndo);
			if(!sharedPool) projectB.initialize(false,false);
			var other=sharedPool ? firstProject.getResourcePool().getResourceList().stream().filter(r -> "Ribbon acceptance resource 2".equals(r.getName())).findFirst().orElseThrow() : projectB.getResourcePool().createScriptedResource();
			other.setName("separate resource"); if(!sharedPool) other.setUniqueId(first.getUniqueId());
			first.setNotes("original a"); other.setNotes("original b");
			SwingUtilities.invokeAndWait(() -> { firstProject.getUndoController().discardAllEdits(); projectB.getUndoController().discardAllEdits(); });
			var view=fixture.showCommand("RibbonResources");
			if(!fixture.isSelected(view)) RibbonGuiSupport.clickSplitPrimary(fixture.robot,view);
			GuiAcceptanceSupport.await(() -> fixture.manager.getCurrentFrame().getActiveTopView() instanceof ResourceView,"resource view not selected");
			fixture.clickRow(0); var dialogA=open(fixture); var tabsA=find(dialogA,JTabbedPane.class,null);
			select(fixture.robot,tabsA,tabsA.indexOfTab(Messages.getString("ResourceInformationDialog.Notes")));
			var inputA=find(tabsA.getSelectedComponent(),JTextArea.class,null); replace(fixture,inputA,"pending");
			var firstGeneral=tabsA.indexOfTab(Messages.getString("ResourceInformationDialog.General"));
			select(fixture.robot,tabsA,firstGeneral); // flush focus just as a real user would
			assertEquals("original a",first.getNotes(),"an unaccepted tab edit must not escape into the shared pool");
			assertFalse(firstProject.getUndoController().canUndo());
			// An unrelated independent Resource Information window, not a reused Swing component.
			var peer=new ResourceInformationDialog[1]; SwingUtilities.invokeAndWait(() -> {
				peer[0]=ResourceInformationDialog.getInstance(fixture.window,other);
				peer[0].pack(); peer[0].setLocationRelativeTo(fixture.window); peer[0].setVisible(true);
			});
			try {
				var tabsB=find(peer[0],JTabbedPane.class,null); select(fixture.robot,tabsB,tabsB.indexOfTab(Messages.getString("ResourceInformationDialog.Notes")));
				var inputB=find(tabsB.getSelectedComponent(),JTextArea.class,null); replace(fixture,inputB,"confirmed");
				fixture.click(GuiAcceptanceSupport.findShowingButtonByText(peer[0],Messages.getString("ButtonText.OK")));
				GuiAcceptanceSupport.await(() -> !peer[0].isShowing(),"peer OK did not close");
				assertEquals("confirmed",other.getNotes()); assertEquals("original a",first.getNotes());
				SwingUtilities.invokeAndWait(dialogA::toFront);
				select(fixture.robot,tabsA,tabsA.indexOfTab(Messages.getString("ResourceInformationDialog.Notes")));
				assertEquals("pending",inputA.getText(),"rerender must retain only A's private field");
				fixture.click(GuiAcceptanceSupport.findShowingButtonByText(dialogA,Messages.getString("ButtonText.Cancel")));
				GuiAcceptanceSupport.await(() -> !dialogA.isShowing(),"A Cancel did not close");
				assertEquals("original a",first.getNotes()); assertEquals("confirmed",other.getNotes());
				assertTrue(projectB.getUndoController().canUndo()); if(!sharedPool) assertFalse(firstProject.getUndoController().canUndo());
				SwingUtilities.invokeAndWait(() -> projectB.getUndoController().undo()); assertEquals("original b",other.getNotes());
				assertFalse(projectB.getUndoController().canUndo()); assertTrue(projectB.getUndoController().canRedo());
				SwingUtilities.invokeAndWait(() -> projectB.getUndoController().redo()); assertEquals("confirmed",other.getNotes());
				var peerReopened=reload(projectB); assertEquals("confirmed",peerReopened.getResourcePool().getResourceList().stream().filter(r -> "separate resource".equals(r.getName())).findFirst().orElseThrow().getNotes());
				var aReopened=reload(firstProject); assertEquals("original a",aReopened.getResourcePool().getResourceList().stream().filter(r -> first.getName().equals(r.getName())).findFirst().orElseThrow().getNotes());
			} finally { SwingUtilities.invokeAndWait(peer[0]::dispose); }
		}
	}
	private static ResourceInformationDialog open(RibbonCommandGuiFixture f) throws Exception {
		f.click(f.showCommand("RibbonResourceInformation"));
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows()).anyMatch(w -> w instanceof ResourceInformationDialog && w.isShowing()),"Resource Information not visible");
		return f.visibleResourceInformationDialog();
	}
	private static void checkInIndependentJvm(Path directory, Path saved,String name,String note,String initials) throws Exception {
		var entries=new java.util.LinkedHashSet<String>(java.util.List.of(System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator))));
		for(ClassLoader loader=ResourceInformationCancelGuiAcceptanceTest.class.getClassLoader();loader!=null;loader=loader.getParent())
			if(loader instanceof java.net.URLClassLoader urls) for(var url:urls.getURLs())
				if ("file".equals(url.getProtocol())) entries.add(Path.of(url.toURI()).toString());
		var args=directory.resolve("reopen.args"); String cp=String.join(File.pathSeparator,entries);
		Files.writeString(args,"-cp\n\""+cp.replace("\\","\\\\").replace("\"","\\\"")+"\"\n"+Reopen.class.getName()+"\n");
		var executable=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");
		var log=directory.resolve("reopen.log"); var process=new ProcessBuilder(executable.toString(),"@"+args,saved.toString(),name,note,initials)
			.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS),"fresh-JVM MPO reopen timed out");
			assertEquals(0,process.exitValue(),() -> {try{return Files.readString(log);}catch(IOException e){return e.toString();}});
		} finally { if(process.isAlive()) process.destroyForcibly(); }
	}
	public static class Reopen {
		public static void main(String[] args) throws Exception {
			try(var input=Files.newInputStream(Path.of(args[0]))) {
				var p=new MpoFileImporter().loadProject(input);
				var r=p.getResourcePool().getResourceList().stream().filter(v -> args[1].equals(v.getName())).findFirst().orElseThrow();
				if(!args[2].equals(r.getNotes()) || !args[3].equals(r.getInitials())) throw new AssertionError("Reopened wrong resource values");
			}
		}
	}

	private static Project reload(Project p) throws Exception {
		var out=new ByteArrayOutputStream(); assertTrue(new MpoFileImporter().saveProject(p,out));
		return new MpoFileImporter().loadProject(new ByteArrayInputStream(out.toByteArray()));
	}
	private static void select(Robot robot,JTabbedPane tabs,int i) throws Exception {
		assertTrue(i>=0); var spot=new Point[1]; SwingUtilities.invokeAndWait(() -> {var r=tabs.getBoundsAt(i);var p=new Point(r.x+r.width/2,r.y+r.height/2);SwingUtilities.convertPointToScreen(p,tabs);spot[0]=p;});
		robot.mouseMove(spot[0].x,spot[0].y);robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex()==i,"wrong Information tab");
	}
	private static void replace(RibbonCommandGuiFixture fixture,Component area,String value) throws Exception {
		fixture.click(area); var robot=fixture.robot; robot.keyPress(KeyEvent.VK_CONTROL);robot.keyPress(KeyEvent.VK_A);robot.keyRelease(KeyEvent.VK_A);robot.keyRelease(KeyEvent.VK_CONTROL);
		for(char c:value.toCharArray()){int k=KeyEvent.getExtendedKeyCodeForChar(c);robot.keyPress(k);robot.keyRelease(k);}
		robot.waitForIdle();
	}
	private static <T extends JComponent> T find(Component component,Class<T> klass,String text) {
		if(klass.isInstance(component) && (text==null || component instanceof javax.swing.text.JTextComponent t && text.equals(t.getText())))return klass.cast(component);
		if(component instanceof Container c) for(Component ch:c.getComponents()){var found=find(ch,klass,text);if(found!=null)return found;}
		return null;
	}
}
