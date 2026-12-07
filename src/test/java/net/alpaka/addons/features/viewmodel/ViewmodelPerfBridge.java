package net.alpaka.addons.features.viewmodel;

public final class ViewmodelPerfBridge {
    private final SwingTrailRibbon ribbon = new SwingTrailRibbon();
    private final float[] quads = new float[SwingTrailRibbon.MAX_FLOATS];

    public void update(long now, float progress, float[] tip, float texel, long life) {
        ribbon.update(now, progress, tip, texel, life);
    }

    public int build(long now, float texel, long life, float width) {
        return ribbon.build(now, texel, life, width, 0f, 0f, 0f, quads);
    }

    public float[] quads() {
        return quads;
    }
}
