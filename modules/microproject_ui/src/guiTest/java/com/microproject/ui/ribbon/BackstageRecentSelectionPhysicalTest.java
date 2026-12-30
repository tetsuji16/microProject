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
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.util.SwingUiDispatcher;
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
  JFrame frame=SwingUiDispatcher.callAndWait(() -> new JFrame("Backstage recent selection QA"));
  AtomicReference<JList<?>> listRef=new AtomicReference<>();
  try {
   SwingUtilities.invokeAndWait(() -> {
    JPanel page=home ? new BackstageHomePage(new JButton("New"),entries,calls::add,k->k)
     : new BackstageOpenPage(entries,new JButton("Recent"),new JButton("Browse"),calls::add,k->k);
    frame.setContentPane(page);
    frame.setSize(900,630); frame.setLocationRelativeTo(null); frame.setAlwaysOnTop(true); frame.setVisible(true);
    listRef.set(find(page)); assertNotNull(listRef.get());
    listRef.get().requestFocusInWindow();
   });
   var list=listRef.get();
   Robot robot=new GuiRobot();
   robot.setAutoDelay(60);
   GuiAcceptanceSupport.activateAndAwaitRenderedWindow(frame, list, robot, true, "recent files");
   SwingUtilities.invokeAndWait(() -> list.requestFocusInWindow());
   GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == list,
    "recent list must own keyboard focus before physical input");
   GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "recent list focus");
   SwingUtilities.invokeAndWait(() -> { assertTrue(list.isFocusOwner()); assertTrue(list.isSelectionEmpty()); });
   key(robot,KeyEvent.VK_ENTER);
   SwingUtilities.invokeAndWait(() -> assertEquals(0,calls.size()));
   key(robot,KeyEvent.VK_DOWN);
   SwingUtilities.invokeAndWait(() -> assertEquals(0,list.getSelectedIndex()));
   robot.keyPress(KeyEvent.VK_SHIFT); key(robot,KeyEvent.VK_DOWN); robot.keyRelease(KeyEvent.VK_SHIFT);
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
  } finally { SwingUtilities.invokeAndWait(frame::dispose); }
 }
 private static void key(Robot r,int k){r.keyPress(k);r.keyRelease(k);r.waitForIdle();}
 private static void click(Robot r,int x,int y,int b){r.mouseMove(x,y);r.mousePress(b);r.mouseRelease(b);r.waitForIdle();}
 private static JList<?> find(Container p){
  for(Component c:p.getComponents()){ if(c instanceof JList<?> l)return l; if(c instanceof Container q){var l=find(q); if(l!=null)return l;} }
  return null;
 }
}
