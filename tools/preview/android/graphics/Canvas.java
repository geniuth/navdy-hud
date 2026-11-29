package android.graphics;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** 미리보기용 스텁. Java2D 로 그린다. */
public class Canvas {
  private final Graphics2D g;

  public Canvas(Graphics2D g) {
    this.g = g;
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
  }

  private void apply(Paint p) {
    if (p.shader != null && p.shader.awt() != null) {
      g.setPaint(p.shader.awt());
    } else {
      g.setPaint(new java.awt.Color(p.color, true));
    }
    int cap = p.cap == Paint.Cap.ROUND ? BasicStroke.CAP_ROUND
        : p.cap == Paint.Cap.SQUARE ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT;
    int join = p.join == Paint.Join.ROUND ? BasicStroke.JOIN_ROUND
        : p.join == Paint.Join.BEVEL ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER;
    g.setStroke(new BasicStroke(Math.max(0.01f, p.strokeWidth), cap, join));
  }

  private void paint(java.awt.Shape s, Paint p) {
    apply(p);
    if (p.style != Paint.Style.STROKE) g.fill(s);
    if (p.style != Paint.Style.FILL) g.draw(s);
  }

  public void drawColor(int c) {
    java.awt.Rectangle r = g.getClipBounds();
    g.setPaint(new java.awt.Color(c, true));
    if (r != null) g.fill(r); else g.fillRect(0, 0, 4096, 4096);
  }

  public void drawPath(Path path, Paint p) {
    float r = p.effect instanceof CornerPathEffect ? ((CornerPathEffect) p.effect).radius : 0f;
    paint(path.toAwt(r), p);
  }

  public void drawCircle(float cx, float cy, float r, Paint p) {
    paint(new java.awt.geom.Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r), p);
  }

  public void drawOval(RectF o, Paint p) {
    paint(new java.awt.geom.Ellipse2D.Float(o.left, o.top, o.width(), o.height()), p);
  }

  public void drawLine(float x0, float y0, float x1, float y1, Paint p) {
    apply(p);
    g.draw(new java.awt.geom.Line2D.Float(x0, y0, x1, y1));
  }

  public void drawRect(float l, float t, float r, float b, Paint p) {
    paint(new java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t), p);
  }

  public void drawText(String s, float x, float y, Paint p) {
    apply(p);
    g.setFont(p.font());
    if (p.style == Paint.Style.FILL) {
      g.drawString(s, x, y);
    } else {
      java.awt.font.TextLayout tl = new java.awt.font.TextLayout(s, p.font(), g.getFontRenderContext());
      java.awt.Shape sh = tl.getOutline(java.awt.geom.AffineTransform.getTranslateInstance(x, y));
      if (p.style == Paint.Style.FILL_AND_STROKE) g.fill(sh);
      g.draw(sh);
    }
  }
}
