/*
 * MIT License
 * Copyright (c) 2027 microProject
 *
 * Standalone research probe for issue #3975. Not part of product or release.
 */
import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.imageio.ImageIO;
import org.openpdf.text.Document;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.DefaultFontMapper;
import org.openpdf.text.pdf.GlyphLayoutManager;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfGraphics2D;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfObject;
import org.openpdf.text.pdf.PdfString;
import org.openpdf.text.pdf.PdfWriter;

/**
 * Independently compares one physical font and one logical line at a time.
 * No app code, font downloads, hidden text, raster-PDF workaround, or new
 * runtime dependencies. Successful creation alone is NOT an acceptance result.
 */
public final class ComplexScriptProbe {
    private static final int WIDTH = 480, HEIGHT = 110, X = 36, BASELINE = 64;
    private static final float SIZE = 22f;
    private static final int SCALE = 2;
    private record Sample(String id, String text, Path file) {}
    private enum Variant { GRAPHICS, LAYOUT_NONE, LAYOUT_RUN, LAYOUT_WHOLE }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            throw new IllegalArgumentException("Usage: <new output directory> <Arabic.ttf> <Devanagari.ttf> <Thai.ttf>");
        }
        Path out = Path.of(args[0]);
        Files.createDirectory(out); // refuse replacement of existing artifacts
        // Independent, original synthetic texts. Explicit logical Unicode order,
        // directional/combining marks are not rewritten before extraction.
        var samples = new Sample[] {
            new Sample("ar", "المَشْرُوع 123.45 ر.س", Path.of(args[1])),
            new Sample("ar-mixed", "العربية 123.45 ABC", Path.of(args[1])),
            new Sample("hi", "क्षेत्र में कार्य 123.45 ₹", Path.of(args[2])),
            new Sample("hi-mixed", "कर्म 123.45 ABC", Path.of(args[2])),
            new Sample("th", "งานที่เสร็จ 123.45 ฿", Path.of(args[3])),
            new Sample("th-mixed", "น้ำ 123.45 ABC", Path.of(args[3]))
        };
        System.out.println("JDK=" + Runtime.version() + " OpenPDF=" +
            Document.class.getProtectionDomain().getCodeSource().getLocation());
        for (Sample sample : samples) {
            Files.writeString(out.resolve(sample.id() + ".expected.txt"), sample.text() + "\n", StandardCharsets.UTF_8);
            Path file;
            byte[] bytes;
            Font font;
            try {
                file = sample.file().toRealPath();
                bytes = Files.readAllBytes(file);
                requireEmbeddableStaticTrueType(bytes);
                font = Font.createFont(Font.TRUETYPE_FONT, file.toFile()).deriveFont(SIZE);
                int missing = font.canDisplayUpTo(sample.text());
                if (missing != -1) {
                    throw new IllegalArgumentException("Fixture lacks U+" + Integer.toHexString(sample.text().codePointAt(missing)) +
                        ": " + sample.id() + " / " + font.getPSName());
                }
                System.out.println(sample.id() + " font=" + font.getPSName() + " bytes=" + bytes.length +
                    " sha256=" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                reference(out, sample, font);
            } catch (Exception failure) {
                Files.writeString(out.resolve(sample.id() + ".setup-error.txt"), failure.toString(), StandardCharsets.UTF_8);
                System.err.println(sample.id() + " setup failed: " + failure);
                continue;
            }
            for (Variant variant : Variant.values()) {
                Path pdf = out.resolve(sample.id() + "-" + variant + ".pdf");
                try {
                    write(pdf, sample, font, file, bytes, variant);
                    System.out.println(pdf.getFileName() + " created; bytes=" + Files.size(pdf));
                } catch (Exception failure) {
                    // Preserve all other candidate/fixture evidence and report actual
                    // unsupported route. No generated partial PDF is accepted.
                    Files.deleteIfExists(pdf);
                    Files.writeString(out.resolve(pdf.getFileName() + ".error.txt"), failure.toString(), StandardCharsets.UTF_8);
                    System.err.println(pdf.getFileName() + ": " + failure);
                }
            }
        }
    }

    private static void reference(Path out, Sample sample, Font font) throws Exception {
        var image = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.scale(SCALE, SCALE);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, WIDTH, HEIGHT);
            g.setColor(Color.BLACK);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            var line = new TextLayout(sample.text(), font, g.getFontRenderContext());
            if (X + line.getAdvance() >= WIDTH - X)
                throw new IllegalArgumentException("Fixture exceeds page: " + sample.id());
            line.draw(g, X, BASELINE);
            System.out.println(sample.id() + " AWT logical UTF16=" + sample.text().length() +
                " advance=" + line.getAdvance() + " visualBounds=" + line.getBounds());
        } finally {
            g.dispose();
        }
        if (!ImageIO.write(image, "PNG", out.resolve(sample.id() + "-AWT.png").toFile()))
            throw new IllegalStateException("No PNG writer");
    }

    private static void write(Path output, Sample sample, Font font, Path file, byte[] bytes, Variant variant)
            throws Exception {
        try (var stream = Files.newOutputStream(output);
             var doc = new Document(new Rectangle(WIDTH, HEIGHT), 0, 0, 0, 0)) {
            var manager = new GlyphLayoutManager().setWriteActualText(variant == Variant.LAYOUT_RUN);
            BaseFont pdfFont;
            if (variant == Variant.GRAPHICS) {
                // Same basic physical identity-H route as GraphPdfGraphics with one
                // covering face; use a fixed mapper, not a scan of host font dirs.
                pdfFont = BaseFont.createFont(file.toString(), BaseFont.IDENTITY_H, true, false, bytes, null);
            } else {
                try (var input = Files.newInputStream(file)) {
                    pdfFont = manager.loadFont(file.getFileName().toString(), input, SIZE).getBaseFont();
                }
                doc.setGlyphLayoutManager(manager);
            }
            if (!pdfFont.isEmbedded()) throw new IllegalStateException("Font not embedded");
            var writer = PdfWriter.getInstance(doc, stream);
            doc.open();
            var cb = writer.getDirectContent();
            if (variant == Variant.GRAPHICS) {
                var mapper = new DefaultFontMapper() {
                    @Override public BaseFont awtToPdf(Font f) { return pdfFont; }
                };
                var g = new PdfGraphics2D(cb, WIDTH, HEIGHT, mapper, false, false, 0);
                try {
                    g.setCompositeFontDrawerEnabled(false);
                    g.setFont(font);
                    g.setColor(Color.BLACK);
                    g.drawString(sample.text(), X, BASELINE);
                } finally { g.dispose(); }
            } else {
                var whole = variant == Variant.LAYOUT_WHOLE;
                if (whole) beginWholeLogicalText(cb, sample.text());
                cb.beginText();
                cb.setFontAndSize(pdfFont, SIZE);
                cb.setTextMatrix(X, HEIGHT - BASELINE);
                manager.showText(cb, pdfFont, SIZE, sample.text());
                cb.endText();
                if (whole) cb.endMarkedContentSequence();
            }
        }
    }

    private static void beginWholeLogicalText(PdfContentByte cb, String text) {
        var properties = new PdfDictionary();
        properties.put(PdfName.ACTUALTEXT, new PdfString(text, PdfObject.TEXT_UNICODE));
        cb.beginMarkedContentSequence(PdfName.SPAN, properties, true);
    }

    // Explicit conservative subset of production's font admission: static TrueType,
    // no restricted/no-subsetting/bitmap-only flags. No TTC/variable/CFF in this probe.
    // A local license and permission to embed are still required; no redistribution.
    private static void requireEmbeddableStaticTrueType(byte[] bytes) {
        var font = ByteBuffer.wrap(bytes);
        if (bytes.length < 12 || font.getInt(0) != 0x00010000)
            throw new IllegalArgumentException("A static TrueType face is required");
        int count = Short.toUnsignedInt(font.getShort(4));
        if (12L + 16L * count > bytes.length) throw new IllegalArgumentException("Invalid table directory");
        boolean allowed = false;
        for (int i = 0; i < count; i++) {
            int record = 12 + 16 * i;
            int tag = font.getInt(record);
            if (tag == 0x66766172) throw new IllegalArgumentException("Variable font excluded");
            if (tag != 0x4f532f32) continue;
            int offset = font.getInt(record + 8), length = font.getInt(record + 12);
            if (offset < 0 || length < 10 || (long) offset + length > bytes.length)
                throw new IllegalArgumentException("Invalid OS/2 table");
            allowed = (Short.toUnsignedInt(font.getShort(offset + 8)) & 0x0302) == 0;
        }
        if (!allowed) throw new IllegalArgumentException("Font embedding or subsetting not admitted");
    }
}
