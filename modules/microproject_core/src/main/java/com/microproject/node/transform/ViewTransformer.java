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
package com.microproject.node.transform;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.EventListener;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;

import com.microproject.node.transform.filtering.BaseFilter;
import com.microproject.node.transform.filtering.NodeFilter;
import com.microproject.node.transform.filtering.ResourceInTeamFilter;
import com.microproject.node.transform.grouping.NodeGrouper;
import com.microproject.node.transform.sorting.NodeSorter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.node.transform.transformer.NodeTransformer;
import com.microproject.util.ListenerRegistry;

/**
 *
 */
public class ViewTransformer{
	public static final String FILTER_NONE_ID="Filter.None";
	public static final String SORTER_NONE_ID="Sorter.None";
	public static final String GROUPER_NONE_ID="Grouper.None";


    protected List<String> filters=null;
    protected List<String> sorters=null;
    protected List<String> groupers=null;

    protected NodeFilter hiddenFilter;
    protected NodeFilter userFilter;
    protected NodeSorter hiddenSorter;
    protected NodeTransformer transformer;
    protected NodeSorter userSorter;
    protected NodeGrouper hiddenGrouper;
    protected NodeGrouper userGrouper;

    protected String hiddenFilterId;
    protected String userFilterId=FILTER_NONE_ID;
    protected String hiddenSorterId;
    protected String userSorterId=SORTER_NONE_ID;
    protected String hiddenGrouperId;
    protected String userGrouperId=GROUPER_NONE_ID;
    protected String transformerId;
    private TaskSortSpec taskSortSpec = TaskSortSpec.outlineDefault();

    protected boolean hiddenFilterIdDirty=false;
    protected boolean userFilterIdDirty=false;
    protected boolean hiddenSorterIdDirty=false;
    protected boolean userSorterIdDirty=false;
    protected boolean hiddenGrouperIdDirty=false;
    protected boolean userGrouperIdDirty=false;
    protected boolean transformerIdDirty=false;




    /** Copies configured capabilities and mandatory transforms, not another view's interactive selections. */
    ViewTransformer freshViewInstance() {
        ViewTransformer result = new ViewTransformer();
        result.filters = filters == null ? null : List.copyOf(filters);
        result.sorters = sorters == null ? null : List.copyOf(sorters);
        result.groupers = groupers == null ? null : List.copyOf(groupers);
        result.hiddenFilterId = hiddenFilterId;
        result.hiddenFilterIdDirty = hiddenFilterId != null;
        result.hiddenSorterId = hiddenSorterId;
        result.hiddenSorterIdDirty = hiddenSorterId != null;
        result.hiddenGrouperId = hiddenGrouperId;
        result.hiddenGrouperIdDirty = hiddenGrouperId != null;
        result.transformerId = transformerId;
        result.transformerIdDirty = transformerId != null;
        return result;
    }

    public List<String> getFilterList() {
        return filters;
    }
    public void setFilters(String slist) {
        filters=tokenize(slist);
    }
    public List<String> getSorterList() {
        return sorters;
    }
    public void setSorters(String slist) {
        sorters=tokenize(slist);
    }
    public List<String> getGrouperList() {
        return groupers;
    }
    public void setGroupers(String slist) {
        groupers=tokenize(slist);
    }

    private static List<String> tokenize(String value) {
        StringTokenizer tokenizer = new StringTokenizer(value, ";, \t");
        List<String> tokens = new ArrayList<>(tokenizer.countTokens());
        while (tokenizer.hasMoreTokens()) tokens.add(tokenizer.nextToken());
        return tokens;
    }


    private Consumer<Object> redefinition = this::fireTransformerChanged;

    public void setFilterId(TransformId id) {
        if (id.isHidden()){
        	hiddenFilterId=id.getId();
        	hiddenFilterIdDirty=true;
        }
        else{
            if (!resolvingUserFilter || !java.util.Objects.equals(userFilterId, id.getId())) {
                userFilterId=id.getId();
                userFilterIdDirty=true;
                userFilterRequestOwner = new Object();
            }
        }
    }
    public void setSorterId(TransformId id) {
        if (id.isHidden()){
        	hiddenSorterId=id.getId();
        	hiddenSorterIdDirty=true;
        }
        else{
			setUserSorter(id.getId(), true);
        }
    }
    public void setGrouperId(TransformId id) {
        if (id.isHidden()){
        	hiddenGrouperId=id.getId();
        	hiddenGrouperIdDirty=true;
        }
        else{
        	userGrouperId=id.getId();
        	userGrouperIdDirty=true;
        }
    }
    public void setTransformerId(TransformId id) {
        transformerId=id.getId();
        transformerIdDirty=true;
    }

	public String getHiddenFilterId() {
		return hiddenFilterId;
	}
	public void setHiddenFilterId(String hiddenFilterId) {
		this.hiddenFilterId = hiddenFilterId;
		hiddenFilterIdDirty=true;
		fireTransformerChanged(this);
	}
	public String getHiddenGrouperId() {
		return hiddenGrouperId;
	}
	public void setHiddenGrouperId(String hiddenGrouperId) {
		this.hiddenGrouperId = hiddenGrouperId;
		hiddenGrouperIdDirty=true;
		fireTransformerChanged(this);
	}
	public String getHiddenSorterId() {
		return hiddenSorterId;
	}
	public void setHiddenSorterId(String hiddenSorterId) {
		this.hiddenSorterId = hiddenSorterId;
		hiddenSorterIdDirty=true;
		fireTransformerChanged(this);
	}
	public String getUserFilterId() {
		return resolvingUserFilter ? committedUserFilterId : userFilterId;
	}
	public void setUserFilterId(String userFilterId) {
        // Re-selecting an already pending choice while its modal owns the EDT
        // is not a new request. A later explicit selection after it closes is.
        if (resolvingUserFilter && java.util.Objects.equals(this.userFilterId, userFilterId)) return;
		this.userFilterId = userFilterId;
		userFilterIdDirty=true;
        userFilterRequestOwner = new Object();
		fireTransformerChanged(this);
	}
	public String getUserGrouperId() {
		return userGrouperId;
	}
	public void setUserGrouperId(String userGrouperId) {
		this.userGrouperId = userGrouperId;
		userGrouperIdDirty=true;
		fireTransformerChanged(this);
	}
	public String getUserSorterId() {
		return taskSortSpec.keys().isEmpty() ? userSorterId : taskSortSpec.keys().get(0).fieldId();
	}
	public void setUserSorterId(String userSorterId) {
		setUserSorter(userSorterId, isUserSorterAscending());
	}
	public void setUserSorter(String userSorterId, boolean userSorterAscending) {
		if (userSorterId == null || SORTER_NONE_ID.equals(userSorterId)) {
			setTaskSortSpec(new TaskSortSpec(List.of(), taskSortSpec.keepOutline()));
			return;
		}
		setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key(userSorterId, userSorterAscending)),
				taskSortSpec.keepOutline()));
	}
	private void setCanonicalTaskSortSpec(TaskSortSpec spec) {
		this.taskSortSpec = spec;
		this.userSorterId = spec.keys().isEmpty() ? SORTER_NONE_ID : spec.keys().get(0).fieldId();
		this.userSorterIdDirty = true;
		this.userSorter = null;
	}
	public boolean isUserSorterAscending() {
		return taskSortSpec.keys().isEmpty() || taskSortSpec.keys().get(0).ascending();
	}
	public TaskSortSpec getTaskSortSpec() {
		return taskSortSpec;
	}
	public void setTaskSortSpec(TaskSortSpec taskSortSpec) {
		setCanonicalTaskSortSpec(taskSortSpec == null ? TaskSortSpec.outlineDefault() : taskSortSpec);
		fireTransformerChanged(this);
	}
	public boolean isKeepOutline() {
		return taskSortSpec.keepOutline();
	}
	public void setUserSorterAscending(boolean userSorterAscending) {
		if (!taskSortSpec.keys().isEmpty()) {
			TaskSortSpec.Key first = taskSortSpec.keys().get(0);
			if (first.ascending() != userSorterAscending) {
				List<TaskSortSpec.Key> keys = new ArrayList<>(taskSortSpec.keys());
				keys.set(0, new TaskSortSpec.Key(first.fieldId(), userSorterAscending));
				setTaskSortSpec(new TaskSortSpec(keys, taskSortSpec.keepOutline()));
			}
		}
	}
	public String getTransformerId() {
		return transformerId;
	}
	public void setTransformerId(String transformerId) {
		this.transformerId = transformerId;
		transformerIdDirty=true;
		fireTransformerChanged(this);
	}

	public void update(){
		fireTransformerChanged(this);
	}



    /** What this view selected so far; a filter keeps its parameters when the view returns to it. */
    private final Map<String, CommonTransform> ownTransforms = new HashMap<>();

    private CommonTransform getTransform(String listName,String id){
    	TransformList list=TransformList.getInstance(listName);
    	if (list==null) return null;
		CommonTransform transform=ownTransforms.computeIfAbsent(listName + '/' + id, ignored -> {
			CommonTransform created = list.newTransform(id);
			if (created != null) created.askForParameters();
			return created;
		});
    	return transform;
    }

    public NodeFilter getHiddenFilter() {
        if (hiddenFilterIdDirty){
        	hiddenFilter=(NodeFilter)getTransform("hidden_filters",hiddenFilterId);
        	hiddenFilter.setRedefinitionCallBack(redefinition);
        	hiddenFilterIdDirty=false;
        }
        return hiddenFilter;
    }
    public void setHiddenFilter(NodeFilter hiddenFilter) {
        this.hiddenFilter = hiddenFilter;
        if (hiddenFilter != null) {
            hiddenFilter.setRedefinitionCallBack(redefinition);
        }
        fireTransformerChanged(this);
    }

    /** The values chosen in the menu of a column header. They narrow the rows that the filters of the view keep. */
    private NodeFilter columnFilter;

    public NodeFilter getColumnFilter() {
        return columnFilter;
    }
    public void setColumnFilter(NodeFilter columnFilter) {
        this.columnFilter = columnFilter;
        fireTransformerChanged(this);
    }
    public NodeGrouper getHiddenGrouper() {
        if (hiddenGrouperIdDirty){
        	hiddenGrouper=(NodeGrouper)getTransform("hidden_groupers",hiddenGrouperId);
        	hiddenGrouper.setRedefinitionCallBack(redefinition);
        	hiddenGrouperIdDirty=false;
        }
       return hiddenGrouper;
    }
    public void setHiddenGrouper(NodeGrouper hiddenGrouper) {
        this.hiddenGrouper = hiddenGrouper;
    }
    public NodeSorter getHiddenSorter() {
        if (hiddenSorterIdDirty){
        	hiddenSorter=(NodeSorter)getTransform("hidden_sorters",hiddenSorterId);
        	hiddenSorter.setRedefinitionCallBack(redefinition);
        	hiddenSorterIdDirty=false;
        }
       return hiddenSorter;
    }
    public void setHiddenSorter(NodeSorter hiddenSorter) {
        this.hiddenSorter = hiddenSorter;
    }
    private boolean resolvingUserFilter;
    private String committedUserFilterId = FILTER_NONE_ID;
    private Object userFilterRequestOwner = new Object();

    /** Resolves a user filter without changing the committed instance or cache during a modal callback. */
    private NodeFilter resolveUserFilter(String id) {
        TransformList list = TransformList.getInstance("user_filters");
        if (list == null) return null;
        NodeFilter previous = java.util.Objects.equals(committedUserFilterId, id)
            ? userFilter : (NodeFilter) ownTransforms.get("user_filters/" + id);
        if (previous != null && previous.getParameters() == null) return previous;
        NodeFilter draft = (NodeFilter) list.newTransform(id);
        if (draft == null || draft.getParameters() == null) return draft;
        if (previous != null) {
            for (TransformParameter parameter : draft.getParameters()) {
                Object value = previous.getParameter(parameter.getId());
                if (value != null) {
                    parameter.setValue(value);
                    draft.setParameter(parameter);
                }
            }
        }
        // The provider binds into this private draft; it may run a nested EDT loop.
        // A print projection can adopt the old instance during that loop, so neither
        // the committed filter nor the per-view cache may be mutated here.
        draft.askForParameters();
        // Cancel does not bind any new values. Keep the old instance in that case
        // (or if the answer made no change).
        return previous != null && java.util.Objects.equals(previous.getParametersMap(), draft.getParametersMap())
            ? previous : draft;
    }

    public NodeFilter getUserFilter() {
        // Asking for parameters opens a modal dialog and runs a nested EDT loop. A
        // repaint/projection in that loop must read the last committed filter, not
        // ask again or publish a filter whose parameters are only partly answered.
        if (resolvingUserFilter) return userFilter;
        resolvingUserFilter = true;
        try {
            while (userFilterIdDirty) {
                String requestedId = userFilterId;
                Object requestOwner = userFilterRequestOwner;
                userFilterIdDirty = false;
                try {
                    NodeFilter selected = resolveUserFilter(requestedId);
                    // A new choice, including a committed projection adopted by showLike,
                    // must not be replaced by the old dialog when it finally returns.
                    if (userFilterRequestOwner == requestOwner) {
                        committedUserFilterId = requestedId;
                        userFilter = selected;
                        if (selected != null) ownTransforms.put("user_filters/" + requestedId, selected);
                    }
                } catch (RuntimeException | Error failure) {
                    if (userFilterRequestOwner == requestOwner) userFilterIdDirty = true;
                    throw failure;
                }
            }
            return userFilter;
        } finally {
            resolvingUserFilter = false;
        }
    }
    /** A view-only workspace value. No runtime filter, callback or unfinished modal input is retained. */
    public String[] captureUserFilterState() {
        String id = getUserFilterId();
        if (id == null || FILTER_NONE_ID.equals(id)) return new String[] { FILTER_NONE_ID };
        if (filters == null || !filters.contains(id)) return null;
        TransformList list = TransformList.getInstance("user_filters");
        CommonTransformFactory factory = list == null ? null : list.getFactory(id);
        if (factory == null) return null;
        if (factory.getParameters() == null) return new String[] { id };
        if (!id.equals(committedUserFilterId) || userFilter == null || userFilter.getParameters() == null) return null;
        List<String> state = new ArrayList<>();
        state.add(id);
        for (TransformParameter parameter : userFilter.getParameters()) {
            Object value = userFilter.getParameter(parameter.getId());
            if (!(value instanceof Long number)) return null;
            state.add(parameter.getId());
            state.add(number.toString());
        }
        return state.toArray(String[]::new);
    }

    /** Recreates a configured filter from validated values, without a parameter dialog. */
    public boolean restoreUserFilterState(String[] state) {
        if (state == null || state.length == 0 || state.length % 2 == 0 || state[0] == null) return false;
        String id = state[0];
        if (filters == null || !filters.contains(id)) return false;
        if (FILTER_NONE_ID.equals(id)) {
            if (state.length != 1) return false;
            userFilterId = committedUserFilterId = id;
            userFilter = null;
            userFilterRequestOwner = new Object();
            userFilterIdDirty = false;
            fireTransformerChanged(this);
            return true;
        }
        TransformList list = TransformList.getInstance("user_filters");
        if (list == null || !(list.newTransform(id) instanceof NodeFilter restored)) return false;
        List<TransformParameter> parameters = restored.getParameters();
        if (state.length != 1 + 2 * (parameters == null ? 0 : parameters.size())) return false;
        if (parameters != null) {
            for (int index = 0; index < parameters.size(); index++) {
                TransformParameter parameter = parameters.get(index);
                if (!parameter.getId().equals(state[2 * index + 1])) return false;
                try {
                    parameter.setValue(Long.valueOf(state[2 * index + 2]));
                } catch (NumberFormatException invalid) {
                    return false;
                }
                restored.setParameter(parameter);
            }
        }
        ownTransforms.put("user_filters/" + id, restored);
        userFilterId = committedUserFilterId = id;
        userFilter = restored;
        userFilterRequestOwner = new Object();
        userFilterIdDirty = false;
        fireTransformerChanged(this);
        return true;
    }

    public void setUserFilter(NodeFilter userFilter) {
        this.userFilter = userFilter;
    }
    public NodeGrouper getUserGrouper() {
       if (userGrouperIdDirty){
       		userGrouper=(NodeGrouper)getTransform("user_groupers",userGrouperId);
       		userGrouperIdDirty=false;
       }
       return userGrouper;
    }
    public void setUserGrouper(NodeGrouper userGrouper) {
        this.userGrouper = userGrouper;
    }
    public NodeSorter getUserSorter() {
        if (userSorterIdDirty){
        	userSorter=(NodeSorter)getTransform("user_sorters",userSorterId);
        	userSorterIdDirty=false;
        }
        return userSorter;
    }
    public void setUserSorter(NodeSorter userSorter) {
        this.userSorter = userSorter;
        userSorterId = SORTER_NONE_ID;
		this.taskSortSpec = TaskSortSpec.outlineDefault();
        userSorterIdDirty = false;
        fireTransformerChanged(this);
    }
    public NodeTransformer getTransformer() {
        if (transformerIdDirty){
            transformer=(NodeTransformer)getTransform("transformers",transformerId);
           transformerIdDirty=false;
        }
        return transformer;
    }
    public void settransformer(NodeTransformer transformer) {
        this.transformer = transformer;
    }

    /** Shows the rows that another view of the same document shows, in the same order and without asking again. */
    public void showLike(ViewTransformer other) {
        columnFilter = other.columnFilter;
        NodeFilter otherFilter = other.getUserFilter();
        // The source might be in the nested event loop of its parameter dialog.
        // Copy only the last committed ID and its matching resolved filter.
        userFilterId = committedUserFilterId = other.committedUserFilterId;
        userFilter = otherFilter;
        if (otherFilter != null) ownTransforms.put("user_filters/" + userFilterId, otherFilter);
        userFilterRequestOwner = new Object();
        userFilterIdDirty = false;
        setCanonicalTaskSortSpec(other.taskSortSpec);
        if (other.userSorter != null) {
            userSorterId = other.userSorterId;
            userSorter = other.userSorter;
            userSorterIdDirty = false;
        }
        userGrouperId = other.userGrouperId;
        userGrouperIdDirty = true;
        hideSummaryTasks = other.hideSummaryTasks;
        if (getHiddenFilter() instanceof ResourceInTeamFilter team && other.getHiddenFilter() instanceof ResourceInTeamFilter shown)
            team.setFilterTeam(shown.isFilterTeam());
        if (getHiddenFilter() instanceof BaseFilter && other.getHiddenFilter() instanceof BaseFilter)
            setAssignmentRows(other.hasAssignmentRows());
        fireTransformerChanged(this);
    }

    /** View-local Summary Tasks switch of the Gantt Chart Format tab; not part of the saved transform. */
    private transient boolean hideSummaryTasks;

    public boolean isHideSummaryTasks() {
    	return hideSummaryTasks;
    }
    public void setHideSummaryTasks(boolean hideSummaryTasks) {
    	if (this.hideSummaryTasks == hideSummaryTasks) return;
    	this.hideSummaryTasks = hideSummaryTasks;
    	fireTransformerChanged(this);
    }

    public boolean isShowSummary(){
    	if (hideSummaryTasks) return false;
    	if (!isShowSummary(getHiddenFilter())) return false;
       	if (!isShowSummary(getUserFilter())) return false;
       	if (!isShowSummary(getHiddenSorter())) return false;
       	if (!isShowSummary(getUserSorter())) return false;
       	if (!isShowSummary(getHiddenGrouper())) return false;
       	if (!isShowSummary(getUserGrouper())) return false;
    	return true;
    }
    private boolean isShowSummary(CommonTransform t){return (t==null)?true:t.isShowSummary();}

    public boolean isPreserveHierarchy(){
    	if (!isPreserveHierarchy(getHiddenFilter())) return false;
       	if (!isPreserveHierarchy(getUserFilter())) return false;
       	if (!isPreserveHierarchy(getHiddenSorter())) return false;
       	if (!isPreserveHierarchy(getUserSorter())) return false;
       	if (!isPreserveHierarchy(getHiddenGrouper())) return false;
       	if (!isPreserveHierarchy(getUserGrouper())) return false;
    	return true;
    }
    private boolean isPreserveHierarchy(CommonTransform t){return (t==null)?true:t.isPreserveHierarchy();}

    public boolean isShowAssignments(){
    	if (!isShowAssignments(getHiddenFilter())) return false;
       	if (!isShowAssignments(getUserFilter())) return false;
       	if (!isShowAssignments(getHiddenSorter())) return false;
       	if (!isShowAssignments(getUserSorter())) return false;
       	if (!isShowAssignments(getHiddenGrouper())) return false;
       	if (!isShowAssignments(getUserGrouper())) return false;
    	return true;
    }
    /** The assignments switch of this view alone, below its tasks in the Gantt chart. */
    public boolean hasAssignmentRows() {
        return getHiddenFilter() != null && isShowAssignments(getHiddenFilter());
    }
    public void setAssignmentRows(boolean shown) {
        if (getHiddenFilter() == null || hasAssignmentRows() == shown) return;
        getHiddenFilter().setShowAssignments(shown);
        fireTransformerChanged(this);
    }
    private boolean isShowAssignments(CommonTransform t){return (t==null)?true:t.isShowAssignments();}

    public boolean isShowEmptyLines(){
    	if (!isNoneSorter()) return false;
    	if (!isNoneGrouper()) return false;
    	if (!isShowEmptyLines(getHiddenFilter())) return false;
       	if (!isShowEmptyLines(getUserFilter())) return false;
    	return true;
    }
    private boolean isShowEmptyLines(CommonTransform t){return (t==null)?true:t.isShowEmptyLines();}

    public boolean isShowEndEmptyLines(){
    	if (!isNoneSorter()) return false;
    	if (!isNoneGrouper()) return false;
    	if (!isShowEndEmptyLines(getHiddenFilter())) return false;
       	if (!isShowEndEmptyLines(getUserFilter())) return false;
    	return true;
    }
    private boolean isShowEndEmptyLines(CommonTransform t){return (t==null)?true:t.isShowEndEmptyLines();}

    public boolean isShowEmptySummaries(){
    	if (!isShowEmptySummaries(getHiddenFilter())) return false;
       	if (!isShowEmptySummaries(getUserFilter())) return false;
    	return true;
    }
    private boolean isShowEmptySummaries(CommonTransform t){return (t==null)?true:t.isShowEmptySummaries();}


    public boolean isTreatAssignmentsAsTasks(){
    	return false;
    }




    public boolean isNoneFilter(){
        String id = getUserFilterId();
        return id == null || FILTER_NONE_ID.equals(id);
    }

    /**
     * View-local Highlight selection of the View &gt; Data group. It reuses the user-filter conditions
     * but only marks the matching rows when they are painted: it never joins the projection, so it
     * does not hide rows, reorder them, fire a transformer change or become part of the saved transform.
     */
    private transient String highlightFilterId = FILTER_NONE_ID;
    private transient NodeFilter highlightFilter;
    private final transient List<Runnable> highlightListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public String getHighlightFilterId() {
        return highlightFilterId;
    }
    /**
     * Selects the condition to highlight; {@code null} or {@link #FILTER_NONE_ID} clears it. Conditions that
     * ask for parameters are not offered for highlighting and are treated as "no highlight".
     */
    public void setHighlightFilterId(String id) {
        String next = id == null ? FILTER_NONE_ID : id;
        NodeFilter resolved = null;
        if (!FILTER_NONE_ID.equals(next)) {
            TransformList list = TransformList.getInstance("user_filters");
            CommonTransformFactory factory = list == null ? null : list.getFactory(next);
            if (factory != null && factory.getParameters() == null && list.getTransform(next) instanceof NodeFilter filter)
                resolved = filter;
            else
                next = FILTER_NONE_ID;
        }
        if (next.equals(highlightFilterId))
            return;
        highlightFilterId = next;
        highlightFilter = resolved;
        for (Runnable listener : highlightListeners)
            listener.run();
    }
    public boolean isNoneHighlight() {
        return highlightFilter == null || FILTER_NONE_ID.equals(highlightFilterId);
    }
    /** Whether the highlight condition matches {@code node}; false when no highlight is selected. */
    public boolean isHighlighted(Object node) {
        NodeFilter filter = highlightFilter;
        if (filter == null || node == null)
            return false;
        NodeTransformer composition = getTransformer();
        return filter.test(composition == null ? node : composition.evaluate(node));
    }
    public void addHighlightListener(Runnable listener) {
        highlightListeners.add(listener);
    }
    public void removeHighlightListener(Runnable listener) {
        highlightListeners.remove(listener);
    }
    public boolean isNoneSorter(){
	return userSorter == null && taskSortSpec.keys().isEmpty();
    }
    public boolean isNoneGrouper(){
    	return userGrouperId==null||GROUPER_NONE_ID.equals(userGrouperId);
    }






	private final ListenerRegistry<ViewTransformerListener> listeners = new ListenerRegistry<>();

	public void addViewTransformerListener(ViewTransformerListener l) {
		listeners.add(l);
	}
	public void removeViewTransformerListener(ViewTransformerListener l) {
		listeners.remove(l);
	}
	public ViewTransformerListener[] getTimeScaleListeners() {
		return listeners.snapshotReverse().toArray(ViewTransformerListener[]::new);
	}
	protected void fireTransformerChanged(Object source) {
		ViewTransformerEvent e = null;
		for (ViewTransformerListener listener : listeners.snapshotReverse()) {
			if (e == null)
				e = new ViewTransformerEvent(source);
			listener.transformerChanged(e);
		}
	}
	public EventListener[] getListeners(Class listenerType) {
		if (listenerType == null)
			throw new NullPointerException("listenerType");
		if (listenerType != ViewTransformerListener.class)
			return (EventListener[]) Array.newInstance(listenerType, 0);
		return listeners.snapshotReverse().toArray(ViewTransformerListener[]::new);
       }














}
