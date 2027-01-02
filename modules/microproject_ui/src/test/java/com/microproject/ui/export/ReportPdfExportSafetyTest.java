/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import com.microproject.field.Field;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.print.GraphPageable;

@org.junit.jupiter.api.parallel.Isolated("export job and application alert presenter")
class ReportPdfExportSafetyTest {
	@TempDir Path directory;
	private static final byte[] ORIGINAL = "original PDF that must not be replaced".getBytes(StandardCharsets.UTF_8);
	private static final String MISSING = "\u0378"; // Unassigned code point.

	@ParameterizedTest
	@ValueSource(strings={"title", "header", "group", "section", "late-body", "scaled-header"})
	void reportExportRefusesAnActuallyPaintedMissingGlyphWithoutReplacingAnyTarget(String route) throws Exception {
		// A platform composite font may map even an unassigned code point to a glyph.
		// PDF painting refuses this unassigned Unicode input regardless of that AWT mapping.
		assertFalse(Character.isDefined(MISSING.codePointAt(0)));
		ReportPrintable report = new ReportPrintable(model(route));
		if (route.equals("late-body")) assertTrue(report.getNumberOfPages() >= 2);
		Path target = directory.resolve(route + ".pdf");
		Files.write(target, ORIGINAL);
		var failure = assertThrows(UnsupportedReportPdfGlyph.class,
			() -> write(report, target, ignored -> { }));
		assertTrue(failure.getMessage().contains("U+0378"), failure.toString());
		assertArrayEquals(ORIGINAL, Files.readAllBytes(target));
		Path absent = directory.resolve(route + "-new.pdf");
		var absentFailure = assertThrows(UnsupportedReportPdfGlyph.class, () -> write(report, absent, ignored -> { }));
		assertEquals(failure.getMessage(), absentFailure.getMessage());
		assertFalse(Files.exists(absent));
		try (var files = Files.list(directory)) { assertEquals(List.of(target), files.toList()); }
	}

	@Test
	void assignedUnicodeWithoutAnAvailablePhysicalGlyphRefusesPdfUsingTheSameWorkingCatalogue() throws Exception {
		int omega = 0x03a9;
		assertTrue(Character.isDefined(omega));
		Path fixture = directory.resolve("ascii-fixture.ttf");
		try (var input = getClass().getResourceAsStream("fonts/ascii-fixture.ttf")) {
			assertNotNull(input);
			Files.copy(input, fixture);
		}
		java.awt.Font font;
		try (var input = Files.newInputStream(fixture)) {
			font = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, input);
		}
		assertTrue(font.canDisplay('A'));
		assertFalse(font.canDisplay(omega));
		var writer = new PageablePdfWriter(java.io.FileOutputStream::new, () -> new LocalPdfFonts(List.of(fixture)));
		Path target = directory.resolve("defined.pdf");
		writer.write(new GraphPageable(new ReportPrintable(asciiModel("A")), false), target.toFile(), ignored -> { });
		try (var reader = new PdfReader(Files.readAllBytes(target))) {
			assertTrue(new PdfTextExtractor(reader).getTextFromPage(1).contains("A"));
		}
		byte[] original = Files.readAllBytes(target);
		var report = new GraphPageable(new ReportPrintable(asciiModel("A\u03a9")), false);
		var failure = assertThrows(UnsupportedReportPdfGlyph.class,
			() -> writer.write(report, target.toFile(), ignored -> { }));
		assertEquals("Report PDF font cannot render U+03A9", failure.getMessage());
		assertArrayEquals(original, Files.readAllBytes(target));
		Path absent = directory.resolve("defined-new.pdf");
		assertThrows(UnsupportedReportPdfGlyph.class, () -> writer.write(report, absent.toFile(), ignored -> { }));
		assertFalse(Files.exists(absent));
		try (var files = Files.list(directory)) { assertEquals(java.util.Set.of(fixture, target), new java.util.HashSet<>(files.toList())); }
		Files.delete(fixture); // The source font must not remain locked on Windows.
		try (var files = Files.list(directory)) { assertEquals(List.of(target), files.toList()); }
	}

	private static ReportModel asciiModel(String title) {
		Field first = new Field(); first.setId("Field.name"); first.setName("Name"); first.setColumnWidth(300);
		return new ReportModel(title,List.of(first),List.of(List.of("A")),new int[]{300},-1,
			java.util.Collections.singletonList(null),"Project",false,false,true,List.of("Name"),List.of(),Locale.US);
	}

	@Test
	void multilingualReportPreservesHeadersAndValues() throws Exception {
		var headers = List.of("날짜", "工时", "Date", "日付", "Datum");
		var values = List.of("실제 비용", "实际成本", "1 234,50 ₽", "実績費用", "Ist-Kosten");
		List<Field> fields = new ArrayList<>();
		for (String header : headers) {
			Field field = new Field();
			field.setId("Field.name");
			field.setName(header);
			field.setColumnWidth(100);
			fields.add(field);
		}
		var report = new ReportModel("Report", fields, List.of(new ArrayList<Object>(values),
			List.of("2026-12-31", "123.45", "£123.45", "¥123", "123,45 €")),
			new int[]{100,100,100,100,100}, -1, java.util.Arrays.asList(null,null),
			"Project", false, false, true, headers, List.of(), Locale.US);
		Path target = directory.resolve("languages.pdf");
		write(new ReportPrintable(report), target, ignored -> { });
		try (PdfReader reader = new PdfReader(Files.readAllBytes(target))) {
			String text = new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("[   ]+", " ");
			for (var row : List.of(headers, values, List.of("2026-12-31", "123.45", "£123.45", "¥123", "123,45 €")))
				for (String cell : row) assertTrue(text.contains(cell.replace(' ', ' ')), text);
		}
	}

	@Test
	void supportedReportStillReplacesTargetWithSelectableText() throws Exception {
		Path target = directory.resolve("supported.pdf");
		Files.write(target, ORIGINAL);
		ReportPrintable report = new ReportPrintable(model("supported"));
		write(report, target, ignored -> { });
		try (PdfReader reader = new PdfReader(Files.readAllBytes(target))) {
			String text = new PdfTextExtractor(reader).getTextFromPage(1);
			assertTrue(text.contains("日本語"), text);
			assertTrue(text.contains("Datum"), text);
			assertTrue(text.contains("Ist-Kosten"), text);
			assertTrue(text.contains("123,45 €"), text);
		}
		try (var files = Files.list(directory)) { assertEquals(List.of(target), files.toList()); }
	}

	@Test
	void laterPageFailureAlsoPreservesOriginalAndCleansTemporaryFile() throws Exception {
		Path target = directory.resolve("progress-failure.pdf");
		Files.write(target, ORIGINAL);
		ReportPrintable report = new ReportPrintable(model("long-supported"));
		assertTrue(report.getNumberOfPages() >= 2);
		var callbacks = new java.util.concurrent.atomic.AtomicInteger();
		assertThrows(IllegalStateException.class, () -> write(report, target, ignored -> {
			if (callbacks.incrementAndGet() == 2) throw new IllegalStateException("later page abort");
		}));
		assertEquals(2, callbacks.get());
		assertArrayEquals(ORIGINAL, Files.readAllBytes(target));
		try (var files = Files.list(directory)) { assertEquals(List.of(target), files.toList()); }
	}

	@Test
	void actualExportJobReportsTheMissingGlyphInTheCurrentUiLanguageAndPreservesDestination() throws Exception {
		Path target = directory.resolve("user-report.pdf");
		Files.write(target, ORIGINAL);
		assertActualJobFailure(model("title"), target, "利用可能なローカルフォントでは文字 U+0378 を表示できません。PDF出力を中止しました。出力先のファイルは変更されていません。利用可能な場合はレポートのデータをCSVで出力するか、対応フォントの拡充についてサポートにお問い合わせください。");
		assertArrayEquals(ORIGINAL, Files.readAllBytes(target));
	}

	@Test
	void actualExportJobReportsAnUnavailableDestinationWithoutChangingIt() throws Exception {
		Path target = Files.createDirectory(directory.resolve("user-folder.pdf"));
		Path sentinel = Files.write(target.resolve("original.txt"), ORIGINAL);
		assertActualJobFailure(model("supported"), target,
			"出力先が書き込み可能な通常ファイルではないため、レポートのPDF出力を中止しました。書き込み可能な別のファイルまたはフォルダーを選んで再試行してください。");
		assertTrue(Files.isDirectory(target));
		assertArrayEquals(ORIGINAL,Files.readAllBytes(sentinel));
	}

	@Test
	void actualExportJobReportsOutputIoFailureAndDoesNotInventDestination() throws Exception {
		Path target = directory.resolve("absent-folder").resolve("report.pdf");
		assertActualJobFailure(model("supported"), target,
			"レポートのPDF出力を完了できませんでした。出力先、アクセス権、ディスクの空き容量を確認するか、別のファイルを選んで再試行してください。");
		assertFalse(Files.exists(target.getParent()));
	}

	@Test
	void changedDestinationAlertIsActionableAndAllWarningBundlesHaveDirectMessages() {
		var changed = new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,"private filename");
		assertEquals("レポートのPDF出力中に出力先が変更されました。microProjectは出力先を置き換えていません。現在のファイルを確認するか、別の名前で出力してください。",changed.userMessage(Locale.JAPAN));
		for(Locale locale:List.of(Locale.US,Locale.JAPAN,Locale.GERMANY,Locale.KOREA,Locale.CHINA,Locale.TAIWAN,Locale.forLanguageTag("ru"))) {
			var bundle=java.util.ResourceBundle.getBundle("com.microproject.ui.export.ReportPdfErrors",locale,java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES));
			assertEquals(locale.getLanguage().equals("en")?"":locale.getLanguage(),bundle.getLocale().getLanguage());
			for(var reason:ReportPdfPublicationFailure.Reason.values()) {
				String message=new ReportPdfPublicationFailure(reason,"private filename").userMessage(locale);
				assertFalse(message.isBlank());
				assertFalse(message.contains("private filename"));
			}
		}
	}

	@Test
	void lateOpenPdfIoFailureIsTypedRetainsCauseAndAlertsOriginalOwnerOnce() throws Exception {
		Path target = directory.resolve("late-io.pdf");
		Files.write(target, ORIGINAL);
		var originalIo = new java.io.IOException("simulated report PDF destination limit");
		var directWriter = new PageablePdfWriter(file->limitedOutput(file, originalIo));
		var failure=assertThrows(ReportPdfPublicationFailure.class,()->directWriter.write(
			new GraphPageable(new ReportPrintable(model("supported")),false),target.toFile(),ignored->{}));
		assertEquals(ReportPdfPublicationFailure.Reason.OUTPUT_IO,failure.reason());
		var converted=assertInstanceOf(org.openpdf.text.ExceptionConverter.class,failure.getCause());
		assertSame(originalIo,converted.getException());
		assertArrayEquals(ORIGINAL,Files.readAllBytes(target));
		assertActualJobFailure(model("supported"),target,
			"レポートのPDF出力を完了できませんでした。出力先、アクセス権、ディスクの空き容量を確認するか、別のファイルを選んで再試行してください。",
			()->new PageablePdfWriter(file->limitedOutput(file,new java.io.IOException("simulated report PDF destination limit"))));
		assertArrayEquals(ORIGINAL,Files.readAllBytes(target));
		try(var files=Files.list(directory)){assertEquals(List.of(target),files.toList());}
	}

	@Test
	void unrelatedOpenPdfRuntimeFailureDoesNotBecomeDestinationIo() throws Exception {
		Path target=directory.resolve("runtime.pdf");Files.write(target,ORIGINAL);
		var original=new org.openpdf.text.ExceptionConverter(new IllegalStateException("renderer failure"));
		var writer=new PageablePdfWriter(file->limitedOutput(file,original));
		var failure=assertThrows(org.openpdf.text.ExceptionConverter.class,()->writer.write(
			new GraphPageable(new ReportPrintable(model("supported")),false),target.toFile(),ignored->{}));
		assertSame(original,failure.getException()); // FontDetails adds its own outer ExceptionConverter.
		assertArrayEquals(ORIGINAL,Files.readAllBytes(target));
		try(var files=Files.list(directory)){assertEquals(List.of(target),files.toList());}
	}

	private static java.io.OutputStream limitedOutput(java.io.File file, Exception cause) throws java.io.IOException {
		return new java.io.FilterOutputStream(new java.io.FileOutputStream(file)) {
			private int remaining=32*1024;
			private void fail() throws java.io.IOException {
				if(cause instanceof java.io.IOException io) throw io;
				throw (RuntimeException)cause;
			}
			@Override public void write(int value) throws java.io.IOException {
				if(remaining==0) fail();
				out.write(value);remaining--;
			}
			@Override public void write(byte[] bytes,int offset,int length) throws java.io.IOException {
				int count=Math.min(remaining,length);
				out.write(bytes,offset,count);remaining-=count;
				if(count<length)fail();
			}
		};
	}

	private void assertActualJobFailure(ReportModel model, Path target, String expected) throws Exception {
		assertActualJobFailure(model,target,expected,PageablePdfWriter::new);
	}
	private void assertActualJobFailure(ReportModel model, Path target, String expected,
			java.util.function.Supplier<PageablePdfWriter> pdfWriter) throws Exception {
		var session = com.microproject.session.SessionFactory.getInstance();
		var oldQueue = session.getJobQueue();
		var presenterField = com.microproject.util.Alert.class.getDeclaredField("presenter");
		presenterField.setAccessible(true);
		var oldPresenter = (com.microproject.util.AlertPresenter) presenterField.get(null);
		boolean client = com.microproject.util.Environment.isClientSide(), batch = com.microproject.util.Environment.isBatchMode();
		Locale old = Locale.getDefault(), display = Locale.getDefault(Locale.Category.DISPLAY), format = Locale.getDefault(Locale.Category.FORMAT);
		var reported = new java.util.concurrent.CountDownLatch(1);
		var message = new java.util.concurrent.atomic.AtomicReference<Object>();
		var notices = new java.util.concurrent.atomic.AtomicInteger();
		var observedParent = new java.util.concurrent.atomic.AtomicReference<Object>();
		var parent = new java.util.concurrent.atomic.AtomicReference<javax.swing.JPanel>();
		try {
			Locale.setDefault(Locale.JAPAN);
			com.microproject.i18n.Messages.reset();
			com.microproject.util.Environment.setClientSide(true);
			com.microproject.util.Environment.setBatchMode(false);
			session.setJobQueue(new com.microproject.job.JobQueue("report-pdf-error-test", false));
			com.microproject.util.Alert.setPresenter((com.microproject.util.AlertPresenter) java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{com.microproject.util.AlertPresenter.class}, (proxy, method, args) -> {
					if (method.getName().equals("error")) { message.set(args[0]); observedParent.set(args[1]); notices.incrementAndGet(); reported.countDown(); }
					return method.getReturnType() == int.class ? 0 : method.getReturnType() == boolean.class ? false : null;
				}));
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				parent.set(new javax.swing.JPanel());
				PageableExportJob.schedule(new GraphPageable(new ReportPrintable(model), false),
					parent.get(), new ExportTarget(target.toFile(), ExportFormat.PDF), "report-pdf-test",pdfWriter);
			});
			assertTrue(reported.await(15, java.util.concurrent.TimeUnit.SECONDS), "a failed report export must show the reason");
			javax.swing.SwingUtilities.invokeAndWait(() -> { });
			assertEquals(1, notices.get(), "one failure produces one alert");
			assertEquals(expected, message.get());
			assertSame(parent.get(), observedParent.get());
		} finally {
			com.microproject.util.Alert.setPresenter(oldPresenter);
			com.microproject.util.Environment.setClientSide(client);
			com.microproject.util.Environment.setBatchMode(batch);
			session.setJobQueue(oldQueue);
			Locale.setDefault(old); Locale.setDefault(Locale.Category.DISPLAY, display); Locale.setDefault(Locale.Category.FORMAT, format);
			com.microproject.i18n.Messages.reset();
		}
	}

	@Test
	void localizedMissingGlyphMessageIdentifiesCodePointWithoutExposingCellContents() {
		var failure = new UnsupportedReportPdfGlyph(0x20bd);
		assertEquals("Report PDF font cannot render U+20BD", failure.getMessage());
		assertTrue(failure.userMessage(Locale.US).contains("destination file was not changed"));
		assertTrue(failure.userMessage(Locale.GERMANY).contains("Zieldatei wurde nicht geändert"));
		assertTrue(failure.userMessage(Locale.KOREA).contains("대상 파일은 변경되지 않았습니다"));
		assertTrue(failure.userMessage(Locale.CHINA).contains("目标文件未更改"));
		assertTrue(failure.userMessage(Locale.TAIWAN).contains("目的地檔案未變更"));
		assertTrue(failure.userMessage(Locale.forLanguageTag("ru-RU")).contains("файл назначения не изменён"));
	}

	private static void write(ReportPrintable report, Path target, java.util.function.DoubleConsumer progress) throws Exception {
		new PageablePdfWriter().write(new GraphPageable(report, false), target.toFile(), progress);
	}

	private static ReportModel model(String route) {
		boolean sheet = route.equals("section"), group = route.equals("group"), narrow = route.equals("scaled-header");
		String title = route.equals("title") ? MISSING : "日本語 report";
		String header = route.equals("header") ? MISSING : narrow ? "very narrow " + MISSING : "Datum";
		Field first = new Field(); first.setId("Field.name"); first.setName(header); first.setColumnWidth(narrow ? 9 : 300);
		Field second = new Field(); second.setId("Field.cost"); second.setName("Ist-Kosten"); second.setColumnWidth(narrow ? 500 : 200);
		List<List<Object>> rows = new ArrayList<>();
		List<Object> groups = new ArrayList<>();
		int count = route.equals("late-body") || route.equals("long-supported") ? 80 : 1;
		for (int i = 0; i < count; i++) {
			String value = route.equals("late-body") && i == count - 1 ? "last " + MISSING : "日本語";
			rows.add(List.of(value, "123,45 €"));
			groups.add(group ? MISSING : null);
		}
		return new ReportModel(title,List.of(first,second),rows,new int[]{narrow ? 9 : 300,narrow ? 500 : 200},
			group ? 0 : -1,groups,"日本語",false,sheet,true,List.of(header,"Ist-Kosten"),
			sheet ? List.of(new ReportModel.Section(MISSING,0,2)) : List.of(),Locale.GERMANY);
	}
}
