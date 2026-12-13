package io.rebelengine;

import java.util.ArrayList;
import java.util.List;

/**
 * One parsed Quake 3 style shader: a name plus its render stages.
 * Filled by ShaderLibrary, turned into something drawable by toMaterial().
 */
public class Q3Shader {

    public enum AlphaGen { NONE, VERTEX, ONE_MINUS_VERTEX }

    /** One { ... } block inside a shader. */
    public static class Stage {
        public String   map;                    // image path as written, or "$lightmap" / "$whiteimage"
        public boolean  blended;                // has a blendFunc
        public String   blendSrc = "";          // normalised, e.g. SRC_ALPHA (no GL_ prefix)
        public String   blendDst = "";
        public float    alphaTest = 0f;         // alphaFunc threshold 0..1 (0 = none)
        public AlphaGen alphaGen = AlphaGen.NONE;
        public float    scaleS = 1f;            // tcMod scale
        public float    scaleT = 1f;
        public boolean cullNone = false;

        public boolean isLightmap() { return map != null && map.equalsIgnoreCase("$lightmap"); }
        public boolean isImage()    { return map != null && !map.startsWith("$"); }

        /** SRC_ALPHA / ONE_MINUS_SRC_ALPHA driven by vertex alpha. */
        public boolean isVertexMix() {
            return blended
                && blendSrc.equals("SRC_ALPHA") && blendDst.equals("ONE_MINUS_SRC_ALPHA")
                && (alphaGen == AlphaGen.VERTEX || alphaGen == AlphaGen.ONE_MINUS_VERTEX);
        }

        /** Plain alpha blend using the texture's own alpha (foliage, fences, glass...). */
        public boolean isTextureAlphaBlend() {
            return blended && blendSrc.equals("SRC_ALPHA") && blendDst.equals("ONE_MINUS_SRC_ALPHA")
                && alphaGen == AlphaGen.NONE;
        }

        /** "filter" style multiply (DST_COLOR ZERO): drawn as an opaque texture, lightmap is applied by the engine. */
        public boolean isFilter() {
            return blended && ((blendSrc.equals("DST_COLOR") && blendDst.equals("ZERO"))
                            || (blendSrc.equals("ZERO") && blendDst.equals("SRC_COLOR")));
        }
    }

    /** What the renderer needs: a base texture and optionally one vertex-alpha layer. */
    public static class Material {
        public String  baseMap;
        public float   baseScaleS = 1f, baseScaleT = 1f;
        public float   baseAlphaTest;          // alphaFunc threshold on the base stage (0 = none)
        public boolean baseAlphaBlend;         // base stage blends with the texture's own alpha
        public boolean plainTexture;           // no script: texture loaded by surface name

        public String  layerMap;               // null = no layer
        public float   layerScaleS = 1f, layerScaleT = 1f;
        public boolean layerInvert;            // weight = 1 - vertex alpha
        public float   layerAlphaTest;         // from alphaFunc on the layer stage

        public int     unsupportedStages;      // stages the engine can't draw yet (ignored)
        
        public boolean cullNone = false;
    }

    public final String name;
    public final List<Stage> stages = new ArrayList<>();

    public Q3Shader(String name) {
        this.name = name;
    }

    /**
     * Reduces the stage list to base + optional vertex-alpha layer.
     * Returns null when the shader has no usable texture stage.
     */
    public Material toMaterial() {
        Stage base = null;
        List<Stage> mixes = new ArrayList<>();
        int unsupported = 0;

        for (Stage s : stages) {
            if (s.isLightmap()) continue;               // engine applies lightmaps itself
            if (!s.isImage()) { unsupported++; continue; }
            if (!s.blended || s.isFilter() || s.isTextureAlphaBlend()) {
                if (base == null) base = s; else unsupported++;
            } else if (s.isVertexMix()) {
                mixes.add(s);
            } else {
                unsupported++;                          // add, detail multiplies, etc.
            }
        }

        Stage layer = null;
        boolean invert = false;

        if (base != null) {
            if (!mixes.isEmpty()) {
                layer = mixes.get(0);
                invert = layer.alphaGen == AlphaGen.ONE_MINUS_VERTEX;
                unsupported += mixes.size() - 1;
            }
        } else if (mixes.size() >= 2) {
            // Complementary pair: one stage weighted by alpha, the other by 1 - alpha
            Stage v = null, o = null;
            for (Stage m : mixes) {
                if (m.alphaGen == AlphaGen.VERTEX && v == null) v = m;
                if (m.alphaGen == AlphaGen.ONE_MINUS_VERTEX && o == null) o = m;
            }
            if (v != null && o != null) {
                base = o; layer = v;
                unsupported += mixes.size() - 2;
            } else {
                base = mixes.get(0);
                unsupported += mixes.size() - 1;
            }
        } else if (mixes.size() == 1) {
            base = mixes.get(0);
        }

        if (base == null) return null;

        Material m = new Material();
        m.baseMap = base.map;
        m.baseScaleS = base.scaleS;
        m.baseScaleT = base.scaleT;
        m.baseAlphaTest = base.alphaTest;
        m.baseAlphaBlend = base.isTextureAlphaBlend();
        if (layer != null) {
            m.layerMap = layer.map;
            m.layerScaleS = layer.scaleS;
            m.layerScaleT = layer.scaleT;
            m.layerInvert = invert;
            m.layerAlphaTest = layer.alphaTest;
        }
        m.unsupportedStages = unsupported;
        m.cullNone = base.cullNone;
        return m;
    }
}