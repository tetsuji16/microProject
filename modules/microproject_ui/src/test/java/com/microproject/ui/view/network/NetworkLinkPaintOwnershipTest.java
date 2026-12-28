/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.view.network;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import javax.swing.SwingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.NormalTask;
import com.microproject.node.NodeFactory;
import com.microproject.ui.view.model.cache.GraphicDependency;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.pert.PertRenderer;
import com.microproject.ui.view.xbs.XbsRenderer;
import com.microproject.ui.view.graph.GraphRenderer;
import com.microproject.view.configuration.BarFormat;
import com.microproject.view.configuration.BarStyle;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.configuration.TexturedShape;

class NetworkLinkPaintOwnershipTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void actualPertAndXbsLineOnlyRestoreCallerGraphics(boolean pert) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var format = format(false, false);
            var edge = edge(false);
            edge.getDependency().setDisabled(true);
            var renderer = renderer(format, pert);
            var image = image();
            Graphics2D graphics = image.createGraphics();
            try {
                var stroke = new BasicStroke(3f);
                var paint = new GradientPaint(0, 0, Color.MAGENTA, 20, 20, Color.CYAN);
                graphics.setColor(Color.ORANGE);
                graphics.setPaint(paint);
                graphics.setStroke(stroke);
                renderer.paintLink(graphics, edge);
                assertFalse(edge.getPath().getBounds().isEmpty());
                assertTrue(pixels(image, Color.BLUE) > 0, "actual disabled connector painted");
                assertAll(() -> assertEquals(Color.ORANGE, graphics.getColor()),
                    () -> assertSame(paint, graphics.getPaint()),
                    () -> assertSame(stroke, graphics.getStroke()));
            } finally { graphics.dispose(); }
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void crossProjectArrowNeverMutatesFormatOrLaterLocalPaint(boolean pert) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var format = format(false, true);
            var ordinary = edge(false);
            var cross = edge(true);
            assertTrue(cross.getDependency().isCrossProject());
            var renderer = renderer(format, pert);
            var before = paint(renderer, ordinary);
            var configuredPaint = format.getEnd().getPaint();
            var external = paint(renderer, cross);
            assertTrue(pixels(external, GraphRenderer.EXTERNAL_LINK_COLOR) > 0);
            assertSame(configuredPaint, format.getEnd().getPaint(), "painting cannot rewrite shared arrow style");
            assertArrayEquals(argb(before), argb(paint(renderer, ordinary)), "later local arrow stays identical");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void crossProjectStartOnlyArrowPaintsWithoutAnEndShape(boolean pert) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var startOnly = format(true, false);
            var paint = startOnly.getStart().getPaint();
            var renderer = renderer(startOnly, pert);
            var image = assertDoesNotThrow(() -> paint(renderer, edge(true)));
            assertTrue(pixels(image, GraphRenderer.EXTERNAL_LINK_COLOR) >
                pixels(paint(renderer(format(false, false), pert), edge(true)), GraphRenderer.EXTERNAL_LINK_COLOR),
                "start-only endpoint adds visible arrow pixels beyond the connector");
            assertSame(paint, startOnly.getStart().getPaint());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void ordinaryTwoArrowGeometryRemainsVisibleOnBothRouteDirections(boolean pert) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (boolean vertical : new boolean[] {true, false}) {
                var both = renderer(format(true, true), pert);
                both.setVertical(vertical);
                var ordinary = edge(false);
                var image = paint(both, ordinary);
                var routing = both.getRouting();
                assertTrue(pixelsNear(image, Color.GREEN, routing.getFirstX(), routing.getFirstY()) > 0,
                    "start arrow must be painted at the route's initial endpoint");
                assertTrue(pixelsNear(image, Color.GREEN, routing.getLastX(), routing.getLastY()) > 0,
                    "end arrow must be painted at the route's final endpoint");
                assertTrue(pixels(image, Color.BLUE) > 0, "ordinary connector remains blue");
            }
        });
    }

    private static long pixelsNear(BufferedImage image, Color color, float x, float y) {
        long count = 0;
        for (int py = Math.max(0, (int)y-12); py < Math.min(image.getHeight(), (int)y+13); py++)
            for (int px = Math.max(0, (int)x-12); px < Math.min(image.getWidth(), (int)x+13); px++)
                if (image.getRGB(px, py) == color.getRGB()) count++;
        return count;
    }

    private static NetworkRenderer renderer(BarFormat format, boolean pert) {
        var params = new NetworkParamsImpl() {
            @Override public BarStyles getBarStyles() {
                var styles = new BarStyles();
                var style = new BarStyle() {
                    @Override public BarFormat getBarFormat() { return format; }
                };
                style.setLink(true);
                styles.getRows().add(style);
                return styles;
            }
        };
        var renderer = pert ? new PertRenderer(params) : new XbsRenderer(params);
        renderer.setVertical(true);
        return renderer;
    }

    private static GraphicDependency edge(boolean cross) {
        var a = new NormalTask();
        var b = new NormalTask();
        a.setProjectId(1);
        b.setProjectId(cross ? 2 : 1);
        return new GraphicDependency(node(a, 40, 40), node(b, 110, 90), Dependency.getInstance(a, b));
    }

    private static GraphicNode node(NormalTask task, double x, double y) {
        var result = new GraphicNode(NodeFactory.getInstance().createNode(task), 0);
        var shape = new GeneralPath(new Rectangle2D.Double(x-10, y-10, 20, 20));
        result.setPertShape(shape, x, y);
        result.setXbsShape((GeneralPath) shape.clone(), x, y);
        return result;
    }

    private static BarFormat format(boolean start, boolean end) {
        var format = new BarFormat();
        var middle = new TexturedShape();
        middle.setColorName("BLUE"); middle.setPaintName("SOLID"); middle.setStrokeName("SOLID");
        format.setMiddle(middle);
        middle.setColor(Color.BLUE);
        if (start) { format.setStart(arrow()); format.getStart().setPaint(Color.GREEN); }
        if (end) { format.setEnd(arrow()); format.getEnd().setPaint(Color.GREEN); }
        return format;
    }

    private static TexturedShape arrow() {
        var shape = new TexturedShape();
        shape.setShapeName("LINK_ARROW1"); shape.setColorName("RED");
        shape.setPaintName("SOLID"); shape.setStrokeName("SOLID");
        shape.setShapeScaleX(10);
        shape.setShapeScaleY(5);
        shape.setColor(Color.RED);
        shape.setPaint(Color.GREEN);
        return shape;
    }

    private static BufferedImage image() { return new BufferedImage(160, 140, BufferedImage.TYPE_INT_ARGB); }
    private static BufferedImage paint(NetworkRenderer renderer, GraphicDependency edge) {
        var image = image();
        var graphics = image.createGraphics();
        try { renderer.paintLink(graphics, edge); } finally { graphics.dispose(); }
        return image;
    }
    private static int[] argb(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }
    private static long pixels(BufferedImage image, Color color) {
        return java.util.Arrays.stream(argb(image)).filter(rgb -> rgb == color.getRGB()).count();
    }
}
