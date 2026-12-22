package com.simplerender.ui.panel;

import com.simplerender.ui.edit.Document;
import com.simplerender.ui.widget.StatusBar;
import java.util.concurrent.Executor;
import javafx.scene.Node;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/** The properties area with its tabs: Object, World and Render. */
public final class PropertiesPanel {
    private final TabPane tabs = new TabPane();
    private final ObjectProperties objectTab;
    private final WorldProperties worldTab;
    private final RenderProperties renderTab;

    /** @param openNodes shows the node editor, for the material's "Use Nodes" */
    public PropertiesPanel(Document document, Executor executor, StatusBar status, Runnable openNodes) {
        objectTab = new ObjectProperties(document, executor, status, openNodes);
        worldTab = new WorldProperties(document, executor, status);
        renderTab = new RenderProperties(document);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(tab("Object", objectTab.node()), tab("World", worldTab.node()),
                tab("Render", renderTab.node()));
        document.addListener(this::refresh);
        refresh();
    }

    public Node node() {
        return tabs;
    }

    private void refresh() {
        objectTab.refresh();
        worldTab.refresh();
        renderTab.refresh();
    }

    private static Tab tab(String title, Node content) {
        return new Tab(title, content);
    }
}
