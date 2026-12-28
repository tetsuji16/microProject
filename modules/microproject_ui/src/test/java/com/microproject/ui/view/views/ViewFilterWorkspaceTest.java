/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.Project;
import com.microproject.node.transform.TransformParameterDialogServices;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.SafeObjectInput;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

class ViewFilterWorkspaceTest {
    @AfterEach void resetPrompt() { TransformParameterDialogServices.setProvider(null); }

    @Test void resourceWorkspaceRecreationKeepsTheFilterAndSelectedResource() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var owner = new Owner()) {
                ResourceView first = owner.open();
                transform(first).setUserFilterId("Filter.ResourcesWork");
                assertEquals(List.of("Work A"), names(first));
                first.getSpreadSheet().changeSelection(0, 1, false, false);
                assertSelected(first, owner.work);
                owner.undo.clear(); owner.pool.setGroupDirty(false);
                WorkspaceSetting state = roundTrip(first.createWorkspace(SavableToWorkspace.VIEW));
                owner.closeView(first);
                var previous = java.util.Locale.getDefault();
                var previousFormat = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT);
                var previousDisplay = java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY);
                var nextLocale = "ja".equals(previous.getLanguage()) ? java.util.Locale.US : java.util.Locale.JAPAN;
                try {
                    java.util.Locale.setDefault(nextLocale);
                    com.microproject.i18n.Messages.reset();
                    new com.microproject.preference.GlobalPreferences().applyFormatPreferences();
                    ResourceView replacement = owner.open();
                    replacement.restoreWorkspace(state, SavableToWorkspace.VIEW);
                    assertEquals(nextLocale, java.util.Locale.getDefault());
                    assertEquals("Filter.ResourcesWork", transform(replacement).getUserFilterId());
                    assertEquals(List.of("Work A"), names(replacement));
                    assertSelected(replacement, owner.work);
                    assertEquals(List.of(owner.work, owner.material), owner.pool.getResourceList());
                    assertFalse(owner.pool.isGroupDirty()); assertFalse(owner.undo.canUndo()); assertFalse(owner.undo.canRedo());
                } finally {
                    java.util.Locale.setDefault(previous);
                    java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, previousFormat);
                    java.util.Locale.setDefault(java.util.Locale.Category.DISPLAY, previousDisplay);
                    com.microproject.i18n.Messages.reset();
                    new com.microproject.preference.GlobalPreferences().applyFormatPreferences();
                }
            }
        });
    }

    @Test void independentDocumentAndInvalidFilterStatesAreNotAdopted() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var a = new Owner(); var b = new Owner()) {
                assertNotEquals(a.project.getUniqueId(), b.project.getUniqueId());
                ResourceView first = a.open(), other = b.open();
                transform(first).setUserFilterId("Filter.ResourcesWork");
                transform(other).setUserFilterId("Filter.ResourcesMaterial");
                var cache = (ViewNodeModelCache)first.getCache();
                var foreign = (ViewNodeModelCache)other.getCache();
                String[] saved = cache.captureUserFilterState();
                assertNotNull(saved);
                assertFalse(foreign.restoreUserFilterState(saved));
                assertEquals(List.of("Material B"), names(other));
                String[] invalid = saved.clone(); invalid[2] = "Filter.NotConfigured";
                assertFalse(cache.restoreUserFilterState(invalid));
                invalid[2] = "Filter.IncompleteTasks";
                assertFalse(cache.restoreUserFilterState(invalid));
                invalid = saved.clone(); invalid[1] = "Network";
                assertFalse(cache.restoreUserFilterState(invalid));
                assertEquals(List.of("Work A"), names(first));
                assertFalse(cache.restoreUserFilterState(null));
                assertEquals(List.of("Work A"), names(first));
            }
        });
    }

    @Test void dateRangeRestoresItsOwnValuesWithoutPromptOrModelChange() {
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            prompts.incrementAndGet();
            for (var p : transform.getParameters()) {
                p.setValue("TransformParameter.StartDate".equals(p.getId()) ? 10L : 20L);
                transform.setParameter(p);
            }
        });
        ViewTransformer first = new ViewTransformer(), second = new ViewTransformer();
        first.setFilters("Filter.None,Filter.DateRange"); second.setFilters("Filter.None,Filter.DateRange");
        first.setUserFilterId("Filter.DateRange");
        assertNotNull(first.getUserFilter());
        String[] saved = first.captureUserFilterState();
        assertTrue(second.restoreUserFilterState(saved));
        assertEquals(1, prompts.get());
        assertEquals("Filter.DateRange", second.getUserFilterId());
        assertEquals(10L, second.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(20L, second.getUserFilter().getParameter("TransformParameter.FinishDate"));
        assertNotSame(first.getUserFilter(), second.getUserFilter());
        String[] invalid = saved.clone(); invalid[2] = "not-a-date";
        assertFalse(second.restoreUserFilterState(invalid));
        assertEquals(10L, second.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(1, prompts.get());
        first.setUserFilterId("Filter.None");
        assertTrue(second.restoreUserFilterState(first.captureUserFilterState()));
        assertTrue(second.isNoneFilter());
    }

    @Test void pendingParameterPromptCapturesOnlyPreviouslyCommittedValues() {
        ViewTransformer view = new ViewTransformer();
        view.setFilters("Filter.None,Filter.DateRange");
        AtomicInteger prompts = new AtomicInteger();
        String[][] prior = new String[1][];
        TransformParameterDialogServices.setProvider(() -> transform -> {
            int call = prompts.incrementAndGet();
            if (call == 2) {
                assertArrayEquals(prior[0], view.captureUserFilterState());
                assertEquals(2, prompts.get(), "snapshot must not prompt recursively");
            }
            for (var p : transform.getParameters()) {
                p.setValue(("TransformParameter.StartDate".equals(p.getId()) ? 10L : 20L) * call);
                transform.setParameter(p);
            }
        });
        view.setUserFilterId("Filter.DateRange"); view.getUserFilter();
        prior[0] = view.captureUserFilterState();
        view.setUserFilterId("Filter.DateRange"); view.getUserFilter();
        assertEquals(2, prompts.get());
        assertArrayEquals(new String[] {"Filter.DateRange", "TransformParameter.StartDate", "20", "TransformParameter.FinishDate", "40"},
            view.captureUserFilterState());
    }

    private static ViewTransformer transform(ResourceView view) { return ((ViewNodeModelCache)view.getCache()).getViewTransformer(); }
    private static List<String> names(ResourceView view) {
        List<String> names = new ArrayList<>();
        for (var node : view.getCache().getVisibleNodes().getProjectionIndex().nodes())
            if (node.getNode().getImpl() instanceof Resource r) names.add(r.getName());
        return names;
    }
    private static void assertSelected(ResourceView view, Resource expected) {
        var selected = view.getSpreadSheet().getSelectedNodes();
        assertEquals(1, selected.size()); assertSame(expected, selected.getFirst().getImpl());
    }
    private static WorkspaceSetting roundTrip(WorkspaceSetting state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream stream = new ObjectOutputStream(bytes)) { stream.writeObject(state); }
            try (var stream = SafeObjectInput.create(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (WorkspaceSetting) stream.readObject();
            }
        } catch (Exception failure) { throw new AssertionError(failure); }
    }
    private static final class Owner implements AutoCloseable {
        final DataFactoryUndoController undo = new DataFactoryUndoController();
        final ResourcePool pool = ResourcePool.createRourcePool("filter-owner", undo);
        final Project project = Project.createProject(pool, undo);
        final ResourceImpl work, material;
        final List<ResourceView> views = new ArrayList<>();
        final List<ReferenceNodeModelCache> references = new ArrayList<>();
        Owner() {
            pool.setLocal(true); project.initialize(false, false); pool.addProject(project);
            work = (ResourceImpl)pool.createScriptedResource(); work.setName("Work A"); work.setResourceType(ResourceType.WORK);
            material = (ResourceImpl)pool.createScriptedResource(); material.setName("Material B"); material.setResourceType(ResourceType.MATERIAL);
        }
        ResourceView open() {
            var ref = NodeModelCacheFactory.createResourceNodeModelCache(pool, pool.getResourceOutline());
            var view = new ResourceView(ref, pool.getResourceOutline(), pool, false, false);
            references.add(ref); views.add(view); return view;
        }
        void closeView(ResourceView view) {
            int index = views.indexOf(view); view.cleanUp(); references.remove(index).close(); views.remove(index);
        }
        @Override public void close() { while (!views.isEmpty()) closeView(views.getFirst()); }
    }
}
