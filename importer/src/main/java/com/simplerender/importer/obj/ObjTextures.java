package com.simplerender.importer.obj;

import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds and loads the images named in MTL files. An image used twice is loaded once, so that it is
 * also uploaded to the GPU once. A missing or broken image is a warning: the material shows
 * without it.
 */
final class ObjTextures {
    private static final Logger logger = LoggerFactory.getLogger(ObjTextures.class);

    private record Key(Path file, TextureColorSpace colorSpace) {
    }

    private final Path objFile;
    private final Map<Key, TextureData> loaded = new HashMap<>();

    ObjTextures(Path objFile) {
        this.objFile = objFile;
    }

    /** The image {@code name}, as written in {@code mtlFile}, or {@code null} if it cannot be used. */
    TextureData load(String name, Path mtlFile, TextureColorSpace colorSpace) {
        Path path = find(name, mtlFile);
        if (path == null) {
            logger.warn("{}: texture '{}' not found", mtlFile.getFileName(), name);
            return null;
        }
        Key key = new Key(path, colorSpace);
        if (!loaded.containsKey(key)) {
            TextureData texture = null;
            try {
                texture = TextureData.load(path, colorSpace);
            } catch (IOException | RuntimeException e) {
                logger.warn("{}: cannot read texture {}: {}", mtlFile.getFileName(), path, e.toString());
            }
            loaded.put(key, texture); // also remembers failures
        }
        return loaded.get(key);
    }

    /**
     * Files are named with Windows or Unix paths. Next to the MTL file is tried first, then next to the OBJ
     * file, and for an absolute path from another machine, the file name alone in both places.
     */
    private Path find(String name, Path mtlFile) {
        String unquoted = name.strip().replaceAll("^\"|\"$", "").replace('\\', '/');
        String fileName = unquoted.substring(unquoted.lastIndexOf('/') + 1);
        for (String candidate : new String[] { unquoted, fileName }) {
            for (Path folder : new Path[] {
                    mtlFile.toAbsolutePath().getParent(), objFile.toAbsolutePath().getParent() }) {
                try {
                    Path path = folder.resolve(candidate);
                    if (Files.isRegularFile(path)) {
                        return path;
                    }
                } catch (InvalidPathException e) {
                    // not a file name here: try the next one
                }
            }
        }
        return null;
    }
}
