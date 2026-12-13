package io.rebelengine;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads Quake 3 .shader script files and looks shaders up by name.
 * Like Q3: names are case-insensitive and the first definition found wins.
 */
public class ShaderLibrary {

    private final Map<String, Q3Shader> shaders = new HashMap<>();

    // parser state
    private int depth;
    private String pendingName;
    private Q3Shader current;
    private Q3Shader.Stage stage;

    public int size() { return shaders.size(); }

    public Q3Shader get(String name) {
        if (name == null) return null;
        return shaders.get(name.toLowerCase(Locale.ROOT));
    }

    /** Loads every *.shader file in the given internal directory (sorted by name, like Q3). */
    public void loadDirectory(String dir) {
        FileHandle d = Gdx.files.internal(dir);
        if (!d.exists() || !d.isDirectory()) {
            Gdx.app.error("ShaderLibrary", "Shader directory not found: " + dir);
            return;
        }
        FileHandle[] files = d.list(".shader");
        Arrays.sort(files, Comparator.comparing((FileHandle f) -> f.name().toLowerCase(Locale.ROOT)));
        for (FileHandle f : files) {
            parse(f.readString("UTF-8"));
        }
        Gdx.app.log("ShaderLibrary", "Loaded " + shaders.size() + " shaders from "
                + files.length + " file(s) in " + dir);
    }

    // -----------------------------------------------------------------------
    // Parser
    // -----------------------------------------------------------------------

    public void parse(String text) {
        text = text.replaceAll("(?s)/\\*.*?\\*/", " ");
        depth = 0; pendingName = null; current = null; stage = null;

        for (String raw : text.split("\\r?\\n")) {
            int c = raw.indexOf("//");
            String line = (c >= 0 ? raw.substring(0, c) : raw)
                    .replace("{", " { ").replace("}", " } ").trim();
            if (line.isEmpty()) continue;

            List<String> args = new ArrayList<>();
            for (String tok : line.split("\\s+")) {
                if (tok.equals("{"))      { directive(args); args.clear(); open(); }
                else if (tok.equals("}")) { directive(args); args.clear(); close(); }
                else                      { args.add(tok); }
            }
            directive(args);
        }
    }

    private void open() {
        if (depth == 0) {
            current = pendingName != null ? new Q3Shader(pendingName) : null;
            depth = 1;
        } else if (depth == 1) {
            stage = new Q3Shader.Stage();
            if (current != null) current.stages.add(stage);
            depth = 2;
        } else {
            depth++;
        }
    }

    private void close() {
        if (depth == 2) {
            stage = null;
            depth = 1;
        } else if (depth == 1) {
            if (current != null) shaders.putIfAbsent(current.name.toLowerCase(Locale.ROOT), current);
            current = null; pendingName = null;
            depth = 0;
        } else if (depth > 2) {
            depth--;
        }
    }

    private void directive(List<String> args) {
        if (args.isEmpty()) return;
        if (depth == 0) { pendingName = args.get(0); return; }
        if (depth != 2 || stage == null) return;   // shader-level (q3map_*, surfaceparm...) ignored at runtime

        String key = args.get(0).toLowerCase(Locale.ROOT);
        switch (key) {
            case "map":
            case "clampmap":
                if (args.size() > 1) stage.map = args.get(1);
                break;
            case "blendfunc":
                parseBlend(args);
                break;
            case "alphafunc":
                if (args.size() > 1) parseAlphaFunc(args.get(1));
                break;
            case "alphagen":
                if (args.size() > 1) {
                    String v = args.get(1).toLowerCase(Locale.ROOT);
                    if (v.equals("vertex")) stage.alphaGen = Q3Shader.AlphaGen.VERTEX;
                    else if (v.equals("oneminusvertex")) stage.alphaGen = Q3Shader.AlphaGen.ONE_MINUS_VERTEX;
                }
                break;
            case "tcmod":
                if (args.size() >= 4 && args.get(1).equalsIgnoreCase("scale")) {
                    try {
                        stage.scaleS = Float.parseFloat(args.get(2));
                        stage.scaleT = Float.parseFloat(args.get(3));
                    } catch (NumberFormatException ignored) { }
                }
                break;
            case "cull":
                if (args.size() > 1) {
                    String mode = args.get(1).toLowerCase(Locale.ROOT);
                    if (mode.equals("none") || mode.equals("disable") || mode.equals("twosided")) {
                        stage.cullNone = true;
                    }
                }
                break;
            default:
                break;
        }
    }

    private void parseBlend(List<String> args) {
        if (args.size() == 2) {
            String k = args.get(1).toLowerCase(Locale.ROOT);
            if (k.equals("blend"))       { setBlend("SRC_ALPHA", "ONE_MINUS_SRC_ALPHA"); }
            else if (k.equals("filter")) { setBlend("DST_COLOR", "ZERO"); }
            else if (k.equals("add"))    { setBlend("ONE", "ONE"); }
        } else if (args.size() >= 3) {
            setBlend(normalizeGL(args.get(1)), normalizeGL(args.get(2)));
        }
    }

    private void setBlend(String src, String dst) {
        stage.blended = true;
        stage.blendSrc = src;
        stage.blendDst = dst;
    }

    private static String normalizeGL(String s) {
        s = s.toUpperCase(Locale.ROOT);
        return s.startsWith("GL_") ? s.substring(3) : s;
    }

    private void parseAlphaFunc(String f) {
        f = f.toUpperCase(Locale.ROOT);
        try {
            if (f.startsWith("GE")) stage.alphaTest = Integer.parseInt(f.substring(2)) / 255f;
            else if (f.startsWith("GT")) stage.alphaTest = (Integer.parseInt(f.substring(2)) + 1) / 255f;
        } catch (NumberFormatException ignored) { }
    }
}