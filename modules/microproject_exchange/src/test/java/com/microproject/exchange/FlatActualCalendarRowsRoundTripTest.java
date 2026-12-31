/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.zip.ZipInputStream;
import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilderFactory;
import com.microproject.configuration.Configuration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.testsupport.OpenedProjectContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FlatActualCalendarRowsRoundTripTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    private static final long HOUR = 3_600_000L;
    private static long time(String value) { return Instant.parse("2026-10-" + value + ":00Z").toEpochMilli(); }
    private static final long TUE = time("13T00:00"), WED = time("14T00:00"), THU = time("15T00:00");
    private static final long TUE_PM_START = time("13T13:00"), TUE_PM_END = time("13T17:00");

    private static <T> T edt(Callable<T> work) throws Exception {
        var f = new FutureTask<>(work); SwingUtilities.invokeAndWait(f);
        SwingUtilities.invokeAndWait(() -> {}); return f.get();
    }
    private static Assignment row(Project p) {
        return (Assignment)((NormalTask)p.findByUniqueId(1L)).getAssignments().getFirst();
    }
    private record State(long start, long actualStart, long stop, long end, long work, long actual, long remaining, long tue, long wed) {}
    private static State state(Assignment a) {
        return new State(a.getStart(), a.getActualStart(), a.getStop(), a.getEnd(), a.getWork(null),
            a.getActualWork(null), a.getRemainingWork(), a.regularActualWork(TUE,WED), a.regularActualWork(WED,THU));
    }
    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,false", "false,true"})
    void datedRowsAreNormalizedEvenWhenContourIsFlat(boolean holiday, boolean daily) throws Exception {
        var p = edt(() -> opened.open(new MspImporter().importProject(new ByteArrayInputStream(
            fixture().getBytes(StandardCharsets.UTF_8)), "xml", (a,b)->{})));
        try {
            Assignment a = row(p);
            edt(()->{
                Configuration.getFieldFromId("Field.actualWork").setText(a,"4h",null);
                p.recalculate();
                assertEquals(4*HOUR, a.regularActualWork(TUE,WED));
                if (holiday) {
                    var c = (WorkingCalendar)a.getResource().getWorkCalendar();
                    var service = CalendarService.getInstance(); var edit = service.makeScratchCopy(c);
                    var h = new WorkDay(TUE,TUE); h.setWorkingHours(new WorkingHours()); edit.addOrReplaceException(h);
                    assertTrue(service.commitCalendar(c,edit)); p.recalculate();
                }
                Configuration.getFieldFromId("Field.actualWork").setText(a,"8h",null);
                p.recalculate(); assertEquals(8*HOUR,a.getActualWork(null)); assertEquals(0L,a.getRemainingWork());
                var field = new FieldContext(); field.setInterval(daily ? new ImmutableInterval(TUE,WED)
                    : new ImmutableInterval(TUE_PM_START,TUE_PM_END));
                Configuration.getFieldFromId("Field.actualWork").setText(a,"1h",field); p.recalculate();
                if (holiday && !daily) {
                    assertFalse(a.getWorkContour().isPersonal(), "exercise the branch that previously bypassed normalization");
                    assertTrue(a.hasActualWorkCalendar(), "dated exception owns the historical rows");
                    assertEquals(8*HOUR,a.getActualWork(null));
                }
                return null;
            });
            State before = edt(()->state(a));
            var output = new ByteArrayOutputStream(); assertTrue(new MpoFileImporter().saveProject(p,output));
            var archive = output.toByteArray(); byte[] xml = null;
            try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
                for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry())
                    if ("content.xml".equals(e.getName())) { xml=zip.readAllBytes();break; }
            }
            assertNotNull(xml);
            assertExactDailyUnits(xml);
            var restored = edt(()->opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(archive))));
            try {
                assertEquals(before, edt(()->state(row(restored))));
                edt(()->{restored.recalculate();return null;});
                assertEquals(before, edt(()->state(row(restored))));
            } finally { restored.dispose(); }
            output.reset(); new MSPDISerializer().saveProjectOrThrow(p,output);
            assertExactDailyUnits(output.toByteArray());
        } finally { p.dispose(); }
    }
    private static void assertExactDailyUnits(byte[] xml) throws Exception {
        // XML originates from our own serializer; secure the fixture parser nonetheless.
        var f = DocumentBuilderFactory.newInstance(); f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        var document=f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        var rows=document.getElementsByTagNameNS("*","TimephasedData"); int count=0;
        for(int i=0;i<rows.getLength();i++){
            var r=(org.w3c.dom.Element)rows.item(i);
            if (!(r.getParentNode() instanceof org.w3c.dom.Element a) || !"Assignment".equals(a.getLocalName())) continue;
            String type=((org.w3c.dom.Element)r.getElementsByTagNameNS("*","Type").item(0)).getTextContent();
            if (!"1".equals(type) && !"2".equals(type)) continue;
            count++; assertEquals("2",r.getElementsByTagNameNS("*","Unit").item(0).getTextContent());
        }
        assertTrue(count>0,"must exercise actual/remaining dated rows");
    }
    private static String part(String xml,String tag) {
        return xml.substring(xml.indexOf("<"+tag+">"),xml.indexOf("</"+tag+">")+tag.length()+3);
    }
    private static String fixture() throws Exception {
        var path=Path.of("testdata","Assignment Baseline Scalars.xml");
        if(!Files.isRegularFile(path))path=Path.of("modules","microproject_exchange").resolve(path);
        String mon="2026-10-12T08:00:00", tue="2026-10-13T08:00:00",
            monEnd="2026-10-12T17:00:00", tueEnd="2026-10-13T17:00:00";
        var xml=Files.readString(path).replace("<StartDate>"+mon,"<StartDate>2026-10-11T18:00:00");
        var cal=part(xml,"Calendar").replace("<UID>1","<UID>2").replace("<Name>Standard","<Name>Worker holiday")
            .replace("</Calendar>","<Exceptions><Exception><EnteredByOccurrences>0</EnteredByOccurrences><TimePeriod><FromDate>2026-10-12T00:00:00</FromDate><ToDate>2026-10-12T23:59:00</ToDate></TimePeriod><Occurrences>1</Occurrences><Name>Worker off Monday</Name><Type>1</Type><DayWorking>0</DayWorking></Exception></Exceptions></Calendar>");
        xml=xml.replace("</Calendars>",cal+"</Calendars>");
        var resource=part(xml,"Resource"); xml=xml.replace(resource,resource.replace("</Resource>","<CalendarUID>2</CalendarUID></Resource>"));
        var task=part(xml,"Task"); xml=xml.replace(task,task.replace(mon,tue).replace(monEnd,tueEnd)).replace("<FinishDate>"+monEnd,"<FinishDate>"+tueEnd);
        var assignment=part(xml,"Assignment"); return xml.replace(assignment,assignment.replace(mon,tue).replace(monEnd,tueEnd));
    }
}
