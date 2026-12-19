package com.microproject.ui.ribbon;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import com.microproject.application.RecentProjectStore;
import com.microproject.ui.ribbon.backstage.BackstageHomePage;
import com.microproject.ui.ribbon.backstage.BackstageOpenPage;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Physical keyboard and pointer coverage for the shared Home and Open recent list. */
class BackstageRecentSelectionPhysicalTest {
 @Test void home() throws Exception { exercise(true); }
 @Test void open() throws Exception { exercise(false); }
 private void exercise(boolean home) throws Exception {
  var entries= List.of("alpha","beta","gamma").stream().map(name -> new RecentProjectStore.Entry(
   Path.of(name + ".mpo").toAbsolutePath(), 1L, false, true)).toList();
  var calls=new ArrayList<RecentProjectStore.Entry>();
  AtomicReference<JFrame> frameRef=new AtomicReference<>();
  AtomicReference<JList<?>> listRef=new AtomicReference<>();
  try {
   SwingUtilities.invokeAndWait(() -> {
    JFrame frame=new JFrame("Backstage recent selection QA");
    frameRef.set(frame);
    JPanel page=home ? new BackstageHomePage(new JButton("New"),entries,calls::add,k->k)
     : new BackstageOpenPage(entries,new JButton("Recent"),new JButton("Browse"),calls::add,k->k);
    frame.setContentPane(page);
    frame.setSize(900,630); frame.setLocationRelativeTo(null); frame.setAlwaysOnTop(true); frame.setVisible(true);
    listRef.set(find(page)); assertNotNull(listRef.get());
   });
   var frame=frameRef.get();
   var list=listRef.get();
   Robot robot=new GuiRobot();
   robot.setAutoDelay(60);
   GuiAcceptanceSupport.awaitLaidOut(frame, "Backstage fixture did not lay out", list);
   Point[] titleBar=new Point[1];
   SwingUtilities.invokeAndWait(() -> {
    Point origin=frame.getLocationOnScreen();
    titleBar[0]=new Point(origin.x + 40, origin.y + Math.max(4, frame.getInsets().top / 2));
   });
   // Activate through the real window chrome, not a list click that could select a row.
   click(robot,titleBar[0].x,titleBar[0].y,InputEvent.BUTTON1_DOWN_MASK);
   GuiAcceptanceSupport.await(() -> onEdt(frame::isActive), "Backstage fixture did not become the active window");
   SwingUtilities.invokeAndWait(list::requestFocusInWindow);
   awaitListFocus(frame,list,"before the no-selection Enter");
   SwingUtilities.invokeAndWait(() -> assertTrue(list.isSelectionEmpty()));
   key(robot,KeyEvent.VK_ENTER);
   SwingUtilities.invokeAndWait(() -> assertEquals(0,calls.size()));
   awaitListFocus(frame,list,"after Enter; no row should open");
   key(robot,KeyEvent.VK_DOWN);
   GuiAcceptanceSupport.await(() -> onEdt(() -> list.getSelectedIndex()==0),
    "one physical Down in the focused recent list must select its first row");
   SwingUtilities.invokeAndWait(() -> assertArrayEquals(new int[]{0},list.getSelectedIndices()));
   robot.keyPress(KeyEvent.VK_SHIFT);
   try { key(robot,KeyEvent.VK_DOWN); }
   finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
   robot.waitForIdle();
   SwingUtilities.invokeAndWait(() -> assertArrayEquals(new int[]{1},list.getSelectedIndices()));
   key(robot,KeyEvent.VK_ENTER);
   SwingUtilities.invokeAndWait(() -> assertEquals(List.of(entries.get(1)),calls));
   int[] coords=new int[6];
   SwingUtilities.invokeAndWait(() -> {
    Point p=list.getLocationOnScreen(); Rectangle a=list.getCellBounds(0,0); Rectangle c=list.getCellBounds(2,2);
    assertTrue(list.getHeight() > c.y + c.height + 5, "visible blank region required");
    coords[0]=p.x+20; coords[1]=p.y+a.y+10; coords[2]=p.x+20; coords[3]=p.y+c.y+c.height+5; coords[4]=p.x+20; coords[5]=p.y+c.y+10;
   });
   click(robot,coords[0],coords[1],InputEvent.BUTTON3_DOWN_MASK);
   click(robot,coords[2],coords[3],InputEvent.BUTTON1_DOWN_MASK);
   SwingUtilities.invokeAndWait(() -> assertEquals(1,calls.size()));
   // A blank click may change Swing's lead row without running the open command.
   // Establish a different selected row before exercising Ctrl-click (not Ctrl-deselect).
   key(robot,KeyEvent.VK_HOME);
   SwingUtilities.invokeAndWait(() -> assertArrayEquals(new int[]{0},list.getSelectedIndices()));
   robot.keyPress(KeyEvent.VK_CONTROL);
   try { click(robot,coords[4],coords[5],InputEvent.BUTTON1_DOWN_MASK); }
   finally { robot.keyRelease(KeyEvent.VK_CONTROL); }
   robot.waitForIdle();
   SwingUtilities.invokeAndWait(() -> assertArrayEquals(new int[]{2},list.getSelectedIndices()));
   SwingUtilities.invokeAndWait(() -> assertEquals(List.of(entries.get(1),entries.get(2)),calls));
  } finally {
   if (frameRef.get()!=null) SwingUtilities.invokeAndWait(frameRef.get()::dispose);
  }
 }
 private static boolean onEdt(java.util.function.BooleanSupplier predicate) {
  if (SwingUtilities.isEventDispatchThread()) return predicate.getAsBoolean();
  var result=new java.util.concurrent.FutureTask<Boolean>(predicate::getAsBoolean);
  try {
   SwingUtilities.invokeAndWait(result);
   return result.get();
  } catch (InterruptedException e) {
   Thread.currentThread().interrupt();
   throw new AssertionError("Interrupted while reading Backstage focus",e);
  } catch (java.lang.reflect.InvocationTargetException | java.util.concurrent.ExecutionException e) {
   throw new AssertionError("Could not read Backstage state on the EDT",e);
  }
 }
 private static void awaitListFocus(JFrame frame,JList<?> list,String stage) throws Exception {
  GuiAcceptanceSupport.await(() -> onEdt(() -> frame.isActive() && frame.isFocused() && list.isFocusOwner()),
   "Backstage recent list did not own keyboard focus " + stage);
 }
 private static void key(Robot r,int k){r.keyPress(k);r.keyRelease(k);r.waitForIdle();}
 private static void click(Robot r,int x,int y,int b){r.mouseMove(x,y);r.mousePress(b);r.mouseRelease(b);r.waitForIdle();}
 private static JList<?> find(Container p){
  for(Component c:p.getComponents()){ if(c instanceof JList<?> l)return l; if(c instanceof Container q){var l=find(q); if(l!=null)return l;} }
  return null;
 }
}
