/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;

import javax.swing.JComponent;
import javax.swing.JPanel;

import com.microproject.ribbon.RibbonTheme;

/** One command group on the ribbon surface: its commands above, its caption below. */
final class RibbonBandPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final transient RibbonTheme theme;
	private JComponent content;
	private JComponent title;
	private int targetWidth;
	private int contentPreferredHeight;
	private boolean showSeparator;

	RibbonBandPanel(RibbonTheme theme) {
		super(new BorderLayout());
		this.theme = theme;
		setOpaque(false);
		setName(ModernRibbonPanel.RIBBON_BAND_COMPONENT_NAME);
	}

	@Override
	protected void paintComponent(Graphics graphics) {
		super.paintComponent(graphics);
		if (!showSeparator) return;
		Graphics2D g2 = (Graphics2D) graphics.create();
		try {
			g2.setColor(theme.bandSeparatorColor());
			int x = getWidth() - 1;
			g2.drawLine(x, 5, x, Math.max(5, getHeight() - 18));
		} finally {
			g2.dispose();
		}
	}

	void setShowSeparator(boolean showSeparator) {
		this.showSeparator = showSeparator;
	}

	void bind(JComponent content, JComponent title, int targetWidth) {
		this.content = content;
		this.title = title;
		this.targetWidth = targetWidth;
		this.contentPreferredHeight = content.getPreferredSize().height;
		add(content, BorderLayout.CENTER);
		add(title, BorderLayout.SOUTH);
		updatePreferredSize(contentPreferredHeight);
	}

	int getContentPreferredHeight() {
		return contentPreferredHeight;
	}

	void applyContentHeight(int height) {
		if (content == null || title == null) {
			return;
		}
		contentPreferredHeight = Math.max(contentPreferredHeight, height);
		content.setPreferredSize(new Dimension(content.getPreferredSize().width, contentPreferredHeight));
		updatePreferredSize(contentPreferredHeight);
	}

	private void updatePreferredSize(int targetContentHeight) {
		int titleHeight = Math.max(theme.bandTitleHeight(), title == null ? 0 : title.getPreferredSize().height);
		int width = Math.max(RibbonBandFactory.BAND_MIN_WIDTH, targetWidth);
		// The outer ribbon owns the surface height.  A band only contributes its
		// content and caption; giving every band the full surface height caused
		// nested padding and the oversized card-strip appearance.
		int height = targetContentHeight + titleHeight + 2;
		setPreferredSize(new Dimension(width, height));
		setMinimumSize(new Dimension(width, height));
	}
}
