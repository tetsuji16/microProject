/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;

import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.task.DefaultSubProj;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.ui.view.IconManager;
import com.microproject.ui.view.model.cache.GraphicNode;

class NameCellComponentAlignmentTest {
	@Test
	void nameLabelFillsTheWidthLeftAfterIndentAndIcon() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JLabel label = new JLabel("Short");
			NameCellComponent cell = new NameCellComponent(label);
			cell.init();
			cell.setText("Short");
			cell.setSize(new Dimension(400, 20));
			cell.doLayout();

			assertTrue(label.getWidth() > label.getPreferredSize().width + 100,
				"the label must grow with the column so its alignment is visible, width=" + label.getWidth());
			assertEquals(400 - cell.getInsets().right, label.getX() + label.getWidth());

			label.setHorizontalAlignment(SwingConstants.RIGHT);
			assertEquals(SwingConstants.RIGHT, label.getHorizontalAlignment());
		});
	}

	@Test
	void linkedTaskUsesStandardOutlineGlyphBeforeAndAfterFetch() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DefaultSubProj linkedProject = new DefaultSubProj(null, Long.MAX_VALUE);
			Node node = NodeFactory.getInstance().createNode(linkedProject);
			GraphicNode graphicNode = new GraphicNode(node, 0);
			graphicNode.setComposite(true);
			graphicNode.setCollapsed(true);
			NameCellComponent cell = NameCellComponent.getInstance();
			cell.setLazy(graphicNode.isLazyParent());
			cell.setFetched(graphicNode.isFetched());
			cell.setCollapsed(graphicNode.isCollapsed());
			assertSame(IconManager.getIcon("spreadsheet.collapsed.icon"), cell.getIconLabel().getIcon(),
				"an unloaded linked project must use the standard collapsed glyph");
			graphicNode.setCollapsed(false);
			cell.setCollapsed(graphicNode.isCollapsed());
			assertSame(IconManager.getIcon("spreadsheet.collapsed.icon"), cell.getIconLabel().getIcon(),
				"an unloaded linked project remains collapsed until it is fetched");

			cell.setFetched(true);
			graphicNode.setCollapsed(true);
			cell.setCollapsed(graphicNode.isCollapsed());
			assertSame(IconManager.getIcon("spreadsheet.collapsed.icon"), cell.getIconLabel().getIcon(),
				"a loaded linked project must use the same standard collapsed glyph");
			graphicNode.setCollapsed(false);
			cell.setCollapsed(graphicNode.isCollapsed());
			assertSame(IconManager.getIcon("spreadsheet.expanded.icon"), cell.getIconLabel().getIcon(),
				"a loaded linked project must use the standard expanded glyph");
		});
	}
}
