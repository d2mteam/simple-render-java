package com.simplerender.importer.obj;

import com.simplerender.asset.TextureSlot.Channel;
import java.util.Arrays;

/**
 * A {@code map_...} line of an MTL file: the image file and the options in front of its name.
 *
 * @param scaleU       {@code -s}: how often the image repeats
 * @param offsetU      {@code -o}: how far the image is moved (V counts from the bottom of the image, as in OBJ)
 * @param bumpStrength {@code -bm}
 * @param channel      {@code -imfchan}: the channel that single-value maps read, or {@code null} for the default
 * @param clamp        {@code -clamp on}: no repeating
 */
record MtlMap(String file, float scaleU, float scaleV, float offsetU, float offsetV, float bumpStrength,
        Channel channel, boolean clamp) {

    /** Reads what follows the keyword, e.g. {@code -s 2 2 -bm 0.5 my texture.png}. */
    static MtlMap parse(String text) {
        float[] scale = { 1, 1 };
        float[] offset = { 0, 0 };
        float bump = 1;
        Channel channel = null;
        boolean clamp = false;
        String[] words = text.strip().split("\\s+");
        int i = 0;
        while (i < words.length && words[i].startsWith("-") && words[i].length() > 1
                && !Character.isDigit(words[i].charAt(1))) {
            String option = words[i++];
            switch (option) {
                case "-s", "-o", "-t" -> {
                    float[] target = option.equals("-s") ? scale : option.equals("-o") ? offset : new float[2];
                    for (int k = 0; k < 3 && i < words.length && isNumber(words[i]); k++) {
                        if (k < 2) {
                            target[k] = Float.parseFloat(words[i]);
                        }
                        i++;
                    }
                }
                case "-bm" -> bump = number(words, i++, 1);
                case "-clamp" -> clamp = i < words.length && words[i++].equals("on");
                case "-imfchan" -> channel = channel(i < words.length ? words[i++] : "");
                case "-mm" -> i = Math.min(i + 2, words.length); // base and gain: no use in a PBR material
                case "-blendu", "-blendv", "-cc", "-texres", "-type", "-boost" -> i++;
                default -> {
                } // an unknown option without a value
            }
        }
        // The file name is the rest of the line as written: it may contain spaces.
        String name = String.join(" ", Arrays.copyOfRange(words, Math.min(i, words.length), words.length));
        return new MtlMap(name, scale[0], scale[1], offset[0], offset[1], bump, channel, clamp);
    }

    private static boolean isNumber(String word) {
        try {
            Float.parseFloat(word);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static float number(String[] words, int index, float fallback) {
        return index < words.length && isNumber(words[index]) ? Float.parseFloat(words[index]) : fallback;
    }

    private static Channel channel(String name) {
        return switch (name) {
            case "r" -> Channel.RED;
            case "g" -> Channel.GREEN;
            case "b" -> Channel.BLUE;
            case "m" -> Channel.ALPHA;
            default -> null; // "l" (brightness) and "z": the first channel is the best guess for a grey image
        };
    }
}
