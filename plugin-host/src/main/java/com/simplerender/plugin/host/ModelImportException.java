package com.simplerender.plugin.host;

/** A model file could not be imported. The message names the file and the reason, and is fit to show to the user. */
public final class ModelImportException extends RuntimeException {
    public ModelImportException(String message, Throwable cause) {
        super(message, cause);
    }

    public ModelImportException(String message) {
        super(message);
    }
}
