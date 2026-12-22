package com.simplerender.asset.node;

/** The groups of the add-node menu, in Blender's order. */
public enum NodeCategory {
    INPUT("Input"),
    OUTPUT("Output"),
    SHADER("Shader"),
    TEXTURE("Texture"),
    COLOR("Color"),
    VECTOR("Vector"),
    CONVERTER("Converter");

    private final String label;

    NodeCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
