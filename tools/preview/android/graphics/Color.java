package android.graphics;

/** 미리보기용 스텁. 안드로이드와 같은 ARGB int. */
public class Color {
  public static final int BLACK = 0xFF000000;
  public static final int WHITE = 0xFFFFFFFF;
  public static final int TRANSPARENT = 0;

  public static int rgb(int r, int g, int b) {
    return argb(255, r, g, b);
  }

  public static int argb(int a, int r, int g, int b) {
    return (a << 24) | (r << 16) | (g << 8) | b;
  }

  public static int HSVToColor(float[] hsv) {
    return 0xFF000000 | (java.awt.Color.HSBtoRGB(hsv[0] / 360f, hsv[1], hsv[2]) & 0xFFFFFF);
  }

  public static int alpha(int c) { return c >>> 24; }
  public static int red(int c) { return (c >> 16) & 0xFF; }
  public static int green(int c) { return (c >> 8) & 0xFF; }
  public static int blue(int c) { return c & 0xFF; }
}
