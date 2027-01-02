/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicGraphicsUtils;

import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.view.CcpmTaskMarks;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.FontUtil;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.theme.ThemeColor;

/** Lightweight, read-only CCPM network view including resource constraints. */
public final class CriticalChainGraphPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final Project project;
	private CriticalChainService.Analysis displayedAnalysis;
	private boolean maskedScene;
	private CriticalChainGraphScene scene = CriticalChainGraphScene.from(null, null);
	private String selectedNodeKey;
	private java.util.Set<String> relatedKeys = java.util.Set.of();
	private Map<String,CcpmTaskMarks.Kind> marks = Map.of();
	private java.util.function.Consumer<String> selectionListener = ignored -> {};
	public void setSelectionListener(java.util.function.Consumer<String> listener) {
		selectionListener = listener == null ? ignored -> {} : listener;
	}
	public void selectTask(long id) { selectKey("task:" + id); }
	public void selectKey(String key) {
		var node = key == null ? null : scene.node(key);
		selectedNodeKey = node == null ? null : key;
		var related = new java.util.LinkedHashSet<String>();
		if (node != null) {
			for (var edge : scene.edges()) {
				if (key.equals(edge.sourceKey())) related.add(edge.targetKey());
				if (key.equals(edge.targetKey())) related.add(edge.sourceKey());
			}
			var b = node.bounds();
			scrollRectToVisible(new java.awt.Rectangle(b.x(), b.y(), b.width(), b.height()));
		}
		relatedKeys = java.util.Set.copyOf(related);
		marks = marksFor(selectedNodeKey);
		selectionListener.accept(selectedNodeKey);
		repaint();
	}
	private Map<String,CcpmTaskMarks.Kind> marksFor(String key) {
		if (key == null || displayedAnalysis == null || !key.startsWith("task:")) return Map.of();
		long id = Long.parseLong(key.substring(5));
		var competing = new java.util.ArrayList<Long>();
		for (var edge : displayedAnalysis.graphEdges()) {
			if (edge.kind() != CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT) continue;
			if (edge.predecessorTaskId() == id) competing.add(edge.successorTaskId());
			if (edge.successorTaskId() == id) competing.add(edge.predecessorTaskId());
		}
		var result = new java.util.LinkedHashMap<String,CcpmTaskMarks.Kind>();
		CcpmTaskMarks.of(project, id, Set.copyOf(displayedAnalysis.criticalTaskIds()), competing)
			.forEach((task, kind) -> result.put("task:" + task, kind));
		return result;
	}
	/** The temporary marks around the selected node, by node key. */
	Map<String,CcpmTaskMarks.Kind> marks() { return marks; }
	private void moveSelection(int step) {
		var nodes = scene.nodes();
		if (nodes.isEmpty()) return;
		int current = -1;
		for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).key().equals(selectedNodeKey)) current = i;
		int target = current < 0 ? (step > 0 ? 0 : nodes.size() - 1) : Math.max(0, Math.min(nodes.size()-1, current + step));
		selectKey(nodes.get(target).key());
	}

	public CriticalChainGraphPanel(Project project) {
		this.project = project;
		com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
		setBackground(ThemeColor.of(CriticalChainGraphPanel::backgroundColor));
		setPreferredSize(scene.preferredSize());
		getAccessibleContext().setAccessibleName(UsabilityStrings.text("ccpm.graphAccessible"));
		setToolTipText(UsabilityStrings.text("ccpm.graphTooltip"));
		setFocusable(true);
		for (int key : new int[] {java.awt.event.KeyEvent.VK_LEFT, java.awt.event.KeyEvent.VK_RIGHT,
			java.awt.event.KeyEvent.VK_UP, java.awt.event.KeyEvent.VK_DOWN}) {
			var stroke = javax.swing.KeyStroke.getKeyStroke(key, 0);
			getInputMap(WHEN_FOCUSED).put(stroke, stroke);
			getActionMap().put(stroke, new javax.swing.AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					moveSelection(key == java.awt.event.KeyEvent.VK_LEFT || key == java.awt.event.KeyEvent.VK_UP ? -1 : 1);
				}
			});
		}
		addMouseListener(new MouseAdapter() {
			@Override public void mouseClicked(MouseEvent event) {
				CriticalChainGraphScene.Node node = scene.nodeAt(event.getX(), event.getY());
				requestFocusInWindow();
				selectKey(node == null ? null : node.key());
			}
		});
	}

	public void setAnalysis(CriticalChainService.Analysis analysis) {
		displayedAnalysis = analysis;
		maskedScene = com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project);
		scene = CriticalChainGraphScene.from(project, analysis);
		selectKey(selectedNodeKey);
		setPreferredSize(scene.preferredSize());
		revalidate();
		repaint();
	}

	/** Returns the read-only selection identity used by accessibility and Robot tests. */
	public String getSelectedNodeKey() { return selectedNodeKey; }

	/** Rebuild titles only, not analysis or selection. */
	public void refreshPrivacyDisplay() {
		ensurePrivacyScene();
		javax.swing.ToolTipManager.sharedInstance().mouseExited(new MouseEvent(this,
			MouseEvent.MOUSE_EXITED, 0L, 0, -1, -1, 0, false));
		repaint();
	}

	private void ensurePrivacyScene() {
		boolean masked = com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project);
		if (maskedScene != masked) {
			maskedScene = masked;
			scene = CriticalChainGraphScene.from(project, displayedAnalysis);
		}
	}

	/**
	 * Returns the physical screen point at the center of a rendered node.  Scene
	 * bounds are local canvas coordinates; converting through Swing's component
	 * hierarchy is required when the graph is inside a viewport or nested frame.
	 */
	public Point screenPointForNode(String nodeKey) {
		if (nodeKey == null || !isShowing()) return null;
		CriticalChainGraphScene.Node node = scene.node(nodeKey);
		if (node == null) return null;
		CriticalChainGraphScene.Bounds bounds = node.bounds();
		Point point = new Point(bounds.x() + bounds.width() / 2, bounds.y() + bounds.height() / 2);
		SwingUtilities.convertPointToScreen(point, this);
		return point;
	}

	/** Stable legend entries; callers must not infer edge meaning from paint colors. */
	public Map<CriticalChainGraphScene.EdgeKind, String> legendEntries() {
		Map<CriticalChainGraphScene.EdgeKind, String> entries = new EnumMap<>(CriticalChainGraphScene.EdgeKind.class);
		entries.put(CriticalChainGraphScene.EdgeKind.DEPENDENCY, UsabilityStrings.text("ccpm.legend.dependency"));
		entries.put(CriticalChainGraphScene.EdgeKind.RESOURCE_CONSTRAINT, UsabilityStrings.text("ccpm.legend.resourceConstraint"));
		entries.put(CriticalChainGraphScene.EdgeKind.BUFFER_PROTECTION, UsabilityStrings.text("ccpm.legend.bufferProtection"));
		return Map.copyOf(entries);
	}

	@Override public String getToolTipText(MouseEvent event) {
		ensurePrivacyScene();
		CriticalChainGraphScene.Node node = scene.nodeAt(event.getX(), event.getY());
		if (node == null) return super.getToolTipText(event);
		CcpmTaskMarks.Kind kind = marks.get(node.key());
		return node.title() + " (" + node.detail() + ")" + (kind == null ? "" : " · " + kind.label());
	}

	/**
	 * Computes the scrollable canvas required by the current network.  The
	 * graph is embedded in a JScrollPane, so leaving the original fixed size
	 * here silently clips chains with more than three columns or several
	 * feeding buffers.
	 */
	static Dimension preferredSizeFor(CriticalChainService.Analysis analysis) {
		return CriticalChainGraphScene.from(null, analysis).preferredSize();
	}

	@Override protected void paintComponent(Graphics graphics) {
		super.paintComponent(graphics);
		ensurePrivacyScene();
		if (scene.nodes().isEmpty()) return;
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setFont(FlatUiSupport.uiFont());
			for (CriticalChainGraphScene.Edge edge : scene.edges()) drawEdge(g, edge);
			for (CriticalChainGraphScene.Node node : scene.nodes()) drawNode(g, node);
			for (CriticalChainGraphScene.Node node : scene.nodes()) drawMark(g, node);
			drawLegend(g);
		} finally {
			g.dispose();
		}
	}

	private void drawEdge(Graphics2D g, CriticalChainGraphScene.Edge edge) {
		CriticalChainGraphScene.Node from = scene.node(edge.sourceKey());
		CriticalChainGraphScene.Node to = scene.node(edge.targetKey());
		if (from == null || to == null) return;
		CriticalChainGraphScene.Bounds source = from.bounds();
		CriticalChainGraphScene.Bounds target = to.bounds();
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		g.setColor(isDark(tokens)
			? (edge.kind() == CriticalChainGraphScene.EdgeKind.RESOURCE_CONSTRAINT ? tokens.errorColor()
				: edge.kind() == CriticalChainGraphScene.EdgeKind.BUFFER_PROTECTION ? tokens.accentColor() : tokens.spreadsheetActiveCellBorder())
			: (edge.kind() == CriticalChainGraphScene.EdgeKind.RESOURCE_CONSTRAINT ? new Color(220, 125, 35)
				: edge.kind() == CriticalChainGraphScene.EdgeKind.BUFFER_PROTECTION ? new Color(70, 145, 85) : new Color(55, 105, 180)));
		Stroke oldStroke = g.getStroke();
		g.setStroke(edge.kind() == CriticalChainGraphScene.EdgeKind.BUFFER_PROTECTION
			? new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 1f, new float[] { 5f, 4f }, 0f) : new BasicStroke(2f));
		int x2, y2, tail;
		if (from.kind() == CriticalChainGraphScene.NodeKind.FEEDING_BUFFER && target.x() < source.x()) {
			// Leave through the top into the empty row gutter, then use the column gutter
			// to the right of the target. A lower intake keeps the head off outgoing links.
			int sourceX = source.x() + source.width() / 2;
			int laneY = source.y() - CriticalChainGraphScene.VERTICAL_GAP / 2;
			x2 = target.x() + target.width();
			y2 = target.y() + 3 * target.height() / 4;
			// Fan across the gutter instead of sharing a vertical trunk. Each feeder has its
			// own entry row and target row, so two protections never run along the same path.
			int inset = CriticalChainGraphScene.HORIZONTAL_GAP / 4;
			Path2D path = new Path2D.Double();
			path.moveTo(sourceX, source.y());
			path.lineTo(sourceX, laneY);
			path.lineTo(x2 + CriticalChainGraphScene.HORIZONTAL_GAP - inset, laneY);
			path.lineTo(x2 + inset, y2);
			path.lineTo(x2, y2);
			g.draw(path);
			tail = x2 + 8;
		} else {
			int x1 = source.x() + source.width();
			int y1 = source.y() + source.height() / 2;
			x2 = target.x();
			y2 = target.y() + target.height() / 2;
			g.draw(new Line2D.Double(x1, y1, x2, y2));
			tail = x2 >= x1 ? x2 - 8 : x2 + 8;
		}
		g.fillPolygon(new int[] { x2, tail, tail }, new int[] { y2, y2 - 5, y2 + 5 }, 3);
		g.setStroke(oldStroke);
	}

	private void drawNode(Graphics2D g, CriticalChainGraphScene.Node node) {
		CriticalChainGraphScene.Bounds box = node.bounds();
		boolean buffer = node.kind() != CriticalChainGraphScene.NodeKind.TASK;
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		boolean dark = isDark(tokens);
		g.setColor(dark
			? (buffer ? tokens.spreadsheetBodyBackground() : tokens.headerBackground())
			: (buffer ? new Color(224, 242, 227) : new Color(255, 238, 190)));
		g.fillRoundRect(box.x(), box.y(), box.width(), box.height(), 10, 10);
		g.setColor(dark
			? (buffer ? tokens.accentColor() : tokens.diagramOutlineColor())
			: (buffer ? new Color(70, 145, 85) : new Color(170, 100, 20)));
		g.drawRoundRect(box.x(), box.y(), box.width(), box.height(), 10, 10);
		if (node.key().equals(selectedNodeKey) || relatedKeys.contains(node.key())) {
			g.setColor(dark ? tokens.spreadsheetActiveCellBorder() : new Color(30, 90, 180));
			Stroke oldStroke = g.getStroke();
			g.setStroke(node.key().equals(selectedNodeKey) ? new BasicStroke(3f) : new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[]{5f,3f}, 0));
			g.drawRoundRect(box.x() - 2, box.y() - 2, box.width() + 4, box.height() + 4, 12, 12);
			g.setStroke(oldStroke);
		}
		g.setColor(dark ? tokens.labelForeground() : Color.DARK_GRAY);
		Font font = g.getFont();
		g.setFont(FontUtil.withJapaneseFallback(font, node.title()));
		g.drawString(trim(node.title()), box.x() + 8, box.y() + 19);
		g.setFont(FontUtil.withJapaneseFallback(font, node.detail()));
		// Keep long localized durations inside the node; the tooltip retains the full detail.
		String detail = BasicGraphicsUtils.getClippedString(this, g.getFontMetrics(), node.detail(), box.width() - 16);
		g.drawString(detail, box.x() + 8, box.y() + 36);
		g.setFont(font);
	}

	/** Each mark has its own line pattern and a word, so colour is never the only signal. */
	private void drawMark(Graphics2D g, CriticalChainGraphScene.Node node) {
		CcpmTaskMarks.Kind kind = marks.get(node.key());
		if (kind == null) return;
		CriticalChainGraphScene.Bounds box = node.bounds();
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		boolean dark = isDark(tokens);
		Color ink = dark ? tokens.labelForeground() : Color.DARK_GRAY;
		Graphics2D mark = (Graphics2D) g.create();
		try {
			mark.setColor(ink);
			mark.setStroke(kind == CcpmTaskMarks.Kind.CONFLICT ? new BasicStroke(1f)
				: new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
					kind == CcpmTaskMarks.Kind.MERGE ? new float[] {2f, 3f} : new float[] {9f, 4f}, 0f));
			mark.drawRoundRect(box.x() - 5, box.y() - 5, box.width() + 10, box.height() + 10, 14, 14);
			// A conflict is a double solid line.
			if (kind == CcpmTaskMarks.Kind.CONFLICT)
				mark.drawRoundRect(box.x() - 3, box.y() - 3, box.width() + 6, box.height() + 6, 13, 13);
			String label = kind.label();
			mark.setFont(FontUtil.withJapaneseFallback(mark.getFont(), label));
			FontMetrics metrics = mark.getFontMetrics();
			int width = metrics.stringWidth(label) + 8;
			int x = box.x() + box.width() - width - 4;
			int y = box.y() - 5 - metrics.getHeight() / 2;
			mark.setColor(getBackground());
			mark.fillRect(x, y, width, metrics.getHeight());
			mark.setColor(ink);
			mark.drawString(label, x + 4, y + metrics.getAscent());
		} finally {
			mark.dispose();
		}
	}

	private void drawLegend(Graphics2D g) {
		int y = Math.max(18, getHeight() - 12);
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		boolean dark = isDark(tokens);
		Color textColor = dark ? tokens.labelForeground() : Color.DARK_GRAY;
		g.setColor(textColor);
		FontMetrics fm = g.getFontMetrics();

		String dep = UsabilityStrings.text("ccpm.legend.dependency");
		String res = UsabilityStrings.text("ccpm.legend.resourceConstraint");
		String buf = UsabilityStrings.text("ccpm.legend.bufferProtection");

		int x = 12;
		g.drawString(dep, x, y);
		x += fm.stringWidth(dep) + 16;
		g.setColor(dark ? tokens.errorColor() : new Color(220, 125, 35));
		g.drawString(res, x, y);
		x += fm.stringWidth(res) + 16;
		g.setColor(dark ? tokens.accentColor() : new Color(70, 145, 85));
		g.drawString(buf, x, y);
	}

	private static String trim(String value) {
		if (value == null) return "";
		return value.length() <= 24 ? value : value.substring(0, 21) + "...";
	}

	private static Color backgroundColor() {
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		return isDark(tokens) ? tokens.tableBackground() : Color.WHITE;
	}

	private static boolean isDark(MicroProjectThemeTokens tokens) {
		return ColorLuminance.isDark(tokens.appBackground());
	}
}
