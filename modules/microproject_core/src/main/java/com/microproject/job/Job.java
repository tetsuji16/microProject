/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.job;

import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;



import com.microproject.util.ErrorLogger;
import com.microproject.util.Alert;


import com.microproject.util.UiDispatch;

/**
 *
 */
public class Job extends Thread {

	protected float progress,progressStart;
	protected float weight=0.0f;
	protected boolean canceled=false;
	protected long jobId;
	protected long t;
	protected JobProgressMonitor progressMonitor=null;
	protected Thread monitorChecker=null;
	protected Consumer<Object> cancelMonitorClosure=null;
	protected JobQueue jobQueue;
	protected String title;
	protected boolean showProgess, sync;
	protected List<InternalRunnable> runnables=new ArrayList<>();
	private final List<Runnable> completionRunnables = new ArrayList<>();
	private boolean completionRunnablesExecuted;
	protected InternalRunnable exceptionHandlerRunnable;
	protected Mutex mutex;
	protected Mutex globalMutex,groupMutex;
	protected InternalRunnable previousRunnable=null;
	protected boolean queued=true;
	protected boolean customCriticalSection;
	protected Object monitorComponent;
	private volatile Exception failureException;
	private volatile String queueAdmissionKey;
	private volatile boolean keptOnQueueCancel;

	public Job(JobQueue jobQueue, String name,String title,boolean showProgress) {
		this(jobQueue,name,title,showProgress,null);
	}
	public Job(JobQueue jobQueue, String name,String title,boolean showProgress,Object monitorComponent) {
		super(jobQueue, name);
		this.jobQueue=jobQueue;
		this.title=title;
		this.showProgess=showProgress;
		this.sync=false;
		jobId=System.currentTimeMillis();
		mutex=new Mutex("JobRunMutex");
		globalMutex=new Mutex("GlobalMutex");
		groupMutex=new Mutex("GroupMutex");
		progress=0.0f;
		this.monitorComponent=monitorComponent;
	}

    public void log(String s){
    }
	// Written by the scheduling thread, the EDT and worker threads without other locking (#1891).
	private final Map<String, Long> times = new ConcurrentHashMap<>();
    public void logBegin(String s){
    	log(s+"...");
		times.put(s,Long.valueOf(System.currentTimeMillis()));
    }
    public void logEnd(String s){
		Long t = times.remove(s);
    	if (t==null) log(s+"...end");
    	else log(s+"...end, "+(System.currentTimeMillis()-t.longValue())+" ms");
    }


	public long getId(){
		return hashCode(); //return super.getId() for jdk1.5
	}


	public JobQueue getJobQueue() {
		return jobQueue;
	}

	/**
	 * Sets the queue coalescing key, which may differ from the user-visible job
	 * name. An unset key preserves the historical name-based behavior.
	 */
	public void setQueueAdmissionKey(String queueAdmissionKey) {
		this.queueAdmissionKey = queueAdmissionKey == null || queueAdmissionKey.isBlank()
				? null : queueAdmissionKey;
	}

	public String getQueueAdmissionKey() {
		String key = queueAdmissionKey;
		return key == null ? getName() : key;
	}

	/**
	 * Marks work that writes user data, such as a save or an export. {@link JobQueue#cancel()}
	 * then leaves it to run when it is admitted but still waiting for the critical section,
	 * as it did before admitted waiters were cancelled.
	 */
	public void setKeptOnQueueCancel(boolean keptOnQueueCancel) {
		this.keptOnQueueCancel = keptOnQueueCancel;
	}

	public boolean isKeptOnQueueCancel() {
		return keptOnQueueCancel;
	}


	public boolean isQueued() {
		return queued;
	}


	public boolean isCustomCriticalSection() {
		return customCriticalSection;
	}


	public void setCustomCriticalSection(boolean customCriticalSection) {
		this.customCriticalSection = customCriticalSection;
	}


	/**
	 * Marks the job as a free (non-queued) job, which {@link JobQueue#tryBeginCriticalSection}
	 * lets another job take the critical section from. No production code calls this with
	 * {@code false}, so that path is unreachable today (#1891); kept for the free-job design
	 * that {@link JobQueue#executeCriticalSectionClosure} serves.
	 */
	public void setQueued(boolean queued) {
		this.queued = queued;
	}

	public void setCancelMonitorClosure(Consumer<Object> cancelMonitorClosure){
		this.cancelMonitorClosure=cancelMonitorClosure;
	}

	public synchronized float getProgress() {
		return progress;
	}
	public synchronized void setProgress(float runnableProgress,JobRunnable runnable) {
		setProgress(runnableProgress,null,runnable);
	}

	private JobRunnable lastFinishedRunnable=null;
	public synchronized void setProgress(float runnableProgress, final String note,JobRunnable runnable) {
		log("setProgress("+runnableProgress+","+note+","+runnable.getName()+"): progress="+progress+", weight="+runnable.getWeight()+"/"+weight+", lastFinishedRunnable="+((lastFinishedRunnable==null)?null:lastFinishedRunnable.getName())+", progressStart="+progressStart);
		if (canceled||runnable==lastFinishedRunnable) return;
		float relativeProgress=runnableProgress*runnable.getWeight()/getWeight();
		if (progressStart+relativeProgress>progress){
			progress = progressStart+relativeProgress;
			if (showProgess&&progressMonitor!=null){
				UiDispatch.invokeLater(() -> {
					progressMonitor.setProgress(Math.round(getProgress()*JobQueue.MAX_PROGRESS));
					progressMonitor.setNote(note);
				});
			}
			if (runnableProgress==1.0f&&runnable!=lastFinishedRunnable){
				lastFinishedRunnable=runnable;
				progressStart+=relativeProgress;
			}
		}
		log("\tsetProgress: progress="+progress+", lastFinishedRunnable="+((lastFinishedRunnable==null)?null:lastFinishedRunnable.getName())+", progressStart="+progressStart);
	}



	public JobProgressMonitor getProgressMonitor() {
		return progressMonitor;
	}
	public synchronized void cancel(){
		canceled=true;
		if (showProgess&&progressMonitor!=null){
			UiDispatch.invokeLater(() -> progressMonitor.close());
		}
	}
	public synchronized boolean isCanceled(){
		if (progressMonitor!=null&&progressMonitor.isCanceled()) canceled=true;
		return canceled;
	}

	protected void end(){
	}

	ListIterator<InternalRunnable> runnableIterator;
	InternalRunnable freeRunnable=null;
	InternalRunnable lastRunnable=null;
	public void execute(){
		boolean asyncExecuting=false;
		boolean criticalSectionAcquired=false;
		try{
			jobQueue.addExecutingJob(this);
			//detection
			runnableIterator=runnables.listIterator();
			boolean beginSync=false;
			boolean endSync=false;
			boolean async=false;
			InternalRunnable r;
			while (runnableIterator.hasNext()){
				r=runnableIterator.next();
				if (r.isExceptionHandler()) continue;
				if (r.isSync()){
					beginSync=true;
					lastRunnable=r;
				}
				else{
					runnableIterator.previous();
					break;
				}
			}
			while (runnableIterator.hasNext()){
				r=runnableIterator.next();
				if (r.isExceptionHandler()) continue;
				if (!r.isSync()){
					async=true;
					freeRunnable=r;
					if (!r.isSwing()) lastRunnable=r;
				}else{
					runnableIterator.previous();
					freeRunnable=null;
					break;
				}
			}
			if (runnableIterator.hasNext()){
				r=runnableIterator.next();
				if (!r.isExceptionHandler()){
					lastRunnable=r;
					endSync=true;
				}
			}

		if (lastRunnable!=null&&!Job.this.isCustomCriticalSection()) {
			criticalSectionAcquired = jobQueue.tryBeginCriticalSection(Job.this);
			if (!criticalSectionAcquired) {
				log("Job canceled before critical section acquisition");
				return;
			}
		}
			globalMutex.lock();
			logBegin("global");

			//run
			runnableIterator=runnables.listIterator();
			//valid sequence: sync...sync thread...thread sync...sync
			if (isCanceled()){
				log("Job canceled");
				return;
			}
			if (beginSync){
				if (async) groupMutex.lock(); //not needed
				run(true);
				if (async) groupMutex.waitUntilUnlocked(); //not needed
			}
			if (async){
				if (isCanceled()){
					log("Job canceled");
					return;
				}
				if (endSync) groupMutex.lock();
				asyncExecuting=true;
				start();
				if (endSync){
					groupMutex.waitUntilUnlocked();
					if (isCanceled()){
						log("Job canceled");
						return;
					}
					run(true);
				}
			}
		}finally{
			logEnd("global");
			globalMutex.unlock();
			if (!asyncExecuting) jobQueue.removeExecutingJob(this); //because it's done in run(false);
			if (!asyncExecuting && criticalSectionAcquired)
				jobQueue.endCriticalSection(this);
			if (!asyncExecuting)
				runCompletionRunnables();
		}
	}


	public void run(boolean sync){
		boolean exceptionHandlerExecuted = false;
		try{
			final JobQueue jobQueue=getJobQueue();
			if (showProgess){
				progressMonitor=jobQueue.getProgressMonitor(title,monitorComponent);
				if (progressMonitor!=null&&cancelMonitorClosure!=null&&monitorChecker==null){
					monitorChecker=Thread.ofPlatform().name(getName()+"_cancelMonitor").unstarted(() -> {
						if (Thread.currentThread().isInterrupted() || isCanceled()) // if thread is not alive, do nothing
							return;

						while(true){
							if (progressMonitor.isCanceled()){
								cancelMonitorClosure.accept(null);
								break;
							}else if (progressMonitor.isClosed()) break;
							try {
								Thread.sleep(100);
							} catch (InterruptedException e) {
								Thread.currentThread().interrupt();
								return;
							}
						}
					});
					monitorChecker.start();
				}
			}

			while (runnableIterator.hasNext()){
				if (isInterrupted() || (isCanceled()
						&& (previousRunnable == null || previousRunnable.getException() == null))){
					log("Job canceled");
					return;
				}
				InternalRunnable runnable=runnableIterator.next();
				// Preserve a child job's failure before dispatching a Swing exception
				// handler, which may run after previousRunnable advances to that handler.
				if (previousRunnable != null && previousRunnable.getException() != null)
					failureException = previousRunnable.getException();
				if (previousRunnable!=null&&previousRunnable.getException()!=null){//an exception occured
					if (!runnable.isExceptionHandler()) continue;
				}else{
					if (runnable.isExceptionHandler()) continue;
				}
				if (runnable.isSync()!=sync){
					runnableIterator.previous();
					break;
				}

				boolean lock=!sync&&runnable!=freeRunnable;

				log(runnable.runnable.getName()+": lock="+lock);


				Mutex runMutex;
				if (lock){
					runMutex=mutex;
					runMutex.lock();
				}
				else{
					runMutex=null;
					groupMutex.unlock();
				}
				runnable.setPrevious(previousRunnable);

				runThread(runnable,runMutex); //will unlock mutex
				previousRunnable=runnable;
				if (runMutex!=null){
					if (lock) runMutex.waitUntilUnlocked();
				}
				if (isInterrupted() || (isCanceled() && runnable.getException() == null)){
					log("Job canceled");
					return;
				}
				if (runnable.getException()!=null){
					log(runnable.runnable.getName()+": Aborting job, exception="+runnable.getException().getMessage());
				}
				if (runnable.isExceptionHandler()) {
					exceptionHandlerExecuted = true;
					break;
				}
			}
		}finally{
			boolean terminal = exceptionHandlerExecuted || isInterrupted() || isCanceled() || !runnableIterator.hasNext();
			groupMutex.unlock();
			jobQueue.removeExecutingJob(this);
			if (terminal && !isCustomCriticalSection())
				jobQueue.endCriticalSection(this);
			if (terminal)
				runCompletionRunnables();
		}
	}
	public void run(){
		run(false);
	}
	private void runThread(final InternalRunnable runnable,final Mutex runMutex){
		if (runnable.isCreateThread()){
			Thread t=new Thread(() -> runSwing(runnable,runMutex));
			t.setDaemon(isDaemon());
			t.start();
		}else{
	    	runSwing(runnable,runMutex);
		}
	}
	private void runSwing(final InternalRunnable runnable,final Mutex runMutex){
		Runnable body = () -> {
			try{
				if (isInterrupted() || (isCanceled() && !runnable.isExceptionHandler())) // if thread is not alive, do nothing
					return;
				logBegin("running "+runnable.runnable.getName());
				runnable.run();
				if (runnable.getException()!=null) cancel();
			}finally{
				logEnd("running "+runnable.runnable.getName());
				if (runMutex!=null) runMutex.unlock();
				if (!isCustomCriticalSection()&&(runnable==lastRunnable||runnable.getException()!=null)) jobQueue.endCriticalSection(Job.this);
			}
		};
		if (runnable.isSwing()) UiDispatch.invokeLater(body);
		else body.run();
	}

	public void warm(final String message,boolean wait){
		dispatchAlert(() -> {
			Alert.warn(message);
			return null;
		}, wait, null);
	}
	public void error(final String message,boolean wait){
		dispatchAlert(() -> {
			Alert.error(message);
			return null;
		}, wait, null);
	}
	private static class ResultHolder<T> {
		T result;
	}

	static <T> T dispatchAlert(Supplier<T> alert, boolean wait, T defaultResult) {
		Mutex alertMutex = new Mutex();
		ResultHolder<T> result = new ResultHolder<>();
		if (wait) alertMutex.lock();
		UiDispatch.invokeLater(() -> {
			result.result = alert.get();
			alertMutex.unlock();
		});
		if (wait) alertMutex.waitUntilUnlocked();
		return wait ? result.result : defaultResult;
	}

	public int confirm(final String message,boolean wait){
		return dispatchAlert(() -> Alert.confirm(message), wait, 0);
	}

	public boolean okCancel(final String message,boolean wait){
		return dispatchAlert(() -> Alert.okCancel(message), wait, false);
	}

	public String renameProject(final String name,final Set<String> projectNames,boolean wait,final boolean saveAs){
		return dispatchAlert(() -> Alert.renameProject(name,projectNames,saveAs), wait, null);
	}


	protected Object getResult(){
		return (previousRunnable==null)?null:previousRunnable.getResult();
	}

	/** Returns the last runnable's result after a completion listener is invoked. */
	public Object getCompletionResult() {
		return getResult();
	}
	/**
	 * Returns the exception that caused execution to enter an exception handler.
	 * This is available while an exception handler is running, so callers can
	 * record operation-specific context without losing the original cause.
	 */
	public Exception getFailureException() {
		return failureException;
	}

	public Object waitResult() throws Exception{
		globalMutex.waitUntilUnlocked();
		if (previousRunnable==null) return null;
		if (previousRunnable.getException()!=null) throw previousRunnable.getException();
		return previousRunnable.getResult();
	}



	public void logDuration(String title){
		long t1=System.currentTimeMillis();
		log(title+": "+(t1-t)+"ms");
		t=t1;
	}

	public void addRunnable(JobRunnable runnable, boolean sync, boolean createThread, boolean swing, boolean exceptionHandler){
		runnables.add(new InternalRunnable(runnable,sync,createThread,swing,exceptionHandler));
		runnable.setJob(this);
		weight+=runnable.getWeight();
	}

	public void addRunnable(JobRunnable runnable, boolean sync){
		runnables.add(new InternalRunnable(runnable,sync,false,false,false));
		runnable.setJob(this);
		weight+=runnable.getWeight();
	}
	public void addSwingRunnable(JobRunnable runnable, boolean sync){
		runnables.add(new InternalRunnable(runnable,sync,false,true,false));
		runnable.setJob(this);
		weight+=runnable.getWeight();
	}
	public void addRunnable(JobRunnable runnable){
		addRunnable(runnable,false,false,false,false);
	}
	public void addSwingRunnable(JobRunnable runnable){
		addRunnable(runnable,false,false,true,false);
	}
	public void addSync(){
		addRunnable(new JobRunnable("Sync: "+getName()){
			public Object run() throws Exception {
				return getResult();
			}
		},true,false,false,false);
	}

	public void addExceptionRunnable(JobRunnable runnable){
		runnables.add(new InternalRunnable(runnable,false,false,true,true));
		runnable.setJob(this);
		weight+=runnable.getWeight();
	}

	/** Registers work that runs exactly once after success, failure, or cancellation. */
	public void addCompletionRunnable(Runnable runnable) {
		boolean runNow;
		synchronized (this) {
			runNow = completionRunnablesExecuted;
			if (!runNow)
				completionRunnables.add(runnable);
		}
		if (runNow)
			runnable.run();
	}

	private void runCompletionRunnables() {
		List<Runnable> callbacks;
		synchronized (this) {
			if (completionRunnablesExecuted)
				return;
			completionRunnablesExecuted = true;
			callbacks = new ArrayList<>(completionRunnables);
			completionRunnables.clear();
		}
		// Each callback runs on its own: an Error in one must not skip the later ones,
		// which release claims and admission tickets (#1891). The first Error is
		// rethrown once every callback has run.
		Error firstError = null;
		for (Runnable callback : callbacks) {
			try {
				callback.run();
			} catch (RuntimeException e) {
				ErrorLogger.log("Job completion callback failed: " + getName(), e);
			} catch (Error e) {
				ErrorLogger.log("Job completion callback failed: " + getName() + "\n" + ErrorLogger.getStackTrace(e));
				if (firstError == null)
					firstError = e;
				else
					firstError.addSuppressed(e);
			}
		}
		if (firstError != null)
			throw firstError;
	}

	public void addJob(Job job){
		for (InternalRunnable runnable : job.runnables) {
			runnable.getRunnable().setJob(this);
			runnables.add(runnable);
			weight+=runnable.getRunnable().getWeight();
		}
		// The child is not executed separately. Its terminal actions (including
		// output-path lease release) must follow the actual executing job.
		addCompletionRunnable(job::runCompletionRunnables);
	}

	private class InternalRunnable implements Runnable{
		protected boolean sync=false;
		protected boolean createThread=false;
		protected boolean swing=false;
		protected boolean exceptionHandler=false;
		protected JobRunnable runnable;
		protected Object result=null;
		protected Exception exception=null;
		protected InternalRunnable previous=null;


		public InternalRunnable(JobRunnable runnable, boolean sync, boolean createThread,  boolean swing, boolean exceptionHandler) {
			super();
			this.sync=sync;
			this.createThread = createThread;
			this.swing = swing;
			this.exceptionHandler=exceptionHandler;
			this.runnable = runnable;
		}

		public boolean isCreateThread() {
			return createThread;
		}

		public void setCreateThread(boolean createThread) {
			this.createThread = createThread;
		}

		public boolean isSwing() {
			return swing;
		}

		public void setSwing(boolean swing) {
			this.swing = swing;
		}

		public boolean isExceptionHandler() {
			return exceptionHandler;
		}

		public void setExceptionHandler(boolean exceptionHandler) {
			this.exceptionHandler = exceptionHandler;
		}

		public JobRunnable getRunnable() {
			return runnable;
		}

		public void setRunnable(JobRunnable runnable) {
			this.runnable = runnable;
		}



		public boolean isSync() {
			return sync;
		}

		public void setSync(boolean sync) {
			this.sync = sync;
		}

		public void run(){
			try {
				result=runnable.run();
			} catch (Exception e) {
				exception=e;
				failureException=e;
				if (!(e instanceof JobCanceledException)){
					ErrorLogger.log("Job Exception: " + getName(),e);
				}
			}
		}

		public Exception getException() {
			return exception;
		}

		public Object getResult() {
			return result;
		}


		public Object getPreviousResult(){
			return (previousRunnable==null)?null:previousRunnable.getResult();
		}
		public Exception getPreviousException(){
			return (previousRunnable==null)?null:previousRunnable.getException();
		}

		public InternalRunnable getPrevious() {
			return previous;
		}

		public void setPrevious(InternalRunnable previous) {
			this.previous = previous;
			if (previous!=null){
				runnable.setPreviousResult(previous.getResult());
				runnable.setPreviousException(previous.getException());
			}
		}





	}
	public float getWeight() {
		return weight;
	}

	public void setWeight(float weight) {
		this.weight = weight;
	}



}
