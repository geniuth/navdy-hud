package android.graphics;

public class Paint {
  public static final int ANTI_ALIAS_FLAG = 1;

  public enum Style { FILL, STROKE, FILL_AND_STROKE }
  public enum Cap { BUTT, ROUND, SQUARE }
  public enum Join { MITER, ROUND, BEVEL }

  int color = Color.BLACK;
  Style style = Style.FILL;
  Cap cap = Cap.BUTT;
  Join join = Join.MITER;
  float strokeWidth = 1f;
  float textSize = 12f;
  boolean bold;
  Shader shader;
  PathEffect effect;

  public Paint() {}
  public Paint(int flags) {}

  public void setColor(int c) { color = c; }
  public int getColor() { return color; }
  public void setAlpha(int a) { color = (color & 0x00FFFFFF) | ((a & 0xFF) << 24); }
  public void setStyle(Style s) { style = s; }
  public void setStrokeCap(Cap c) { cap = c; }
  public void setStrokeJoin(Join j) { join = j; }
  public void setStrokeWidth(float w) { strokeWidth = w; }
  public void setTextSize(float s) { textSize = s; }
  public void setFakeBoldText(boolean b) { bold = b; }
  public Shader setShader(Shader s) { shader = s; return s; }
  public PathEffect setPathEffect(PathEffect e) { effect = e; return e; }

  java.awt.Font font() {
    return new java.awt.Font(java.awt.Font.SANS_SERIF, bold ? java.awt.Font.BOLD : java.awt.Font.PLAIN,
        Math.round(textSize));
  }

  public float measureText(String s) {
    java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
    java.awt.Graphics2D g = im.createGraphics();
    float w = g.getFontMetrics(font()).stringWidth(s);
    g.dispose();
    return w;
  }
}
