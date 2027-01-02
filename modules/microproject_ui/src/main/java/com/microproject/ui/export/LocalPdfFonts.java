/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.awt.Font;
import java.awt.FontFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.DefaultFontMapper;

/** One catalogue per export. Only physical faces with matching AWT and Identity-H glyphs can paint. */
final class LocalPdfFonts extends DefaultFontMapper {
	record Face(Font font, BaseFont pdf) {
		Font derive(Map<java.awt.font.TextAttribute, ?> attributes) {
			return new RunFont(this, font.deriveFont(attributes));
		}
	}

	private final List<Path> files = new ArrayList<>();
	private final Map<Path, Font[]> candidates = new HashMap<>();
	private final Map<Path, List<Face>> loaded = new HashMap<>();
	private final Map<Integer, Face> selected = new HashMap<>();
	// PdfGraphics2D caches by full AWT name, even when setFont merely sets the source
	// for measurement. Keep a private cache key for each physical painting face.
	private static final class RunFont extends Font {
		private static final long serialVersionUID = 1L;
		private final transient Face face;

		RunFont(Face face, Font derived) {
			super(derived);
			this.face = face;
		}

		@Override public String getFontName() { return "microProject PDF: " + face.font.getPSName(); }
	}

	LocalPdfFonts() {
		String home = System.getProperty("user.home");
		String windows = System.getenv("WINDIR");
		if (windows != null) scan(Path.of(windows, "Fonts"));
		String local = System.getenv("LOCALAPPDATA");
		if (local != null) scan(Path.of(local, "Microsoft", "Windows", "Fonts"));
		for (String root : List.of("/usr/share/fonts", "/usr/local/share/fonts", "/System/Library/Fonts",
				"/Library/Fonts", home + "/Library/Fonts", home + "/.fonts", home + "/.local/share/fonts"))
			scan(Path.of(root));
		files.sort(Comparator.comparingInt(LocalPdfFonts::priority).thenComparing(Path::toString));
	}

	/** A caller-supplied physical catalogue, independent of the system font paths. */
	LocalPdfFonts(List<Path> fontFiles) {
		files.addAll(fontFiles);
		files.sort(Comparator.comparingInt(LocalPdfFonts::priority).thenComparing(Path::toString));
	}

	private void scan(Path root) {
		if (!Files.isDirectory(root)) return;
		try (var paths = Files.walk(root, 8)) {
			paths.filter(Files::isRegularFile).filter(p -> name(p).matches(".*[.](ttf|ttc|otf)")).forEach(files::add);
		} catch (IOException | java.io.UncheckedIOException ignored) {
			// A missing or unreadable optional font directory should not block other candidates.
		}
	}

	private static String name(Path file) {
		return file.getFileName().toString().toLowerCase(Locale.ROOT);
	}

	private static int priority(Path file) {
		String n = name(file);
		if (n.matches("(arial(bd)?|dejavusans(-bold)?|arial bold|liberationsans-(regular|bold))[.]ttf")) return 0;
		if (n.startsWith("meiryo") || n.startsWith("notosanscjk-") || n.startsWith("hiragino sans")) return 1;
		if (n.startsWith("malgun") || n.startsWith("msyh") || n.startsWith("yugoth") || n.startsWith("pingfang")) return 2;
		return 3;
	}

	Face covering(String text, boolean bold) {
		Face first = null;
		for (int start = 0; start < text.length();) {
			int cp = text.codePointAt(start);
			if (first == null || !supports(first, cp)) {
				Face candidate = select(cp, bold);
				if (first != null && !text.substring(0, start).codePoints().allMatch(c -> supports(candidate, c)))
					return null;
				first = candidate;
			}
			start += Character.charCount(cp);
		}
		return first;
	}

	private static boolean supports(Face face, int cp) {
		return nonPrintingControl(cp) || face.font.canDisplay(cp) && face.pdf.charExists(cp);
	}

	Face select(int codePoint, boolean bold) {
		int cp = nonPrintingControl(codePoint) ? ' ' : codePoint;
		return selected.computeIfAbsent(bold ? cp + 0x110000 : cp, ignored -> {
			if (!Character.isDefined(cp)) throw new UnsupportedReportPdfGlyph(cp);
			Face fallback = null;
			for (Path file : files) {
				if (!loaded.containsKey(file) && java.util.Arrays.stream(candidates.computeIfAbsent(file,
						LocalPdfFonts::inspect)).noneMatch(font -> font.canDisplay(cp))) continue;
				for (Face face : loaded.computeIfAbsent(file, this::load)) {
					if (!face.font.canDisplay(cp) || !face.pdf.charExists(cp)) continue;
					boolean heavy = face.font.getPSName().toLowerCase(Locale.ROOT).contains("bold");
					if (heavy == bold) return face;
					if (fallback == null) fallback = face;
				}
			}
			if (fallback != null) return fallback;
			throw new UnsupportedReportPdfGlyph(cp);
		});
	}

	@Override public BaseFont awtToPdf(Font font) {
		return font instanceof RunFont run ? run.face.pdf : select(' ', font.isBold()).pdf;
	}

	private static Font[] inspect(Path path) {
		try (var input = Files.newInputStream(path)) {
			// File-backed AWT fonts can retain native handles until GC on Windows.
			// A stream transfers font storage to AWT without locking the source file.
			return Font.createFonts(input);
		} catch (IOException | FontFormatException | RuntimeException ignored) {
			return new Font[0];
		}
	}

	private List<Face> load(Path path) {
		List<Face> result = new ArrayList<>();
		try {
			byte[] data = Files.readAllBytes(path);
			ByteBuffer sfnt = ByteBuffer.wrap(data);
			boolean collection = sfnt.getInt(0) == 0x74746366;
			Font[] fonts = Font.createFonts(new java.io.ByteArrayInputStream(data));
			for (int i = 0; i < fonts.length; i++) {
				int offset = collection ? sfnt.getInt(12 + i * 4) : 0;
				if (!embeddable(sfnt, offset)) continue;
				String key = path.toString() + (collection ? "," + i : "");
				BaseFont pdf = BaseFont.createFont(key, BaseFont.IDENTITY_H, true, false, data, null);
				if (!pdf.isEmbedded()) continue;
				Font font = fonts[i];
				result.add(new Face(font, pdf));
				// Noto CJK language variants share the same repertoire.
				if (collection && font.getPSName().startsWith("NotoSansCJKjp")) break;
			}
		} catch (IOException | FontFormatException | RuntimeException ignored) {
			// Unsupported or malformed local face. Try the next file.
		}
		return result;
	}

	/** OS/2.fsType must permit outline embedding and subsetting. Skip variable fonts. */
	static boolean embeddable(ByteBuffer font, int offset) throws IOException {
		boolean allowed = false;
		int count = Short.toUnsignedInt(font.getShort(offset + 4));
		for (int i = 0; i < count; i++) {
			int record = offset + 12 + 16 * i;
			int tag = font.getInt(record);
			if (tag == 0x43464620 && !PdfCffIdentity.compatible(font,
					font.getInt(record + 8), font.getInt(record + 12))) return false;
			if (tag == 0x66766172) return false; // fvar
			if (tag == 0x4f532f32 && font.getInt(record + 12) >= 10) { // OS/2
				int flags = Short.toUnsignedInt(font.getShort(font.getInt(record + 8) + 8));
				allowed = (flags & 0x0302) == 0;
			}
		}
		return allowed;
	}

	/** These are text formatting controls, not independent painted glyphs.
	 * Preserve the input to the renderer; this does not assert shaping or extraction of controls. */
	private static boolean nonPrintingControl(int cp) {
		return cp == '\t' || cp >= 0x200B && cp <= 0x200F
			|| cp >= 0x202A && cp <= 0x202E || cp >= 0x2060 && cp <= 0x2064
			|| cp >= 0x2066 && cp <= 0x2069 || cp == 0xFEFF
			|| cp >= 0xFE00 && cp <= 0xFE0F || cp >= 0xE0100 && cp <= 0xE01EF;
	}
}
