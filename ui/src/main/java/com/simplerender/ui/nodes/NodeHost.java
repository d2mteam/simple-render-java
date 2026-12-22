package com.simplerender.ui.nodes;

import com.simplerender.asset.node.ShaderNode;
import com.simplerender.ui.widget.StatusBar;
import java.util.concurrent.Executor;

/** What a node's view needs from the editor around it: the current node, and a way to change it. */
interface NodeHost {
    /** The node as it is in the graph now, or {@code null} if it is gone. */
    ShaderNode node(long id);

    /** Puts a changed copy of a node into the graph, live. */
    void edit(ShaderNode edited);

    /** Ends one undo step. */
    void commit(String name);

    /** A node was laid out again, so its sockets may have moved. */
    void laidOut();

    Executor executor();

    StatusBar status();
}
