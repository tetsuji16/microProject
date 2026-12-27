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

	private void attempt(String label, org.junit.jupiter.api.function.Executable step) {
		try { step.execute(); }
		catch (Throwable e) {
			Throwable root = e; while (root.getCause() != null) root = root.getCause();
			out.append("   ").append(label).append(" FAILED ").append(root).append('\n');
		}
	}

	@Test
	void observe(@TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		for (String mode : List.of("alone", "pool", "master", "masterSame")) {
			out.append("== ").append(mode).append('\n');
			attempt("mode", () -> {
				Project peer = blank(321, "2030-06-10T08:00:00Z"), host = blank(888, "2030-06-03T08:00:00Z"), child = blank(700, "2030-06-03T08:00:00Z");
				Path childFile = dir.resolve(mode + "-child.mpo"), peerFile = dir.resolve(mode + "-peer.mpo"), file = dir.resolve(mode + ".mpo");
				NormalTask foreign = first(peer), target = first(host);
				foreign.setName("Foreign"); foreign.setDuration(day);
				target.setName("Target"); target.setDuration(day);
				for (int i = 2; i <= 8; i++) { var t = (NormalTask) peer.createLocalTaskNode(null).getImpl(); t.setName("Peer row " + i); t.setDuration(day * i); }
				peer.recalculate(); save(child, childFile); save(peer, peerFile);
				foreign.setProjectId(321); foreign.setId(1); foreign.setExternalProjectFile(peerFile.toString());
				if (mode.startsWith("master")) {
					var sub = new DefaultSubProj(host, mode.equals("masterSame") ? 321L : 700L);
					sub.setName("Sub"); sub.setSubprojectFile((mode.equals("masterSame") ? peerFile : childFile).toString());
					host.connectTask(sub); host.addToDefaultOutline(null, NodeFactory.getInstance().createNode(sub));
				}
				if (mode.equals("pool")) host.setSharedResourcePoolFile(childFile.toString());
				DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
				host.recalculate(); save(host, file);
				Project a = load(file);
				show("   loaded", a);
				attempt("baseline", () -> {
					a.saveCurrentToSnapshot(Integer.valueOf(0), true, null);
					Path b = dir.resolve(mode + "-baseline.mpo"); save(a, b); archive(b); show("   after baseline", load(b));
				});
				attempt("resolve", () -> {
					Project p = load(file);
					Task external = p.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
					Path other = java.nio.file.Path.of(external.getExternalProjectFile());
					Project q = load(other); q.setFileName(other.toString());
					show("   peer", q);
					p.handleExternalTasks(q, true, false);
					show("   resolved", p);
				});
			});
		}
		fail(out.toString());
	}
}
