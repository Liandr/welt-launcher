package android.graphics;

public class Shader {
    public enum TileMode { CLAMP, REPEAT, MIRROR }
    java.awt.Paint paint;

    static java.awt.Color[] colors(int[] argb) {
        java.awt.Color[] result = new java.awt.Color[argb.length];
        for (int i = 0; i < argb.length; i++) result[i] = new java.awt.Color(argb[i], true);
        return result;
    }

    static float[] stops(float[] positions, int count) {
        float[] result = new float[count];
        for (int i = 0; i < count; i++) {
            float value = positions == null ? i / (count - 1f) : positions[i];
            // Java2D requires strictly increasing fractions.
            if (i > 0 && value <= result[i - 1]) value = Math.min(1f, result[i - 1] + 1e-4f);
            result[i] = value;
        }
        return result;
    }
}
