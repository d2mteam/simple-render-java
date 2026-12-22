package com.simplerender.asset.node;

/** A link from an output of one node to an input of another, by node id and socket name. */
public record NodeLink(long fromNode, String fromSocket, long toNode, String toSocket) {
}
