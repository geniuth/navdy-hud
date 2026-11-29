package android.graphics;

import java.util.ArrayList;
import java.util.List;

/**
 * 미리보기용 스텁. 이 앱이 쓰는 moveTo/lineTo/close 와 타원만 지원한다.
 * CornerPathEffect 를 흉내 내려고 꼭짓점 목록으로 들고 있는다.
 */
public class Path {
  final List<List<float[]>> polys = new ArrayList<>();
  final List<Boolean> closed = new ArrayList<>();
  final List<java.awt.Shape> extra = new ArrayList<>();

  public void reset() {
    polys.clear();
    closed.clear();
    extra.clear();
  }

  public void moveTo(float x, float y) {
    List<float[]> p = new ArrayList<>();
    p.add(new float[] {x, y});
    polys.add(p);
    closed.add(false);
  }

  public void lineTo(float x, float y) {
    if (polys.isEmpty()) {
      moveTo(x, y);
      return;
    }
    polys.get(polys.size() - 1).add(new float[] {x, y});
  }

  public void close() {
    if (!closed.isEmpty()) {
      closed.set(closed.size() - 1, true);
    }
  }

  public enum Direction { CW, CCW }

  public void addOval(RectF r, Direction d) {
    extra.add(new java.awt.geom.Ellipse2D.Float(r.left, r.top, r.width(), r.height()));
  }

  public void addCircle(float x, float y, float r, Direction d) {
    extra.add(new java.awt.geom.Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
  }

  public void computeBounds(RectF out, boolean exact) {
    java.awt.geom.Rectangle2D b = toAwt(0f).getBounds2D();
    out.set((float) b.getMinX(), (float) b.getMinY(), (float) b.getMaxX(), (float) b.getMaxY());
  }

  /** 안드로이드 CornerPathEffect 처럼 꼭짓점마다 반지름 r(변 길이 절반까지)로 둥글린다. */
  java.awt.geom.Path2D.Float toAwt(float r) {
    java.awt.geom.Path2D.Float out = new java.awt.geom.Path2D.Float(java.awt.geom.Path2D.WIND_NON_ZERO);
    for (int k = 0; k < polys.size(); k++) {
      List<float[]> p = polys.get(k);
      boolean c = closed.get(k);
      int n = p.size();
      if (r <= 0f || n < 3) {
        for (int i = 0; i < n; i++) {
          if (i == 0) out.moveTo(p.get(i)[0], p.get(i)[1]);
          else out.lineTo(p.get(i)[0], p.get(i)[1]);
        }
        if (c) out.closePath();
        continue;
      }
      for (int i = 0; i < n; i++) {
        float[] a = p.get((i - 1 + n) % n), b = p.get(i), d = p.get((i + 1) % n);
        float[] in = toward(b, a, r), o = toward(b, d, r);
        if (i == 0) out.moveTo(in[0], in[1]);
        else out.lineTo(in[0], in[1]);
        out.quadTo(b[0], b[1], o[0], o[1]);
      }
      out.closePath();
    }
    for (java.awt.Shape s : extra) {
      out.append(s, false);
    }
    return out;
  }

  private static float[] toward(float[] from, float[] to, float r) {
    float dx = to[0] - from[0], dy = to[1] - from[1];
    float len = (float) Math.hypot(dx, dy);
    if (len < 1e-4f) return new float[] {from[0], from[1]};
    float t = Math.min(r, len * 0.5f) / len;
    return new float[] {from[0] + dx * t, from[1] + dy * t};
  }
}
