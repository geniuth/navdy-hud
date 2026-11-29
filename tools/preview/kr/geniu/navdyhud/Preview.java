package kr.geniu.navdyhud;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * PC 에서 차량 아이콘을 HUD 화면(640x480)과 같은 투영으로 찍어 보는 도구.
 * android.graphics 는 tools/preview/android 의 Java2D 스텁을 쓴다.
 *
 *   javac -encoding UTF-8 -d out tools/preview/android/graphics/*.java \
 *         tools/preview/kr/geniu/navdyhud/*.java src/kr/geniu/navdyhud/Projection.java \
 *         src/kr/geniu/navdyhud/VehicleArt.java
 *   java -cp out kr.geniu.navdyhud.Preview 출력폴더
 */
public final class Preview {
  interface Art {
    float draw(Canvas c, int kind, float d, float lat, float heading, float target, boolean braking);
  }

  static final int W = 640, H = 480;
  static final int[] KINDS = {3, 2, 4, 5};
  static final String[] NAMES = {"car(3)", "truck(2)", "motorcycle(4)", "bicycle(5)"};
  static final float CAR_W = 1.86f;

  public static void main(String[] args) throws Exception {
    File dir = new File(args.length > 0 ? args[0] : "preview-out");
    dir.mkdirs();
    Projection p = new Projection();
    p.setViewport(W, H);
    OldArt old = new OldArt(p);
    VehicleArt neu = new VehicleArt(p);
    Art oa = old::draw;
    Art na = neu::draw;
    for (int k = 0; k < KINDS.length; k++) {
      sheet(new File(dir, "kind" + KINDS[k] + ".png"), p, oa, na, KINDS[k], NAMES[k]);
    }
    ladder(new File(dir, "ladder_old.png"), p, oa);
    ladder(new File(dir, "ladder_new.png"), p, na);
    road(new File(dir, "road_old.png"), p, oa);
    road(new File(dir, "road_new.png"), p, na);
    curve(new File(dir, "curve_old.png"), p, oa);
    curve(new File(dir, "curve_new.png"), p, na);
  }

  /** 한 종류를 크게: 위 줄은 이전, 아래 줄은 새 디자인. 정면, 왼쪽 차선, 오른쪽 차선, 급감속. */
  static void sheet(File f, Projection p, Art oa, Art na, int kind, String name) throws Exception {
    int cw = 320, ch = 240;
    BufferedImage im = new BufferedImage(cw * 4, ch * 2 + 30, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = im.createGraphics();
    g.setColor(java.awt.Color.BLACK);
    g.fillRect(0, 0, im.getWidth(), im.getHeight());
    float[][] poses = {{12f, 0f, 0f}, {12f, -3.4f, 0f}, {12f, 3.4f, 0f}, {12f, 0f, 1f}};
    Art[] arts = {oa, na};
    for (int r = 0; r < 2; r++) {
      for (int i = 0; i < 4; i++) {
        BufferedImage cell = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D cg = cell.createGraphics();
        cg.setColor(java.awt.Color.BLACK);
        cg.fillRect(0, 0, W, H);
        Canvas c = new Canvas(cg);
        lanes(c, p);
        float d = poses[i][0], lat = poses[i][1];
        float wpx = p.scale(d, CAR_W);
        float target = Math.max(26f, Math.min(200f, wpx));
        float sx = p.screenX(d, lat), sy = p.screenY(d);
        arts[r].draw(c, kind, d, lat, 0f, target, poses[i][2] > 0);
        cg.dispose();
        // 차 주변만 잘라 키운다
        int x0 = (int) Math.max(0, Math.min(W - 213, sx - 106)), y0 = (int) Math.max(0, Math.min(H - 160, sy - 120));
        g.drawImage(cell.getSubimage(x0, y0, 213, 160), i * cw, 30 + r * ch, cw, ch, null);
      }
    }
    g.setColor(java.awt.Color.WHITE);
    g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 16));
    g.drawString(name + "   top: before / bottom: after   (center, left lane, right lane, braking)", 10, 20);
    g.dispose();
    javax.imageio.ImageIO.write(im, "png", f);
  }

  /**
   * 실제 화면 크기 그대로, 거리별로. 행은 종류, 열은 6 10 16 25 40 60m.
   * HUD 와 같은 최소 크기(앞차 26px)를 적용하고, 픽셀이 보이게 두 배로 키운다.
   */
  static void ladder(File f, Projection p, Art a) throws Exception {
    float[] ds = {6f, 10f, 16f, 25f, 40f, 60f};
    int cw = 110, ch = 120;
    BufferedImage im = new BufferedImage(cw * ds.length, ch * KINDS.length, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = im.createGraphics();
    for (int k = 0; k < KINDS.length; k++) {
      for (int i = 0; i < ds.length; i++) {
        BufferedImage cell = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D cg = cell.createGraphics();
        Canvas c = new Canvas(cg);
        float d = ds[i];
        float wpx = p.scale(d, CAR_W);
        float target = Math.max(26f, Math.min(200f, wpx));
        a.draw(c, KINDS[k], d, 0f, 0f, target, false);
        cg.dispose();
        int sx = (int) p.screenX(d, 0f), sy = (int) p.screenY(d);
        int x0 = Math.max(0, Math.min(W - cw, sx - cw / 2)), y0 = Math.max(0, Math.min(H - ch, sy + 6 - ch));
        g.drawImage(cell.getSubimage(x0, y0, cw, ch), i * cw, k * ch, null);
      }
    }
    g.dispose();
    BufferedImage big = new BufferedImage(im.getWidth() * 2, im.getHeight() * 2, BufferedImage.TYPE_INT_RGB);
    Graphics2D bg = big.createGraphics();
    bg.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
        java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
    bg.drawImage(im, 0, 0, big.getWidth(), big.getHeight(), null);
    bg.dispose();
    javax.imageio.ImageIO.write(big, "png", f);
  }

  /** 실제 크기 그대로 HUD 한 화면. 앞차와 옆차선 차들. */
  static void road(File f, Projection p, Art a) throws Exception {
    BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = im.createGraphics();
    g.setColor(java.awt.Color.BLACK);
    g.fillRect(0, 0, W, H);
    Canvas c = new Canvas(g);
    lanes(c, p);
    // 먼 차부터
    float[][] cars = {
        {45f, -3.5f, 2}, {36f, 3.5f, 5}, {28f, -3.5f, 4}, {18f, 3.5f, 2}, {10f, -3.5f, 3},
        {15f, 0f, 3},
    };
    for (float[] q : cars) {
      boolean primary = q[1] == 0f && q[0] < 20f;
      float wpx = p.scale(q[0], CAR_W);
      float target = Math.max(primary ? 26f : 20f, Math.min(primary ? 200f : 110f, wpx));
      float top = a.draw(c, (int) q[2], q[0], q[1], 0f, target, false);
      Paint lp = new Paint();
      lp.setColor(Color.rgb(200, 200, 200));
      lp.setTextSize(20f);
      String s = Math.round(q[0]) + "m";
      c.drawText(s, p.screenX(q[0], q[1]) - lp.measureText(s) / 2, top - 8f, lp);
    }
    Paint m = new Paint();
    m.setColor(Color.rgb(60, 60, 60));
    c.drawLine(0, p.safeTop(), W, p.safeTop(), m);
    c.drawLine(0, p.safeBottom(), W, p.safeBottom(), m);
    g.dispose();
    javax.imageio.ImageIO.write(im, "png", f);
  }

  /** 오른쪽으로 굽은 길. 차마다 그 거리의 도로 방향으로 돌아가 있다. 측면이 보이는지 확인. */
  static void curve(File f, Projection p, Art a) throws Exception {
    BufferedImage im = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = im.createGraphics();
    Canvas c = new Canvas(g);
    float curv = 0.006f;
    Paint s = new Paint();
    s.setColor(Color.WHITE);
    s.setStyle(Paint.Style.STROKE);
    s.setStrokeWidth(3f);
    for (float y : new float[] {-5.2f, -1.75f, 1.75f, 5.2f}) {
      Path path = new Path();
      for (float x = 3f; x <= 50f; x += 1f) {
        float yy = y + curv * x * x;
        if (x == 3f) path.moveTo(p.screenX(x, yy), p.screenY(x)); else path.lineTo(p.screenX(x, yy), p.screenY(x));
      }
      c.drawPath(path, s);
    }
    float[][] cars = {{40f, 0f, 2}, {30f, 3.5f, 3}, {24f, -3.5f, 4}, {16f, 0f, 3}, {12f, 3.5f, 5}};
    for (float[] q : cars) {
      float lat = q[1] + curv * q[0] * q[0];
      float head = (float) Math.atan(2 * curv * (q[0] + 2f));
      float wpx = p.scale(q[0], CAR_W);
      boolean primary = q[1] == 0f && q[0] < 20f;
      float target = Math.max(primary ? 26f : 20f, Math.min(primary ? 200f : 110f, wpx));
      a.draw(c, (int) q[2], q[0], lat, head, target, q[0] == 16f);
    }
    g.dispose();
    javax.imageio.ImageIO.write(im, "png", f);
  }

  static void lanes(Canvas c, Projection p) {
    Paint s = new Paint();
    s.setColor(Color.WHITE);
    s.setStyle(Paint.Style.FILL);
    for (float y : new float[] {-5.2f, -1.75f, 1.75f, 5.2f}) {
      Path path = new Path();
      float w = 0.13f;
      path.moveTo(p.screenX(3f, y - w), p.screenY(3f));
      path.lineTo(p.screenX(50f, y - w), p.screenY(50f));
      path.lineTo(p.screenX(50f, y + w), p.screenY(50f));
      path.lineTo(p.screenX(3f, y + w), p.screenY(3f));
      path.close();
      c.drawPath(path, s);
    }
  }
}
