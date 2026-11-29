package android.graphics;

public class LinearGradient extends Shader {
  final float x0, y0, x1, y1;
  final int c0, c1;
  int[] colors;
  float[] stops;

  public LinearGradient(float x0, float y0, float x1, float y1, int[] colors, float[] stops, TileMode mode) {
    this(x0, y0, x1, y1, colors[0], colors[colors.length - 1], mode);
    this.colors = colors;
    this.stops = stops;
  }

  public LinearGradient(float x0, float y0, float x1, float y1, int c0, int c1, TileMode mode) {
    this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.c0 = c0; this.c1 = c1;
  }

  @Override
  java.awt.Paint awt() {
    if (x0 == x1 && y0 == y1) {
      return new java.awt.Color(c0, true);
    }
    if (colors != null && stops != null) {
      java.awt.Color[] cs = new java.awt.Color[colors.length];
      for (int i = 0; i < cs.length; i++) cs[i] = new java.awt.Color(colors[i], true);
      return new java.awt.LinearGradientPaint(x0, y0, x1, y1, stops, cs);
    }
    return new java.awt.GradientPaint(x0, y0, new java.awt.Color(c0, true),
        x1, y1, new java.awt.Color(c1, true), false);
  }
}
