/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.awt.desktop.QuitResponse;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.prefs.Preferences;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.application.ProjectArtifactLifecycleCoordinator;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.*;
import com.microproject.session.SessionFactory;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.*;

class GraphicManagerQuitLifecycleTest {
	@Test
	void quitWaitReturnsWhenRemovalSignalsCompletion() throws Exception {
		Object monitor = new Object();
		AtomicBoolean completed = new AtomicBoolean();
		Thread signal = new Thread(() -> {
			synchronized (monitor) {
				completed.set(true);
				monitor.notifyAll();
			}
		}, "quit-test-signal");
		signal.start();

		assertTrue(QuitCompletionAwaiter.await(monitor, completed::get, 1000L));
		signal.join(1000L);
	}

	@Test
	void quitWaitIsBoundedWhenRemovalNeverSignals() throws Exception {
		long start = System.nanoTime();
		assertFalse(QuitCompletionAwaiter.await(new Object(), () -> false, 25L));
		long elapsedMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		assertTrue(elapsedMillis < 500L, "bounded quit wait exceeded test budget: " + elapsedMillis + "ms");
	}

	@Test
	void quitWaitPreservesInterruption() {
		Thread.currentThread().interrupt();
		try {
			org.junit.jupiter.api.Assertions.assertThrows(InterruptedException.class,
					() -> QuitCompletionAwaiter.await(new Object(), () -> false, 10_000L));
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void asyncQuitWaitDoesNotBlockTheEdt() throws Exception {
		Object monitor = new Object();
		AtomicBoolean completed = new AtomicBoolean();
		AtomicBoolean edtReturned = new AtomicBoolean();
		CountDownLatch callback = new CountDownLatch(1);
		AtomicBoolean result = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> {
			QuitCompletionAwaiter.awaitAsync(monitor, completed::get, 1000L,
					value -> {
						result.set(value);
						callback.countDown();
					});
			edtReturned.set(true);
		});
		assertTrue(edtReturned.get(), "EDT did not return after starting quit wait");
		synchronized (monitor) {
			completed.set(true);
			monitor.notifyAll();
		}
		assertTrue(callback.await(1, java.util.concurrent.TimeUnit.SECONDS));
		assertTrue(result.get());
	}
  static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
  static Field field(Class<?> owner,String name) throws Exception {
    var f=owner.getDeclaredField(name); f.setAccessible(true); return f;
  }
  static Field notification(String name,String field) throws Exception {
    for(String pkg:List.of("com.microproject.model.assignment.","com.microproject.model.task.",
        "com.microproject.model.dependency.","com.microproject.association.","com.microproject.ui.frame.")) {
      try { return field(Class.forName(pkg+name),field); } catch(ClassNotFoundException ignored){}
    }
    throw new ClassNotFoundException(name);
  }
  static void flush() throws Exception { SwingUtilities.invokeAndWait(()->{}); }
  static void latch(CountDownLatch l) {
    try { check(l.await(6,TimeUnit.SECONDS),"latch timeout"); }
    catch(InterruptedException e) { throw new AssertionError(e); }
  }
  static final class ControlledQueue extends JobQueue {
    final AtomicInteger calls=new AtomicInteger();
    final CountDownLatch attempted=new CountDownLatch(1);
    final AtomicReference<Job> captured=new AtomicReference<>();
    final CountDownLatch terminal=new CountDownLatch(1);
    boolean holdAccepted, delegate;
    ControlledQueue(){ super("isolated benign no-writer witness",false); }
    @Override public boolean trySchedule(Job job){
      if(delegate) {
        if("removeAllProjects".equals(job.getQueueAdmissionKey()))
          job.addCompletionRunnable(terminal::countDown);
        return super.trySchedule(job);
      }
      check("removeAllProjects".equals(job.getQueueAdmissionKey()),"unexpected job: "+job.getQueueAdmissionKey());
      calls.incrementAndGet(); captured.compareAndSet(null,job); attempted.countDown();
      return holdAccepted;
    }
    void releaseWithoutAnySave(){
      Job j=captured.get();
      if(j!=null) {j.cancel(); super.trySchedule(j);}
    }
  }
  static class Replies implements QuitResponse {
    final AtomicInteger rejected=new AtomicInteger(), accepted=new AtomicInteger();
    public void performQuit(){accepted.incrementAndGet();}
    public void cancelQuit(){rejected.incrementAndGet();}
  }
  static class Alerts implements AlertPresenter {
    final AtomicInteger prompts=new AtomicInteger();
    volatile Runnable inside=()->{};
    int answer=Alert.CANCEL_OPTION;
    public void warn(Object m,Object p){}
    public void error(Object m,Object p){}
    public int confirmYesNo(Object m){return confirm(m);}
    public int confirm(Object m){prompts.incrementAndGet(); inside.run(); return answer;}
    public boolean okCancel(Object m){return false;}
    public String renameProject(String m,Set<String> n,boolean s){return m;}
    public void warnWithOnceOption(Object m,String a,Object p){}
  }
  private record FixtureHooks(Consumer<Preferences> afterProcessSetup, IntConsumer beforeOwnedCleanup) {
    private static final FixtureHooks NONE = new FixtureHooks(preferences -> { }, index -> { });
  }

  static class Fixture implements AutoCloseable {
    final ProjectFactory factory=ProjectFactory.createInstance();
    final Field global=field(ProjectFactory.class,"projectFactory"), presenter=field(Alert.class,"presenter"),
      dispatcher=field(UiDispatch.class,"dispatcher"), extraction=field(MpoFileImporter.class,"extractionWorkspaceRoot"),
      assignment=notification("AssignmentCalendarNotifications","HANDLER"),
      dependency=notification("DependencyWarningNotifications","circularLinkWarningHandler");
    final Object oldFactory=global.get(null), oldPresenter=presenter.get(null), oldDispatcher=dispatcher.get(null),
      oldExtraction=extraction.get(null), oldAssignment=((AtomicReference<?>)assignment.get(null)).get(),
      oldDependency=dependency.get(null);
    final SessionFactory sessions=SessionFactory.getInstance();
    final Field localSessionField=field(SessionFactory.class,"localSession");
    final com.microproject.session.LocalSession oldLocal=(com.microproject.session.LocalSession)localSessionField.get(sessions);
    final JobQueue oldFactoryQueue=sessions.getJobQueue(), oldLocalQueue=oldLocal==null?null:oldLocal.getJobQueue();
    final boolean client=Environment.isClientSide(), newLook=Environment.isNewLook();
    final GraphicManagerRegistry registry=GraphicManagerRegistry.getInstance();
    final List<GraphicManager> originalManagers=registry.snapshot();
    final GraphicManager oldActive=registry.getActiveManager();
    final Alerts alerts=new Alerts();
    final ControlledQueue queue=new ControlledQueue();
    private Preferences prefs;
    private final FixtureHooks hooks;
    final Path original;
    final byte[] data={1,2,3,4,5};
    final java.nio.file.attribute.FileTime mtime;
    final Project model;
    final GraphicManager[] managers=new GraphicManager[2];
    AutoRecoveryStore ownedStore;
    boolean runNative;
    final AtomicInteger finalizations=new AtomicInteger(), terminations=new AtomicInteger();
    final CountDownLatch terminated=new CountDownLatch(1);
    Fixture(Path root) throws Exception { this(root, true); }

    Fixture(Path root, boolean includeProject) throws Exception {
      this(root, includeProject, FixtureHooks.NONE);
    }

    Fixture(Path root, boolean includeProject, FixtureHooks hooks) throws Exception {
      this.hooks = hooks;
      try {
        Files.createDirectories(root);
        original = Files.write(root.resolve("never-write.mpo"), data);
        mtime = Files.getLastModifiedTime(original);
        prefs = Preferences.userRoot().node("exit-admission-" + UUID.randomUUID());
        prefs.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, false);
        global.set(null, factory);
        UiDispatch.setDispatcher(new SwingUiDispatcher());
        sessions.setJobQueue(queue);
        Environment.setClientSide(true);
        hooks.afterProcessSetup().accept(prefs);

        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("owned quit", undo);
        pool.setLocal(true);
        model = Project.createProject(pool, undo);
        model.setName("Owned Exit Witness");
        model.setLocal(true);
        model.initialize(false, false);
        var task = model.createScriptedTask();
        task.setName("owned");
        model.connectTask(task);
        model.getTaskOutlines().addToAll(task, null);
        model.setFileName(original.toString());
        model.setGroupDirty(true);
        if (includeProject) factory.addProject(model, false, false);
        SwingUtilities.invokeAndWait(() -> {
          for (int i = 0; i < managers.length; i++) managers[i] = openManager(root, i);
          ownedStore = new AutoRecoveryStore(root.resolve("snapshots0"));
        });
        Alert.setPresenter(alerts);
      } catch (Exception | Error failure) {
        try { close(); }
        catch (Exception | Error cleanupFailure) { failure.addSuppressed(cleanupFailure); }
        throw failure;
      }
    }
    private GraphicManager openManager(Path root,int index) {
      var original=registry.snapshot();
      try { return new OwnedManager(root,index); }
      catch(RuntimeException | Error failure){
        // Construction can register before the artifact bridge fails; remove
        // only the half-created instance that belongs to this exact fixture.
        var partial=registry.snapshot().stream().filter(m->!original.contains(m))
          .filter(m->m instanceof OwnedManager owned&&owned.belongsTo(this)).toList();
        if(partial.size()==1)registry.remove(partial.getFirst());
        else check(partial.isEmpty(),"ambiguous fixture registration");
        throw failure;
      }
    }
    private final class OwnedManager extends GraphicManager {
      private final int index;

      OwnedManager(Path root,int index){
        super(new JPanel(),root.resolve("own-workspace"+index),
          new AutoRecoveryStore(root.resolve("snapshots"+index)),prefs);
        this.index = index;
      }
      @Override void cleanUpForWorkspaceRebuild() {
        hooks.beforeOwnedCleanup().accept(index);
        super.cleanUpForWorkspaceRebuild();
      }
      boolean belongsTo(Fixture f){return Fixture.this==f;}
      @Override public JobQueue getJobQueue(){return queue;}
      @Override void finalizeRecoveryForExit(){
        check(runNative,"unexpected recovery I/O");
        check(!SwingUtilities.isEventDispatchThread(),"recovery ran on EDT");
        super.finalizeRecoveryForExit(); finalizations.incrementAndGet();
      }
      @Override void terminateProcess(){
        check(runNative,"never terminate this process");
        terminations.incrementAndGet(); terminated.countDown();
      }
    }
    void verifyQuiescent() throws Exception {
      check(factory.findFromId(model.getUniqueId())==model,"change to exact owned model");
      check(model.needsSaving(),"owned dirty flag changed");
      check(Arrays.equals(data,Files.readAllBytes(original))&&mtime.equals(Files.getLastModifiedTime(original)),"fixture file was changed");
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    public void close() throws Exception {
      AutoCloseable restoreGlobals=()->{
        Environment.setClientSide(client); Environment.setNewLook(newLook); global.set(null,oldFactory);
        Alert.setPresenter((AlertPresenter)oldPresenter); UiDispatch.setDispatcher((UiDispatcher)oldDispatcher);
        MpoFileImporter.setExtractionWorkspaceRoot((Path)oldExtraction);
        ((AtomicReference)assignment.get(null)).set(oldAssignment); dependency.set(null,oldDependency);
        sessions.setJobQueue(oldFactoryQueue);
        if(oldLocal!=null)oldLocal.setJobQueue(oldLocalQueue);
        localSessionField.set(sessions,oldLocal);
        check(registry.snapshot().equals(originalManagers)&&registry.getActiveManager()==oldActive,
            "manager registry not restored");
        check(global.get(null)==oldFactory&&presenter.get(null)==oldPresenter&&dispatcher.get(null)==oldDispatcher&&
            Objects.equals(extraction.get(null),oldExtraction),"global UI state not restored");
        check(((AtomicReference<?>)assignment.get(null)).get()==oldAssignment&&dependency.get(null)==oldDependency&&
            Environment.isClientSide()==client&&Environment.isNewLook()==newLook,"global presentation hooks not restored");
        check(sessions.getJobQueue()==oldFactoryQueue&&localSessionField.get(sessions)==oldLocal&&
            (oldLocal==null||oldLocal.getJobQueue()==oldLocalQueue),"exact session/queues not restored");
      };
      AutoCloseable removePreferences=() -> { if (prefs != null) prefs.removeNode(); };
      try (restoreGlobals; removePreferences) {
        SwingUtilities.invokeAndWait(this::cleanOwnedManagers);
      }
    }

    private void cleanOwnedManagers() {
      Throwable failure = null;
      for (int i = managers.length - 1; i >= 0; i--) {
        GraphicManager owned = managers[i];
        if (owned == null) continue;
        try {
          owned.cleanUpForWorkspaceRebuild();
        } catch (RuntimeException | Error cleanupFailure) {
          // An exact fixture manager may not have released all of its registrations.
          // Do not tear down the registry/workspaces of any prior or sibling manager.
          try { releaseOwnedAfterFailure(owned); }
          catch (Exception | Error releaseFailure) {
            if (releaseFailure != cleanupFailure) cleanupFailure.addSuppressed(releaseFailure);
          }
          if (failure == null) failure = cleanupFailure;
          else if (failure != cleanupFailure) failure.addSuppressed(cleanupFailure);
        }
      }
      if (failure instanceof RuntimeException exception) throw exception;
      if (failure instanceof Error error) throw error;
    }

    private void releaseOwnedAfterFailure(GraphicManager owned) throws Exception {
      AutoCloseable retireRegistryEntry = () -> registry.remove(owned);
      AutoCloseable detachPortfolioListener = () -> factory.getPortfolio().removeObjectListener(owned);
      AutoCloseable stopRecovery = () -> fixtureRecovery(owned).stopForOwner(owned);
      AutoCloseable closeWorkspace = () -> fixtureArtifacts(owned).closeWorkspace();
      try (retireRegistryEntry; detachPortfolioListener; stopRecovery; closeWorkspace) {
        // Run each independent exact-owner cleanup even if another fails.
      }
    }
  }

  private static AutoRecoveryManager fixtureRecovery(GraphicManager owned) throws Exception {
    return (AutoRecoveryManager)field(GraphicManager.class, "autoRecoveryManager").get(owned);
  }

  private static ProjectArtifactLifecycleCoordinator fixtureArtifacts(GraphicManager owned) throws Exception {
    return (ProjectArtifactLifecycleCoordinator)field(GraphicManager.class, "projectArtifactLifecycleCoordinator").get(owned);
  }

  record Outcome(boolean permitted, boolean restored) {}
  static final class Caller {
    final AtomicReference<Outcome> result=new AtomicReference<>();
    final AtomicReference<Throwable> error=new AtomicReference<>();
    final Thread thread;
    Caller(Fixture f){
      thread=Thread.ofPlatform().daemon(true).name("owned-exit-blocking-probe").start(()->{
        try { result.set(new Outcome(f.managers[0].quitApplication(),Thread.currentThread().isInterrupted())); }
        catch(Throwable ex){error.set(ex);}
      });
    }
    void expect(boolean interrupt) {check(error.get()==null&&new Outcome(false,interrupt).equals(result.get()),"expected refusal/isInterrupted="+interrupt+" actual "+result.get()+" / "+error.get());}
  }
  static void before(Path root) throws Exception {
    try(var f=new Fixture(root)){
      var held=new CountDownLatch(1); var release=new CountDownLatch(1);
      SwingUtilities.invokeLater(()->{held.countDown();latch(release);}); latch(held);
      var x=new Caller(f); var t=x.thread;
      try {
        long deadline=System.nanoTime()+Duration.ofSeconds(3).toNanos();
        while(t.isAlive()&&t.getState()!=Thread.State.WAITING&&System.nanoTime()<deadline)Thread.sleep(1);
        check(t.getState()==Thread.State.WAITING,"caller not waiting while EDT held");
        t.interrupt();check(t.join(Duration.ofSeconds(4)),"before-claim caller did not return");x.expect(true);
      } finally {release.countDown();}
      flush(); f.verifyQuiescent();
      System.out.printf("preclaim: later_prompts=%d later_queue=%d%n",f.alerts.prompts.get(),f.queue.calls.get());
      check(f.alerts.prompts.get()==0&&f.queue.calls.get()==0,"quit executed after returning canceled");
    }
  }
  static void refused(Path root) throws Exception {
    try(var f=new Fixture(root)){
      var x=new Caller(f);latch(f.queue.attempted);
      try {
        boolean done=x.thread.join(Duration.ofMillis(1400));
        System.out.printf("queue-refusal: prompt=%d attempted=%d promptly_completed=%b%n",f.alerts.prompts.get(),f.queue.calls.get(),done);
        check(done,"declined queue has no completion callback but caller waits");
        x.expect(false);
      } finally {if(x.thread.isAlive()){x.thread.interrupt();x.thread.join(Duration.ofSeconds(4));}}
      f.verifyQuiescent();
    }
  }
  static void after(Path root) throws Exception {
    try(var f=new Fixture(root)){
      f.queue.holdAccepted=true;
      var x=new Caller(f);latch(f.queue.attempted);x.thread.interrupt();
      boolean stillWaiting;
      try { stillWaiting=!x.thread.join(Duration.ofMillis(1000)); }
      finally{f.queue.releaseWithoutAnySave();}
      check(x.thread.join(Duration.ofSeconds(4)),"pending quit never observed the exact held job terminal failure");
      f.verifyQuiescent(); x.expect(true);
      System.out.printf("postclaim: held_until_terminal=%b%n",stillWaiting);
      check(stillWaiting,"quit returned canceled although its admitted job had not finished");
    }
  }
  static void reentrant(Path root) throws Exception {
    try(var f=new Fixture(root)){
      var first=new Replies();var nested=new Replies();var reentered=new AtomicBoolean();
      f.alerts.inside=()->{if(reentered.compareAndSet(false,true)) f.managers[1].performExit(GraphicManager.QuitMode.MACOS_QUIT_ASYNC,nested);};
      SwingUtilities.invokeAndWait(()->f.managers[0].performExit(GraphicManager.QuitMode.MACOS_QUIT_ASYNC,first));
      flush();f.verifyQuiescent();
      System.out.printf("reentry: prompts=%d admission_calls=%d%n",f.alerts.prompts.get(),f.queue.calls.get());
      check(f.alerts.prompts.get()==1&&f.queue.calls.get()==1,"second manager enters same quit modal and schedules");
      check(first.rejected.get()==1&&nested.rejected.get()==1&&first.accepted.get()+nested.accepted.get()==0,"one abort per distinct response is required");
    }
  }
  static String savedTask(Path path){
    var loaded=new com.microproject.collaboration.ProjectMergeService().loadExternalProjectResult(path.toString());
    check(loaded.isSuccess(),"could not reopen synthetic MPO "+loaded);
    return loaded.getProject().getTaskOutlineIterator().next().getName();
  }
  static void await(java.util.function.BooleanSupplier ready, String why) throws Exception {
    long end=System.nanoTime()+Duration.ofSeconds(8).toNanos();
    while(!ready.getAsBoolean()&&System.nanoTime()<end) Thread.sleep(5);
    check(ready.getAsBoolean(),why);
  }
  static int receipts(AutoRecoveryStore s){
    try{return s.listRecoverable().size();}catch(Exception e){throw new IllegalStateException(e);}
  }
  static void nativeLifecycle(String route,String decision,Path root) throws Exception {
    try(var f=new Fixture(root)){
      f.queue.delegate=true; f.runNative=true;
      var mock=f.alerts;
      mock.answer=switch(decision){case "save"->Alert.YES_OPTION; case "discard"->Alert.NO_OPTION; case "cancel"->Alert.CANCEL_OPTION; default->throw new IllegalArgumentException();};
      Files.delete(f.original); // Replace only the test's own synthetic marker with the initial valid MPO.
      var seed=new MpoFileImporter();seed.setProject(f.model);seed.setFileName(f.original.toString());seed.exportFile();
      check("owned".equals(savedTask(f.original)),"seed file did not contain exact model");
      byte[] start=Files.readAllBytes(f.original);
      var mtime=Files.getLastModifiedTime(f.original);
      var desktop=f.managers[0];
      SwingUtilities.invokeAndWait(()->{
        Environment.setNewLook(true);
        var host=(JPanel)desktop.getContainer();
        desktop.setFrameManager(new com.microproject.ui.frame.workspace.DefaultFrameManager(host,new JPanel(),desktop));
        desktop.addProjectFrame(f.model).activateGanttView();
      });
      var recovery=(AutoRecoveryManager)field(GraphicManager.class,"autoRecoveryManager").get(desktop);
      SwingUtilities.invokeAndWait(()->{
        f.model.getTaskOutlineIterator().next().setName("accepted exact edit");
        f.model.setGroupDirty(true);
        recovery.setEnabled(true);
      });
      await(()->receipts(f.ownedStore)==1,"manager never published genuine owned native recovery");
      var response=new Replies();
      boolean kept=!decision.equals("cancel");
      switch(route) {
        case "window", "menu"->{
          if(route.equals("menu")) SwingUtilities.invokeAndWait(() -> desktop.new ExitAction().actionPerformed(null));
          else SwingUtilities.invokeAndWait(desktop::closeApplication);
          if(kept) latch(f.terminated);
          else latch(f.queue.terminal);
        }
        case "blocking"->check(desktop.quitApplication()==kept,"blocking outcome disagrees");
        case "async"->{
          SwingUtilities.invokeAndWait(()->desktop.performExit(GraphicManager.QuitMode.MACOS_QUIT_ASYNC,response));
          await(()->response.rejected.get()+response.accepted.get()==1,"QuitResponse not delivered");
          check(response.accepted.get()==(kept?1:0)&&response.rejected.get()==(kept?0:1),"wrong single QuitResponse");
        }
        default -> throw new IllegalArgumentException();
      }
      flush();
      check(f.alerts.prompts.get()==1,"not exactly one real save prompt: "+f.alerts.prompts.get());
      check(f.finalizations.get()==(kept?1:0),"wrong recovery finalization count: "+f.finalizations.get());
      check(f.terminations.get()==((route.equals("window")||route.equals("menu"))&&kept?1:0),"unexpected process termination hook");
      check((f.factory.findFromId(f.model.getUniqueId())==f.model)==!kept,"exact model should remain only on cancel");
      check(receipts(f.ownedStore)==(kept?0:1),"subsequent store scan keeps only actual canceled recovery");
      check(savedTask(f.original).equals(decision.equals("save")?"accepted exact edit":"owned"),"native content did not follow save vs discard/cancel");
      if(!decision.equals("save"))check(Arrays.equals(start,Files.readAllBytes(f.original))&&mtime.equals(Files.getLastModifiedTime(f.original)),"discard/cancel altered original");
      System.out.printf("Native %s/%s: physical termination mocked, finalizations=%d recovery=%d reopened=%s%n",route,decision,f.finalizations.get(),receipts(f.ownedStore),savedTask(f.original));
    }
  }
  @Test
  void interruptBeforeEdtClaimCannotPerformLateQuit(@TempDir Path fixture) throws Exception {
    before(fixture);
  }

  @Test
  void refusingQueueAdmissionDoesNotStrandQuit(@TempDir Path fixture) throws Exception {
    refused(fixture);
  }

  @Test
  void interruptAfterClaimWaitsForExactJobTerminal(@TempDir Path fixture) throws Exception {
    after(fixture);
  }

  @Test
  void reentrantQuitAcrossManagersOwnsOnlyOnePromptAndAdmission(@TempDir Path fixture) throws Exception {
    reentrant(fixture);
  }

  private record FixtureContext(Object factory, Object dispatcher, JobQueue factoryQueue,
      Object localSession, JobQueue localQueue, List<GraphicManager> managers, GraphicManager active) {
    static FixtureContext capture() throws Exception {
      var sessions = SessionFactory.getInstance();
      var local = (com.microproject.session.LocalSession)field(SessionFactory.class, "localSession").get(sessions);
      var registry = GraphicManagerRegistry.getInstance();
      return new FixtureContext(field(ProjectFactory.class, "projectFactory").get(null),
          field(UiDispatch.class, "dispatcher").get(null), sessions.getJobQueue(), local,
          local == null ? null : local.getJobQueue(), registry.snapshot(), registry.getActiveManager());
    }

    void assertRestored() throws Exception {
      var actual = capture();
      assertSame(factory, actual.factory());
      assertSame(dispatcher, actual.dispatcher());
      assertSame(factoryQueue, actual.factoryQueue());
      assertSame(localSession, actual.localSession());
      assertSame(localQueue, actual.localQueue());
      assertEquals(managers, actual.managers());
      assertSame(active, actual.active());
    }
  }

  @Test
  void fixtureRollsBackGlobalsIfEarlySetupThrows(@TempDir Path fixture) throws Exception {
    var before = FixtureContext.capture();
    var preferencePath = new AtomicReference<String>();
    var failure = new IllegalStateException("injected after replacing the exact process factory, dispatcher and queue");
    var hooks = new FixtureHooks(prefs -> {
      preferencePath.set(prefs.absolutePath());
      try {
        var during = FixtureContext.capture();
        assertNotSame(before.factory(), during.factory());
        assertNotSame(before.dispatcher(), during.dispatcher());
        assertNotSame(before.factoryQueue(), during.factoryQueue());
        assertEquals(before.managers(), during.managers(), "fail before allocating an editor");
      } catch (Exception unexpected) {
        throw new AssertionError(unexpected);
      }
      throw failure;
    }, index -> fail("no owner should be allocated when early setup fails"));
    assertSame(failure, assertThrows(IllegalStateException.class, () -> new Fixture(fixture, true, hooks)));
    before.assertRestored();
    assertFalse(Preferences.userRoot().nodeExists(preferencePath.get()));
  }

  @Test
  void fixtureCleansSiblingAndRestoresContextIfFirstOwnedCleanupThrows(@TempDir Path fixture) throws Exception {
    var before = FixtureContext.capture();
    var cleaned = new ArrayList<Integer>();
    var failure = new IllegalStateException("injected before the first owned manager cleans up");
    var hooks = new FixtureHooks(prefs -> { }, index -> {
      cleaned.add(index);
      if (index == 1) throw failure;
    });
    var owned = new Fixture(fixture, true, hooks);
    String preferencePath = owned.prefs.absolutePath();
    assertSame(failure, assertThrows(java.lang.reflect.InvocationTargetException.class, owned::close).getCause());
    assertEquals(List.of(1, 0), cleaned);
    for (var manager : owned.managers) {
      assertNull(field(AutoRecoveryManager.class, "owner").get(fixtureRecovery(manager)));
      assertNull(field(ProjectArtifactLifecycleCoordinator.class, "workspace").get(fixtureArtifacts(manager)));
    }
    before.assertRestored();
    assertFalse(Preferences.userRoot().nodeExists(preferencePath));
  }

  @Test
  void emptyWindowStillFinalizesOnce(@TempDir Path fixture) throws Exception {
    try(var f=new Fixture(fixture,false)){
      f.queue.delegate=true;
      f.runNative=true;
      SwingUtilities.invokeAndWait(f.managers[0]::closeApplication);
      latch(f.terminated);
      flush();
      check(f.finalizations.get()==1&&f.terminations.get()==1&&f.alerts.prompts.get()==0,
          "an empty accepted window must finalize and terminate without prompting");
    }
  }

  @ParameterizedTest
  @CsvSource({
    "menu,save","menu,discard","menu,cancel",
    "window,save","window,discard","window,cancel",
    "blocking,save","blocking,discard","blocking,cancel",
    "async,save","async,discard","async,cancel"
  })
  void exactNativeFileAndRecoveryFollowTheDecision(String route,String decision,@TempDir Path fixture) throws Exception {
    nativeLifecycle(route,decision,fixture);
  }
}
