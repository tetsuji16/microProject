/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.fail;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import com.microproject.model.dependency.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.*;
import com.microproject.node.NodeFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

/** Temporary observation for #3529 and #3530; replaced by regression tests. */
class ExternalDatesObservationTest {
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	private final StringBuilder out = new StringBuilder("\n");

	private static Project blank(long id, String start) {
		var undo = new DataFactoryUndoController();
		Project p = Project.createProject(ResourcePool.createRourcePool("p" + id, undo), undo);
		p.initialize(false, false);
		p.setUniqueId(id);
		p.setStartDate(Instant.parse(start).toEpochMilli());
		p.setMaster(true);
		((NormalTask) p.createLocalTaskNode(null).getImpl()).setName("Task" + id);
		return p;
	}
	private static NormalTask first(Project p) { return (NormalTask) p.getTaskOutlineIterator().next(); }
	private static void save(Project p, Path f) throws Exception {
		var w = new MpoFileImporter(); w.setFileName(f.toString()); w.setProject(p); w.exportFile();
	}
	private Project load(Path f) throws Exception {
		var r = new MpoFileImporter(); r.setFileName(f.toString()); r.setProjectFactory(ProjectFactory.getInstance());
		r.importFile(); Project p = opened.open(r.getProject()); p.setMaster(true); return p;
	}
	private void show(String label, Project p) {
		out.append(label);
		for (Task t : p.getTaskList()) {
			out.append(" | ").append(t.getName()).append(" uid=").append(t.getUniqueId()).append(" id=").append(t.getId())
				.append(t.isExternal() ? " EXT" : "").append(t.isSubproject() ? " SUB" : "").append(" file=").append(t.getExternalProjectFile())
				.append(" pid=").append(t.getProjectId()).append(' ')
				.append(Instant.ofEpochMilli(t.getStart())).append("..").append(Instant.ofEpochMilli(t.getEnd())).append(" preds=");
			for (Object d : t.getPredecessorList()) out.append(((Task) ((Dependency) d).getPredecessor()).getName()).append(',');
		}
		out.append('\n');
	}
	private void archive(Path f) throws Exception {
		var e = MpoArchives.entries(f);
		String xml = new String(e.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		out.append("   crossName=");
		var m = java.util.regex.Pattern.compile("<CrossProjectName>[^<]*").matcher(xml);
		while (m.find()) out.append(m.group().substring(18)).append(';');
		out.append(" tasks=").append(xml.split("<Task>", -1).length - 1).append(" extFlag=").append(xml.contains("<ExternalTask>1") || xml.contains("<ExternalTask>true"));
		byte[] d = e.get(MpoExternalPredecessors.DATES_ENTRY);
		out.append(" dates=").append(d == null ? "none" : new String(d, StandardCharsets.UTF_8).replaceAll("\\s+", "")).append('\n');
	}

	@Test
	void observe(@TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		for (boolean open : new boolean[] { false, true }) {
			out.append("== child open ").append(open).append('\n');
			Project child = blank(700, "2030-06-03T08:00:00Z"), host = blank(888, "2030-06-03T08:00:00Z");
			first(child).setName("Child 1"); first(child).setDuration(day * 9);
			for (int i = 2; i <= 3; i++) { var t = (NormalTask) child.createLocalTaskNode(null).getImpl(); t.setName("Child " + i); t.setDuration(day * (8 + i)); }
			child.recalculate();
			Path childFile = dir.resolve("child" + open + ".mpo"), file = dir.resolve("host" + open + ".mpo");
			save(child, childFile); child.setFileName(childFile.toString());
			first(host).setName("Above"); first(host).setDuration(day);
			var sub = new DefaultSubProj(host, 700L);
			sub.setName("Sub"); sub.setSubprojectFile(childFile.toString());
			host.connectTask(sub);
			var node = NodeFactory.getInstance().createNode(sub);
			host.addToDefaultOutline(null, node);
			for (int i = 1; i <= 2; i++) { var t = (NormalTask) host.createLocalTaskNode(null).getImpl(); t.setName("Below " + i); t.setDuration(day * (i + 1)); t.setMarked(i == 2); }
			if (open) {
				var factory = ProjectFactory.getInstance();
				factory.addProject(host, false, false); factory.addProject(child, false, false);
				host.getSubprojectHandler().addSubproject(child, node, true, false);
			}
			host.recalculate();
			out.append("   outline: ");
			for (var it = host.getTaskOutlineIterator(); it.hasNext();) { Task t = it.next(); out.append(t.getName()).append(t.isInSubproject() ? "*" : "").append(' ').append(t.getUniqueId()).append(", "); }
			out.append('\n');
			save(host, file);
			var e = MpoArchives.entries(file);
			out.append("   ids: ").append(new String(e.get(MpoFileImporter.TASK_IDENTITIES_ENTRY), StandardCharsets.UTF_8).replaceAll("\\s+", "")).append('\n');
			Project again = load(file);
			for (Task t : again.getTaskList()) out.append("   loaded ").append(t.getName()).append(" uid=").append(t.getUniqueId()).append(" marked=").append(t.isMarked())
				.append(' ').append(Instant.ofEpochMilli(t.getStart())).append("..").append(Instant.ofEpochMilli(t.getEnd())).append('\n');
		}
		fail(out.toString());
	}
}
