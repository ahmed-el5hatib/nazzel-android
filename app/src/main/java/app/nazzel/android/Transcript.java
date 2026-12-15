package app.nazzel.android;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * A subtitle track turned into the words themselves.
 *
 * WebVTT and SRT carry cue numbers, time ranges, styling tags and sometimes the
 * same line twice in a row; a transcript carries none of that. What is left is
 * what someone actually said, in order, one line at a time.
 */
final class Transcript {

    private Transcript() {}

    static String fromSubtitle(File file) throws Exception {
        StringBuilder out = new StringBuilder();
        String previous = "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String clean = line.trim();
                if (clean.isEmpty()) continue;
                if (clean.startsWith("WEBVTT") || clean.startsWith("NOTE") || clean.startsWith("STYLE")) continue;
                if (clean.contains("-->")) continue;
                if (clean.matches("\\d+")) continue;
                if (clean.startsWith("Kind:") || clean.startsWith("Language:")) continue;
                // Styling and positioning are the player's business, not the transcript's.
                clean = clean.replaceAll("<[^>]+>", "").replaceAll("\\{[^}]*\\}", "").trim();
                if (clean.isEmpty()) continue;
                if (clean.equals(previous)) continue;
                previous = clean;
                out.append(clean).append('\n');
            }
        }
        return out.toString();
    }
}
