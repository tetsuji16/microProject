/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.File;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import javax.swing.UIManager;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.CMapAwareDocumentFont;
import org.openpdf.text.pdf.PRIndirectReference;
import org.openpdf.text.pdf.PdfNumber;
import org.openpdf.text.pdf.PdfString;
import org.openpdf.text.pdf.PdfContentParser;
import org.openpdf.text.pdf.PdfObject;
import org.openpdf.text.pdf.PRTokeniser;
import org.openpdf.text.pdf.RandomAccessFileOrArray;
import com.microproject.reports.text.ReportFontProvider;
import org.openpdf.text.pdf.PdfArray;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PRStream;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import com.microproject.field.Field;
import com.microproject.ui.print.GraphPageable;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.model.ReportModel.Section;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.undo.DataFactoryUndoController;

class PageablePdfWriterTest {
	@TempDir Path directory;

	@Test
	void projectDetailsPdfKeepsAllSectionHeadingsAndValuesSelectableInBothLocales() throws Exception {
		Locale originalLocale = Locale.getDefault();
		try {
			for (Locale locale : List.of(Locale.ENGLISH, Locale.JAPANESE)) {
				Locale.setDefault(locale);
				ArrayList<Field> fields = new ArrayList<>();
				ArrayList<String> labels = new ArrayList<>();
				ArrayList<Object> values = new ArrayList<>();
				String[] ids = { "Field.start", "Field.baselineStart", "Field.actualStart", "Field.finish",
					"Field.baselineFinish", "Field.actualFinish", "Field.duration", "Field.baselineDuration",
					"Field.remainingDuration", "Field.actualDuration", "Field.percentComplete", "Field.work",
					"Field.baselineWork", "Field.remainingWork", "Field.actualWork", "Field.cost", "Field.baselineCost",
					"Field.cv", "Field.remainingCost", "Field.actualCost", "Field.notes" };
				for (int i = 0; i < ids.length; i++) {
					Field field = new Field(); field.setId(ids[i]); field.setName("Hidden field " + i); fields.add(field);
					labels.add("Visible label " + i); values.add("Value " + i + " 日本語");
				}
				List<Section> sections = List.of(new Section(locale.equals(Locale.JAPANESE) ? "日付" : "Dates", 0, 6),
					new Section(locale.equals(Locale.JAPANESE) ? "期間" : "Duration", 6, 11),
					new Section(locale.equals(Locale.JAPANESE) ? "作業時間" : "Work", 11, 15),
					new Section(locale.equals(Locale.JAPANESE) ? "コスト" : "Costs", 15, 20),
					new Section(locale.equals(Locale.JAPANESE) ? "メモ" : "Notes", 20, 21));
				ReportModel model = new ReportModel("Project Details", fields, List.of(values),
					new int[fields.size()], -1, java.util.Collections.singletonList(null), "日本語プロジェクト",
					false, true, true, labels, sections);
				File output = directory.resolve("project-details-" + locale.getLanguage() + ".pdf").toFile();
				new PageablePdfWriter().write(new GraphPageable(new ReportPrintable(model), false), output, ignored -> { });
				try (PdfReader reader = new PdfReader(java.nio.file.Files.readAllBytes(output.toPath()))) {
					String text = new PdfTextExtractor(reader).getTextFromPage(1);
					for (Section section : sections) assertTrue(text.contains(section.title()), "Missing " + section.title() + " in " + text);
					for (int i = 0; i < values.size(); i++)
						assertTrue(text.contains((String) values.get(i)), "Missing value " + i + " in " + text);
					assertTrue(text.contains("日本語プロジェクト"));
					assertTrue(!text.contains("Hidden field"));
					assertTrue(hasEmbeddedReportFace(reader, new LocalPdfFonts().select('日', false).pdf().getPostscriptFontName()), "PDF must embed the regular report font");
					assertTrue(hasEmbeddedReportFace(reader, new LocalPdfFonts().select('日', true).pdf().getPostscriptFontName()), "PDF must embed the bold report font");
				}
			}
		} finally { Locale.setDefault(originalLocale); }
	}

	private static boolean hasEmbeddedReportFace(PdfReader reader, String faceName) throws Exception {
		return embeddedFace(reader, faceName) != null;
	}

	private static byte[] embeddedFace(PdfReader reader, String faceName) throws Exception {
		for (int pageNumber = 1; pageNumber <= reader.getNumberOfPages(); pageNumber++) {
			PdfDictionary resources = reader.getPageN(pageNumber).getAsDict(PdfName.RESOURCES);
			if (resources == null) continue;
			PdfDictionary fonts = resources.getAsDict(PdfName.FONT);
			if (fonts == null) continue;
			for (PdfName key : fonts.getKeys()) {
				PdfDictionary font = fonts.getAsDict(key);
				if (font == null) continue;
				PdfArray descendants = font.getAsArray(PdfName.DESCENDANTFONTS);
				if (descendants != null && descendants.size() > 0) font = descendants.getAsDict(0);
				if (font == null) continue;
				PdfName name = font.getAsName(PdfName.BASEFONT);
				PdfDictionary descriptor = font.getAsDict(PdfName.FONTDESCRIPTOR);
				if (name == null || descriptor == null || !name.toString().contains(faceName)) continue;
				for (PdfName fontFile : List.of(PdfName.FONTFILE, PdfName.FONTFILE2, PdfName.FONTFILE3)) {
					if (PdfReader.getPdfObject(descriptor.get(fontFile)) instanceof PRStream stream) {
						byte[] data = PdfReader.getStreamBytes(stream);
						if (data.length > 0) return data;
					}
				}
			}
		}
		return null;
	}

	@Test
	void cjkPdfMapperUsesDistinctRealFacesForRegularAndBoldStylesWhenAvailable() {
		var fonts = new LocalPdfFonts();
		var regular = fonts.select('日', false);
		var bold = fonts.select('日', true);
		assertTrue(regular.pdf().isEmbedded() && bold.pdf().isEmbedded());
		assertNotEquals(regular.pdf().getPostscriptFontName(), bold.pdf().getPostscriptFontName());
	}

	@Test
	void embedsCjkFontAndKeepsJapaneseTextSelectableInReportPdf() throws Exception {
		Field field = new Field();
		field.setId("Field.name");
		field.setName("プロジェクト名");
		field.setColumnWidth(400);
		Locale originalLocale = Locale.getDefault();
		try {
			for (Locale locale : List.of(Locale.ENGLISH, Locale.JAPANESE)) {
				Locale.setDefault(locale);
				ReportModel model = new ReportModel("日本語プロジェクト", List.of(field),
					List.of(List.of("日本語の選択可能なPDF文字列")), new int[] { 400 }, -1,
					java.util.Collections.singletonList(null), "日本語プロジェクト", false, false, false);
				// A report that already exists keeps its locale when the application switches language.
				Locale.setDefault(locale.equals(Locale.JAPANESE) ? Locale.ENGLISH : Locale.JAPANESE);
				File output = directory.resolve("report-" + locale.getLanguage() + ".pdf").toFile();
				new PageablePdfWriter().write(new GraphPageable(new ReportPrintable(model), false), output, ignored -> { });
				try (PdfReader reader = new PdfReader(java.nio.file.Files.readAllBytes(output.toPath()))) {
					String text = new PdfTextExtractor(reader).getTextFromPage(1);
					assertTrue(text.contains("日本語プロジェクト"), () -> "Expected embedded-font Japanese PDF text, got: " + text);
					assertTrue(text.contains("選択可能なPDF文字列"), () -> "Expected selectable Japanese report data, got: " + text);
					assertTrue(text.contains(locale.equals(Locale.JAPANESE) ? "ページ 1" : "Page 1"),
						() -> "Expected locale-specific footer for " + locale + ", got: " + text);
				}
			}
		} finally {
			Locale.setDefault(originalLocale);
		}
	}

	@Test
	void longProjectDetailsNotesContinueToTheLastPdfPage() throws Exception {
		Field notes = new Field();
		notes.setId("Field.notes");
		notes.setName("Notes / 注記");
		notes.setColumnWidth(400);
		String ending = "ISSUE753_NOTES_END_日本語";
		String longText = "長文Notesの継続確認。 ".repeat(220) + ending;
		ReportModel model = new ReportModel("Project Details", List.of(notes), List.of(List.of(longText)),
			new int[] { 400 }, -1, java.util.Collections.singletonList(null), "日本語 project", false, true, true);
		ReportPrintable report = new ReportPrintable(model);
		assertTrue(report.getNumberOfPages() > 1, "Long Notes must be split across physical pages");
		File output = directory.resolve("long-notes.pdf").toFile();
		new PageablePdfWriter().write(new GraphPageable(report, false), output, ignored -> { });
		try (PdfReader reader = new PdfReader(java.nio.file.Files.readAllBytes(output.toPath()))) {
			assertTrue(reader.getNumberOfPages() > 1);
			StringBuilder text = new StringBuilder();
			for (int page = 1; page <= reader.getNumberOfPages(); page++)
				text.append(new PdfTextExtractor(reader).getTextFromPage(page));
			assertTrue(text.toString().replaceAll("\\s+", "").contains(ending),
				"Final Notes sentinel was clipped: " + text);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = { 2, 0x100, 0x200, 0x104, 0x208 })
	void restrictedFacesAreRejectedAtTheirCollectionOffset(int flags) throws Exception {
		var data = ByteBuffer.allocate(128);
		int offset = 32;
		data.putShort(offset + 4, (short) 1);
		data.putInt(offset + 12, 0x4f532f32).putInt(offset + 20, 80).putInt(offset + 24, 10);
		data.putShort(88, (short) 4);
		assertTrue(LocalPdfFonts.embeddable(data, offset));
		data.putShort(88, (short) flags);
		assertTrue(!LocalPdfFonts.embeddable(data, offset));
	}

	@Test
	void graphPhysicalSourceFaceDoesNotShadowEmbeddedRun() throws Exception {
		var source = new LocalPdfFonts().select('日', false).font().deriveFont(12f);
		var output = new java.io.ByteArrayOutputStream();
		var document = new org.openpdf.text.Document();
		var writer = org.openpdf.text.pdf.PdfWriter.getInstance(document, output);
		document.open();
		try {
			var g = new GraphPdfGraphics(writer.getDirectContent(), 400, 200, new LocalPdfFonts());
			try {
				g.setFont(source);
				g.drawString("日本語", 20, 40);
			} finally { g.dispose(); }
		} finally { document.close(); }
		try (PdfReader reader = new PdfReader(output.toByteArray())) {
			assertTrue(new PdfTextExtractor(reader).getTextFromPage(1).contains("日本語"));
			assertPaintableJapaneseGlyphs(reader);
		}
	}

	@Test
	void graphEmbedsBothPhysicalFacesWithoutDependingOnPlatformLogicalFontNames() throws Exception {
		var physical = new LocalPdfFonts();
		var output = new java.io.ByteArrayOutputStream();
		var document = new org.openpdf.text.Document();
		var writer = org.openpdf.text.pdf.PdfWriter.getInstance(document, output);
		document.open();
		try {
			var g = new GraphPdfGraphics(writer.getDirectContent(), 400, 200, physical);
			try {
				g.setFont(new Font(Font.DIALOG, Font.PLAIN, 12));
				g.drawString("A日本語", 20, 40);
				g.setFont(new Font(Font.DIALOG, Font.BOLD, 12));
				g.drawString("BПривет", 20, 80);
			} finally { g.dispose(); }
		} finally { document.close(); }
		try (PdfReader reader = new PdfReader(output.toByteArray())) {
			String text = new PdfTextExtractor(reader).getTextFromPage(1);
			assertTrue(text.contains("A日本語") && text.contains("BПривет"), "Physical faces not selected: " + text);
			assertPaintableJapaneseGlyphs(reader);
			assertTrue(embeddedFace(reader, physical.select('П', true).pdf().getPostscriptFontName()) != null, "Missing bold fallback");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "en", "ja" })
	void ganttPdfKeepsMixedScriptTaskNamesSelectable(String language) throws Exception {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(language));
			checkGraphTaskLabels();
		} finally {
			Locale.setDefault(original);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void ganttExportDoesNotStackJapaneseGlyphsWithOrWithoutHostCoverage(boolean hostCjk) throws Exception {
		// The OpenPDF dependency already includes this physical Latin face. No OS font assumptions or downloads.
		Font host;
		try (var input = java.util.Objects.requireNonNull(PdfReader.class.getResourceAsStream("/font-fallback/LiberationSans-Regular.ttf"))) {
			host = hostCjk ? ReportFontProvider.regular(12) : Font.createFont(Font.TRUETYPE_FONT, input).deriveFont(12f);
		}
		org.junit.jupiter.api.Assertions.assertEquals(hostCjk, host.canDisplay('日'));
		String[] keys = {"defaultFont", "Table.font", "Label.font"};
		Object[] before = new Object[keys.length];
		var locale = Locale.getDefault();
		try {
			Locale.setDefault(Locale.ENGLISH);
			for (int i = 0; i < keys.length; i++) before[i] = UIManager.put(keys[i], host);
			checkGraphTaskLabels();
		} finally {
			for (int i = 0; i < keys.length; i++) UIManager.put(keys[i], before[i]);
			Locale.setDefault(locale);
		}
	}

	private void checkGraphTaskLabels() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("graph-pdf-test", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("A日本語");
		NormalTask second = project.createScriptedTask();
		second.setName("BПривет");
		NormalTask mixed = project.createScriptedTask();
		mixed.setName("日Ž本ŠŸ");
		NormalTask longLabel = project.createScriptedTask();
		longLabel.setName("長期工程A".repeat(40));
		project.createScriptedTask().setName("日月");
		project.createScriptedTask().setName("日Š".repeat(18));
		project.recalculate();
		project.getGanttDrawings().add(project, com.microproject.model.gantt.GanttDrawing.Kind.TEXT_BOX,
			task.getUniqueId(), com.microproject.model.gantt.GanttDrawing.AnchorSide.START,
			4, 42, 110, 28, 0xff263547, 0, "Drawing 1416");
		var referenceCache = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(referenceCache, "OfflineGantt", null);
		GanttSVGRenderer renderer = new GanttSVGRenderer();
		renderer.init(project, cache, null, null, -1, true);
		GraphPageable pageable = new GraphPageable(renderer, false, false);
		File output = directory.resolve("graph.pdf").toFile();
		new PageablePdfWriter().write(pageable, output, ignored -> { });
		try (PdfReader reader = new PdfReader(java.nio.file.Files.readAllBytes(output.toPath()))) {
			assertTrue(reader.getNumberOfPages() > 0);
			String text = new PdfTextExtractor(reader).getTextFromPage(1);
			assertTrue(text.contains(task.getName()), "Expected selectable Gantt task label, got: " + text);
			StringBuilder allPages = new StringBuilder();
			var textExtractor = new PdfTextExtractor(reader);
			for (int page = 1; page <= reader.getNumberOfPages(); page++)
				allPages.append(textExtractor.getTextFromPage(page));
			assertTrue(allPages.toString().contains("Drawing 1416"), "Missing user drawing in PDF");
			assertTrue(text.contains(second.getName()), "Expected selectable Cyrillic label, got: " + text);
			// OpenPDF's geometry-based extractor can infer a space at a font switch.
			assertTrue(text.replace(" ", "").contains(mixed.getName()), "Missing painted WinAnsi/Japanese glyphs: " + text);
			assertTrue(text.contains("長期工程"), "Long labels must start in the task column: " + text);
			assertTrue(hasActualText(reader, mixed.getName()), "Missing exact logical text for mixed-face label");
			assertTrue(text.contains("0%"), "Missing Gantt progress label: " + text);
			assertPaintableJapaneseGlyphs(reader);
			assertAdjacentGraphemes(reader);
		}
	}

	/** Read real text placement, not just ToUnicode: negative spacing can stack correctly selectable glyphs. */
	private static void assertAdjacentGraphemes(PdfReader reader) throws Exception {
		var fonts = reader.getPageN(1).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.FONT);
		var tokens = new PRTokeniser(reader.getPageContent(1));
		try {
			var parser = new PdfContentParser(tokens);
			List<PdfObject> op = new ArrayList<>();
			CMapAwareDocumentFont face = null;
			float size = 0, spacing = 0, sx = 0, sy = 0, tx = 0;
			float right = Float.POSITIVE_INFINITY, pathRight = right;
			var clips = new java.util.ArrayDeque<Float>();
			boolean twoGlyphs = false, clippedLabel = false, dots = false;
			while (!parser.parse(op).isEmpty()) {
				switch (op.get(op.size()-1).toString()) {
					case "q" -> clips.push(right);
					case "Q" -> right = clips.pop();
					case "m" -> pathRight = ((PdfNumber) op.get(0)).floatValue();
					case "l" -> pathRight = Math.max(pathRight, ((PdfNumber) op.get(0)).floatValue());
					case "W", "W*" -> right = Math.min(right, pathRight);
					case "BDC" -> {
						if (op.size() == 3 && op.get(1) instanceof PdfDictionary attrs
								&& attrs.getAsString(PdfName.ACTUALTEXT) != null) {
							String label = attrs.getAsString(PdfName.ACTUALTEXT).toUnicodeString();
							clippedLabel = label.startsWith("日Š日Š") && label.endsWith("...");
						}
					}
					case "EMC" -> clippedLabel = false;
					case "Tf" -> {
						face = new CMapAwareDocumentFont((PRIndirectReference) fonts.get((PdfName) op.get(0)));
						size = ((PdfNumber) op.get(1)).floatValue();
					}
					case "Tc" -> spacing = ((PdfNumber) op.get(0)).floatValue();
					case "Tm" -> {
						sx = ((PdfNumber) op.get(0)).floatValue();
						sy = ((PdfNumber) op.get(3)).floatValue();
						tx = ((PdfNumber) op.get(4)).floatValue();
					}
					case "Tj" -> {
						byte[] bytes = ((PdfString) op.get(0)).getBytes();
						if (face == null) continue;
						String run = face.decode(bytes, 0, bytes.length);
						if (clippedLabel && run.endsWith("...")) {
							// The PDF uses character codes, not Unicode values, for CID widths.
							int stride = bytes.length / run.length();
							assertTrue(stride == 1 || stride == 2);
							int width = 0;
							for (int i = 0; i < bytes.length; i += stride)
								width += face.getWidthOfCode(cffOffset(bytes, i, stride));
							assertTrue(width > 500, "Missing advances for the ellipsis");
							float end = tx + sx * (width * size / 1000 + spacing * (run.length()-1));
							assertTrue(Float.isFinite(right) && end <= right + .05f,
									"Visible ellipsis exceeds name-cell clip: text ends " + end + ", clip " + right);
							dots = true;
						}
						if (!"日月".equals(run)) continue;
						float glyphWidth = size; // both ideographs are exactly one em in the test CJK face.
						float inkBox = sx * glyphWidth, step = sx * (glyphWidth + spacing);
						assertTrue(sx >= .4f * sy && step >= .9f * inkBox && step <= 1.1f * inkBox,
								"Overlapping or over-spaced glyphs: width=" + inkBox + ", advance=" + step);
						twoGlyphs = true;
					}
					default -> { }
				}
			}
			assertTrue(twoGlyphs, "Missing selectable two-glyph PDF run 日月");
			assertTrue(dots, "Missing full ellipsis in a mixed-font label");
		} finally { tokens.close(); }
	}

	/** ToUnicode can be correct while every Japanese glyph is blank. Inspect the embedded subset itself. */
	private static void assertPaintableJapaneseGlyphs(PdfReader reader) throws Exception {
		byte[] data = java.util.Objects.requireNonNull(embeddedFace(reader, new LocalPdfFonts().select('日', false).pdf().getPostscriptFontName()));
		var local = new LocalPdfFonts().select('日', false).font();
		if (ByteBuffer.wrap(data).getInt() == 0x00010000) {
			// OpenPDF omits the name table from TrueType subsets, so inspect loca directly.
			var ttf = ByteBuffer.wrap(data);
			int head = table(ttf, 0x68656164), loca = table(ttf, 0x6c6f6361);
			int stride = ttf.getShort(head + 50) == 0 ? 2 : 4;
			var vector = local.createGlyphVector(new FontRenderContext(null, true, true), "日本語");
			for (int i = 0; i < vector.getNumGlyphs(); i++) {
				int gid = vector.getGlyphCode(i);
				int pos = loca + gid * stride;
				assertTrue(gid > 0 && cffOffset(data, pos + stride, stride) > cffOffset(data, pos, stride),
						"Missing TrueType outline for " + gid);
			}
			return;
		}
		var dict = new PdfCffIdentity.CidDictionary(new RandomAccessFileOrArray(data));
		var font = ByteBuffer.wrap(data);
		int charset = dict.offset("charset"), strings = dict.offset("CharStrings");
		var glyphs = local.createGlyphVector(new FontRenderContext(null, true, true), "日本語");
		for (int i = 0; i < glyphs.getNumGlyphs(); i++) {
			int gid = glyphs.getGlyphCode(i);
			// With Identity-H, GID must be the CID of the actual painted charstring, not just the ToUnicode code.
			assertTrue(gid > 0 && font.get(charset) == 2 && font.getShort(charset + 1) == 1
					&& gid <= 1 + Short.toUnsignedInt(font.getShort(charset + 3)), "CID != GID for " + gid);
			int count = Short.toUnsignedInt(font.getShort(strings)), width = font.get(strings + 2);
			assertTrue(gid < count && width >= 1 && width <= 4);
			int pos = strings + 3 + gid * width;
			// OpenPDF represents an unused glyph with only ENDCHAR. A nonempty outline program must survive subsetting.
			assertTrue(cffOffset(data, pos + width, width) - cffOffset(data, pos, width) > 1,
					"Empty charstring for glyph " + gid);
		}
	}

	private static int table(ByteBuffer data, int tag) {
		for (int i = 0; i < Short.toUnsignedInt(data.getShort(4)); i++) {
			int offset = 12 + 16 * i;
			if (data.getInt(offset) == tag) return data.getInt(offset + 8);
		}
		throw new AssertionError("Missing font table " + tag);
	}

	private static int cffOffset(byte[] data, int pos, int width) {
		int value = 0;
		for (int i = 0; i < width; i++) value = (value << 8) | Byte.toUnsignedInt(data[pos + i]);
		return value;
	}

	private static boolean hasActualText(PdfReader reader, String expected) throws Exception {
		PRTokeniser tokens = new PRTokeniser(reader.getPageContent(1));
		try {
			PdfContentParser parser = new PdfContentParser(tokens);
			List<PdfObject> operands = new ArrayList<>();
			while (!parser.parse(operands).isEmpty()) {
				if (operands.size() == 3 && "BDC".equals(operands.get(2).toString())
						&& PdfName.SPAN.equals(operands.get(0)) && operands.get(1) instanceof PdfDictionary attrs
						&& attrs.getAsString(PdfName.ACTUALTEXT) != null
						&& expected.equals(attrs.getAsString(PdfName.ACTUALTEXT).toUnicodeString())) return true;
			}
			return false;
		} finally {
			tokens.close();
		}
	}
}
