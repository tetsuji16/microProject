/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.swing.AbstractButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;

class RibbonBandViewportTest {
    private record Navigation(JScrollPane scroll, AbstractButton previous, AbstractButton next) {
        int x() { return scroll.getViewport().getViewPosition().x; }
        int maximum() {
            return Math.max(0, scroll.getViewport().getViewSize().width - scroll.getViewport().getExtentSize().width);
        }
        void assertEndpoints() {
            assertTrue(x() >= 0 && x() <= maximum(), "position " + x() + " outside 0.." + maximum());
            assertEquals(x() > 0, previous.isEnabled(), "previous enabled state");
            assertEquals(x() < maximum(), next.isEnabled(), "next enabled state");
        }
    }

    @Test
    void everyNarrowScrollableTabClampsRepeatedClicksAndSynchronizesEndpoints() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel host = fixture();
            ModernRibbonPanel ribbon = ribbon(host);
            Set<String> checked = new java.util.HashSet<>();
            for (String tab : MenuDefinitionSupport.ribbonTaskIds()) {
                if ("FileRibbonTask".equals(tab)) continue;
                select(host, ribbon, tab, MainRibbonFrame.MINIMUM_SIZE.width);
                Navigation nav = navigation(host);
                if (nav == null) continue;
                checked.add(tab);
                assertTrue(nav.maximum() > 0, tab);
                assertEquals(0, nav.x());
                // Capture the whole actual click trace before asserting any endpoint; the old
                // viewport leaked beyond the maximum even when its hidden scrollbar was clamped.
                List<Integer> trace = new ArrayList<>();
                for (int i = 0; i < 24; i++) {
                    nav.next().doClick(0);
                    trace.add(nav.x());
                }
                assertTrue(trace.stream().allMatch(value -> value >= 0 && value <= nav.maximum()),
                    tab + " maximum=" + nav.maximum() + " repeated next clicks=" + trace);
                assertEquals(nav.maximum(), nav.x());
                nav.assertEndpoints();
                // A keyboard reveal or layout can move the underlying viewport independently.
                nav.scroll().getViewport().setViewPosition(new Point(nav.maximum() + 999, 0));
                assertEquals(nav.maximum(), nav.x(), "programmatic motion must also stay in bounds");
                nav.assertEndpoints();
                for (int i = 0; i < 24; i++) {
                    nav.previous().doClick(0);
                    nav.assertEndpoints();
                }
                assertEquals(0, nav.x());
                nav.assertEndpoints();
                nav.scroll().getViewport().setViewPosition(new Point(nav.maximum() / 2, 0));
                nav.assertEndpoints();
            }
            assertTrue(checked.containsAll(Set.of("TaskRibbonTask", "FormatRibbonTask")),
                "the original two affected tabs must exercise a scrollable viewport: " + checked);
        });
    }

    @Test
    void resizingAndChangingTabsSynchronizesDirectionsAndLocalizedLabels() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel host = fixture();
            ModernRibbonPanel ribbon = ribbon(host);
            String[] expected = "ja".equals(Locale.getDefault().getLanguage())
                ? new String[] {"リボンのグループを左にスクロール", "リボンのグループを右にスクロール"}
                : new String[] {"Scroll ribbon groups left", "Scroll ribbon groups right"};
            for (String tab : List.of("TaskRibbonTask", "FormatRibbonTask", "TaskRibbonTask")) {
                select(host, ribbon, tab, MainRibbonFrame.MINIMUM_SIZE.width);
                Navigation nav = assertNotNullNavigation(navigation(host), tab);
                nav.assertEndpoints();
                assertDescription(nav.previous(), expected[0]);
                assertDescription(nav.next(), expected[1]);
                // Tab controls remain navigation, not task commands/focus stealers.
                assertFalse(nav.previous().isFocusable());
                assertFalse(nav.next().isFocusable());
                nav.next().doClick(0);
                nav.assertEndpoints();
                select(host, ribbon, tab, 1280);
                Navigation medium = navigation(host);
                if (medium != null) medium.assertEndpoints();
                select(host, ribbon, tab, 4000);
                assertNull(navigation(host), "wide ribbon must not keep redundant scroll controls");
            }
        });
    }

    private static Navigation assertNotNullNavigation(Navigation nav, String tab) {
        assertNotNull(nav, tab + " must exercise narrow navigation");
        return nav;
    }

    private static void assertDescription(AbstractButton button, String text) {
        assertEquals(text, button.getToolTipText());
        assertEquals(text, button.getAccessibleContext().getAccessibleName());
        assertEquals(text, button.getAccessibleContext().getAccessibleDescription());
    }

    private static JPanel fixture() {
        return MenuManager.getInstance(MenuActionMapSupport.noopActionMap())
            .createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
    }

    private static ModernRibbonPanel ribbon(JPanel host) {
        return (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
    }

    private static void select(JPanel host, ModernRibbonPanel ribbon, String tab, int width) {
        ribbon.setVisibleContextualTabs(MenuDefinitionSupport.menuInternalBundle().containsKey(tab + ".contextual")
            ? Set.of(tab) : Set.of());
        host.setSize(width, host.getPreferredSize().height);
        ribbon.selectTab(tab);
        for (int i = 0; i < 4; i++) layout(host);
    }

    private static Navigation navigation(JPanel host) {
        AbstractButton next = findButton(host, ModernRibbonPanel.SCROLL_NEXT_PROPERTY);
        if (next == null) return null;
        AbstractButton previous = findButton(host, ModernRibbonPanel.SCROLL_PREVIOUS_PROPERTY);
        assertNotNull(previous);
        JScrollPane scroll = java.util.Arrays.stream(next.getParent().getComponents())
            .filter(JScrollPane.class::isInstance).map(JScrollPane.class::cast).findFirst().orElseThrow();
        assertSame(next.getParent(), previous.getParent());
        return new Navigation(scroll, previous, next);
    }

    private static AbstractButton findButton(Container root, String key) {
        for (Component child : root.getComponents()) {
            if (!child.isVisible()) continue;
            if (child instanceof AbstractButton button && Boolean.TRUE.equals(button.getClientProperty(key))) return button;
            if (child instanceof Container container) {
                AbstractButton nested = findButton(container, key);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static void layout(Container root) {
        root.doLayout();
        for (Component child : root.getComponents()) if (child instanceof Container nested) layout(nested);
    }
}
