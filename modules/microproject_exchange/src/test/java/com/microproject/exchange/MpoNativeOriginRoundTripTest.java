/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;
import com.microproject.datatype.DurationDefaults;
import com.microproject.model.task.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.*;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.undo.DataFactoryUndoController;
import java.io.*;
import java.time.Instant;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class MpoNativeOriginRoundTripTest {
  static final long T = Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
  static Project create(long lag) throws Exception {
    var undo = new DataFactoryUndoController();
    Project p = Project.createProject(ResourcePool.createRourcePool("Ordinary",undo),undo);
    p.setLocal(true);p.setMaster(true);p.setName("Working lag");p.setUniqueId(980010);
    p.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
    p.setStartDate(T);
    var from=p.createScriptedTask();from.setUniqueId(940001);from.setName("Predecessor");
    var to=p.createScriptedTask();to.setUniqueId(940003);to.setName("Successor");
    DependencyService.getInstance().newDependency(from,to,Kind.SS,lag,p);
    p.recalculate();return p;
  }

  @TempDir Path dir;
  private static void write(Project p, Path path) throws Exception {
    var w=new MpoFileImporter(); w.setProject(p); w.setFileName(path.toString()); w.exportFile(); assertTrue(w.markSavedAfterConfirmation(p));
  }
  private static Project open(Path path) throws Exception {
    var r=new MpoFileImporter();r.setProjectFactory(ProjectFactory.getInstance());r.setFileName(path.toString());r.importFile();return r.getProject();
  }
  private Project ordinaryNegative() throws Exception {
    var seed=dir.resolve("seed-"+java.util.UUID.randomUUID()+".mpo"); write(create(3600000L),seed);
    var p=open(seed); p.setStartDate(T);
    var edge=(Dependency)p.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(edge,-3600000L,Kind.SS,p); p.recalculate();
    return p;
  }
  @Test void negativeLeadDoesNotRedefineDeclaredInputAcrossTwoNativeSaveRecalculations() throws Exception { cycle(-3600000L); }
  @Test void zeroLagControl() throws Exception { cycle(0L); }
  @Test void positiveLagControl() throws Exception { cycle(3600000L); }
  private void cycle(long lag) throws Exception {
    var seed=dir.resolve("seed.mpo"); write(create(3600000L),seed); var p=open(seed);
    var target=p.findByUniqueId(940003); var dep=(Dependency)target.getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(dep,lag,Kind.SS,p); p.recalculate();
    var path=dir.resolve("ordinary.mpo");
    var predecessor=p.findByUniqueId(940001); var successor=p.findByUniqueId(940003);
    long predStart=predecessor.getStart(), predEnd=predecessor.getEnd(), succStart=successor.getStart(), succEnd=successor.getEnd();
    for(int n=0;n<2;n++) {
      write(p,path); p=open(path);
      for(int phase=0;phase<2;phase++) {
        if(phase==1) p.recalculate();
        var a=p.findByUniqueId(940001); var b=p.findByUniqueId(940003);
        assertEquals(T,p.getStart()); assertEquals(T,p.getStartConstraint()); assertEquals(predStart,a.getStart()); assertEquals(predEnd,a.getEnd());
        assertEquals(succStart,b.getStart()); assertEquals(succEnd,b.getEnd());
        var edge=(Dependency)b.getPredecessorList().iterator().next(); assertSame(a,edge.getPredecessor()); assertEquals(lag,edge.getLag());
      }
    }
  }

  @Test void retainedUnknownMarkerFromAnOlderWriterIsNotAnInput() throws Exception {
    var file=dir.resolve("edit.mpo"); var seed=dir.resolve("seed.mpo");
    write(create(3600000L),seed);
    var p=ordinaryNegative(); write(p,file);
    byte[] oldMarker;
    try (var zip=new java.util.zip.ZipFile(file.toFile()); var in=zip.getInputStream(zip.getEntry(MpoNativeOrigin.ENTRY))) {
      oldMarker=in.readAllBytes();
    }
    var remote=open(file); remote.setStartDate(T+86400000L); write(remote,file);
    var stale=dir.resolve("older.mpo");
    try (var zip=new java.util.zip.ZipFile(file.toFile()); var zout=new java.util.zip.ZipOutputStream(Files.newOutputStream(stale))) {
      byte[] recent;
      try (var in=zip.getInputStream(zip.getEntry(MpoNativeOrigin.ENTRY))) {recent=in.readAllBytes();}
      for (var en=zip.entries();en.hasMoreElements();) {
        var entry=en.nextElement(); String key=entry.getName();
        if (key.equals(MpoFileImporter.MIMETYPE_ENTRY)) { MpoFileImporter.writeMimetypeEntry(zout); continue; }
        byte[] data;
        try (var in=zip.getInputStream(entry)) {data=in.readAllBytes();}
        if (key.equals(MpoNativeOrigin.ENTRY)) data=oldMarker;
        if (key.equals(MpoFileImporter.MANIFEST_ENTRY)) data=new String(data, java.nio.charset.StandardCharsets.UTF_8)
          .replace(MpoFileImporter.sha256(recent),MpoFileImporter.sha256(oldMarker)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MpoFileImporter.writeEntry(zout,key,data);
      }
    }
    Files.move(stale,file,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    byte[] unchanged=Files.readAllBytes(file);
    var reopened=open(file);
    assertNull(reopened.getNativeScheduleInput(),"a retained old marker must not revive Monday over the edited Tuesday");
    assertEquals(remote.findByUniqueId(940003).getStart(),reopened.getStart(),"current unmarked legacy projection, not the old input"); assertArrayEquals(unchanged,Files.readAllBytes(file));
    p.findByUniqueId(940001).setName("Local rename"); p.setDirty(true);
    assertThrows(MpoConflictRecoveryException.class,()->write(p,file));
    assertArrayEquals(unchanged,Files.readAllBytes(file)); assertTrue(p.isDirty());
  }

  @Test void rawModelStartCannotBecomeANewAuthoritativeInput() throws Exception {
    var p=ordinaryNegative();
    assertEquals(T,p.getNativeScheduleInput().longValue());
    p.setStart(T-3600000L);
    assertEquals(T,p.getNativeScheduleInput().longValue());
    assertNull(MpoNativeOrigin.value(p),"an incidental start is not an authored input");
    var copy=dir.resolve("raw-model.mpo"); write(p,copy);
    try(var zip=new java.util.zip.ZipFile(copy.toFile())) {
      var entry=zip.getEntry(MpoNativeOrigin.ENTRY);
      if (entry!=null) try(var in=zip.getInputStream(entry)) {
        assertEquals(T,p.getStart(),"export had re-established the original scheduling constraint");
        assertEquals(T,MpoNativeOrigin.decode(in.readAllBytes()).longValue(),"never record the incidental raw start");
      }
    }
  }
  @Test void undoingMoveRestoresPreviousDeclaredInputOnDisk() throws Exception {
    var seed=dir.resolve("undo.mpo"); var p=ordinaryNegative(); write(p,seed);
    long old=p.getStart(); long next=old+86400000L;
    p.setStartDate(next);
    var edit=new com.microproject.undo.ProjectStartDateEdit(p,old,next);
    edit.undo();
    assertEquals(old,p.getNativeScheduleInput().longValue()); write(p,seed);
    assertEquals(old,open(seed).getNativeScheduleInput().longValue());
    edit.redo(); write(p,seed);
    assertEquals(next,open(seed).getNativeScheduleInput().longValue());
  }

  @Test void switchingToFinishDoesNotRetainAnActiveForwardDeclaration() throws Exception {
    var seed=dir.resolve("back.mpo"); var p=ordinaryNegative(); write(p,seed);
    p.setForward(false); p.setFinishDate(T+86400000L+9L*3600000L); write(p,seed);
    try(var zip=new java.util.zip.ZipFile(seed.toFile())) { assertNull(zip.getEntry(MpoNativeOrigin.ENTRY)); }
    var reopened=open(seed); assertFalse(reopened.isForward()); assertNull(reopened.getNativeScheduleInput());
  }
  @Test void ifOlderWriterDropsOptionalEntryItsAuthoredMeaningCannotBeRecovered() throws Exception {
    var seed=dir.resolve("seed.mpo"); write(create(3600000L),seed);
    var p=open(seed); p.setStartDate(T);
    var edge=(Dependency)p.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(edge,-3600000L,Kind.SS,p);p.recalculate();
    var file=dir.resolve("native.mpo"); write(p,file); var legacy=dir.resolve("stripped.mpo");
    stripOrigin(file,legacy);
    byte[] untouched=Files.readAllBytes(legacy); var reopened=open(legacy);
    assertNull(reopened.getNativeScheduleInput());
    assertEquals(p.findByUniqueId(940003).getStart(),reopened.getStart(),"without native provenance, preserve the historical rule");
    assertTrue(reopened.getStart()<T,"the previous explicit Monday input is not reconstructible");
    assertArrayEquals(untouched,Files.readAllBytes(legacy));
  }
  @Test void existingLockRefusalKeepsSourceAndRecoverySeparateFromNormalOrigin() throws Exception {
    var seed=dir.resolve("seed.mpo"); write(create(3600000L),seed); var p=open(seed); p.setStartDate(T);
    var edge=(Dependency)p.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(edge,-3600000L,Kind.SS,p); p.recalculate();
    var file=dir.resolve("original.mpo"); write(p,file);
    var bytes=Files.readAllBytes(file); var modified=Files.getLastModifiedTime(file);
    Files.createDirectory(file.resolveSibling(file.getFileName()+".lock"));
    p.findByUniqueId(940001).setName("Uncommitted local edit"); p.setDirty(true);
    var w=new MpoFileImporter();w.setProject(p);w.setFileName(file.toString());
    var refused=assertThrows(MpoConflictRecoveryException.class,w::exportFile);
    assertFalse(w.confirmSavedState()); assertTrue(p.isDirty()); assertFalse(refused.recoveryCopy().equals(file));
    assertArrayEquals(bytes,Files.readAllBytes(file)); assertEquals(modified,Files.getLastModifiedTime(file));
    try(var zip=new java.util.zip.ZipFile(refused.recoveryCopy().toFile())) {
      try(var in=zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY))) {
        var root=MspdiProjectBoundary.parseSecureDocument(in.readAllBytes()).getDocumentElement();
        assertEquals(T,MspdiProjectBoundary.parseWallTime(MspdiProjectBoundary.childText(root,"StartDate",root.getNamespaceURI())));
      }
    }
    assertRecovery(refused.recoveryCopy(), p);
    assertArrayEquals(bytes,Files.readAllBytes(file)); assertEquals(modified,Files.getLastModifiedTime(file));
    assertTrue(p.isDirty()); assertFalse(w.markSavedAfterConfirmation(p));
  }

  private static void assertRecovery(Path file, Project local) throws Exception {
    var bytes=Files.readAllBytes(file);
    var stamp=Files.getLastModifiedTime(file);
    Project copy=open(file);
    for(int pass=0;pass<2;pass++) {
      if(pass==1) copy.recalculate();
      assertEquals(local.getStart(),copy.getStart());
      assertEquals(local.getStartConstraint(),copy.getStartConstraint());
      assertEquals(local.getEnd(),copy.getEnd());
      for(long uid:new long[]{940001L,940003L}) {
        var before=local.findByUniqueId(uid);var after=copy.findByUniqueId(uid);
        assertEquals(before.getName(),after.getName()); assertEquals(before.getStart(),after.getStart());
        assertEquals(before.getEnd(),after.getEnd()); assertEquals(before.getLateFinish(),after.getLateFinish());
        assertEquals(before.getTotalSlack(),after.getTotalSlack()); assertEquals(before.isCritical(),after.isCritical());
      }
      var edge=(Dependency)copy.findByUniqueId(940003).getPredecessorList().iterator().next();
      assertSame(copy.findByUniqueId(940001),edge.getPredecessor());assertEquals(-3600000L,edge.getLag());
    }
    assertArrayEquals(bytes,Files.readAllBytes(file));assertEquals(stamp,Files.getLastModifiedTime(file));
  }

  @Test void samePathFirstLeadAndRepeatedNormalWritesNeedNoProjectDateEdit() throws Exception {
    for(long lag:new long[]{3600000L,0L}) {
      var file=dir.resolve("same-"+lag+".mpo");
      var initial=initialized(lag,8*3600000L);
      assertEquals(T+lag,initial.findByUniqueId(940003).getStart());
      write(initial,file);
      var seed=Files.readAllBytes(file);var stamp=Files.getLastModifiedTime(file);
      Project p=open(file);
      assertEquals(T+lag,p.findByUniqueId(940003).getStart());
      assertArrayEquals(seed,Files.readAllBytes(file)); assertEquals(stamp,Files.getLastModifiedTime(file));
      var d=(Dependency)p.findByUniqueId(940003).getPredecessorList().iterator().next();
      DependencyService.getInstance().setFields(d,-3600000L,Kind.SS,p);p.recalculate();
      assertEquals(T,p.getStart());assertEquals(Instant.parse("2026-12-11T16:00:00Z").toEpochMilli(),p.findByUniqueId(940003).getStart());
      for(int n=0;n<3;n++) write(p,file);
      assertRecovery(file,p);
      p=open(file); p.setStartDate(T+86400000L); p.recalculate(); write(p,file);
      assertEquals(T+86400000L,p.getStart()); assertRecovery(file,p);
    }
  }

  @Test void conflictingTaskEditRecoversLocalInputAndLeavesRemoteUnchanged() throws Exception {
    Path file=dir.resolve("shared.mpo"); write(ordinaryNegative(),file);
    var local=open(file);var remote=open(file);
    remote.findByUniqueId(940001).setName("Remote");write(remote,file);
    var bytes=Files.readAllBytes(file);var stamp=Files.getLastModifiedTime(file);
    local.findByUniqueId(940001).setName("Local");local.setNotes("Uncommitted local note");local.setDirty(true);
    var refused=assertThrows(MpoConflictRecoveryException.class,()->write(local,file));
    assertNotEquals(file,refused.recoveryCopy());assertRecovery(refused.recoveryCopy(),local);
    assertEquals("Uncommitted local note",open(refused.recoveryCopy()).getNotes());
    assertArrayEquals(bytes,Files.readAllBytes(file));assertEquals(stamp,Files.getLastModifiedTime(file));assertTrue(local.isDirty());
  }

  @Test void nameChangeAfterWriteCannotAcknowledgeAnOriginBearingDocument() throws Exception {
    var p=ordinaryNegative();var file=dir.resolve("written.mpo");p.setDirty(true);
    var writer=new MpoFileImporter();writer.setProject(p);writer.setFileName(file.toString());writer.exportFile();
    String original=p.getName();p.setName("Changed after capture");p.setDirty(true);
    assertFalse(writer.markSavedAfterConfirmation(p));assertTrue(p.isDirty());
    assertEquals(original,open(file).getName());assertRecovery(file,p);
  }

  @Test void markedReopenAndIndependentTaskEditStillMergeAfterLocalMove() throws Exception {
    var seed=dir.resolve("seed.mpo"); write(create(3600000L),seed); var source=open(seed); source.setStartDate(T);
    var edge=(Dependency)source.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(edge,-3600000L,Kind.SS,source); source.recalculate();
    var file=dir.resolve("doc.mpo"); write(source,file); var local=open(file); var remote=open(file);
    assertEquals(T,local.getStart()); remote.findByUniqueId(940003).setName("Independent external edit"); write(remote,file);
    local.setStartDate(T+86400000L); local.findByUniqueId(940001).setName("My local edit"); write(local,file);
    var changed=open(file); assertEquals(T+86400000L,changed.getStart()); assertEquals("My local edit",changed.findByUniqueId(940001).getName());
    assertEquals("Independent external edit",changed.findByUniqueId(940003).getName());
  }
  @Test void manualEarlierTaskRetainsHistoricalReadPolicy() throws Exception {
    var p=ordinaryNegative(); var earlier=p.findByUniqueId(940003); earlier.setManuallyScheduled(true);
    assertTrue(earlier.getStart()<T); var file=dir.resolve("manual.mpo"); write(p,file);
    try(var zip=new java.util.zip.ZipFile(file.toFile())) { assertNull(zip.getEntry(MpoNativeOrigin.ENTRY)); }
    var restored=open(file); assertNull(restored.getNativeScheduleInput()); assertEquals(earlier.getStart(),restored.getStart());
    assertTrue(restored.findByUniqueId(940003).isManuallyScheduled());
  }

  @Test void sharedResourceProjectRetainsHistoricalReadPolicy() throws Exception {
    var p=ordinaryNegative(); p.setSharedResourcePoolProjectId(90411L);
    var earlier=p.findByUniqueId(940003); assertTrue(earlier.getStart()<T);
    var file=dir.resolve("share.mpo"); write(p,file);
    try(var zip=new java.util.zip.ZipFile(file.toFile())) { assertNull(zip.getEntry(MpoNativeOrigin.ENTRY)); }
    var restored=open(file); assertNull(restored.getNativeScheduleInput()); assertEquals(earlier.getStart(),restored.getStart());
    assertEquals(90411L,restored.getSharedResourcePoolProjectId());
  }

  @Test void zeroAndPositiveRowsPreserveInputButNeverOverrideTheLegacySchedule() throws Exception {
    for(var lag:new long[]{0L,3600000L}) {
      var p=create(lag); var file=dir.resolve("no-lead-"+lag+".mpo"); write(p,file);
      try(var zip=new java.util.zip.ZipFile(file.toFile());
          var in=zip.getInputStream(zip.getEntry(MpoNativeOrigin.ENTRY))) {
        var data=in.readAllBytes();
        assertNull(MpoNativeOrigin.activeInput(data));
        assertEquals(T,MpoNativeOrigin.decode(data));
      }
      var restored=open(file);
      assertEquals(T,restored.getNativeScheduleInput());
      assertEquals(T,restored.getStart());
    }
  }
  @Test void earlierStartWithARealForeignPredecessorNeverGetsNativeOverride() throws Exception {
    var p=ordinaryNegative(); var to=p.findByUniqueId(940003); var fromLocal=p.findByUniqueId(940001);
    var external=ordinaryNegative(); external.setUniqueId(990901L);
    var from=external.findByUniqueId(940001); from.setProjectId(990901L);
    assertNotSame(p,from.getOwningProject()); assertSame(external,from.getOwningProject());
    var ds=DependencyService.getInstance();
    var previous=(Dependency)to.getPredecessorList().iterator().next();
    ds.remove(previous,p,false);
    ds.newDependency(from,to,Kind.SS,-3600000L,p);
    var foreign=(Dependency)to.getPredecessorList().iterator().next();
    assertSame(from,foreign.getPredecessor()); assertNotSame(fromLocal,foreign.getPredecessor());
    assertTrue(foreign.isCrossProject()); p.recalculate();
    assertNull(MpoNativeOrigin.eligible(p,new byte[0]),"a real foreign predecessor never proves the native origin");
  }

  @Test void externalProxyAndExplicitEarlierConstraintRetainHistoricalReadPolicy() throws Exception {
    for (boolean external : new boolean[]{true,false}) {
      var p=ordinaryNegative(); var before=p.findByUniqueId(940003); var from=p.findByUniqueId(940001);
      long earlier=before.getStart(); assertTrue(earlier<T);
      if(external){from.setProjectId(990901L); from.setExternal(true); assertTrue(from.isExternal());}
      else before.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.MSO,earlier);
      p.recalculate(); var file=dir.resolve(external?"proxy.mpo":"constraint.mpo"); write(p,file);
      try(var zip=new java.util.zip.ZipFile(file.toFile())) {assertNull(zip.getEntry(MpoNativeOrigin.ENTRY));}
      // #2454: a link from another document cannot move its successor before this project's start.
      long expected=external?T:earlier;
      var restored=open(file); assertNull(restored.getNativeScheduleInput()); assertEquals(expected,restored.getStart());
      assertEquals(expected,restored.findByUniqueId(940003).getStart());
      if(!external) assertEquals(com.microproject.schedule.ConstraintType.MSO,restored.findByUniqueId(940003).getConstraintType());
    }
  }
  @Test void firstNegativeLeadCannotReplaceAnotherEditorsNewDeclaredStart() throws Exception {
    var file=dir.resolve("old.mpo"); write(create(3600000L),file);
    var local=open(file); var remote=open(file);
    remote.setStartDate(T+86400000L); write(remote,file);
    assertEquals(T+86400000L,open(file).getNativeScheduleInput());
    var original=Files.readAllBytes(file);var modified=Files.getLastModifiedTime(file);
    local.setStartDate(T+2*86400000L);
    var edge=(Dependency)local.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(edge,-3600000L,Kind.SS,local); local.recalculate(); local.setDirty(true);
    assertNotNull(MpoNativeOrigin.eligible(local,MpoSidecarJson.serializeProjectXml(local)));
    assertThrows(MpoConflictRecoveryException.class,()->write(local,file));
    assertArrayEquals(original,Files.readAllBytes(file)); assertEquals(modified,Files.getLastModifiedTime(file));
    assertTrue(local.isDirty());assertEquals(T+86400000L,open(file).getStart());
  }

  private static void stripOrigin(Path file, Path legacy) throws Exception {
    try (var zip=new java.util.zip.ZipFile(file.toFile()); var zout=new java.util.zip.ZipOutputStream(Files.newOutputStream(legacy))) {
      for (var en=zip.entries();en.hasMoreElements();) {
        var entry=en.nextElement();String key=entry.getName();if (key.equals(MpoNativeOrigin.ENTRY)) continue;
        if (key.equals(MpoFileImporter.MIMETYPE_ENTRY)) { MpoFileImporter.writeMimetypeEntry(zout); continue; }
        byte[] data; try (var in=zip.getInputStream(entry)) {data=in.readAllBytes();}
        if (key.equals(MpoFileImporter.MANIFEST_ENTRY)) data=new String(data,java.nio.charset.StandardCharsets.UTF_8)
          .replaceAll("<entry\\s+path=\"microproject/schedule-origin[.]json\"\\s+sha256=\"[a-f0-9]{64}\"\\s*/>","").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MpoFileImporter.writeEntry(zout,key,data);
      }
    }
  }

  private static Project initialized(long lag, long duration) throws Exception {
    var undo=new DataFactoryUndoController();
    var p=Project.createProject(ResourcePool.createRourcePool("Direct",undo),undo);
    p.initialize(false,false);p.setStartDate(T);
    Task a=p.createScriptedTask();Task b=p.createScriptedTask();
    a.setUniqueId(940001);b.setUniqueId(940003);a.setName("A");b.setName("B");
    a.setDuration(duration);b.setDuration(duration);
    DependencyService.getInstance().newDependency(a,b,Kind.SS,lag,p);
    p.recalculate();
    return p;
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(ints={1,3,4,5,8,9})
  void directNewNativeProjectHasAnInputForShortAndLongWork(int hours) throws Exception {
    for (long duration : new long[]{3600000L,8*3600000L}) {
      var p=initialized(-hours*3600000L,duration);
      var a=p.findByUniqueId(940001);var b=p.findByUniqueId(940003);
      var file=dir.resolve("direct-"+hours+"-"+duration+".mpo");
      assertEquals(T,p.getStart()); assertTrue(b.getStart()<T); assertEquals(a.getEnd(),p.getEnd());
      long sa=a.getStart(),sb=b.getStart(),ea=a.getEnd(),eb=b.getEnd();
      for(int n=0;n<2;n++){
        write(p,file);p=open(file);
        for(int phase=0;phase<2;phase++){
          if(phase==1)p.recalculate();
          a=p.findByUniqueId(940001);b=p.findByUniqueId(940003);
          assertEquals(T,p.getStart());assertEquals(T,p.getStartConstraint());assertEquals(ea,p.getEnd());
          assertEquals(sa,a.getStart());assertEquals(sb,b.getStart());assertEquals(ea,a.getEnd());assertEquals(eb,b.getEnd());
          assertEquals(ea,a.getLateFinish());assertEquals(0L,a.getTotalSlack());assertTrue(a.isCritical());
          assertEquals(-hours*3600000L,((Dependency)b.getPredecessorList().iterator().next()).getLag());
        }
      }
    }
  }

  @Test void externalXmlIsNeverAnAuthoredNativeInput() throws Exception {
    var p=ordinaryNegative(); Path file=dir.resolve("native.mpo");write(p,file);
    try(var zip=new java.util.zip.ZipFile(file.toFile());
        var in=zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY))){
      var external=new com.microproject.exchange.mpx.MspImporter().importProject(in,"xml",(a,b)->{});
      assertNull(external.getNativeScheduleInput());
      assertEquals(p.findByUniqueId(940003).getStart(),external.getStart());
    }
  }

  @Test void unmarkedPositiveFirstLeadMustNotInventProvenance() throws Exception {
    Path input=dir.resolve("initial.mpo"),unmarked=dir.resolve("legacy.mpo");
    write(create(3600000L),input); stripOrigin(input,unmarked);
    byte[] original=Files.readAllBytes(unmarked);var stamp=Files.getLastModifiedTime(unmarked);
    var p=open(unmarked);assertNull(p.getNativeScheduleInput());
    var d=(Dependency)p.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(d,-3600000L,Kind.SS,p);p.recalculate();
    var saved=dir.resolve("unmarked-save-as.mpo");write(p,saved);
    assertNull(open(saved).getNativeScheduleInput());
    assertArrayEquals(original,Files.readAllBytes(unmarked));assertEquals(stamp,Files.getLastModifiedTime(unmarked));
    p.setStartDate(T);p.recalculate();write(p,saved);
    assertRecovery(saved,p);
  }

  /** Releases before #3348 indented content.xml, so what is above 1 MiB on disk can be written below it. */
  @Test void aLargerIndentedFileCanBeSavedOverAfterMovingTheStart() throws Exception {
    Path marked=dir.resolve("marked.mpo"),compact=dir.resolve("compact.mpo"),file=dir.resolve("indented.mpo");
    write(create(3600000L),marked); stripOrigin(marked,compact);
    String xml=new String(MpoArchives.entries(compact).get("content.xml"),java.nio.charset.StandardCharsets.UTF_8);
    MpoArchives.rewrite(compact,file,"content.xml",xml.replace("<Tasks>"," ".repeat(1024*1024)+"<Tasks>")
      .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var p=open(file); p.setStartDate(T+86400000L); p.recalculate();
    write(p,file);
    assertEquals(T+86400000L,open(file).getNativeScheduleInput());
  }

  @Test void theDeclaredStartIsReadWhateverTheOrderAndSizeOfTheXml() {
    String head="<Project xmlns=\"a\"><Name>n</Name><Calendars><StartDate>2020-01-01T08:00:00</StartDate></Calendars>";
    String start="<StartDate>2026-12-14T08:00:00</StartDate>",finish="<FinishDate>2026-12-15T17:00:00</FinishDate>";
    long end=Instant.parse("2026-12-15T17:00:00Z").toEpochMilli();
    assertEquals("1:"+T,boundary(head+start+finish+"<ScheduleFromStart>1</ScheduleFromStart></Project>"));
    assertEquals("0:"+end,boundary(head+start+"<ScheduleFromStart>0</ScheduleFromStart>"+" ".repeat(2*1024*1024)+finish+"</Project>"));
    assertNull(boundary(head+finish+"<ScheduleFromStart>1</ScheduleFromStart></Project>"));
    assertNull(boundary(head+start+finish+"</Project>"));
    assertNull(boundary(head+"<ScheduleFromStart>1</ScheduleFromStart><StartDate xmlns=\"b\">2026-12-14T08:00:00</StartDate></Project>"));
    assertNull(boundary("<!DOCTYPE Project [<!ENTITY e \"1\">]><Project>"+start+"<ScheduleFromStart>&e;</ScheduleFromStart></Project>"));
    assertNull(boundary("<Project>"));
  }
  private static String boundary(String xml) {
    return MpoNativeOrigin.rawBoundary(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

	@Test void constrainedProjectRejectsStaleStart() throws Exception {
		checkUnmarkedSave(false, true);
	}

	@Test void largeProjectRejectsStaleStart() throws Exception {
		checkUnmarkedSave(true, true);
	}

	@Test void reenteringSameUnmarkedStartStillMergesIndependentEdits() throws Exception {
		checkUnmarkedSave(false, false);
	}

	private void checkUnmarkedSave(boolean large, boolean move) throws Exception {
		Path file = dir.resolve("unmarked.mpo");
		var seed = create(3600000L);
		if (large) seed.findByUniqueId(940003).setNotes("x".repeat(1024 * 1024));
		else seed.findByUniqueId(940003).setScheduleConstraint(
			com.microproject.schedule.ConstraintType.Kind.SNET, T + 2 * 86400000L);
		seed.recalculate();
		write(seed, file);
		var local = open(file);
		var remote = open(file);
		assertNull(local.getNativeScheduleInput());
		long start = move ? T + 86400000L : T;
		remote.setStartDate(start);
		remote.recalculate();
		remote.findByUniqueId(940003).setName("Remote");
		write(remote, file);
		try (var zip = new java.util.zip.ZipFile(file.toFile())) {
			assertNull(zip.getEntry(MpoNativeOrigin.ENTRY));
			if (large) assertTrue(zip.getEntry("content.xml").getSize() > 1024 * 1024);
		}
		local.findByUniqueId(940001).setName("Local");
		if (move) {
			byte[] before = Files.readAllBytes(file);
			var conflict = assertThrows(MpoConflictRecoveryException.class, () -> write(local, file));
			assertArrayEquals(before, Files.readAllBytes(file));
			assertEquals("Local", open(conflict.recoveryCopy()).findByUniqueId(940001).getName());
		} else {
			write(local, file);
			assertEquals("Local", open(file).findByUniqueId(940001).getName());
		}
		var saved = open(file);
		assertEquals(start, saved.getStart());
		assertEquals("Remote", saved.findByUniqueId(940003).getName());
	}

  @Test void firstNegativeLeadCannotReplaceAnotherEditorsNewUnmarkedStart() throws Exception {
    var file=dir.resolve("old.mpo");var marked=dir.resolve("marked.mpo");write(create(3600000L),marked);stripOrigin(marked,file);
    var local=open(file); var remote=open(file);
    remote.setStartDate(T+86400000L); write(remote,file);
    var old=dir.resolve("unmarked.mpo");stripOrigin(file,old);Files.move(old,file,StandardCopyOption.REPLACE_EXISTING);
    assertNull(open(file).getNativeScheduleInput());
    var original=Files.readAllBytes(file);var modified=Files.getLastModifiedTime(file);
    local.setStartDate(T+2*86400000L);
    var edge=(Dependency)local.findByUniqueId(940003).getPredecessorList().iterator().next();
    DependencyService.getInstance().setFields(edge,-3600000L,Kind.SS,local);local.recalculate();local.setDirty(true);
    var refused=assertThrows(MpoConflictRecoveryException.class,()->write(local,file));
    assertRecovery(refused.recoveryCopy(),local);
    assertArrayEquals(original,Files.readAllBytes(file));assertEquals(modified,Files.getLastModifiedTime(file));
    assertTrue(local.isDirty());assertEquals(T+86400000L,open(file).getStart());
  }

  @Test void reEnteringAnUnknownDateAfterWritingMustNotMarkTheNewInputSaved() throws Exception {
    var origin=dir.resolve("authored.mpo");var old=dir.resolve("old.mpo");
    write(initialized(3600000L,8*3600000L),origin);stripOrigin(origin,old);
    var p=open(old);assertNull(p.getNativeScheduleInput());p.setDirty(true);
    var target=dir.resolve("snapshot.mpo");var w=new MpoFileImporter();w.setProject(p);
    w.setFileName(target.toString());w.exportFile();
    p.setStartDate(T);assertEquals(T,p.getNativeScheduleInput());
    assertFalse(w.markSavedAfterConfirmation(p));assertTrue(p.isDirty());
    assertNull(open(target).getNativeScheduleInput());
  }

  @Test void anAliasCanMoveOnlyTheVerifiedOriginEvenWithMatchingProjectNotes() throws Exception {
    Path left = Files.createDirectory(dir.resolve("left"));
    Path right = Files.createDirectory(dir.resolve("right"));
    Path alias = dir.resolve("selected");
    try { Files.createSymbolicLink(alias, left); }
    catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
      org.junit.jupiter.api.Assumptions.abort("Directory symlinks unavailable: " + unavailable);
    }
    Path first = left.resolve("plan.mpo"), peer = right.resolve("plan.mpo");
    Path selected = alias.resolve("plan.mpo");
    Project seed = initialized(-3600000L, 8 * 3600000L);
    seed.setNotes("Initial");
    write(seed, first);
    Project local = open(first);
    local.setNotes("Local project note");
    local.setStartDate(T + 86400000L);
    local.recalculate();
    write(local, selected);
    assertRecovery(first, local);
    assertEquals(local.getNotes(), open(first).getNotes());

    Files.copy(first, peer);
    Files.delete(alias);
    Files.createSymbolicLink(alias, right);
    byte[] original = Files.readAllBytes(peer);
    var modified = Files.getLastModifiedTime(peer);
    local.setStartDate(T + 2 * 86400000L);
    local.recalculate();
    local.setDirty(true);
    var refused = assertThrows(MpoConflictRecoveryException.class, () -> write(local, selected));
    assertArrayEquals(original, Files.readAllBytes(peer));
    assertEquals(modified, Files.getLastModifiedTime(peer));
    assertTrue(local.isDirty());
    assertRecovery(refused.recoveryCopy(), local);
    assertEquals(local.getNotes(), open(refused.recoveryCopy()).getNotes());
  }

  private static Project sundayWork(long input, long lag, long duration) throws Exception {
    var p = initialized(lag, duration);
    var cal = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
    cal.setUniqueId(-9_200_010L);
    cal.setName("Sunday shift");
    cal.setWeekDay(java.util.Calendar.SUNDAY - 1, cal.getDerivedWeekDay(java.util.Calendar.MONDAY - 1).clone());
    cal.invalidate();
    p.setWorkCalendar(cal);
    p.setStartDate(input);
    return p;
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"2026-03-08", "2026-11-01", "2026-03-15"})
  void aShiftedStartCannotBePairedWithAnUnshiftedFinish(String sunday) throws Exception {
    long input = Instant.parse(sunday + "T08:00:00Z").toEpochMilli();
    var p = sundayWork(input, 0L, 1_800_000L);
    p.recalculate();
    assertEquals(input, p.getStart());
    assertEquals(input + 1_800_000L, p.getEnd());
    var file = dir.resolve("sunday.mpo");
    write(p, file);
    try (var zip = new java.util.zip.ZipFile(file.toFile());
         var in = zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY))) {
      var root = MspdiProjectBoundary.parseSecureDocument(in.readAllBytes()).getDocumentElement();
      var ns = root.getNamespaceURI();
      long start = MspdiProjectBoundary.parseWallTime(MspdiProjectBoundary.childText(root, "StartDate", ns));
      long finish = MspdiProjectBoundary.parseWallTime(MspdiProjectBoundary.childText(root, "FinishDate", ns));
      assertEquals(1_800_000L, finish - start);
      if (start != input) assertNull(zip.getEntry(MpoNativeOrigin.ENTRY));
    }
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({"2026-03-06, 0", "2026-10-30, 1800000"})
  void passiveStartSurvivesRecoveryBeforeFirstLead(String friday, long lag) throws Exception {
    long input = Instant.parse(friday + "T08:00:00Z").toEpochMilli();
    var p = sundayWork(input, lag, 28_800_000L);
    var independent = p.createScriptedTask();
    independent.setName("Sunday finish");
    independent.setUniqueId(940005);
    independent.setDuration(30_600_000L);
    p.recalculate();
    assertEquals(input + 48 * 3_600_000L + 1_800_000L, p.getEnd());
    var target = dir.resolve("passive.mpo");
    write(p, target);
    Files.createDirectory(dir.resolve("passive.mpo.lock"));
    p.setDirty(true);
    var refusal = assertThrows(MpoConflictRecoveryException.class, () -> write(p, target));
    var recovered = open(refusal.recoveryCopy());
    var edge = (Dependency) recovered.findByUniqueId(940003).getPredecessorList().iterator().next();
    assertEquals(lag, edge.getLag());
    // No explicit start edit: only the recorded declaration can authorize this first lead.
    DependencyService.getInstance().setFields(edge, -3_600_000L, Kind.SS, recovered);
    recovered.recalculate();
    var next = dir.resolve("first-lead.mpo");
    write(recovered, next);
    var again = open(next);
    assertEquals(input, again.getStart());
    again.recalculate();
    assertEquals(input, again.getStart());
    assertEquals(input, again.findByUniqueId(940001).getStart());
    assertEquals(input - 16 * 3_600_000L, again.findByUniqueId(940003).getStart());
  }
}
