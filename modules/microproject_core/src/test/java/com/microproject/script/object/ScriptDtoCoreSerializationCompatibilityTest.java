/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.script.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Pins the Java-serialization contract of the {@code script.object} core DTOs (#1524).
 *
 * <p>The fixture {@code script-dto-core-fixture.bin} was written by the code at the
 * baseline commit, before the documentation changes in this slice. Deserializing it here
 * proves that the persisted shape (class name, {@code serialVersionUID}, field names and
 * declared types) is unchanged, and that the values survive the round trip.
 */
class ScriptDtoCoreSerializationCompatibilityTest {
    private static final String FIXTURE = "/com/microproject/script/object/script-dto-core-fixture.bin";

    @Test
    void fixtureKeepsTheRecordedValues() throws Exception {
        Object[] values = readFixture();
        assertEquals(5, values.length);

        Bar bar = (Bar) values[0];
        assertEquals(1000L, bar.getS());
        assertEquals(2000L, bar.getE());

        Link link = (Link) values[1];
        assertEquals(42L, link.getSucc());
        assertEquals(1, link.getType());

        LiteField field = (LiteField) values[2];
        assertEquals("field1", field.getId());
        assertEquals("Test Field", field.getName());
        assertEquals(100, field.getWidth());
        assertEquals("text", field.getType());
        assertTrue(field.isTree());
        assertArrayEquals(new String[][]{{"opt1", "val1"}, {"opt2", "val2"}}, field.getOptions());
        assertEquals(0.0, field.getMin());
        assertEquals(100.0, field.getMax());
        assertFalse(field.isHidden());
        assertEquals("sum", field.getSummaryType());
        assertTrue(field.isLink());

        LiteProject project = (LiteProject) values[3];
        assertEquals(123L, project.getId());
        assertEquals("Test Project", project.getName());
        assertEquals(1000000L, project.getS());
        assertEquals(2000000L, project.getE());
        assertEquals(LiteProject.DATA_UPDATE, project.getType());
        assertEquals(List.of("task1", "task2"), project.getTasks());
        assertNotNull(project.getIntervals());

        LiteTask task = (LiteTask) values[4];
        assertEquals(456L, task.getId());
        assertEquals("Test Task", task.getTxt());
        assertEquals(123L, task.getParentId());
        assertEquals(List.of("fieldValue1", "fieldValue2"), task.getField());
        assertEquals(1, task.getLinks().size());
        assertEquals(789L, task.getLinks().get(0).getSucc());
        assertEquals(2, task.getLinks().get(0).getType());
        assertTrue(task.isCritical());
        assertFalse(task.isSubproject());
        assertTrue(task.isParent());
        assertEquals(1100000L, task.getS());
        assertEquals(1200000L, task.getE());
        assertEquals(0L, task.getC());
        assertEquals(1.5, task.getW());
        assertEquals(2.5, task.getCt());
        assertEquals(1, task.getBars().size());
        assertEquals(1100000L, task.getBars().get(0).getS());
        assertEquals(1150000L, task.getBars().get(0).getE());
        assertEquals(1, task.getDist().size());
        assertEquals(1150000L, task.getDist().get(0).getS());
        assertEquals(1200000L, task.getDist().get(0).getE());
    }

    @Test
    void descriptorsKeepTheirClassNamesUidsAndFields() throws Exception {
        assertDescriptor(Bar.class, "com.microproject.script.object.Bar", 1728300029211283L,
                Map.of("s", long.class, "e", long.class));
        assertDescriptor(Link.class, "com.microproject.script.object.Link", 1728300111211283L,
                Map.of("succ", long.class, "type", int.class));
        assertDescriptor(LiteField.class, "com.microproject.script.object.LiteField", 3323197686919885529L,
                mapOf("id", String.class, "name", String.class, "width", int.class, "type", String.class,
                        "tree", boolean.class, "options", String[][].class, "min", double.class, "max", double.class,
                        "hidden", boolean.class, "summaryType", String.class, "link", boolean.class));
        assertDescriptor(LiteProject.class, "com.microproject.script.object.LiteProject", 1728302229211283L,
                mapOf("id", long.class, "name", String.class, "s", long.class, "e", long.class,
                        "tasks", List.class, "intervals", TimeIntervals.class, "type", int.class));
        assertDescriptor(LiteTask.class, "com.microproject.script.object.LiteTask", 172830333211283L,
                mapOf("txt", String.class, "parentId", long.class, "field", List.class,
                        "links", List.class, "critical", boolean.class, "subproject", boolean.class,
                        "parent", boolean.class, "id", long.class, "s", long.class, "e", long.class,
                        "c", long.class, "w", double.class, "ct", double.class,
                        "bars", List.class, "dist", List.class));

        // Verify erased types for raw List fields
        assertEquals(List.class, LiteProject.class.getDeclaredField("tasks").getType());
        assertEquals("java.util.List", LiteProject.class.getDeclaredField("tasks").getGenericType().getTypeName());
        assertEquals(List.class, LiteTask.class.getDeclaredField("field").getType());
        assertEquals("java.util.List", LiteTask.class.getDeclaredField("field").getGenericType().getTypeName());
        assertEquals(List.class, LiteTask.class.getDeclaredField("links").getType());
        assertEquals("java.util.List<com.microproject.script.object.Link>", LiteTask.class.getDeclaredField("links").getGenericType().getTypeName());
        assertEquals(List.class, LiteTask.class.getDeclaredField("bars").getType());
        assertEquals("java.util.List<com.microproject.script.object.Bar>", LiteTask.class.getDeclaredField("bars").getGenericType().getTypeName());
        assertEquals(List.class, LiteTask.class.getDeclaredField("dist").getType());
        assertEquals("java.util.List<com.microproject.script.object.Bar>", LiteTask.class.getDeclaredField("dist").getGenericType().getTypeName());
    }

    @Test
    void currentInstancesRoundTripThroughJavaSerialization() throws Exception {
        Bar bar = new Bar(10L, 20L);
        Link link = new Link(30L, 2);

        LiteField field = new LiteField();
        field.setId("f1");
        field.setName("name");
        field.setWidth(50);
        field.setType("num");
        field.setTree(false);
        field.setOptions(new String[][]{{"a", "1"}});
        field.setMin(1.0);
        field.setMax(10.0);
        field.setHidden(true);
        field.setSummaryType("avg");
        field.setLink(false);

        LiteProject project = new LiteProject();
        project.setId(1L);
        project.setName("proj");
        project.setS(100L);
        project.setE(200L);
        project.setType(LiteProject.TIMESCALE_UPDATE);
        project.setTasks(new ArrayList<>(List.of("t1")));
        project.setIntervals(new TimeIntervals());

        LiteTask task = new LiteTask();
        task.setId(2L);
        task.setTxt("txt");
        task.setParentId(1L);
        task.setField(new ArrayList<>(List.of("v1")));
        task.setLinks(new ArrayList<>(List.of(new Link(3L, 1))));
        task.setCritical(false);
        task.setSubproject(true);
        task.setParent(false);
        task.setS(150L);
        task.setE(180L);
        task.setC(5L);
        task.setW(2.0);
        task.setCt(3.0);
        task.setBars(new ArrayList<>(List.of(new Bar(150L, 160L))));
        task.setDist(new ArrayList<>(List.of(new Bar(160L, 180L))));

        Object[] values = roundTrip(bar, link, field, project, task);

        assertEquals(10L, ((Bar) values[0]).getS());
        assertEquals(20L, ((Bar) values[0]).getE());
        assertEquals(30L, ((Link) values[1]).getSucc());
        assertEquals(2, ((Link) values[1]).getType());
        assertEquals("f1", ((LiteField) values[2]).getId());
        assertEquals("name", ((LiteField) values[2]).getName());
        assertEquals(1L, ((LiteProject) values[3]).getId());
        assertEquals("proj", ((LiteProject) values[3]).getName());
        assertEquals(2L, ((LiteTask) values[4]).getId());
        assertEquals("txt", ((LiteTask) values[4]).getTxt());
    }

    private static Object[] readFixture() throws Exception {
        try (InputStream in = ScriptDtoCoreSerializationCompatibilityTest.class.getResourceAsStream(FIXTURE)) {
            assertNotNull(in, "fixture resource " + FIXTURE);
            try (ObjectInputStream objects = new ObjectInputStream(in)) {
                return new Object[] { objects.readObject(), objects.readObject(), objects.readObject(),
                        objects.readObject(), objects.readObject() };
            }
        }
    }

    private static Object[] roundTrip(Object... values) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            for (Object value : values)
                out.writeObject(value);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            Object[] result = new Object[values.length];
            for (int index = 0; index < values.length; index++)
                result[index] = in.readObject();
            return result;
        }
    }

    private static void assertDescriptor(Class<?> type, String expectedClassName, long expectedUid,
            Map<String, Class<?>> expectedFields) {
        ObjectStreamClass descriptor = ObjectStreamClass.lookup(type);
        assertNotNull(descriptor, type.getName() + " must stay serializable");
        assertEquals(expectedClassName, descriptor.getName(), type.getName() + " class name");
        assertEquals(expectedUid, descriptor.getSerialVersionUID(), type.getName() + " serialVersionUID");
        Map<String, Class<?>> actual = new LinkedHashMap<>();
        for (ObjectStreamField field : descriptor.getFields())
            actual.put(field.getName(), field.getType());
        assertEquals(expectedFields, actual, type.getName() + " serialized fields");
        assertTrue(actual.keySet().equals(expectedFields.keySet()), type.getName() + " field names");
        for (Map.Entry<String, Class<?>> expectedField : expectedFields.entrySet()) {
            try {
                assertEquals(expectedField.getValue(), type.getDeclaredField(expectedField.getKey()).getType(),
                        type.getName() + "." + expectedField.getKey() + " declared type");
            }
            catch (NoSuchFieldException exception) {
                throw new AssertionError(type.getName() + " missing declared field " + expectedField.getKey(), exception);
            }
        }
    }

    @SafeVarargs
    private static <K, V> Map<K, V> mapOf(Object... kv) {
        Map<K, V> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((K) kv[i], (V) kv[i + 1]);
        }
        return map;
    }
}