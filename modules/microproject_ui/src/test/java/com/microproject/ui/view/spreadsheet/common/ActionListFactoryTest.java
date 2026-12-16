// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

import com.microproject.node.model.DefaultNodeModel;
import com.microproject.view.configuration.ActionListFactory;
import com.microproject.view.configuration.ActionLists;

class ActionListFactoryTest {
    @Test
    void configuredFormulasKeepEveryIdAndCommandOrder() throws Exception {
        var catalog = ActionLists.getInstance();
        assertEquals(List.of("ActionList.default", "ActionList.resource", "ActionList.project",
                "ActionList.dependency", "ActionList.availability", "ActionList.costRates",
                "ActionList.assignmentEntry"),
                catalog.getFactories().stream().map(ActionListFactory::getId).toList());
        var model = new DefaultNodeModel();
        for (boolean local : List.of(false, true)) {
            for (boolean master : List.of(false, true)) {
                model.setLocal(local);
                model.setMaster(master);
                String editable = local || master ? "Delete,Copy,Cut" : "Copy";
                List<String> expected = List.of(
                        "Indent,Outdent,InsertTask,Delete,Copy,Cut,Paste,Expand,Collapse",
                        "Indent,Outdent,InsertTask,InsertResource,Delete,Copy,Cut,Paste,Expand,Collapse",
                        "Copy", "Delete,Copy,Cut", editable, editable, "Copy");
                int index = 0;
                for (var factory : catalog.getFactories()) {
                    String commands = expected.get(index++);
                    var formula = catalog.getActionList(factory.getId());
                    assertSame(formula, catalog.getActionList(factory.getId()));
                    assertEquals(commands, factory.create().getList(model), factory.getId());
                    assertEquals(commands, formula.getList(model), factory.getId());
                    assertArrayEquals(commands.split(","), CommonSpreadSheetModel.convertActions(formula.getList(model)));
                }
            }
        }
    }

    @Test
    void preservesNullEmptyAndMixedSeparators() {
        assertNull(CommonSpreadSheetModel.convertActions(null));
        assertArrayEquals(new String[0], CommonSpreadSheetModel.convertActions(""));
        assertArrayEquals(new String[]{"A", "B", "C", "D", "E"},
                CommonSpreadSheetModel.convertActions("A,,B;C:D|E"));
    }
}
