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
package com.microproject.ui.print;

import java.awt.Graphics;
import java.awt.Rectangle;

import javax.swing.JLabel;

import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.Renderer;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.i18n.Messages;

public class FooterRenderer extends Renderer {

	public FooterRenderer(GraphParams graphInfo) {
		super(graphInfo);
	}

	public FooterRenderer() {
	}

	public void paint(Graphics g) {
	}

	protected JLabel footerLabel;
	protected int lastPage=-1;
	protected Rectangle lastBounds;
	public void paint(Graphics g, int page, Rectangle bounds, String name) {
		int pageCount = graphInfo.getPrintCols() * graphInfo.getPrintRows();
		if (footerLabel == null) {
			footerLabel = new JLabel();
			// A new label takes the screen theme's text color; the footer is on paper.
			footerLabel.setForeground(ThemeColor.of(FlatUiSupport::labelForeground));
		}
		if (lastPage != page || lastBounds != bounds) {
			footerLabel.setText(footerText(name, page, pageCount));
			footerLabel.setHorizontalTextPosition(JLabel.CENTER);
			footerLabel.setHorizontalAlignment(JLabel.CENTER);
			footerLabel.setDoubleBuffered(false);
			footerLabel.setOpaque(false);
			footerLabel.setSize(bounds.width, bounds.height);
		}
		g.translate(bounds.x, bounds.y);
		footerLabel.doLayout();
		footerLabel.print(g);
		g.translate(-bounds.x, -bounds.y);
	}

	/** The document name, then the page number when there is more than one page. */
	private static String footerText(String name, int page, int pageCount) {
		boolean named = name != null && !name.isBlank();
		if (pageCount <= 1) return named ? name : "";
		String number = Integer.toString(page + 1);
		return named ? Messages.format("FooterRenderer.pageWithName", name, number)
			: Messages.format("FooterRenderer.pageOnly", "", number);
	}

}
