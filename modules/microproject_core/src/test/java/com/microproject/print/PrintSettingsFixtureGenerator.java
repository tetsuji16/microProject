/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.print;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;

/**
 * Legacy fixture generator class retained for deserialization compatibility.
 * <p>
 * The {@code legacy-print-settings.bin} fixture was serialized with a nested
 * {@code ConcreteScalingSettings} class inside this generator. This class must
 * remain available (compiled into the test classpath) so that the fixture can
 * be deserialized.
 * </p>
 */
public final class PrintSettingsFixtureGenerator {

    /** Serializable concrete subclass of abstract ScalingSettings used in the legacy fixture. */
    public static class ConcreteScalingSettings extends ScalingSettings {

        /** Serialization identifier; must not change. */
        private static final long serialVersionUID = 1L;

    }

    private PrintSettingsFixtureGenerator() {
    }

    @Test
    void generateLegacyPrintSettingsFixture() throws Exception {
        PrintSettings settings = new PrintSettings();

        // Set identifiable values
        settings.setPdfService(true);
        settings.setPrintServiceName("TestPrinter");
        settings.setScalingIndex(2);

        // Create view settings - include GanttSettings (subtype)
        ArrayList<ViewSettings> viewSettings = new ArrayList<>();
        GanttSettings ganttSettings = new GanttSettings();
        ganttSettings.setGanttVisible(false); // identifiable: false instead of default true
        ganttSettings.setSpreadSheetVisible(true);
        viewSettings.add(ganttSettings);
        ViewSettings baseViewSettings = new ViewSettings();
        viewSettings.add(baseViewSettings);
        settings.setViewSettings(viewSettings);

        // Create scaling settings - include ScaleToSettings (subtype)
        ArrayList<ScalingSettings> scalingSettings = new ArrayList<>();
        ScaleToSettings scaleToSettings = new ScaleToSettings();
        scaleToSettings.setConstrainProportions(false); // identifiable: false instead of default true
        scaleToSettings.setWidth(0.75); // identifiable: 0.75 instead of default 1.0
        scaleToSettings.setHeight(1.5); // identifiable: 1.5 instead of default 1.0
        scalingSettings.add(scaleToSettings);
        ScalingSettings baseScalingSettings = new ConcreteScalingSettings();
        scalingSettings.add(baseScalingSettings);
        settings.setScalingSettings(scalingSettings);

        // Serialize to file
        File outputFile = new File("src/test/resources/com/microproject/print/legacy-print-settings.bin");
        outputFile.getParentFile().mkdirs();
        try (ByteArrayOutputStream buf = new ByteArrayOutputStream();
                ObjectOutputStream out = new ObjectOutputStream(buf)) {
            out.writeObject(settings);
            out.flush();
            Files.write(outputFile.toPath(), buf.toByteArray());
        }

        // Calculate SHA-256
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(Files.readAllBytes(outputFile.toPath()));
        StringBuilder hexString = new StringBuilder();
        for (byte b : hash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1)
                hexString.append('0');
            hexString.append(hex);
        }
        System.out.println("Fixture created: " + outputFile.getAbsolutePath());
        System.out.println("SHA-256: " + hexString.toString());
        System.out.println("Size: " + outputFile.length() + " bytes");

        assertNotNull(hexString.toString());
    }
}