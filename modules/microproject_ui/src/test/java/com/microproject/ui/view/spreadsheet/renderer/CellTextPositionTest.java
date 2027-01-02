package com.microproject.ui.view.spreadsheet.renderer;

import static com.microproject.ui.LayoutDiagnostics.describe;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Issue #3135: the text of a task sheet cell stays put when the cell is selected or edited. */
class CellTextPositionTest {
	private static final List<String> FIELDS = List.of("Field.name", "Field.duration", "Field.percentComplete");

	@Test
	void selectingACellDoesNotMoveItsText() throws Exception {
		withTaskSheet(sheet -> {
			for (String field : FIELDS) {
				int column = column(sheet, field);
				Rectangle plain = ink(rendered(sheet, column, false), sheet, column);
				assertEquals(plain, ink(rendered(sheet, column, true), sheet, column), () -> field + describe(sheet));
			}
		});
	}

	@Test
	void editingACellDoesNotMoveItsText() throws Exception {
		withTaskSheet(sheet -> {
			for (String field : FIELDS) {
				int column = column(sheet, field);
				Rectangle plain = ink(rendered(sheet, column, false), sheet, column);
				assertTrue(sheet.editCellAt(0, column), field);
				try {
					Component editor = sheet.getEditorComponent();
					collapseSelection(editor);
					Rectangle editing = ink(editor, sheet, column);
					assertEquals(plain.x, editing.x, 1, field + " left edge");
					assertEquals(plain.y, editing.y, () -> field + " top edge" + describe(editor));
					assertEquals(plain.x + plain.width, editing.x + editing.width, 1, field + " right edge");
				} finally {
					sheet.getCellEditor().cancelCellEditing();
				}
			}
		});
	}


	/** Diagnostic only: actual task-name child baseline, not the outline icon. */
	@Test
	void nameTextBaselineWithRealFonts() throws Exception {
		withTaskSheet(sheet -> {
			var originalFont = sheet.getFont();
			var saved = new java.util.LinkedHashMap<String, Object>();
			String[] fontKeys = {"defaultFont", "Label.font", "TextField.font", "FormattedTextField.font", "Table.font", "Button.font"};
			for (String key : fontKeys) saved.put(key, javax.swing.UIManager.get(key));
			int originalHeight = sheet.getRowHeight(0);
			try {
				var font = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, new java.io.File(System.getProperty("microproject.date.testFontFile"))).deriveFont(12f);
				assertEquals("Noto Sans JP", font.getFamily());
				var cjk = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, new java.io.File(System.getProperty("microproject.date.testFontFile2"))).deriveFont(12f);
				assertEquals("Noto Sans CJK JP", cjk.getFamily());
				var failures = new ArrayList<org.junit.jupiter.api.function.Executable>();
				for (var face : List.of(font,cjk,new java.awt.Font("Dialog",0,12),new java.awt.Font("Dialog",0,16))) {
					for (String key : fontKeys) javax.swing.UIManager.put(key, new javax.swing.plaf.FontUIResource(face));
					SwingUtilities.updateComponentTreeUI(sheet);
					sheet.setFont(face);
					int baseHeight = Math.max(originalHeight, sheet.getFontMetrics(face).getHeight() + 2);
					for (int height : new int[] {baseHeight, baseHeight + 1, baseHeight + 8, baseHeight}) {
						sheet.setRowHeight(0,height);
						int col = column(sheet,"Field.name");
						sheet.getColumnModel().getColumn(col).setWidth(240);
						Rectangle cell=sheet.getCellRect(0,col,false);
						NameCellComponent renderer=(NameCellComponent)rendered(sheet,col,false);
						renderer.setBounds(0,0,cell.width,cell.height);renderer.invalidate();layout(renderer);
						var label=(javax.swing.JLabel)renderer.getTextComponent();
						assertEquals("Alpha task",label.getText());
						assertEquals(face.getFamily(),label.getFont().getFamily(),"renderer font");
						assertEquals(face.getSize2D(),label.getFont().getSize2D(),"renderer font size");
						Rectangle plain=textChildInk(label,cell);
						var renderedIcon=renderer.getIconLabel().getBounds();
						int plainBaseline=label.getY()+label.getBaseline(label.getWidth(),label.getHeight());
						assertTrue(sheet.editCellAt(0,col));
						try {
							var editor=(NameCellComponent)sheet.getEditorComponent();
							editor.setBounds(0,0,cell.width,cell.height);editor.invalidate();layout(editor);
							JTextField text=(JTextField)editor.getTextComponent();
							text.select(0,0);text.getCaret().setVisible(false);
							assertEquals("Alpha task",text.getText());
							assertEquals(face.getFamily(),text.getFont().getFamily(),"editor font");
							assertEquals(face.getSize2D(),text.getFont().getSize2D(),"editor font size");
							Rectangle editing=textChildInk(text,cell);
							int editorBaseline=text.getY()+text.getBaseline(text.getWidth(),text.getHeight());
							String desc=face.getFamily()+" "+face.getSize2D()+" row="+height+" plain="+plain+" editor="+editing+" baseline="+plainBaseline+"->"+editorBaseline+" icon="+renderedIcon+"->"+editor.getIconLabel().getBounds();
							System.out.println("name-baseline "+desc);
							failures.add(()->assertEquals(plain.y,editing.y,desc+" top edge"));
						} finally {sheet.getCellEditor().cancelCellEditing();}
						assertEquals("Alpha task",sheet.getValueAt(0,col),"cancel leaves source");
					}
				}
				org.junit.jupiter.api.Assertions.assertAll("name glyph geometry",failures);
			} finally {
				saved.forEach(javax.swing.UIManager::put);SwingUtilities.updateComponentTreeUI(sheet);sheet.setFont(originalFont);sheet.setRowHeight(0,originalHeight);
			}
		});
	}

	private static Rectangle textChildInk(Component text, Rectangle cell) {
		var image=new BufferedImage(cell.width,cell.height,BufferedImage.TYPE_INT_RGB);
		var g=image.createGraphics();
		Color fg=text.getForeground(),bg=text.getBackground();
		try {
			g.setColor(Color.WHITE);g.fillRect(0,0,cell.width,cell.height);g.translate(text.getX(),text.getY());
			text.setForeground(Color.BLACK);text.setBackground(Color.WHITE);text.paint(g);
		} finally {text.setForeground(fg);text.setBackground(bg);g.dispose();}
		Rectangle result=null;
		for(int y=2;y<cell.height-2;y++)for(int x=Math.max(2,text.getX());x<Math.min(cell.width-2,text.getX()+text.getWidth());x++)
			if(differs(image.getRGB(x,y),Color.WHITE.getRGB())) {
				if(result==null)result=new Rectangle(x,y,1,1);else result.add(new Rectangle(x,y,1,1));
			}
		assertTrue(result!=null,"actual name text not painted");
		return result;
	}

	private static void collapseSelection(Component component) {
		if (component instanceof JTextField text)
			text.select(0, 0);
		else if (component instanceof NameCellComponent name)
			collapseSelection(name.getTextComponent());
	}

	private static Component rendered(SpreadSheet sheet, int column, boolean selected) {
		if (selected)
			sheet.changeSelection(0, column, false, false);
		else
			sheet.clearSelection();
		assertEquals(selected, CellUtility.isActiveCell(sheet, 0, column, selected), "active cell");
		return sheet.getCellRenderer(0, column).getTableCellRendererComponent(
			sheet, sheet.getValueAt(0, column), selected, selected, 0, column);
	}

	/** Bounds of what is drawn inside the cell, leaving out the two outer pixels where the frame and grid lie. */
	private static Rectangle ink(Component cell, SpreadSheet sheet, int column) {
		Rectangle bounds = sheet.getCellRect(0, column, false);
		cell.setBounds(0, 0, bounds.width, bounds.height);
		// JTable validates the shared renderer for every paint; without this it keeps the indent of its last use.
		cell.invalidate();
		layout(cell);
		BufferedImage image = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		// Equal contrast keeps antialiased edges comparable on selection and edit backgrounds.
		Color foreground = cell.getForeground();
		Color background = cell.getBackground();
		try {
			cell.setForeground(Color.BLACK);
			cell.setBackground(Color.WHITE);
			cell.paint(graphics);
		} finally {
			cell.setForeground(foreground);
			cell.setBackground(background);
			graphics.dispose();
		}
		Rectangle ink = null;
		for (int y = 2; y < bounds.height - 2; y++)
			for (int x = 2; x < bounds.width - 2; x++)
				if (differs(image.getRGB(x, y), Color.WHITE.getRGB())) {
					if (ink == null) ink = new Rectangle(x, y, 1, 1);
					else ink.add(new Rectangle(x, y, 1, 1));
				}
		assertTrue(ink != null, "nothing was drawn in column " + column);
		return ink;
	}

	// Anti-aliased glyph fringes fade into different backgrounds, so only clearly visible pixels count.
	private static boolean differs(int left, int right) {
		int difference = 0;
		for (int shift = 0; shift <= 16; shift += 8)
			difference += Math.abs((left >> shift & 0xff) - (right >> shift & 0xff));
		return difference > 120;
	}

	private static void layout(Component component) {
		component.doLayout();
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents())
				layout(child);
	}

	private static int column(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			var field = model.getFieldInViewColumn(column);
			if (field != null && fieldId.equals(field.getId()))
				return column;
		}
		throw new AssertionError("missing column " + fieldId);
	}

	private interface SheetCheck {
		void run(SpreadSheet sheet) throws Exception;
	}

	private static void withTaskSheet(SheetCheck check) throws Exception {
		boolean wasDark = ThemeManager.isDark();
		List<Throwable> failures = new ArrayList<>();
		try {
			ThemeManager.applyTheme(false);
			SwingUtilities.invokeAndWait(() -> {
				var undo = new DataFactoryUndoController();
				Project project = Project.createProject(ResourcePool.createRourcePool("cell-text", undo), undo);
				project.initialize(false, false);
				NormalTask task = project.createScriptedTask();
				task.setName("Alpha task");
				var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
				try {
					var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "cell-text", null);
					cache.update();
					SpreadSheet sheet = new SpreadSheet();
					sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
					SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
						"Spreadsheet.Task.summary", true);
					check.run(sheet);
				} catch (Exception | AssertionError failure) {
					failures.add(failure);
				} finally {
					reference.close();
				}
			});
		} finally {
			ThemeManager.applyTheme(wasDark);
		}
		if (!failures.isEmpty())
			throw new AssertionError(failures.get(0).getMessage(), failures.get(0));
	}
}
