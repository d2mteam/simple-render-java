package com.simplerender.importer.obj;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads the lines of an OBJ file into an {@link ObjFile}. Numbers are read straight out of the
 * line without splitting it, which makes this several times faster than {@code split} and regular
 * expressions on large files.
 *
 * <p>Lines that cannot be understood are skipped; the first of them is reported at the end.
 */
final class ObjParser {
    private static final Logger logger = LoggerFactory.getLogger(ObjParser.class);

    private final Path file;
    private final ObjFile result = new ObjFile();
    private String object;
    private String group;
    private String material;
    private int smoothing = ObjFile.Group.UNSET;
    private ObjFile.Group current; // null until the next face, because the group may change before that
    private int badLines;
    private String firstBadLine;

    private ObjParser(Path file) {
        this.file = file;
    }

    static ObjFile parse(Path file) throws IOException {
        return new ObjParser(file).read();
    }

    private ObjFile read() throws IOException {
        // Not Files.newBufferedReader: that fails on the first byte that is not valid UTF-8.
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8), 1 << 16)) {
            int lineNumber = 0;
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                lineNumber++;
                while (line.endsWith("\\")) { // a line can continue on the next one
                    String next = reader.readLine();
                    line = line.substring(0, line.length() - 1) + ' ' + (next == null ? "" : next);
                    if (next == null) {
                        break;
                    }
                }
                try {
                    readLine(line);
                } catch (RuntimeException e) {
                    if (badLines++ == 0) {
                        firstBadLine = "line " + lineNumber + ": " + line.strip();
                    }
                }
            }
        }
        if (badLines > 0) {
            logger.warn("{}: {} lines could not be read and were skipped, the first one at {}",
                    file.getFileName(), badLines, firstBadLine);
        }
        return result;
    }

    private void readLine(String line) {
        int start = skipSpaces(line, 0);
        if (start == line.length() || line.charAt(start) == '#') {
            return;
        }
        int end = tokenEnd(line, start);
        switch (line.substring(start, end)) {
            case "v" -> addFloats(result.positions, line, end, 3);
            case "vt" -> addFloats(result.texCoords, line, end, 2);
            case "vn" -> addFloats(result.normals, line, end, 3);
            case "f" -> addFace(line, end);
            case "o" -> {
                object = rest(line, end);
                current = null;
            }
            case "g" -> {
                group = rest(line, end);
                current = null;
            }
            case "usemtl" -> {
                material = rest(line, end);
                current = null;
            }
            case "s" -> {
                String number = rest(line, end);
                smoothing = number.equals("off") ? 0 : Integer.parseInt(number);
            }
            case "mtllib" -> result.materialLibraries.add(rest(line, end));
            default -> {
            }
        }
    }

    /** Everything after the keyword: names may contain spaces. */
    private static String rest(String line, int keywordEnd) {
        return line.substring(skipSpaces(line, keywordEnd)).strip();
    }

    /** Appends the first {@code count} numbers after {@code from}; throws if there are fewer. */
    private static void addFloats(ObjFile.Floats target, String line, int from, int count) {
        float[] values = new float[count];
        int position = from;
        for (int i = 0; i < count; i++) {
            int start = skipSpaces(line, position);
            position = tokenEnd(line, start);
            values[i] = Float.parseFloat(line.substring(start, position));
        }
        for (float value : values) {
            target.add(value);
        }
    }

    private void addFace(String line, int from) {
        if (current == null) {
            current = result.group(groupName(), material);
        }
        int cornersBefore = current.corners.size();
        int size = 0;
        try {
            int position = skipSpaces(line, from);
            while (position < line.length()) {
                int end = tokenEnd(line, position);
                addCorner(line, position, end);
                size++;
                position = skipSpaces(line, end);
            }
            if (size < 3) {
                throw new IllegalArgumentException("Face with " + size + " corners");
            }
        } catch (RuntimeException e) {
            current.corners.truncate(cornersBefore); // nothing of a broken face stays
            throw e;
        }
        current.faceSizes.add(size);
        current.faceSmoothing.add(smoothing);
    }

    /** Reads {@code v}, {@code v/vt}, {@code v//vn} or {@code v/vt/vn}; negative numbers count from the end. */
    private void addCorner(String line, int start, int end) {
        int firstSlash = line.indexOf('/', start);
        if (firstSlash < 0 || firstSlash >= end) {
            firstSlash = end;
        }
        int secondSlash = firstSlash < end ? line.indexOf('/', firstSlash + 1) : -1;
        if (secondSlash < 0 || secondSlash >= end) {
            secondSlash = end;
        }
        int vertex = index(line, start, firstSlash, result.positionCount());
        if (vertex < 0) {
            throw new IllegalArgumentException("Face uses a vertex that does not exist");
        }
        current.corners.add(vertex);
        current.corners.add(index(line, firstSlash + 1, secondSlash, result.texCoordCount()));
        current.corners.add(index(line, secondSlash + 1, end, result.normalCount()));
    }

    /** The 0-based index written at {@code line[start, end)}, or -1 if it is empty or does not exist. */
    private static int index(String line, int start, int end, int count) {
        if (start >= end) {
            return -1;
        }
        int number = Integer.parseInt(line, start, end, 10);
        int index = number < 0 ? count + number : number - 1;
        return index >= 0 && index < count ? index : -1;
    }

    private String groupName() {
        if (object == null || object.isEmpty()) {
            return group == null || group.isEmpty() ? null : group;
        }
        return group == null || group.isEmpty() || group.equals(object) ? object : object + "/" + group;
    }

    private static int skipSpaces(String line, int from) {
        int i = from;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
            i++;
        }
        return i;
    }

    private static int tokenEnd(String line, int from) {
        int i = from;
        while (i < line.length() && line.charAt(i) != ' ' && line.charAt(i) != '\t') {
            i++;
        }
        return i;
    }
}
