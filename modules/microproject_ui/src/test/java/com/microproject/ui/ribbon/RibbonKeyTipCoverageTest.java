/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ui.ribbon.SwingRibbonFactory;

/**
 * Verifies that every command of the standard tabs and the Gantt Format tab has a KeyTip,
 * no duplicate or prefix KeyTips exist within each tab, and CSV spec matches properties.
 */
class RibbonKeyTipCoverageTest {

    @Test
    void viewKeyTipsFollowTheDocumentedSequences() {
        Map<String, String> keys = new HashMap<>();
        for (var band : findTab(buildModel(), "ViewRibbonTask").getBands())
            for (var button : band.getButtons()) keys.put(button.getId(), button.getKeyTip());
        assertEquals("GG", keys.get("RibbonGantt"));
        assertEquals("KK", keys.get("RibbonTaskUsageDetail"));
        assertEquals("PP", keys.get("RibbonTeamPlanner"));
        assertEquals("SS", keys.get("RibbonResources"));
        assertEquals("TL", keys.get("RibbonTimeline"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TaskRibbonTask", "ResourceRibbonTask", "ReportRibbonTask", "ProjectRibbonTask",
        "ViewRibbonTask", "HelpRibbonTask", "FormatRibbonTask", "ReportTableDesignRibbonTask"})
    void tabCommandsHaveKeyTipsNoDuplicates(String tabId) {
        SwingRibbonModel.RibbonTab tab = findTab(buildModel(), tabId);
        assertNotNull(tab, tabId + " must exist");

        Map<String, String> commandKeyTips = new HashMap<>();
        for (SwingRibbonModel.RibbonBand band : tab.getBands()) {
            for (SwingRibbonModel.RibbonButton button : band.getButtons()) {
                String keyTip = button.getKeyTip();
                assertNotNull(keyTip, "Command " + button.getId() + " in " + tabId + " must have a KeyTip");
                assertFalse(keyTip.isBlank(), "Command " + button.getId() + " KeyTip must not be blank");
                commandKeyTips.put(button.getId(), keyTip);
            }
        }
        assertFalse(commandKeyTips.isEmpty(), tabId + " must hold commands");
        verifyNoConflicts(commandKeyTips, tabId);
        verifyCsvMatchesProperties(commandKeyTips, tabId);
    }

    /** Two tabs with one key leave the second tab, and every KeyTip on it, out of reach. */
    @ParameterizedTest
    @ValueSource(strings = {"", "ja"})
    void everyStandardTabHasItsOwnAccessKey(String language) {
        ResourceBundle[] bundles = MenuDefinitionSupport.ribbonBundles(Locale.of(language));
        ExtToolBarFactory factory = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
        SwingRibbonModel model = new SwingRibbonFactory(new MenuRibbonCommandSource(factory), bundles)
            .createModel(MenuManager.STANDARD_RIBBON);
        Map<String, String> owners = new HashMap<>();
        for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
            String accessKey = tab.getAccessKey();
            if (accessKey == null || accessKey.isBlank()) {
                assertTrue(tab.isContextual(), "Standard tab " + tab.getId() + " must have an access key");
                continue;
            }
            String previous = owners.put(accessKey.trim().toUpperCase(Locale.ROOT), tab.getId());
            assertNull(previous, "Tabs " + previous + " and " + tab.getId() + " share the key " + accessKey);
        }
        assertEquals("HelpRibbonTask", owners.get("L"));
    }

    @Test
    void formatTabHasAccessKey() {
        ResourceBundle internal = MenuDefinitionSupport.menuInternalBundle();
        String accessKey = internal.getString("FormatRibbonTask.accessKey");
        assertNotNull(accessKey, "FormatRibbonTask must have an accessKey");
        assertFalse(accessKey.isBlank(), "FormatRibbonTask accessKey must not be blank");
        assertEquals(1, accessKey.length(), "FormatRibbonTask accessKey must be a single letter");
    }

    @Test
    void existingKeyTipsUnchanged() {
        // Verify existing KeyTips are preserved
        SwingRibbonModel model = buildModel();

        assertKeyTip(model, "RibbonPaste", "V");
        assertKeyTip(model, "RibbonCopy", "C");
        assertKeyTip(model, "RibbonCut", "X");
        assertKeyTip(model, "RibbonFormatPainter", "FP");
        assertKeyTip(model, "RibbonCustomFields", "FI");

        // Tab access keys
        ResourceBundle internal = MenuDefinitionSupport.menuInternalBundle();
        assertEquals("F", internal.getString("FileRibbonTask.accessKey"));
        assertEquals("H", internal.getString("TaskRibbonTask.accessKey"));
        assertEquals("R", internal.getString("ResourceRibbonTask.accessKey"));
        assertEquals("E", internal.getString("ReportRibbonTask.accessKey"));
        assertEquals("P", internal.getString("ProjectRibbonTask.accessKey"));
        assertEquals("W", internal.getString("ViewRibbonTask.accessKey"));
    }

    private SwingRibbonModel buildModel() {
        ResourceBundle[] bundles = MenuDefinitionSupport.ribbonBundles(Locale.ROOT);
        ExtToolBarFactory factory = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
        MenuRibbonCommandSource source = new MenuRibbonCommandSource(factory);
        SwingRibbonFactory ribbonFactory = new SwingRibbonFactory(source, bundles);
        return ribbonFactory.createModel(MenuManager.STANDARD_RIBBON);
    }

    private SwingRibbonModel.RibbonTab findTab(SwingRibbonModel model, String tabId) {
        for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
            if (tabId.equals(tab.getId())) return tab;
        }
        return null;
    }

    private void verifyNoConflicts(Map<String, String> commandKeyTips, String tabName) {
        List<String> tips = new ArrayList<>(commandKeyTips.values());
        Set<String> seen = new HashSet<>();
        for (String tip : tips) {
            if (!seen.add(tip)) {
                fail(tabName + " tab has duplicate KeyTip: " + tip);
            }
        }
        // Check prefix conflicts
        for (int i = 0; i < tips.size(); i++) {
            for (int j = i + 1; j < tips.size(); j++) {
                String a = tips.get(i);
                String b = tips.get(j);
                if (a.startsWith(b) || b.startsWith(a)) {
                    fail(tabName + " tab has prefix conflict: " + a + " vs " + b);
                }
            }
        }
    }

    private void verifyCsvMatchesProperties(Map<String, String> commandKeyTips, String tabName) {
        Map<String, String> seen = new HashMap<>();
        String resource = "msp-ribbon-control-spec.csv";
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            assertEquals("ribbonId,mspControlId,mspKind,mspActivation,evidence,location,popupItems,keyTip,rationale",
                reader.readLine());
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isBlank()) continue;
                String[] cells = line.split(",", 9);
                assertEquals(9, cells.length, line);
                String expected = commandKeyTips.get(cells[0]);
                if (expected == null) continue;
                assertEquals(expected, cells[7], tabName + ": " + cells[0]);
                assertFalse(cells[8].isBlank(), cells[0] + " needs a KeyTip rationale");
                assertTrue(seen.put(cells[0], cells[7]) == null, "Duplicate CSV row: " + cells[0]);
            }
        } catch (IOException ex) {
            throw new AssertionError("Cannot read " + resource, ex);
        }
        assertEquals(commandKeyTips, seen, tabName + " CSV must cover every command");
    }

    private void assertKeyTip(SwingRibbonModel model, String commandId, String expectedKeyTip) {
        for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
            for (SwingRibbonModel.RibbonBand band : tab.getBands()) {
                for (SwingRibbonModel.RibbonButton button : band.getButtons()) {
                    if (commandId.equals(button.getId())) {
                        assertEquals(expectedKeyTip, button.getKeyTip(),
                            commandId + " KeyTip must remain " + expectedKeyTip);
                        return;
                    }
                }
            }
        }
        fail("Command " + commandId + " not found in model");
    }
}
