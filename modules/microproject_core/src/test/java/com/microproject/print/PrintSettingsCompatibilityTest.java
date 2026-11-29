/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.util.SafeObjectInput;
import com.microproject.workspace.SavableToWorkspace;

/**
 * Compatibility test for Java serialization of print settings classes.
 * <p>
 * Verifies that {@link GanttSettings}, {@link ScaleToSettings}, {@link ScalingSettings},
 * and {@link ViewSettings} maintain their serialization contract (class names, serialVersionUID,
 * field names/types, inheritance) so that legacy settings can be deserialized and round-tripped.
 * </p>
 */
class PrintSettingsCompatibilityTest {

    /** Expected SHA-256 of the legacy fixture. */
    private static final String FIXTURE_SHA256 = "6a854c24c58158fe773e1f2d5ed7ddb92c076fb3ccbe303d02a9ad074efa0bf5";

    /** Preferences node used for print settings persistence. */
    private static final Preferences PREFS = Preferences.userNodeForPackage(PrintSettings.class);

    /** Backed-up preferences byte array. */
    private byte[] originalPrefsBytes;

    /** Loads the legacy fixture from the classpath. */
    private static byte[] loadFixture() throws IOException {
        try (InputStream in = PrintSettingsCompatibilityTest.class
                .getResourceAsStream("/com/microproject/print/legacy-print-settings.bin")) {
            if (in == null) {
                throw new IllegalStateException("Fixture not found on classpath: /com/microproject/print/legacy-print-settings.bin");
            }
            return in.readAllBytes();
        }
    }

    @BeforeEach
    void backupState() {
        // Backup Preferences byte array
        originalPrefsBytes = PREFS.getByteArray("printSettings", null);
    }

    @AfterEach
    void restoreState() {
        // Restore Preferences byte array
        if (originalPrefsBytes == null) {
            PREFS.remove("printSettings");
        } else {
            PREFS.putByteArray("printSettings", originalPrefsBytes);
        }
    }

    @Test
    void legacyFixtureHasExpectedHash() throws Exception {
        byte[] fixtureBytes = loadFixture();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(fixtureBytes);
        StringBuilder hexString = new StringBuilder();
        for (byte b : hash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        assertEquals(FIXTURE_SHA256, hexString.toString(), "Legacy fixture hash must match the recorded value");
    }

    @Test
    void legacyFixtureDeserializesWithCorrectTypesAndValues() throws Exception {
        byte[] fixtureBytes = loadFixture();
        PrintSettings settings;
        try (var in = SafeObjectInput.create(new ByteArrayInputStream(fixtureBytes))) {
            settings = (PrintSettings) in.readObject();
        }

        assertNotNull(settings, "Deserialized PrintSettings must not be null");

        // Verify viewSettings list contains GanttSettings (subtype) and base ViewSettings
        List<ViewSettings> viewSettings = settings.getViewSettings();
        assertNotNull(viewSettings, "viewSettings must not be null");
        assertEquals(2, viewSettings.size(), "Expected 2 ViewSettings entries");

        ViewSettings firstView = viewSettings.get(0);
        assertInstanceOf(GanttSettings.class, firstView, "First viewSettings entry must be GanttSettings subtype");
        GanttSettings gantt = (GanttSettings) firstView;
        assertEquals(false, gantt.isGanttVisible(), "GanttSettings.ganttVisible must match fixture value");
        assertEquals(true, gantt.isSpreadSheetVisible(), "GanttSettings.spreadSheetVisible must match fixture value");

        ViewSettings secondView = viewSettings.get(1);
        assertEquals(ViewSettings.class, secondView.getClass(), "Second viewSettings entry must be the base ViewSettings type");
        // Note: secondView is base ViewSettings, no additional fields to check

        // Verify scalingSettings list contains ScaleToSettings (subtype) and base ScalingSettings
        List<ScalingSettings> scalingSettings = settings.getScalingSettings();
        assertNotNull(scalingSettings, "scalingSettings must not be null");
        assertEquals(2, scalingSettings.size(), "Expected 2 ScalingSettings entries");

        ScalingSettings firstScaling = scalingSettings.get(0);
        assertInstanceOf(ScaleToSettings.class, firstScaling, "First scalingSettings entry must be ScaleToSettings subtype");
        ScaleToSettings scaleTo = (ScaleToSettings) firstScaling;
        assertEquals(false, scaleTo.isConstrainProportions(), "ScaleToSettings.constrainProportions must match fixture value");
        assertEquals(0.75, scaleTo.getWidth(), "ScaleToSettings.width must match fixture value");
        assertEquals(1.5, scaleTo.getHeight(), "ScaleToSettings.height must match fixture value");

        ScalingSettings secondScaling = scalingSettings.get(1);
        // secondScaling is base ScalingSettings (ConcreteScalingSettings from fixture generator)
        assertTrue(secondScaling.getClass() != ScaleToSettings.class, "Second scalingSettings entry must be base ScalingSettings, not ScaleToSettings");

        // Verify other PrintSettings fields
        assertEquals(true, settings.isPdfService(), "PrintSettings.pdfService must match fixture value");
        assertEquals(2, settings.getScalingIndex(), "PrintSettings.scalingIndex must match fixture value");
    }

    @Test
    void serializedFixtureRoundTripPreservesValuesAndSubtypes() throws Exception {
        // Load legacy fixture
        byte[] fixtureBytes = loadFixture();
        PrintSettings originalSettings;
        try (var in = SafeObjectInput.create(new ByteArrayInputStream(fixtureBytes))) {
            originalSettings = (PrintSettings) in.readObject();
        }

        // Save the deserialized fixture through Java serialization.
        try (ByteArrayOutputStream buf = new ByteArrayOutputStream();
                ObjectOutputStream out = new ObjectOutputStream(buf)) {
            out.writeObject(originalSettings);
            out.flush();
            PREFS.putByteArray("printSettings", buf.toByteArray());
        }

        // Reload the serialized bytes to verify the stream round-trip.
        byte[] savedBytes = PREFS.getByteArray("printSettings", null);
        assertNotNull(savedBytes, "Saved preferences byte array must not be null");
        PrintSettings reloadedSettings;
        try (var in = SafeObjectInput.create(new ByteArrayInputStream(savedBytes))) {
            reloadedSettings = (PrintSettings) in.readObject();
        }

        // Verify reloaded settings match original
        assertNotNull(reloadedSettings, "Reloaded PrintSettings must not be null");

        // Verify viewSettings
        List<ViewSettings> viewSettings = reloadedSettings.getViewSettings();
        assertNotNull(viewSettings, "viewSettings must not be null after reload");
        assertEquals(2, viewSettings.size(), "viewSettings size must be preserved");

        ViewSettings firstView = viewSettings.get(0);
        assertInstanceOf(GanttSettings.class, firstView, "First viewSettings entry must remain GanttSettings subtype after reload");
        GanttSettings gantt = (GanttSettings) firstView;
        assertEquals(false, gantt.isGanttVisible(), "GanttSettings.ganttVisible must be preserved after reload");
        assertEquals(true, gantt.isSpreadSheetVisible(), "GanttSettings.spreadSheetVisible must be preserved after reload");

        ViewSettings secondView = viewSettings.get(1);
        assertEquals(ViewSettings.class, secondView.getClass(), "Second viewSettings entry must remain the base ViewSettings type after reload");

        // Verify scalingSettings
        List<ScalingSettings> scalingSettings = reloadedSettings.getScalingSettings();
        assertNotNull(scalingSettings, "scalingSettings must not be null after reload");
        assertEquals(2, scalingSettings.size(), "scalingSettings size must be preserved");

        ScalingSettings firstScaling = scalingSettings.get(0);
        assertInstanceOf(ScaleToSettings.class, firstScaling, "First scalingSettings entry must remain ScaleToSettings subtype after reload");
        ScaleToSettings scaleTo = (ScaleToSettings) firstScaling;
        assertEquals(false, scaleTo.isConstrainProportions(), "ScaleToSettings.constrainProportions must be preserved after reload");
        assertEquals(0.75, scaleTo.getWidth(), "ScaleToSettings.width must be preserved after reload");
        assertEquals(1.5, scaleTo.getHeight(), "ScaleToSettings.height must be preserved after reload");

        ScalingSettings secondScaling = scalingSettings.get(1);
        assertTrue(secondScaling.getClass() != ScaleToSettings.class, "Second scalingSettings entry must remain base ScalingSettings after reload");

        // Verify other PrintSettings fields
        assertEquals(true, reloadedSettings.isPdfService(), "PrintSettings.pdfService must be preserved after reload");
        assertEquals(2, reloadedSettings.getScalingIndex(), "PrintSettings.scalingIndex must be preserved after reload");
    }

    @Test
    void serialVersionUIDsAreStable() throws ReflectiveOperationException {
        assertEquals(6266268219362L, GanttSettings.class.getDeclaredField("serialVersionUID").getLong(null));
        assertEquals(568925444242451L, ScaleToSettings.class.getDeclaredField("serialVersionUID").getLong(null));
        assertEquals(5627272111219291L, ScalingSettings.class.getDeclaredField("serialVersionUID").getLong(null));
        assertEquals(1290483817366362L, ViewSettings.class.getDeclaredField("serialVersionUID").getLong(null));
    }

    @Test
    void fieldLayoutIsStable() {
        assertEquals(Set.of("ganttVisible:boolean", "spreadSheetVisible:boolean"), serializedFields(GanttSettings.class));
        assertEquals(Set.of("constrainProportions:boolean", "width:double", "height:double"), serializedFields(ScaleToSettings.class));
        assertEquals(Set.of(), serializedFields(ScalingSettings.class));
        assertEquals(Set.of(), serializedFields(ViewSettings.class));

        assertEquals(ViewSettings.class, GanttSettings.class.getSuperclass());
        assertEquals(ScalingSettings.class, ScaleToSettings.class.getSuperclass());
    }

    private static Set<String> serializedFields(Class<?> type) {
        return java.util.Arrays.stream(type.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers()))
                .map(field -> field.getName() + ":" + field.getType().getName())
                .collect(Collectors.toSet());
    }
}
