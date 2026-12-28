/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.help;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Panel;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.List;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class HelpUtilLifetimeTest {
    private record Fixture(JPanel retained, List<WeakReference<?>> abandoned) {}

    private static Fixture register() {
        var parent = new JPanel();
        var child = new JPanel();
        parent.add(child);
        parent.setToolTipText("existing");
        HelpUtil.addHelp(parent, "parent");
        assertEquals("existing", parent.getToolTipText());
        assertEquals("parent", HelpUtil.findHelp(child));
        HelpUtil.addHelp(child, "child");
        assertEquals(HelpUtil.helpTipLabel(), child.getToolTipText());
        assertEquals("child", HelpUtil.findHelp(child));
        HelpUtil.addHelp(child, null);
        assertEquals("parent", HelpUtil.findHelp(child));
        var abandoned = new JPanel();
        var awt = new Panel();
        abandoned.add(awt);
        HelpUtil.addHelp(abandoned, "discard");
        HelpUtil.addHelp(awt, "awt");
        assertEquals("awt", HelpUtil.findHelp(awt));
        return new Fixture(child, List.of(new WeakReference<>(abandoned), new WeakReference<>(awt)));
    }

    @Test
    void helpRegistryDoesNotOwnAbandonedControlsButLiveHierarchyKeepsItsHelp() throws Exception {
        var f = new Fixture[1];
        SwingUtilities.invokeAndWait(() -> f[0] = register());
        SwingUtilities.invokeAndWait(() -> {}); // Let the registration event leave the dispatch queue.
        var fixture = f[0];
        for (int i = 0; i < 40 && fixture.abandoned().stream().anyMatch(r -> !r.refersTo(null)); i++) {
            System.gc();
            Thread.sleep(25);
        }
        for (var ref : fixture.abandoned()) assertTrue(ref.refersTo(null), "Registry retained an abandoned control");
        SwingUtilities.invokeAndWait(() -> assertEquals("parent", HelpUtil.findHelp(fixture.retained())));
        Reference.reachabilityFence(fixture);
    }
}
