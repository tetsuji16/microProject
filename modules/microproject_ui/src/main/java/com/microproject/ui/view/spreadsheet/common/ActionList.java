// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.view.spreadsheet.common;

import java.util.StringTokenizer;
import java.util.function.Function;

import com.microproject.node.model.NodeModel;

/** A formula is evaluated against the current node model, never at sheet construction. */
record ActionList(Function<Object, String> formula) {
    String[] commands(NodeModel model) {
        return parse(formula.apply(model));
    }

    static String[] parse(String value) {
        if (value == null) return null;
        var tokens = new StringTokenizer(value, ",;:|");
        var commands = new String[tokens.countTokens()];
        for (int i = 0; i < commands.length; i++) {
            commands[i] = tokens.nextToken();
        }
        return commands;
    }
}
