package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;

/** One value of one node, an input or a setting: where a widget reads it from and writes it to. */
record Slot(NodeHost host, long node, boolean input, String name) {
    /** The value now; {@code null} if the node is gone. */
    NodeValue get() {
        ShaderNode current = host.node(node);
        return current == null ? null : input ? current.input(name) : current.setting(name);
    }

    void set(NodeValue value) {
        ShaderNode current = host.node(node);
        if (current != null) {
            host.edit(input ? current.withInput(name, value) : current.withSetting(name, value));
        }
    }

    void done(String undoName) {
        host.commit(undoName);
    }
}
