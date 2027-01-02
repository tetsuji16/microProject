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
import java.awt.font.TextAttribute;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.Base64;
import java.util.Comparator;
import java.text.AttributedString;
import java.text.Bidi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.regex.Pattern;
import org.openpdf.text.pdf.GlyphLayoutFontManager.FontOptions;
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
        if (args.length != 8) {
            throw new IllegalArgumentException("Usage: <new output directory> <Arabic.ttf> <Devanagari.ttf> <Thai.ttf> <Latin.ttf> <Tamil.ttf> <Khmer.ttf> <UrduNastaliq.ttf>");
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
            new Sample("th-mixed", "น้ำ 123.45 ABC", Path.of(args[3])),
            new Sample("ta", "திட்டம் முடிந்தது 123.45 ₹ ABC", Path.of(args[5])),
            new Sample("km", "គម្រោង 123.45 ៛ ABC", Path.of(args[6])),
            new Sample("fa", "برنامه‌ریزی 123.45 ریال ABC", Path.of(args[1])),
            new Sample("ur", "منصوبۂ 123.45 روپے ABC", Path.of(args[7]))
        };
        System.out.println("JDK=" + Runtime.version() + " OpenPDF=" +
            Document.class.getProtectionDomain().getCodeSource().getLocation());
        Face fallback = face(Path.of(args[4]));
        for (Sample sample : samples) {
            Files.writeString(out.resolve(sample.id() + ".expected.txt"), sample.text() + "\n", StandardCharsets.UTF_8);
            try {
                Face primary = face(sample.file());
                // Retain the first isolated experiment for every complete physical
                // face (especially Arabic/Hindi): the strict matrix remains comparable.
                if (!Boolean.getBoolean("microproject.research.cidOnly") && primary.font().canDisplayUpTo(sample.text()) == -1) {
                    reference(out, sample, primary.font());
                    for (Variant variant : Variant.values()) {
                        Path pdf = out.resolve(sample.id() + "-" + variant + ".pdf");
                        try {
                            write(pdf, sample, primary.font(), primary.file(), primary.bytes(), variant);
                            System.out.println(pdf.getFileName() + " created; bytes=" + Files.size(pdf));
                        } catch (Exception failure) { recordFailure(pdf, failure); }
                    }
                } else {
                    System.out.println(sample.id() + " one-face route unavailable (not scored as passing)");
                }
                var plan = plan(sample.text(), primary, fallback);
                referenceComposite(out, sample, plan);
                try { exportClusters(out, sample, plan); }
                catch (Exception failure) {
                    Files.writeString(out.resolve(sample.id() + ".clusters.error.txt"), failure.toString(), StandardCharsets.UTF_8);
                    System.err.println(sample.id() + " cluster export failed: " + failure);
                }
                if (!Boolean.getBoolean("microproject.research.cidOnly")) for (Composite variant : Composite.values()) {
                    Path pdf = out.resolve(sample.id() + "-" + variant + ".pdf");
                    try {
                        writeComposite(pdf, sample, plan, variant);
                        System.out.println(pdf.getFileName() + " created; bytes=" + Files.size(pdf));
                    } catch (Exception failure) { recordFailure(pdf, failure); }
                }
            } catch (Exception failure) {
                Files.writeString(out.resolve(sample.id() + ".setup-error.txt"), failure.toString(), StandardCharsets.UTF_8);
                System.err.println(sample.id() + " setup failed: " + failure);
            }
        }
    }

    private static void recordFailure(Path pdf, Exception failure) throws Exception {
        Files.deleteIfExists(pdf);
        Files.writeString(pdf.resolveSibling(pdf.getFileName() + ".error.txt"), failure.toString(), StandardCharsets.UTF_8);
        System.err.println(pdf.getFileName() + ": " + failure);
    }

    private record Face(Path file, byte[] bytes, Font font) {}
    private static Face face(Path input) throws Exception {
        Path file = input.toRealPath();
        byte[] bytes = Files.readAllBytes(file);
        requireEmbeddableStaticTrueType(bytes);
        Font font = Font.createFont(Font.TRUETYPE_FONT, file.toFile()).deriveFont(SIZE);
        System.out.println("font=" + font.getPSName() + " bytes=" + bytes.length +
            " sha256=" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        return new Face(file, bytes, font);
    }

    private record Run(int start, int end, byte level, Face face) {}
    private record Plan(List<Run> logical, List<Run> visual) {}
    private enum Composite { COMPOSITE_VISUAL, COMPOSITE_LOGICAL, COMPOSITE_WHOLE }

    private static Plan plan(String text, Face primary, Face fallback) {
        // Segment the whole paragraph into extended grapheme clusters first,
        // then merge adjacent clusters with identical face and bidi level.
        // Conflicting bidi levels inside a cluster are rejected, not split.
        Bidi bidi = new Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
        List<Run> runs = new ArrayList<>();
        var cluster = Pattern.compile("\\X").matcher(text);
        int next = 0;
        while (cluster.find()) {
            int start = cluster.start(), end = cluster.end();
            if (start != next || end <= start) throw new IllegalStateException("cluster coverage gap");
            next = end;
            String part = text.substring(start, end);
            byte level = (byte) bidi.getLevelAt(start);
            for (int i = start; i < end; i++) {
                if (bidi.getLevelAt(i) != level) throw new IllegalArgumentException("mixed bidi level within cluster");
            }
            Face chosen = primary.font().canDisplayUpTo(part) < 0 ? primary :
                fallback.font().canDisplayUpTo(part) < 0 ? fallback : null;
            if (chosen == null) throw new IllegalArgumentException("cluster has no covering physical face: [" + part + "]");
            if (!runs.isEmpty()) {
                Run last = runs.getLast();
                if (last.face() == chosen && last.level() == level) {
                    runs.set(runs.size() - 1, new Run(last.start(), end, level, chosen));
                    continue;
                }
            }
            runs.add(new Run(start, end, level, chosen));
        }
        if (next != text.length()) throw new IllegalStateException("cluster coverage gap at end");
        var logical = List.copyOf(runs);
        Run[] visual = runs.toArray(Run[]::new);
        byte[] levels = new byte[visual.length];
        for (int i = 0; i < visual.length; i++) levels[i] = visual[i].level();
        Bidi.reorderVisually(levels, 0, visual, 0, visual.length);
        return new Plan(logical, List.of(visual));
    }

    private static void referenceComposite(Path out, Sample sample, Plan plan) throws Exception {
        var image = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.scale(SCALE, SCALE);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, WIDTH, HEIGHT);
            g.setColor(Color.BLACK);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            var attributed = new AttributedString(sample.text());
            for (Run run : plan.logical())
                attributed.addAttribute(TextAttribute.FONT, run.face().font(), run.start(), run.end());
            var line = new TextLayout(attributed.getIterator(), g.getFontRenderContext());
            if (X + line.getAdvance() >= WIDTH - X) throw new IllegalArgumentException("composite fixture exceeds page");
            line.draw(g, X, BASELINE);
            System.out.println(sample.id() + " composite AWT advance=" + line.getAdvance() + " visualBounds=" + line.getBounds());
        } finally { g.dispose(); }
        if (!ImageIO.write(image, "PNG", out.resolve(sample.id() + "-AWT-composite.png").toFile()))
            throw new IllegalStateException("No PNG writer");
    }

    private record Bucket(int start, int end, List<Integer> glyphs) {}
    private record Cluster(int start, int end, byte level, double x, double advance, Path2D shape) {}

    /**
     * Export actual shaped glyph outlines and logical cluster intervals. This
     * research ledger is consumed by a separate CID font generator; no production
     * font implementation is changed. Font fallback clusters were already
     * validated by plan(). Within each same-face whole script run, shape once.
     */
    private static void exportClusters(Path out, Sample sample, Plan plan) throws Exception {
        var frc = new FontRenderContext(new AffineTransform(), false, true);
        List<Cluster> clusters = new ArrayList<>();
        double x = 0;
        for (Run run : plan.visual()) {
            String text = sample.text().substring(run.start(), run.end());
            char[] chars = text.toCharArray();
            var glyph = run.face().font().layoutGlyphVector(frc, chars, 0, chars.length,
                (run.level() & 1) == 0 ? Font.LAYOUT_LEFT_TO_RIGHT : Font.LAYOUT_RIGHT_TO_LEFT);
            var matcher = Pattern.compile("\\X").matcher(text);
            List<Bucket> buckets = new ArrayList<>();
            while (matcher.find()) buckets.add(new Bucket(matcher.start(), matcher.end(), new ArrayList<>()));
            for (int i = 0; i < glyph.getNumGlyphs(); i++) {
                if (glyph.getGlyphCode(i) == run.face().font().getMissingGlyphCode())
                    throw new IllegalStateException("missing glyph after shaping");
                int index = glyph.getGlyphCharIndex(i);
                var owner = buckets.stream().filter(b -> b.start() <= index && index < b.end())
                    .findFirst().orElseThrow(() -> new IllegalStateException("glyph index outside source text: " + index));
                owner.glyphs().add(i);
            }
            // Many source clusters can become one ligature. The API associates
            // the glyph with its first logical character. Keep the entire logical
            // interval on that cluster, never silently drop a source character.
            for (int i = 0; i < buckets.size();) {
                if (!buckets.get(i).glyphs().isEmpty()) { i++; continue; }
                if (i == 0) throw new IllegalArgumentException("initial unmapped grapheme; refusing ambiguous grouping");
                mergeBuckets(buckets, i - 1, i);
                i--;
            }
            // Reordered glyphs can interleave visual ranges. Merge intersecting
            // ranges and intervening logical buckets until every cluster is
            // contiguous, rather than physically splitting a shaping cluster.
            boolean changed;
            do {
                changed = false;
                for (int i = 0; i < buckets.size(); i++) {
                    Bucket current = buckets.get(i);
                    int low = current.glyphs().stream().mapToInt(Integer::intValue).min().orElseThrow();
                    int high = current.glyphs().stream().mapToInt(Integer::intValue).max().orElseThrow();
                    if (high - low + 1 == current.glyphs().size()) continue;
                    int first = i, last = i;
                    for (int k = 0; k < buckets.size(); k++) {
                        if (buckets.get(k).glyphs().stream().anyMatch(n -> n >= low && n <= high)) {
                            first = Math.min(first, k); last = Math.max(last, k);
                        }
                    }
                    if (first == last) throw new IllegalStateException("noncontiguous cluster without owner");
                    mergeBuckets(buckets, first, last);
                    changed = true; break;
                }
            } while (changed);
            for (Bucket bucket : buckets) {
                int first = bucket.glyphs().stream().mapToInt(Integer::intValue).min().orElseThrow();
                int last = bucket.glyphs().stream().mapToInt(Integer::intValue).max().orElseThrow();
                double startX = glyph.getGlyphPosition(first).getX();
                double advance = glyph.getGlyphPosition(last + 1).getX() - startX;
                if (!Double.isFinite(advance) || advance < 0) throw new IllegalStateException("invalid cluster advance");
                var outline = new Path2D.Double();
                for (int g = first; g <= last; g++)
                    outline.append(glyph.getGlyphOutline(g, (float) -startX, 0f), false);
                clusters.add(new Cluster(run.start() + bucket.start(), run.start() + bucket.end(), run.level(),
                    x + startX, advance, outline));
            }
            x += glyph.getGlyphPosition(glyph.getNumGlyphs()).getX();
        }
        // Verify exact source coverage in logical order before any output.
        List<Cluster> logical = clusters.stream().sorted(Comparator.comparingInt(Cluster::start)).toList();
        int offset = 0;
        for (Cluster cluster : logical) {
            if (cluster.start() != offset || cluster.end() <= offset)
                throw new IllegalStateException("cluster logical coverage gap");
            offset = cluster.end();
        }
        if (offset != sample.text().length()) throw new IllegalStateException("logical coverage incomplete");
        List<Cluster> visual = clusters.stream().sorted(Comparator.comparingDouble(Cluster::x)).toList();
        double expectedX = 0;
        for (Cluster cluster : visual) {
            if (Math.abs(cluster.x() - expectedX) > 0.002)
                throw new IllegalStateException("noncontiguous visual advance; would alter whitespace");
            expectedX = cluster.x() + cluster.advance();
        }
        if (Math.abs(expectedX - x) > 0.002) throw new IllegalStateException("visual advance total mismatch");
        var rows = new ArrayList<String>();
        var line = new Path2D.Double();
        for (Cluster cluster : logical) {
            String part = sample.text().substring(cluster.start(), cluster.end());
            rows.add(ledgerRow(cluster.start(), cluster.end(), cluster.level(), cluster.x(), cluster.advance(), part, cluster.shape()));
            line.append(cluster.shape().getPathIterator(AffineTransform.getTranslateInstance(cluster.x(), 0)), false);
        }
        Files.write(out.resolve(sample.id() + ".clusters.tsv"), rows, StandardCharsets.UTF_8);
        Files.writeString(out.resolve(sample.id() + ".line.tsv"),
            ledgerRow(0, sample.text().length(), (byte) 0, 0, x, sample.text(), line) + "\n", StandardCharsets.UTF_8);
        System.out.println(sample.id() + " exported " + clusters.size() + " shaping clusters, width=" + x);
    }

    private static void mergeBuckets(List<Bucket> buckets, int first, int last) {
        var glyphs = new ArrayList<Integer>();
        for (int i = first; i <= last; i++) glyphs.addAll(buckets.get(i).glyphs());
        Bucket merged = new Bucket(buckets.get(first).start(), buckets.get(last).end(), glyphs);
        buckets.subList(first, last + 1).clear();
        buckets.add(first, merged);
    }

    private static String ledgerRow(int start, int end, byte level, double x, double advance, String text, Path2D shape) {
        // Font units: 1000 points per 22-point em, invert AWT's downward Y.
        double scale = 1000d / SIZE;
        var path = shape.getPathIterator(AffineTransform.getScaleInstance(scale, -scale));
        var out = new StringBuilder();
        double[] p = new double[6];
        while (!path.isDone()) {
            int type = path.currentSegment(p);
            char name;
            int count;
            switch (type) {
                case PathIterator.SEG_MOVETO -> { name = 'M'; count = 2; }
                case PathIterator.SEG_LINETO -> { name = 'L'; count = 2; }
                case PathIterator.SEG_QUADTO -> { name = 'Q'; count = 4; }
                case PathIterator.SEG_CUBICTO -> { name = 'C'; count = 6; }
                case PathIterator.SEG_CLOSE -> { name = 'Z'; count = 0; }
                default -> throw new IllegalStateException("unknown path type");
            }
            if (!out.isEmpty()) out.append(';');
            out.append(name);
            for (int i = 0; i < count; i++) out.append(' ').append(p[i]);
            path.next();
        }
        return start + "\t" + end + "\t" + level + "\t" + x * scale + "\t" + advance * scale + "\t" +
            Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)) + "\t" + out;
    }

    private record DirectionalFace(Face face, boolean rtl) {}
    private record Painted(BaseFont font, float x, float advance) {}
    private static void writeComposite(Path output, Sample sample, Plan plan, Composite variant) throws Exception {
        var manager = new GlyphLayoutManager().setWriteActualText(false);
        try (var stream = Files.newOutputStream(output);
             var doc = new Document(new Rectangle(WIDTH, HEIGHT), 0, 0, 0, 0)) {
            doc.setGlyphLayoutManager(manager);
            var writer = PdfWriter.getInstance(doc, stream);
            doc.open();
            Map<DirectionalFace, BaseFont> fonts = new HashMap<>();
            Map<Run, Painted> positions = new HashMap<>();
            float x = X;
            for (Run run : plan.visual()) {
                var direction = new DirectionalFace(run.face(), (run.level() & 1) != 0);
                BaseFont pdf = fonts.get(direction);
                if (pdf == null) {
                    var options = new FontOptions();
                    if (direction.rtl()) options.setRunDirectionRtl();
                    else options.setRunDirectionLtr();
                    // Explicit alias and direction-specific options give a different
                    // font object per direction; same private physical bytes.
                    String alias = run.face().font().getPSName() + "-" + (direction.rtl() ? "rtl" : "ltr") + ".ttf";
                    try (var input = new java.io.ByteArrayInputStream(run.face().bytes())) {
                        pdf = manager.loadFont(alias, input, SIZE, options).getBaseFont();
                    }
                    if (!pdf.isEmbedded()) throw new IllegalStateException("font not embedded");
                    fonts.put(direction, pdf);
                }
                String part = sample.text().substring(run.start(), run.end());
                var glyph = manager.computeGlyphVector(pdf, SIZE, part);
                float advance = (float) glyph.getGlyphPosition(glyph.getNumGlyphs()).getX();
                if (!Float.isFinite(advance) || advance < 0) throw new IllegalStateException("invalid advance");
                for (int i = 0; i < glyph.getNumGlyphs(); i++) {
                    if (glyph.getGlyphCode(i) == run.face().font().getMissingGlyphCode())
                        throw new IllegalStateException("missing glyph after shaping");
                }
                positions.put(run, new Painted(pdf, x, advance));
                System.out.println(sample.id() + " " + variant + " run " + run.start() + ":" + run.end() +
                    " level=" + run.level() + " face=" + run.face().font().getPSName() +
                    " x=" + x + " advance=" + advance + " text=[" + part + "]");
                x += advance;
            }
            if (x >= WIDTH - X) throw new IllegalArgumentException("composite PDF exceeds page");
            var cb = writer.getDirectContent();
            if (variant == Composite.COMPOSITE_WHOLE) beginWholeLogicalText(cb, sample.text());
            cb.beginText();
            // Same positions in all variants. Change only content-stream traversal
            // or the whole-line semantic span, never the logical text.
            var emissionOrder = variant == Composite.COMPOSITE_VISUAL ? plan.visual() : plan.logical();
            for (Run run : emissionOrder) {
                var painted = positions.get(run);
                cb.setFontAndSize(painted.font(), SIZE);
                cb.setTextMatrix(painted.x(), HEIGHT - BASELINE);
                manager.showText(cb, painted.font(), SIZE, sample.text().substring(run.start(), run.end()));
            }
            cb.endText();
            if (variant == Composite.COMPOSITE_WHOLE) cb.endMarkedContentSequence();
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
