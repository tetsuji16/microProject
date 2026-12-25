/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.HexFormat;
import java.security.MessageDigest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskSplitInterval;

class MspdiZeroEffortSplitTest {
	@TempDir Path temporary;
	@org.junit.jupiter.api.extension.RegisterExtension
	final com.microproject.testsupport.OpenedProjectContext opened = new com.microproject.testsupport.OpenedProjectContext();
	static Path source() {
		Path relative = Path.of("testdata", "mpxj", "mspdisplittask.xml");
		return Files.isRegularFile(relative) ? relative : Path.of("modules", "microproject_exchange").resolve(relative);
	}
	private static Project read(Path path) throws Exception {
		return new MspImporter().importProject(path.toAbsolutePath().toString(), (progress,label) -> {});
	}
	private static long time(String local) { return LocalDateTime.parse("2006-" + local + ":00").toInstant(ZoneOffset.UTC).toEpochMilli(); }
	private static void check(Project project, int uid, int hours, List<String> dates, List<TaskSplitInterval> gaps) {
		var t = (NormalTask) project.findByUniqueId(uid);
		assertNotNull(t); assertFalse(t.hasRealAssignments());
		assertEquals("Split Task " + uid, t.getName());
		assertEquals(0L, t.getWork(null)); assertEquals(0L, t.getActualWork(null)); assertEquals(0L,t.getRemainingWork());
		assertEquals(hours * 3_600_000L, t.getDurationMillis());
		assertEquals(gaps, t.getImportedTaskSplitIntervals());
		var actual = new ArrayList<Long>();
		t.consumeIntervals(s -> {
			actual.add(t.getEffectiveWorkCalendar().adjustInsideCalendar(s.getStart(),false));
			actual.add(t.getEffectiveWorkCalendar().adjustInsideCalendar(s.getEnd(),true));
		});
		assertEquals(dates.stream().map(MspdiZeroEffortSplitTest::time).toList(),actual);
	}
	private static void manifest(Project p) {
		check(p,1,80,List.of("09-21T08:00","09-26T17:00","10-02T08:00","10-09T17:00"),
			List.of(new TaskSplitInterval(518400000L,896400000L)));
		check(p,2,120,List.of("09-21T08:00","09-25T17:00","09-28T08:00","10-04T17:00","10-10T08:00","10-18T17:00"),
			List.of(new TaskSplitInterval(432000000L,550800000L),new TaskSplitInterval(1209600000L,1587600000L)));
	}
	@Test void genuine2007ShapeSurvivesNativeThenTwoStandaloneSavesWithoutInventingEffort() throws Exception {
		assertEquals("07672bdbb70b9f8e3473b962cab79a2510ddcf2e2cdee905142b8226c48bdac2",
			HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source()))));
		Project current=opened.open(read(source()));
		manifest(current);
		var nativeFile=new MpoFileImporter();
		var bytes=new ByteArrayOutputStream();
		assertTrue(nativeFile.saveProject(current,bytes));
		current=opened.open(nativeFile.loadProject(new ByteArrayInputStream(bytes.toByteArray())));
		manifest(current);
		for(int pass=0;pass<2;pass++){
			bytes.reset();
			new MSPDISerializer().saveProjectOrThrow(current,bytes);
			var file=temporary.resolve("cycle"+pass+".xml");Files.write(file,bytes.toByteArray());
			var independent=new org.mpxj.reader.UniversalProjectReader().read(file.toFile());
			for(int id=1;id<=2;id++){
				var t=independent.getTaskByUniqueID(id);assertEquals(0d,t.getWork().getDuration());
				assertEquals(id+1,t.getWorkSplits().size()); assertEquals(0d,t.getResourceAssignments().getFirst().getWork().getDuration());
			}
			current=opened.open(read(file));manifest(current);
		}
	}
	@ParameterizedTest
	@ValueSource(doubles={0d,0.5d})
	void manuallyScheduledZeroWorkSplitKeepsNoWorkThroughXml(double progress) throws Exception {
		Project current=opened.open(read(source()));
		for(int id=1;id<=2;id++){
			var t=(NormalTask)current.findByUniqueId(id);
			t.setManuallyScheduled(true);
			if(progress>0d) t.setPercentComplete(progress);
		}
		current.recalculate();
		var before=new ArrayList<String>();
		for(int id=1;id<=2;id++) before.add(measure(current,id));
		for(int pass=0;pass<2;pass++){
			var bytes=new ByteArrayOutputStream();
			new MSPDISerializer().saveProjectOrThrow(current,bytes);
			var file=temporary.resolve("manual"+pass+".xml");Files.write(file,bytes.toByteArray());
			current=opened.open(read(file));
			var after=new ArrayList<String>();
			for(int id=1;id<=2;id++) after.add(measure(current,id));
			assertEquals(before,after,"pass "+pass);
		}
	}
	private static String measure(Project project,int uid) {
		var t=(NormalTask)project.findByUniqueId(uid);
		var dates=new ArrayList<String>();
		t.consumeIntervals(s -> dates.add(java.time.Instant.ofEpochMilli(s.getStart())+"/"+java.time.Instant.ofEpochMilli(s.getEnd())));
		return "uid="+uid+" manual="+t.isManuallyScheduled()+" work="+t.getWork(null)+" actual="+t.getActualWork(null)
			+" remaining="+t.getRemainingWork()+" duration="+t.getDurationMillis()+" gaps="+t.getImportedTaskSplitIntervals()+" intervals="+dates;
	}
	@Test void zeroUnitPlaceholderProgressAfterADurationChangeMatchesAFullUnitPlaceholder() throws Exception {
		var zero=progressAfterDurationChange(false);
		assertEquals(progressAfterDurationChange(true),zero);
	}
	/** Start, finish, stop and resume of the split tasks after lengthening them and then entering 50%. */
	private List<Long> progressAfterDurationChange(boolean fullUnits) throws Exception {
		Project project=opened.open(read(source()));
		var dates=new ArrayList<Long>();
		for(int id=1;id<=2;id++){
			var t=(NormalTask)project.findByUniqueId(id);
			var placeholder=(com.microproject.model.assignment.Assignment)t.getAssignments().getFirst();
			assertEquals(0d,placeholder.getUnits());
			if(fullUnits) placeholder.forceUnits(1d);
			t.setDuration(t.getDurationMillis()+40L*3_600_000L);project.recalculate();
			t.setPercentComplete(0.5d);project.recalculate();
			assertTrue(t.getStart()<t.getStop()&&t.getStop()<=t.getResume()&&t.getResume()<t.getEnd());
			dates.addAll(List.of(t.getStart(),t.getEnd(),t.getStop(),t.getResume()));
		}
		return dates;
	}
	@ParameterizedTest
	@ValueSource(strings={"paid","weekdayMissing","negative","reversed","empty"})
	void doesNotRelaxValidationOfInvalidOrNonPlaceholderRows(String variant) throws Exception {
		String original=Files.readString(source());
		String updated=switch(variant){
			case "paid" -> original.replace("<ResourceUID>-65535</ResourceUID>", "<ResourceUID>42</ResourceUID>");
			case "weekdayMissing" -> original.replaceFirst("<Value>PT8H0M0S</Value>","");
			case "negative" -> original.replaceFirst("<Value>PT8H0M0S</Value>","<Value>-PT8H0M0S</Value>");
			case "reversed" -> original.replaceFirst("<Finish>2006-09-22T08:00:00</Finish>","<Finish>2006-09-20T08:00:00</Finish>");
			default -> original.replaceFirst("<Value>PT8H0M0S</Value>","<Value/>");
		};
		assertNotEquals(original,updated);
		var file=temporary.resolve("invalid.xml"); Files.writeString(file,updated);
		assertThrows(IllegalArgumentException.class,()->read(file));
	}
}
