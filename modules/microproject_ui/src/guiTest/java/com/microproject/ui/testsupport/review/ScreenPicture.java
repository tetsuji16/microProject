/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.testsupport.review;

import java.awt.Color;
import java.awt.Component;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A picture that a component paints of itself, with every text it paints on the way. Nothing is read from the
 * desktop, so no other window can get into the picture. The component paints as it does on the screen, not as it
 * prints: printing leaves out the selection of a table and can add parts that the screen does not have (#3364).
 * A popup or menu that has its own window is not in the picture of the window below it.
 */
public final class ScreenPicture {
	/**
	 * One painted text. {@code ink} is where its glyphs are, {@code visible} the part inside the clip, both in
	 * pixels of the picture; {@code before} and {@code after} show the visible part around the painting.
	 */
	public record Text(String text, Rectangle ink, Rectangle visible, Color color, boolean displayable,
		BufferedImage before, BufferedImage after) {
	}

	private final BufferedImage image;
	private final double scale;
	private final List<Text> texts = new ArrayList<>();

	private ScreenPicture(int width, int height, double scale) {
		this.scale = scale;
		image = new BufferedImage((int) Math.ceil(width * scale), (int) Math.ceil(height * scale), BufferedImage.TYPE_INT_RGB);
	}

	/** Where a component paints its texts on the screen, for a test of their geometry; call it on the event dispatch thread. */
	public static List<Text> textsOf(Component component) {
		return of(component, 1).texts();
	}

	/** Paints {@code component} as on the screen; call it on the event dispatch thread. */
	public static ScreenPicture of(Component component, double scale) {
		ScreenPicture picture = new ScreenPicture(component.getWidth(), component.getHeight(), scale);
		Graphics2D base = picture.image.createGraphics();
		base.scale(scale, scale);
		base.setColor(component.getBackground());
		base.fillRect(0, 0, component.getWidth(), component.getHeight());
		base.setColor(component.getForeground());
		base.setFont(component.getFont());
		base.setClip(0, 0, component.getWidth(), component.getHeight());
		Graphics2D graphics = picture.new Recorder(base);
		component.paint(graphics);
		graphics.dispose();
		return picture;
	}

	public BufferedImage image() {
		return image;
	}

	public double scale() {
		return scale;
	}

	public List<Text> texts() {
		return List.copyOf(texts);
	}

	private BufferedImage copy(Rectangle area) {
		BufferedImage copy = new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = copy.createGraphics();
		graphics.drawImage(image, -area.x, -area.y, null);
		graphics.dispose();
		return copy;
	}

	private final class Recorder extends Graphics2D {
		private final Graphics2D target;

		Recorder(Graphics2D target) {
			this.target = target;
		}

		private void text(String text, GlyphVector glyphs, double x, double y, Runnable painting) {
			Rectangle2D outline = glyphs.getVisualBounds();
			if (text.isBlank() || outline.isEmpty()) {
				painting.run();
				return;
			}
			outline.setRect(outline.getX() + x, outline.getY() + y, outline.getWidth(), outline.getHeight());
			Rectangle ink = target.getTransform().createTransformedShape(outline).getBounds();
			Rectangle visible = ink.intersection(new Rectangle(image.getWidth(), image.getHeight()));
			Shape clip = target.getClip();
			if (clip != null) visible = visible.intersection(target.getTransform().createTransformedShape(clip).getBounds());
			if (visible.isEmpty()) {
				painting.run();
				return;
			}
			BufferedImage before = copy(visible);
			painting.run();
			boolean displayable = true;
			int missing = glyphs.getFont().getMissingGlyphCode();
			for (int i = 0; i < glyphs.getNumGlyphs(); i++) displayable &= glyphs.getGlyphCode(i) != missing;
			// A theme color answers with the color of the moment it is asked, and paper has other colors than the screen.
			Color painted = target.getColor() == null ? null : new Color(target.getColor().getRGB(), true);
			texts.add(new Text(text, ink, visible, painted, displayable, before, copy(visible)));
		}

		private void text(String text, double x, double y, Runnable painting) {
			text(text, target.getFont().createGlyphVector(target.getFontRenderContext(), text), x, y, painting);
		}

		@Override public void drawString(String text, int x, int y) { text(text, x, y, () -> target.drawString(text, x, y)); }
		@Override public void drawString(String text, float x, float y) { text(text, x, y, () -> target.drawString(text, x, y)); }
		@Override public void drawString(AttributedCharacterIterator text, int x, int y) { drawString(text, (float) x, (float) y); }
		@Override public void drawString(AttributedCharacterIterator text, float x, float y) {
			StringBuilder plain = new StringBuilder();
			for (char c = text.first(); c != AttributedCharacterIterator.DONE; c = text.next()) plain.append(c);
			text.first();
			Object font = text.getAttribute(TextAttribute.FONT);
			GlyphVector glyphs = (font instanceof Font own ? own : target.getFont())
				.createGlyphVector(target.getFontRenderContext(), plain.toString());
			text(plain.toString(), glyphs, x, y, () -> target.drawString(text, x, y));
		}
		@Override public void drawChars(char[] data, int offset, int length, int x, int y) {
			drawString(new String(data, offset, length), x, y);
		}
		@Override public void drawGlyphVector(GlyphVector glyphs, float x, float y) {
			text("(glyphs)", glyphs, x, y, () -> target.drawGlyphVector(glyphs, x, y));
		}

		@Override public Graphics create() { return new Recorder((Graphics2D) target.create()); }
		@Override public void dispose() { target.dispose(); }
		@Override public void draw(Shape s) { target.draw(s); }
		@Override public void fill(Shape s) { target.fill(s); }
		@Override public boolean drawImage(Image i, AffineTransform t, ImageObserver o) { return target.drawImage(i, t, o); }
		@Override public void drawImage(BufferedImage i, BufferedImageOp op, int x, int y) { target.drawImage(i, op, x, y); }
		@Override public void drawRenderedImage(RenderedImage i, AffineTransform t) { target.drawRenderedImage(i, t); }
		@Override public void drawRenderableImage(RenderableImage i, AffineTransform t) { target.drawRenderableImage(i, t); }
		@Override public boolean hit(Rectangle r, Shape s, boolean stroke) { return target.hit(r, s, stroke); }
		@Override public GraphicsConfiguration getDeviceConfiguration() { return target.getDeviceConfiguration(); }
		@Override public void setComposite(Composite c) { target.setComposite(c); }
		@Override public void setPaint(Paint p) { target.setPaint(p); }
		@Override public void setStroke(Stroke s) { target.setStroke(s); }
		@Override public void setRenderingHint(RenderingHints.Key k, Object v) { target.setRenderingHint(k, v); }
		@Override public Object getRenderingHint(RenderingHints.Key k) { return target.getRenderingHint(k); }
		@Override public void setRenderingHints(Map<?, ?> h) { target.setRenderingHints(h); }
		@Override public void addRenderingHints(Map<?, ?> h) { target.addRenderingHints(h); }
		@Override public RenderingHints getRenderingHints() { return target.getRenderingHints(); }
		@Override public void translate(int x, int y) { target.translate(x, y); }
		@Override public void translate(double x, double y) { target.translate(x, y); }
		@Override public void rotate(double a) { target.rotate(a); }
		@Override public void rotate(double a, double x, double y) { target.rotate(a, x, y); }
		@Override public void scale(double x, double y) { target.scale(x, y); }
		@Override public void shear(double x, double y) { target.shear(x, y); }
		@Override public void transform(AffineTransform t) { target.transform(t); }
		@Override public void setTransform(AffineTransform t) { target.setTransform(t); }
		@Override public AffineTransform getTransform() { return target.getTransform(); }
		@Override public Paint getPaint() { return target.getPaint(); }
		@Override public Composite getComposite() { return target.getComposite(); }
		@Override public void setBackground(Color c) { target.setBackground(c); }
		@Override public Color getBackground() { return target.getBackground(); }
		@Override public Stroke getStroke() { return target.getStroke(); }
		@Override public void clip(Shape s) { target.clip(s); }
		@Override public FontRenderContext getFontRenderContext() { return target.getFontRenderContext(); }
		@Override public Color getColor() { return target.getColor(); }
		@Override public void setColor(Color c) { target.setColor(c); }
		@Override public void setPaintMode() { target.setPaintMode(); }
		@Override public void setXORMode(Color c) { target.setXORMode(c); }
		@Override public Font getFont() { return target.getFont(); }
		@Override public void setFont(Font f) { target.setFont(f); }
		@Override public FontMetrics getFontMetrics(Font f) { return target.getFontMetrics(f); }
		@Override public Rectangle getClipBounds() { return target.getClipBounds(); }
		@Override public void clipRect(int x, int y, int w, int h) { target.clipRect(x, y, w, h); }
		@Override public void setClip(int x, int y, int w, int h) { target.setClip(x, y, w, h); }
		@Override public Shape getClip() { return target.getClip(); }
		@Override public void setClip(Shape s) { target.setClip(s); }
		@Override public void copyArea(int x, int y, int w, int h, int dx, int dy) { target.copyArea(x, y, w, h, dx, dy); }
		@Override public void drawLine(int x1, int y1, int x2, int y2) { target.drawLine(x1, y1, x2, y2); }
		@Override public void fillRect(int x, int y, int w, int h) { target.fillRect(x, y, w, h); }
		@Override public void clearRect(int x, int y, int w, int h) { target.clearRect(x, y, w, h); }
		@Override public void drawRoundRect(int x, int y, int w, int h, int aw, int ah) { target.drawRoundRect(x, y, w, h, aw, ah); }
		@Override public void fillRoundRect(int x, int y, int w, int h, int aw, int ah) { target.fillRoundRect(x, y, w, h, aw, ah); }
		@Override public void drawOval(int x, int y, int w, int h) { target.drawOval(x, y, w, h); }
		@Override public void fillOval(int x, int y, int w, int h) { target.fillOval(x, y, w, h); }
		@Override public void drawArc(int x, int y, int w, int h, int s, int a) { target.drawArc(x, y, w, h, s, a); }
		@Override public void fillArc(int x, int y, int w, int h, int s, int a) { target.fillArc(x, y, w, h, s, a); }
		@Override public void drawPolyline(int[] x, int[] y, int n) { target.drawPolyline(x, y, n); }
		@Override public void drawPolygon(int[] x, int[] y, int n) { target.drawPolygon(x, y, n); }
		@Override public void fillPolygon(int[] x, int[] y, int n) { target.fillPolygon(x, y, n); }
		@Override public boolean drawImage(Image i, int x, int y, ImageObserver o) { return target.drawImage(i, x, y, o); }
		@Override public boolean drawImage(Image i, int x, int y, int w, int h, ImageObserver o) { return target.drawImage(i, x, y, w, h, o); }
		@Override public boolean drawImage(Image i, int x, int y, Color c, ImageObserver o) { return target.drawImage(i, x, y, c, o); }
		@Override public boolean drawImage(Image i, int x, int y, int w, int h, Color c, ImageObserver o) { return target.drawImage(i, x, y, w, h, c, o); }
		@Override public boolean drawImage(Image i, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, ImageObserver o) {
			return target.drawImage(i, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, o);
		}
		@Override public boolean drawImage(Image i, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, Color c, ImageObserver o) {
			return target.drawImage(i, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, c, o);
		}
	}
}
