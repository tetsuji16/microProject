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
		for (String mode : List.of("alone", "master", "masterSame", "pool", "poolId", "overwrite", "legacy")) {
			try {
				Project child = blank(700, "2030-06-03T08:00:00Z"), peer = blank(321, "2030-06-10T08:00:00Z"), host = blank(888, "2030-06-03T08:00:00Z");
				Path childFile = dir.resolve(mode + "-child.mpo"), peerFile = dir.resolve(mode + "-peer.mpo"), file = dir.resolve(mode + ".mpo");
				NormalTask foreign = first(peer), target = first(host);
				foreign.setName("Foreign"); foreign.setProjectId(321); foreign.setId(1); foreign.setDuration(day);
				target.setName("Target"); target.setDuration(day);
				peer.recalculate(); save(child, childFile); save(peer, peerFile);
				foreign.setExternalProjectFile(peerFile.toString());
				boolean master = mode.startsWith("master") || mode.equals("overwrite");
				if (master) {
					Path linked = mode.equals("masterSame") ? peerFile : childFile;
					var sub = new DefaultSubProj(host, mode.equals("masterSame") ? 321L : 700L);
					sub.setName("Sub"); sub.setSubprojectFile(linked.toString());
					host.connectTask(sub); host.addToDefaultOutline(null, NodeFactory.getInstance().createNode(sub));
				}
				if (mode.equals("pool")) host.setSharedResourcePoolFile(childFile.toString());
				if (mode.equals("poolId")) host.setSharedResourcePoolProjectId(700);
				if (mode.equals("overwrite")) save(host, file);
				DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
				host.recalculate();
				out.append("== ").append(mode).append('\n');
				show("   live", host);
				save(host, file);
				if (mode.equals("overwrite")) save(host, file);
				archive(file);
				if (mode.equals("legacy")) {
					Path old = dir.resolve("old.mpo");
					MpoArchives.rewrite(file, old, MpoExternalPredecessors.DATES_ENTRY, null);
					file = old;
				}
				for (int pass = 1; pass <= 3; pass++) {
					Project p = load(file);
					out.append("   warnings=").append(p.takeLoadWarnings()).append('\n');
					show("   pass" + pass + " loaded", p);
					Path next = dir.resolve(mode + pass + ".mpo");
					save(p, next); archive(next);
					p.recalculate();
					show("   pass" + pass + " recalculated", p);
					file = next;
				}
			} catch (Throwable e) {
				var w = new java.io.StringWriter(); e.printStackTrace(new java.io.PrintWriter(w));
				out.append("   FAILED ").append(w.toString().lines().limit(12).toList()).append('\n');
			}
		}
		fail(out.toString());
	}
}
