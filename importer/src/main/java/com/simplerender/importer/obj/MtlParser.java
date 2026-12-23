package com.simplerender.importer.obj;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.TextureMap;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads an MTL file into {@link MaterialData}s, by the name of the material. */
final class MtlParser {
    private static final Logger logger = LoggerFactory.getLogger(MtlParser.class);

    private final Path file;
    private final ObjTextures textures;
    private final Map<String, MaterialData> materials = new HashMap<>();
    private String name;
    private MtlMaterial material;

    private MtlParser(Path file, ObjTextures textures) {
        this.file = file;
        this.textures = textures;
    }

    static Map<String, MaterialData> parse(Path file, ObjTextures textures) throws IOException {
        return new MtlParser(file, textures).read();
    }

    private Map<String, MaterialData> read() throws IOException {
        // Decoded leniently: a stray byte in a comment must not stop the whole library.
        List<String> lines = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().toList();
        for (String line : lines) {
            String[] words = line.strip().split("\\s+", 2);
            String value = words.length > 1 ? words[1] : "";
            try {
                readLine(words[0], value);
            } catch (RuntimeException e) {
                logger.warn("{}: cannot read '{}': {}", file.getFileName(), line.strip(), e.toString());
            }
        }
        finishMaterial();
        return materials;
    }

    private void readLine(String keyword, String value) {
        if (keyword.equals("newmtl")) {
            finishMaterial();
            name = value;
            material = new MtlMaterial();
            return;
        }
        if (material == null) {
            return;
        }
        switch (keyword) {
            case "Kd" -> material.kd = color(value);
            case "Ks" -> material.ks = color(value);
            case "Ke" -> material.ke = color(value);
            case "Ns" -> material.ns = Float.parseFloat(value);
            case "d" -> material.opacity =
                    Float.parseFloat(value.startsWith("-halo") ? value.substring(5).strip() : value);
            case "Tr" -> material.opacity = 1.0f - Float.parseFloat(value);
            case "Pr" -> material.pr = Float.parseFloat(value);
            case "Pm" -> material.pm = Float.parseFloat(value);
            case "Ps" -> material.ps = Float.parseFloat(value);
            case "Pc" -> material.pc = Float.parseFloat(value);
            case "Pcr" -> material.pcr = Float.parseFloat(value);
            case "aniso" -> material.aniso = Float.parseFloat(value);
            case "anisor" -> material.anisor = Float.parseFloat(value);
            default -> {
                TextureMap map = switch (keyword.toLowerCase(Locale.ROOT)) {
                    case "map_kd" -> TextureMap.BASE_COLOR;
                    case "map_ke" -> TextureMap.EMISSIVE;
                    case "map_d" -> TextureMap.ALPHA;
                    case "map_bump", "bump", "norm", "map_kn" -> TextureMap.NORMAL;
                    case "map_pr" -> TextureMap.ROUGHNESS;
                    case "map_pm" -> TextureMap.METALLIC;
                    default -> null;
                };
                if (map != null) {
                    material.maps.put(map, MtlMap.parse(value));
                }
            }
        }
    }

    private void finishMaterial() {
        if (material != null && name != null) {
            materials.put(name, material.toMaterialData(file, textures));
        }
        material = null;
    }

    private static float[] color(String value) {
        String[] words = value.split("\\s+");
        float red = Float.parseFloat(words[0]);
        // Some files give only one number for grey.
        return words.length >= 3
                ? new float[] { red, Float.parseFloat(words[1]), Float.parseFloat(words[2]) }
                : new float[] { red, red, red };
    }
}
