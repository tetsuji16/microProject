/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.util.SwingUiDispatcher.callAndWait;
import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import javax.swing.*;
import org.junit.jupiter.api.*;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.task.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ui.testsupport.*;
import com.microproject.ui.view.spreadsheet.*;
import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

class SaveActiveEditorGuiAcceptanceTest {
    MainRibbonFrame window;
    GraphicManager manager;
    Path file;
    boolean previous;
    @AfterEach void clean() throws Exception {
        if(manager!=null) SwingUtilities.invokeAndWait(manager::cleanUp);
        if(window!=null) SwingUtilities.invokeAndWait(window::dispose);
        if(file!=null) Files.deleteIfExists(file);
        Environment.setNewLook(previous);
    }
    @Test void asciiKeyboard() throws Exception { save("ascii",false); }
    @Test void committedJapaneseQat() throws Exception { save("ime",true); }
    @Test void committedJapaneseKeyboard() throws Exception { save("ime",false); }
    @Test void preeditKeyboardRefusesSave() throws Exception { save("preedit",false); }
    private void save(String input,boolean qat)throws Exception{
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),"desktop");
        previous=Environment.isNewLook();Environment.setNewLook(true);
        file=Files.createTempFile("active-edit-save-", ".mpo");
        var undo=new DataFactoryUndoController();
        Project p=Project.createProject(ResourcePool.createRourcePool("Save edit",undo),undo);
        p.initialize(false,false);p.setName("Save active edit");p.setFileName(file.toString());
        NormalTask a=p.createScriptedTask();a.setName("元の名称");
        NormalTask b=p.createScriptedTask();b.setName("次工程");
        try(OutputStream out=Files.newOutputStream(file)){assertTrue(new MpoFileImporter().saveProject(p,out));}
        DocumentFrame[] doc=new DocumentFrame[1];
        SwingUtilities.invokeAndWait(()->{
            window=new MainRibbonFrame("Save active edit",null);
            manager=new GraphicManager(window);window.setGraphicManager(manager);manager.initView();
            doc[0]=manager.addProjectFrame(p);
            window.setSize(1200,700);window.setVisible(true);window.toFront();
        });
        GuiAcceptanceSupport.await(()->callAndWait(()->doc[0].getActiveSpreadSheet()!=null&&doc[0].getActiveSpreadSheet().isShowing()&&row(doc[0].getActiveSpreadSheet(),a)>=0),"task sheet ready");
        SpreadSheet sheet=callAndWait(doc[0]::getActiveSpreadSheet);
        var robot=new GuiRobot();robot.setAutoDelay(70);
        int col=callAndWait(()->{for(int c=0;c<sheet.getColumnCount();c++)if(sheet.isNameFieldColumn(c))return c;return -1;});
        assertTrue(col>=0);
        JTextField companion=edit(robot,sheet,callAndWait(()->row(sheet,b)),col);
        key(robot,KeyEvent.VK_B);
        GuiAcceptanceSupport.await(()->callAndWait(()->"b".equals(companion.getText())),"companion text");
        key(robot,KeyEvent.VK_ENTER);
        GuiAcceptanceSupport.await(()->callAndWait(()->"b".equals(b.getName())&&p.isGroupDirty()&&!sheet.isEditing()),"companion committed");
        JTextField editor=edit(robot,sheet,callAndWait(()->row(sheet,a)),col);
        String expected=input.equals("ascii")?"a":input.equals("ime")?"保存":"ほぞん";
        if(input.equals("ascii"))key(robot,KeyEvent.VK_A);
        else {
            ime(editor,"ほぞん",0);
            GuiAcceptanceSupport.await(()->callAndWait(()->"ほぞん".equals(editor.getText())&&ImeTextInputSupport.isCompositionActive(editor)),"preedit");
            if(input.equals("ime"))ime(editor,expected,expected.length());
        }
        GuiAcceptanceSupport.await(()->callAndWait(()->expected.equals(editor.getText())&&(input.equals("preedit")==ImeTextInputSupport.isCompositionActive(editor))),"editor reported expected text and composition");
        assertEquals("元の名称",callAndWait(a::getName));
        byte[] old=Files.readAllBytes(file);
        if(qat){
            var button=RibbonGuiSupport.findVisibleOrExpand(robot,window,"RibbonTopBarSaveProject");
            assertTrue(callAndWait(button::isEnabled));
            click(robot,button);
        }else ctrl(robot,KeyEvent.VK_S);
        if(input.equals("preedit")){
            // wait for an erroneously queued save to land: no partial write permitted
            for(int i=0;i<30;i++){robot.delay(150);robot.waitForIdle();}
            assertArrayEquals(old,Files.readAllBytes(file),"preedit must refuse saving");
            assertTrue(callAndWait(p::isGroupDirty));
            assertEquals("元の名称",callAndWait(a::getName));
            assertTrue(callAndWait(()->sheet.isEditing()&&ImeTextInputSupport.isCompositionActive(editor)));
            return;
        }
        GuiAcceptanceSupport.await(()->{try{return !Arrays.equals(old,Files.readAllBytes(file))&&!callAndWait(p::isGroupDirty);}catch(IOException e){return false;}},"actual save completed");
        Project reopened;
        try(InputStream in=Files.newInputStream(file)){reopened=new MpoFileImporter().loadProject(in);}
        String persisted=reopened.getTaskList().stream().filter(t->t.getUniqueId()==a.getUniqueId()).findFirst().orElseThrow().getName();
        String persistedB=reopened.getTaskList().stream().filter(t->t.getUniqueId()==b.getUniqueId()).findFirst().orElseThrow().getName();
        System.out.println("Save diagnostic "+input+" qat="+qat+" persisted="+persisted+" model="+a.getName()+" companion="+persistedB+" editing="+sheet.isEditing());
        assertEquals("b",persistedB,"intended document saved");
        assertEquals(expected,persisted,"save must include visible committed input");
        assertEquals(expected,callAndWait(a::getName));
        assertFalse(callAndWait(sheet::isEditing));
        assertSame(doc[0],callAndWait(manager::getCurrentFrame));
    }
    private static int row(SpreadSheet sheet,NormalTask task){
        for(int i=0;i<sheet.getRowCount();i++)if(((SpreadSheetModel)sheet.getModel()).getNodeForDisplayRow(i)!=null&&((SpreadSheetModel)sheet.getModel()).getNodeForDisplayRow(i).getImpl()==task)return i;
        return -1;
    }
    private static JTextField edit(Robot r,SpreadSheet s,int row,int col)throws Exception{
        var p=callAndWait(()->{Rectangle b=s.getCellRect(row,col,true);Point x=s.getLocationOnScreen();x.translate(b.x+b.width/2,b.y+b.height/2);return x;});
        r.mouseMove(p.x,p.y);r.mousePress(InputEvent.BUTTON1_DOWN_MASK);r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        GuiAcceptanceSupport.await(()->callAndWait(()->s.getSelection().getActiveRow()==row&&s.getSelection().getActiveColumn()==col),"selection");
        key(r,KeyEvent.VK_F2);
        GuiAcceptanceSupport.await(()->callAndWait(()->s.isCellEditing(row,col)&&KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextField),"editor focus");
        JTextField f=callAndWait(()->(JTextField)KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
        ctrl(r,KeyEvent.VK_A);
        GuiAcceptanceSupport.await(()->callAndWait(()->f.getText().equals(f.getSelectedText())),"selected text");
        return f;
    }
    private static void ime(JTextField f,String text,int committed) {
        var a=new java.text.AttributedString(text);
        if(committed<text.length())a.addAttribute(java.awt.font.TextAttribute.INPUT_METHOD_HIGHLIGHT,java.awt.im.InputMethodHighlight.UNSELECTED_RAW_TEXT_HIGHLIGHT,committed,text.length());
        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new InputMethodEvent(f,InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,a.getIterator(),committed,committed==text.length()?null:java.awt.font.TextHitInfo.leading(text.length()-committed),null));
    }
    private static void key(Robot r,int k){r.keyPress(k);r.keyRelease(k);r.waitForIdle();}
    private static void ctrl(Robot r,int k){r.keyPress(KeyEvent.VK_CONTROL);try{key(r,k);}finally{r.keyRelease(KeyEvent.VK_CONTROL);}r.waitForIdle();}
    private static void click(Robot r,Component c){var p=callAndWait(()->{Point x=c.getLocationOnScreen();x.translate(c.getWidth()/2,c.getHeight()/2);return x;});r.mouseMove(p.x,p.y);r.mousePress(InputEvent.BUTTON1_DOWN_MASK);r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);r.waitForIdle();}
}
