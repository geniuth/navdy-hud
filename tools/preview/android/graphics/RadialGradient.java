package android.graphics;

public class RadialGradient extends Shader {
  final float cx, cy, r;
  final int c0, c1;

  public RadialGradient(float cx, float cy, float r, int c0, int c1, TileMode mode) {
    this.cx = cx; this.cy = cy; this.r = Math.max(0.01f, r); this.c0 = c0; this.c1 = c1;
  }

  @Override
  java.awt.Paint awt() {
    return new java.awt.RadialGradientPaint(cx, cy, r, new float[] {0f, 1f},
        new java.awt.Color[] {new java.awt.Color(c0, true), new java.awt.Color(c1, true)});
  }
}
