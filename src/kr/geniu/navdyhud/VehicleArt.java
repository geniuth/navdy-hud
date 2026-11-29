package kr.geniu.navdyhud;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * 검출 물체(승용차, 트럭, 오토바이, 자전거) 한 대를 그린다.
 *
 * 예전에는 모든 종류를 "차체 상자 + 캐빈" 하나로 그려서 이륜차가 작은 승용차처럼,
 * 트럭이 냉장고처럼 보였다. 지금은 종류마다 부품을 따로 둔다.
 *
 *   상자(Box)   위아래 폭과 길이가 다른 육면체. 차체, 캐빈, 짐칸, 사람 몸통.
 *               보이는 면만 그리고(면 법선과 시선으로 판단), 면 위에 무늬(Decal)를
 *               얹는다. 뒷유리, 램프, 짐칸 문 틈.
 *   막대(Rod)   자전거 프레임, 팔, 다리, 핸들.
 *   공(Ball)    헬멧. 사람이 탄 물체는 이 둥근 머리가 가장 먼저 읽힌다.
 *   바퀴        뒤에서는 접지면(Tread)이, 옆에서는 원판(Disc)이 보인다.
 *
 * 부품은 모델에 적힌 순서대로 그린다(뒤에서 본 기준으로 안쪽부터 바깥쪽으로).
 * 앞차는 거의 늘 뒤에서 보이므로 깊이 정렬보다 이 편이 안정적이다.
 *
 * 색은 HudView 의 원칙을 따른다. 물체는 회색 하나로 두고 명암으로만 모양을 낸다.
 * 램프는 평소에 차체보다 어두운 회색이고, 급감속할 때만 위험색으로 켜진다.
 * 검은색은 투사되지 않으므로 유리와 타이어처럼 어두운 부분은 "뚫린 곳"으로 보인다.
 * 그 효과를 일부러 쓴다(뒷유리가 비쳐 보여야 승용차로 읽힌다).
 *
 * 좌표: 모델은 뒤범퍼 바닥 중앙이 원점, x 앞, y 오른쪽(+), z 위, 단위 m.
 */
final class VehicleArt {

  static final int KIND_TRUCK = 2;
  static final int KIND_CAR = 3;
  static final int KIND_MOTORCYCLE = 4;
  static final int KIND_BICYCLE = 5;

  /** 화면 크기 기준이 되는 차 반폭(m). 종류와 무관하게 승용차 폭으로 맞춘다. */
  static final float REF_HW = 0.93f;

  private static final int COL_DANGER = Color.rgb(255, 60, 60);

  // 부품의 바탕 밝기(1 = 차체). 실제 회색은 면 방향에 따른 명암을 곱해 정한다.
  private static final float T_BODY = 1.00f;
  private static final float T_RIDER = 0.92f;
  private static final float T_HELMET = 1.00f;
  private static final float T_GLASS = 0.40f;
  private static final float T_LAMP = 0.66f;
  private static final float T_TRIM = 0.58f;
  private static final float T_TIRE = 0.26f;
  private static final float T_HUB = 0.80f;
  private static final float T_FRAME = 0.88f;

  /** 가장 밝은 면의 회색. */
  private static final float MAX_GRAY = 245f;
  /** 차체 면은 이보다 어둡게 하지 않는다. 콤바이너에서 사라진다. */
  private static final float MIN_BODY_GRAY = 104f;

  // 빛은 위에서, 살짝 뒤(우리 쪽)에서 온다. 그래야 늘 보이는 뒷면이 적당히 밝다.
  private static final float LX = -0.45f, LY = 0f, LZ = 0.89f;

  // 면 번호
  static final int REAR = 0, FRONT = 1, LEFT = 2, RIGHT = 3, TOP = 4;

  // ---- 부품 ----

  abstract static class Part {}

  /** 면 위에 얹는 무늬. u 는 면의 가로(뒷면이면 왼쪽→오른쪽), v 는 아래→위. */
  static final class Decal {
    final int face;
    final float u0, u1, v0, v1, tone;
    final boolean lamp;

    Decal(int face, float u0, float u1, float v0, float v1, float tone, boolean lamp) {
      this.face = face; this.u0 = u0; this.u1 = u1; this.v0 = v0; this.v1 = v1;
      this.tone = tone; this.lamp = lamp;
    }
  }

  static final class Box extends Part {
    /** 꼭짓점 8개. 0~3 바닥(뒤왼, 뒤오, 앞오, 앞왼), 4~7 윗면(같은 순서). */
    final float[][] v = new float[8][];
    final float[] faceTone = new float[5];
    final float round;
    final float cx, cy, cz;
    Decal[] decals = new Decal[0];
    /** 접지면만 그린다(바퀴). 옆면은 원판이 대신한다. */
    boolean treadOnly;
    /** 면을 그리기 전에 둥근 덩어리를 깐다. 면 사이 틈이 비지 않게. */
    boolean blob = true;

    /**
     * @param r0 r1 바닥 앞뒤 x   @param w0 바닥 반폭   @param z0 바닥 높이
     * @param t0 t1 윗면 앞뒤 x   @param w1 윗면 반폭   @param z1 윗면 높이
     * @param yc 좌우 중심        @param round 모서리 반지름(m)
     */
    Box(float r0, float r1, float w0, float z0, float t0, float t1, float w1, float z1,
        float yc, float tone, float round) {
      v[0] = new float[] {r0, yc - w0, z0};
      v[1] = new float[] {r0, yc + w0, z0};
      v[2] = new float[] {r1, yc + w0, z0};
      v[3] = new float[] {r1, yc - w0, z0};
      v[4] = new float[] {t0, yc - w1, z1};
      v[5] = new float[] {t0, yc + w1, z1};
      v[6] = new float[] {t1, yc + w1, z1};
      v[7] = new float[] {t1, yc - w1, z1};
      for (int i = 0; i < 5; i++) {
        faceTone[i] = tone;
      }
      this.round = round;
      this.cx = (r0 + r1 + t0 + t1) * 0.25f;
      this.cy = yc;
      this.cz = (z0 + z1) * 0.5f;
    }

    Box tone(int face, float t) {
      faceTone[face] = t;
      return this;
    }

    Box decals(Decal... d) {
      decals = d;
      return this;
    }
  }

  /** 면 번호별 꼭짓점. 첫 점에서 둘째 점이 u, 넷째 점이 v 방향. */
  private static final int[][] FACES = {
      {0, 1, 5, 4},   // 뒷면
      {3, 2, 6, 7},   // 앞면
      {0, 3, 7, 4},   // 왼쪽(뒤→앞)
      {1, 2, 6, 5},   // 오른쪽(뒤→앞)
      {4, 5, 6, 7},   // 윗면(왼→오, 뒤→앞)
  };

  static final class Rod extends Part {
    final float[] a, b;
    final float w, tone;

    Rod(float ax, float ay, float az, float bx, float by, float bz, float w, float tone) {
      this.a = new float[] {ax, ay, az};
      this.b = new float[] {bx, by, bz};
      this.w = w;
      this.tone = tone;
    }
  }

  static final class Ball extends Part {
    final float x, y, z, r, tone;

    Ball(float x, float y, float z, float r, float tone) {
      this.x = x; this.y = y; this.z = z; this.r = r; this.tone = tone;
    }
  }

  /** 옆에서 보이는 바퀴 원판. ring 이면 테만 그린다(자전거). */
  static final class Disc extends Part {
    final float ax, yc, hw, r;
    final boolean ring;

    Disc(float ax, float yc, float hw, float r, boolean ring) {
      this.ax = ax; this.yc = yc; this.hw = hw; this.r = r; this.ring = ring;
    }
  }

  /** 여러 상자를 한 덩어리로 잇는 바닥. 차체와 캐빈 사이가 끊겨 보이지 않게. */
  static final class Hull extends Part {
    final float[][] pts;
    final float round;

    Hull(float round, Box... boxes) {
      pts = new float[boxes.length * 8][];
      int n = 0;
      for (Box b : boxes) {
        for (float[] q : b.v) {
          pts[n++] = q;
        }
      }
      this.round = round;
    }
  }

  /** 접지면(뒤에서 보이는 타이어). 옆면은 Disc 가 그린다. */
  static Box tread(float ax, float yc, float hw, float r, float tone) {
    Box b = new Box(ax - r * 0.80f, ax + r * 0.80f, hw, 0f, ax - r * 0.80f, ax + r * 0.80f, hw, r * 1.6f,
        yc, tone, r * 0.6f);
    b.treadOnly = true;
    b.blob = false;
    return b;
  }

  static final class Model {
    final float l, hw;
    final Part[] parts;

    Model(float l, float hw, Part... parts) {
      this.l = l; this.hw = hw; this.parts = parts;
    }
  }

  // ---- 모델 ----

  /**
   * 승용차: 중형 SUV. 길이 4.6, 폭 1.86, 높이 1.62m.
   * 뒤에서 읽히는 것은 세 가지다. 어두운 뒷유리(C 필러가 양옆을 막는다), 양 끝의
   * 램프와 그 사이를 잇는 띠, 차체 아래로 나온 두 바퀴.
   */
  static final Model CAR = car();

  private static Model car() {
    float hw = 0.93f;
    Box body = new Box(0.06f, 4.52f, 0.88f, 0.24f, 0f, 4.60f, hw, 0.92f, 0f, T_BODY, 0.16f)
        .decals(
            // 램프: 양 끝 덩어리와 그 사이를 잇는 가는 띠
            new Decal(REAR, 0.03f, 0.25f, 0.60f, 0.84f, T_LAMP, true),
            new Decal(REAR, 0.75f, 0.97f, 0.60f, 0.84f, T_LAMP, true),
            new Decal(REAR, 0.25f, 0.75f, 0.70f, 0.77f, T_LAMP, true),
            // 번호판 자리
            new Decal(REAR, 0.38f, 0.62f, 0.28f, 0.48f, T_TRIM, false),
            // 옆 유리 아래 몰딩 대신 문 아래 띠
            new Decal(LEFT, 0.18f, 0.84f, 0.08f, 0.20f, T_TRIM, false),
            new Decal(RIGHT, 0.18f, 0.84f, 0.08f, 0.20f, T_TRIM, false));
    body.blob = false;
    Box cabin = new Box(0.42f, 3.45f, 0.84f, 0.92f, 0.86f, 2.95f, 0.68f, 1.62f, 0f, T_BODY, 0.12f)
        .decals(
            new Decal(REAR, 0.14f, 0.86f, 0.18f, 0.86f, T_GLASS, false),
            new Decal(FRONT, 0.10f, 0.90f, 0.12f, 0.88f, T_GLASS, false),
            // 옆 유리: 앞문, 뒷문, 쪽창
            new Decal(LEFT, 0.10f, 0.36f, 0.16f, 0.84f, T_GLASS, false),
            new Decal(LEFT, 0.40f, 0.66f, 0.16f, 0.84f, T_GLASS, false),
            new Decal(LEFT, 0.70f, 0.90f, 0.16f, 0.84f, T_GLASS, false),
            new Decal(RIGHT, 0.10f, 0.36f, 0.16f, 0.84f, T_GLASS, false),
            new Decal(RIGHT, 0.40f, 0.66f, 0.16f, 0.84f, T_GLASS, false),
            new Decal(RIGHT, 0.70f, 0.90f, 0.16f, 0.84f, T_GLASS, false));
    cabin.blob = false;
    float r = 0.36f, tw = 0.13f, ty = hw - tw - 0.05f;
    return new Model(4.6f, hw,
        tread(3.75f, -ty, tw, r, T_TIRE), tread(3.75f, ty, tw, r, T_TIRE),
        tread(0.88f, -ty, tw, r, T_TIRE), tread(0.88f, ty, tw, r, T_TIRE),
        new Hull(0.30f, body, cabin),
        body, cabin,
        new Disc(0.88f, -ty, tw, r, false), new Disc(0.88f, ty, tw, r, false),
        new Disc(3.75f, -ty, tw, r, false), new Disc(3.75f, ty, tw, r, false));
  }

  /**
   * 트럭/버스: 높은 짐칸 + 앞쪽 낮은 운전석. 길이 8.5, 폭 2.5, 높이 3.3m.
   * 뒤에서는 짐칸 문이 보인다. 가운데 틈과 잠금 막대 두 줄, 아래 모서리 램프,
   * 범퍼 바(언더런 가드), 복륜. 옆에서는 짐칸보다 낮은 운전석과 창이 보인다.
   * 순정 ACC 가 버스를 따로 구분하지 않아 버스도 이 모양이다.
   */
  static final Model TRUCK = truck();

  private static Model truck() {
    float hw = 1.25f;
    Box cargo = new Box(0.25f, 6.30f, hw, 0.80f, 0.25f, 6.30f, hw, 3.30f, 0f, T_BODY, 0.10f)
        .decals(
            new Decal(REAR, 0.493f, 0.507f, 0.04f, 0.97f, T_GLASS, false),
            new Decal(REAR, 0.245f, 0.265f, 0.06f, 0.95f, T_TRIM, false),
            new Decal(REAR, 0.735f, 0.755f, 0.06f, 0.95f, T_TRIM, false),
            new Decal(REAR, 0.03f, 0.97f, 0.955f, 0.985f, T_TRIM, false),
            new Decal(LEFT, 0.02f, 0.98f, 0.03f, 0.07f, T_TRIM, false),
            new Decal(RIGHT, 0.02f, 0.98f, 0.03f, 0.07f, T_TRIM, false));
    // 범퍼 바: 짐칸 뒤 아래에 가로로. 램프가 여기 붙는다.
    Box bar = new Box(0f, 0.30f, 1.15f, 0.42f, 0f, 0.30f, 1.15f, 0.70f, 0f, T_BODY, 0.05f)
        .decals(
            new Decal(REAR, 0.02f, 0.22f, 0.12f, 0.88f, T_LAMP, true),
            new Decal(REAR, 0.78f, 0.98f, 0.12f, 0.88f, T_LAMP, true),
            new Decal(REAR, 0.40f, 0.60f, 0.20f, 0.80f, T_TRIM, false));
    bar.blob = false;
    Box cab = new Box(6.45f, 8.50f, 1.20f, 0.70f, 6.55f, 8.05f, 1.12f, 2.80f, 0f, T_BODY, 0.18f)
        .decals(
            new Decal(FRONT, 0.06f, 0.94f, 0.55f, 0.92f, T_GLASS, false),
            new Decal(LEFT, 0.50f, 0.93f, 0.55f, 0.90f, T_GLASS, false),
            new Decal(RIGHT, 0.50f, 0.93f, 0.55f, 0.90f, T_GLASS, false));
    float r = 0.50f, tw = 0.30f, ty = hw - tw - 0.02f, fw = 0.16f, fy = hw - fw - 0.08f;
    return new Model(8.5f, hw,
        tread(7.35f, -fy, fw, r, T_TIRE), tread(7.35f, fy, fw, r, T_TIRE),
        cab,
        tread(1.70f, -ty, tw, r, T_TIRE), tread(1.70f, ty, tw, r, T_TIRE),
        cargo, bar,
        new Disc(1.70f, -ty, tw, r, false), new Disc(1.70f, ty, tw, r, false),
        new Disc(7.35f, -fy, fw, r, false), new Disc(7.35f, fy, fw, r, false));
  }

  /**
   * 오토바이: 몸을 숙인 사람 + 둥근 헬멧, 가운데 바퀴 한 줄, 좁은 꼬리.
   * 뒤에서는 헬멧, 어깨에서 핸들로 뻗은 팔, 꼬리 램프가 읽힌다. 자전거와는
   * 꼬리와 엔진 덩어리, 낮은 자세로 갈린다.
   */
  static final Model MOTORCYCLE = motorcycle();

  private static Model motorcycle() {
    float r = 0.31f;
    Box engine = new Box(0.70f, 1.55f, 0.17f, 0.32f, 0.85f, 1.45f, 0.19f, 0.95f, 0f, T_BODY, 0.10f);
    Box tail = new Box(0.12f, 0.90f, 0.08f, 0.62f, 0.05f, 0.90f, 0.15f, 0.90f, 0f, T_BODY, 0.07f)
        .decals(new Decal(REAR, 0.12f, 0.88f, 0.45f, 0.85f, T_LAMP, true));
    Box hips = new Box(0.52f, 1.15f, 0.19f, 0.86f, 0.55f, 1.10f, 0.20f, 1.06f, 0f, T_RIDER, 0.09f);
    Box torso = new Box(0.55f, 0.88f, 0.18f, 1.02f, 0.82f, 1.10f, 0.23f, 1.47f, 0f, T_RIDER, 0.10f);
    return new Model(2.1f, 0.42f,
        tread(1.78f, 0f, 0.07f, r, T_TIRE),
        new Rod(1.78f, -0.07f, 0.33f, 1.52f, -0.08f, 1.00f, 0.05f, T_FRAME),
        new Rod(1.78f, 0.07f, 0.33f, 1.52f, 0.08f, 1.00f, 0.05f, T_FRAME),
        new Rod(1.48f, -0.38f, 1.06f, 1.48f, 0.38f, 1.06f, 0.04f, T_FRAME),
        engine,
        tread(0.33f, 0f, 0.09f, r, T_TIRE),
        // 다리: 무릎에서 발판으로
        new Rod(1.12f, -0.22f, 0.98f, 0.92f, -0.20f, 0.46f, 0.11f, T_RIDER),
        new Rod(1.12f, 0.22f, 0.98f, 0.92f, 0.20f, 0.46f, 0.11f, T_RIDER),
        // 팔: 어깨에서 손잡이로. 몸통보다 먼저 그려 등 뒤로 지나가 보이지 않게 한다.
        new Rod(0.98f, -0.21f, 1.42f, 1.46f, -0.34f, 1.08f, 0.09f, T_RIDER),
        new Rod(0.98f, 0.21f, 1.42f, 1.46f, 0.34f, 1.08f, 0.09f, T_RIDER),
        hips, tail, torso,
        new Ball(1.02f, 0f, 1.66f, 0.155f, T_HELMET),
        new Disc(0.33f, 0f, 0.09f, r, false),
        new Disc(1.78f, 0f, 0.07f, r, false));
  }

  /**
   * 자전거: 가는 테 두 개와 다이아몬드 프레임, 그 위에 선 듯 앉은 사람.
   * 뒤에서는 헬멧, 좌우로 갈라진 다리(한쪽 페달은 위, 한쪽은 아래), 가는 바퀴가
   * 읽힌다. 몸통이 차체 없이 공중에 있어 오토바이와 바로 갈린다.
   */
  static final Model BICYCLE = bicycle();

  private static Model bicycle() {
    float r = 0.34f, hub = r;
    float bbX = 0.82f, bbZ = 0.30f, seatX = 0.66f, seatZ = 0.92f, headX = 1.24f, headZ = 0.92f;
    float fw = 0.035f;
    Box torso = new Box(0.60f, 0.86f, 0.15f, 0.98f, 0.86f, 1.06f, 0.20f, 1.45f, 0f, T_RIDER, 0.09f);
    Box saddle = new Box(0.56f, 0.80f, 0.07f, 0.92f, 0.56f, 0.80f, 0.09f, 0.98f, 0f, T_RIDER, 0.03f);
    saddle.blob = false;
    Box lamp = new Box(0.40f, 0.44f, 0.035f, 0.70f, 0.40f, 0.44f, 0.035f, 0.80f, 0f, T_LAMP, 0.01f)
        .decals(new Decal(REAR, 0f, 1f, 0f, 1f, T_LAMP, true));
    lamp.blob = false;
    return new Model(1.75f, 0.30f,
        tread(1.42f, 0f, 0.025f, r, T_FRAME),
        tread(0.34f, 0f, 0.025f, r, T_FRAME),
        // 프레임
        new Rod(0.34f, 0f, hub, bbX, 0f, bbZ, fw, T_FRAME),
        new Rod(0.34f, 0f, hub, seatX, 0f, seatZ, fw, T_FRAME),
        new Rod(bbX, 0f, bbZ, seatX, 0f, seatZ, fw, T_FRAME),
        new Rod(bbX, 0f, bbZ, headX, 0f, headZ - 0.08f, fw, T_FRAME),
        new Rod(seatX, 0f, seatZ - 0.04f, headX, 0f, headZ, fw, T_FRAME),
        new Rod(headX, 0f, headZ + 0.12f, 1.42f, 0f, hub, fw, T_FRAME),
        new Rod(1.20f, -0.24f, 1.06f, 1.20f, 0.24f, 1.06f, fw, T_FRAME),
        lamp,
        // 다리: 왼발은 위, 오른발은 아래 페달. 엉덩이 → 무릎 → 발.
        new Rod(0.72f, -0.11f, 0.98f, 1.00f, -0.14f, 0.80f, 0.11f, T_RIDER),
        new Rod(1.00f, -0.14f, 0.80f, 0.96f, -0.12f, 0.42f, 0.09f, T_RIDER),
        new Rod(0.72f, 0.11f, 0.98f, 0.94f, 0.14f, 0.62f, 0.11f, T_RIDER),
        new Rod(0.94f, 0.14f, 0.62f, 0.72f, 0.12f, 0.18f, 0.09f, T_RIDER),
        new Rod(0.98f, -0.19f, 1.40f, 1.20f, -0.22f, 1.07f, 0.07f, T_RIDER),
        new Rod(0.98f, 0.19f, 1.40f, 1.20f, 0.22f, 1.07f, 0.07f, T_RIDER),
        saddle, torso,
        new Ball(1.06f, 0f, 1.62f, 0.135f, T_HELMET),
        new Disc(0.34f, 0f, 0.025f, r, true),
        new Disc(1.42f, 0f, 0.025f, r, true));
  }

  static Model modelFor(int kind) {
    switch (kind) {
      case KIND_TRUCK: return TRUCK;
      case KIND_MOTORCYCLE: return MOTORCYCLE;
      case KIND_BICYCLE: return BICYCLE;
      default: return CAR;
    }
  }

  // ---- 그리기 ----

  private final Projection proj;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final android.graphics.RectF bounds = new android.graphics.RectF();
  private final float[] hx = new float[32];
  private final float[] hy = new float[32];
  private final int[] hIdx = new int[32];
  private final int[] hOut = new int[66];
  private final float[] sx = new float[8];
  private final float[] sy = new float[8];
  private final float[] q = new float[3];
  /** 모서리 효과는 반지름(px)별로 한 번만 만든다. 매 프레임 수백 개를 새로 만들지 않게. */
  private final CornerPathEffect[] corners = new CornerPathEffect[129];

  // 지금 그리는 물체
  private float carD, carLat, carAx, carAy, carK, carCos = 1f, carSin = 0f, camH;
  private boolean braking;
  private float top;

  VehicleArt(Projection proj) {
    this.proj = proj;
  }

  /**
   * 물체 하나를 그린다.
   *
   * @param kind    콤마가 보내는 물체 종류(k)
   * @param d       전방 거리(m)  @param lat 횡위치(m, 오른쪽 +)
   * @param heading 도로 방향(rad)
   * @param target  승용차 폭이 차지할 화면 픽셀. 실제 원근보다 작거나 크면 뒤범퍼 바닥
   *                중앙을 기준으로 통째로 키우거나 줄인다
   * @param braking 급감속. 램프만 위험색으로 켠다
   * @return 그린 모양의 가장 위 y. 거리 글자를 그 위에 둔다
   */
  float draw(Canvas canvas, int kind, float d, float lat, float heading, float target, boolean braking) {
    Model m = modelFor(kind);
    carD = d;
    carLat = lat;
    carAx = proj.screenX(d, lat);
    carAy = proj.screenY(d);
    carK = target / proj.scale(d, REF_HW * 2f);
    carCos = (float) Math.cos(heading);
    carSin = (float) Math.sin(heading);
    camH = proj.cameraHeight();
    this.braking = braking;
    top = carAy;
    paint.setStyle(Paint.Style.FILL);
    for (Part p : m.parts) {
      if (p instanceof Box) {
        drawBox(canvas, (Box) p);
      } else if (p instanceof Rod) {
        drawRod(canvas, (Rod) p);
      } else if (p instanceof Ball) {
        drawBall(canvas, (Ball) p);
      } else if (p instanceof Disc) {
        drawDisc(canvas, (Disc) p);
      } else if (p instanceof Hull) {
        drawHull(canvas, (Hull) p);
      }
    }
    paint.setPathEffect(null);
    paint.setShader(null);
    return top;
  }

  // 모델 좌표 → 세계(차량 기준) 좌표
  private float wx(float x, float y) {
    return carD + x * carCos - y * carSin;
  }

  private float wy(float x, float y) {
    return carLat + x * carSin + y * carCos;
  }

  private float px(float x, float y) {
    return carAx + (proj.screenX(wx(x, y), wy(x, y)) - carAx) * carK;
  }

  private float py(float x, float y, float z) {
    float v = carAy + (proj.screenY(wx(x, y), z) - carAy) * carK;
    if (v < top) {
      top = v;
    }
    return v;
  }

  /** 모델 길이(m) → 화면 픽셀. 모서리 반지름, 막대 굵기에 쓴다. */
  private float pxLen(float meters) {
    return proj.scale(carD, meters) * carK;
  }

  /**
   * 면이 우리 쪽을 향하는지. 면 위의 점 p 와 바깥 법선 n(모델 좌표)으로 판단한다.
   * 카메라는 세계 원점, 높이 camH 에 있다.
   */
  private boolean facing(float x, float y, float z, float nx, float ny, float nz) {
    float wnx = nx * carCos - ny * carSin;
    float wny = nx * carSin + ny * carCos;
    return wnx * wx(x, y) + wny * wy(x, y) + nz * (z - camH) < 0f;
  }

  /** 면 법선 방향의 밝기(0~1). 반 램버트라 빛 반대편도 아주 어둡지는 않다. */
  private static float light(float nx, float ny, float nz) {
    float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
    if (len < 1e-6f) {
      return 0.8f;
    }
    float ndl = (nx * LX + ny * LY + nz * LZ) / len;
    float hl = 0.5f + 0.5f * ndl;
    return 0.42f + 0.58f * hl;
  }

  private CornerPathEffect corner(float radiusPx) {
    int r = Math.max(1, Math.min(corners.length - 1, Math.round(radiusPx * 2f)));
    if (corners[r] == null) {
      corners[r] = new CornerPathEffect(r * 0.5f);
    }
    return corners[r];
  }

  private static int gray(float g, boolean body) {
    int v = Math.round(Math.max(body ? MIN_BODY_GRAY : 0f, Math.min(255f, g)));
    return Color.rgb(v, v, v);
  }

  private void drawBox(Canvas canvas, Box b) {
    if (b.blob) {
      // 면을 작게 둥글리면 면 사이에 틈이 생긴다. 상자 전체를 크게 둥글린 덩어리를
      // 먼저 깔아 그 틈으로 비치게 한다.
      for (int i = 0; i < 8; i++) {
        hx[i] = px(b.v[i][0], b.v[i][1]);
        hy[i] = py(b.v[i][0], b.v[i][1], b.v[i][2]);
        hIdx[i] = i;
      }
      hullPath(8);
      paint.setPathEffect(corner(pxLen(b.round * 1.6f)));
      float g = MAX_GRAY * b.faceTone[REAR];
      fill(canvas, gray(g * 0.84f, true), gray(g * 0.50f, true));
    }
    for (int f = 0; f < 5; f++) {
      if (b.treadOnly && f != REAR && f != FRONT) {
        continue;
      }
      int[] ix = FACES[f];
      float[] p0 = b.v[ix[0]], p1 = b.v[ix[1]], p3 = b.v[ix[3]], p2 = b.v[ix[2]];
      float ux = p1[0] - p0[0], uy = p1[1] - p0[1], uz = p1[2] - p0[2];
      float vx = p3[0] - p0[0], vy = p3[1] - p0[1], vz = p3[2] - p0[2];
      float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
      if (nx * nx + ny * ny + nz * nz < 1e-8f) {
        // u 변이 한 점으로 모인 면(폭 0)은 v 와 반대 변으로 다시 잰다.
        ux = p2[0] - p3[0]; uy = p2[1] - p3[1]; uz = p2[2] - p3[2];
        nx = uy * vz - uz * vy; ny = uz * vx - ux * vz; nz = ux * vy - uy * vx;
        if (nx * nx + ny * ny + nz * nz < 1e-8f) {
          continue;
        }
      }
      float fcx = (p0[0] + p1[0] + p2[0] + p3[0]) * 0.25f;
      float fcy = (p0[1] + p1[1] + p2[1] + p3[1]) * 0.25f;
      float fcz = (p0[2] + p1[2] + p2[2] + p3[2]) * 0.25f;
      if (nx * (fcx - b.cx) + ny * (fcy - b.cy) + nz * (fcz - b.cz) < 0f) {
        nx = -nx; ny = -ny; nz = -nz;
      }
      if (!facing(fcx, fcy, fcz, nx, ny, nz)) {
        continue;
      }
      faceDraw(canvas, b, f, nx, ny, nz);
    }
  }

  private void faceDraw(Canvas canvas, Box b, int f, float nx, float ny, float nz) {
    int[] ix = FACES[f];
    float tone = b.faceTone[f];
    float lit = light(nx, ny, nz) * MAX_GRAY * tone;
    boolean horizontal = Math.abs(nz) > 0.9f * (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
    path.reset();
    for (int i = 0; i < 4; i++) {
      float[] p = b.v[ix[i]];
      float x = px(p[0], p[1]), y = py(p[0], p[1], p[2]);
      if (i == 0) {
        path.moveTo(x, y);
      } else {
        path.lineTo(x, y);
      }
    }
    path.close();
    paint.setPathEffect(corner(pxLen(b.round)));
    boolean body = tone >= T_TIRE + 0.01f;
    if (horizontal || b.treadOnly) {
      fill(canvas, gray(lit, body), gray(lit, body));
    } else {
      fill(canvas, gray(lit * 1.04f, body), gray(lit * 0.70f, body));
    }
    for (Decal dc : b.decals) {
      if (dc.face != f) {
        continue;
      }
      decal(canvas, b, ix, dc, nx, ny, nz);
    }
  }

  private void decal(Canvas canvas, Box b, int[] ix, Decal dc, float nx, float ny, float nz) {
    float[] p0 = b.v[ix[0]], p1 = b.v[ix[1]], p2 = b.v[ix[2]], p3 = b.v[ix[3]];
    path.reset();
    float[][] uv = {{dc.u0, dc.v0}, {dc.u1, dc.v0}, {dc.u1, dc.v1}, {dc.u0, dc.v1}};
    float minEdge = Float.MAX_VALUE;
    float lx = 0, ly = 0, fx = 0, fy = 0;
    for (int i = 0; i < 4; i++) {
      float u = uv[i][0], v = uv[i][1];
      for (int k = 0; k < 3; k++) {
        float a = p0[k] + (p1[k] - p0[k]) * u;
        float c = p3[k] + (p2[k] - p3[k]) * u;
        q[k] = a + (c - a) * v;
      }
      float x = px(q[0], q[1]), y = py(q[0], q[1], q[2]);
      if (i == 0) {
        path.moveTo(x, y);
        fx = x; fy = y;
      } else {
        path.lineTo(x, y);
        minEdge = Math.min(minEdge, (float) Math.hypot(x - lx, y - ly));
      }
      lx = x; ly = y;
    }
    minEdge = Math.min(minEdge, (float) Math.hypot(fx - lx, fy - ly));
    path.close();
    paint.setPathEffect(corner(Math.max(0.5f, minEdge * 0.35f)));
    if (dc.lamp && braking) {
      fill(canvas, COL_DANGER, COL_DANGER);
    } else {
      // 무늬는 작아서 명암을 넣어도 안 보인다. 단색으로 둔다.
      int c = gray(light(nx, ny, nz) * MAX_GRAY * dc.tone, false);
      fill(canvas, c, c);
    }
  }

  private void drawHull(Canvas canvas, Hull h) {
    int n = 0;
    for (float[] p : h.pts) {
      hx[n] = px(p[0], p[1]);
      hy[n] = py(p[0], p[1], p[2]);
      hIdx[n] = n;
      n++;
    }
    hullPath(n);
    paint.setPathEffect(corner(pxLen(h.round)));
    fill(canvas, gray(MAX_GRAY * 0.86f, true), gray(MAX_GRAY * 0.46f, true));
  }

  private void drawRod(Canvas canvas, Rod r) {
    float ax = px(r.a[0], r.a[1]), ay = py(r.a[0], r.a[1], r.a[2]);
    float bx = px(r.b[0], r.b[1]), by = py(r.b[0], r.b[1], r.b[2]);
    float w = Math.max(1.5f, pxLen(r.w));
    paint.setPathEffect(null);
    paint.setShader(null);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(w);
    // 막대는 위가 밝다. 기울기에 따라 조금 어둡게.
    float dz = Math.abs(r.b[2] - r.a[2]);
    float len = (float) Math.sqrt(sq(r.b[0] - r.a[0]) + sq(r.b[1] - r.a[1]) + sq(dz));
    float g = MAX_GRAY * r.tone * (0.78f + 0.14f * (1f - dz / Math.max(1e-4f, len)));
    paint.setColor(gray(g, true));
    canvas.drawLine(ax, ay, bx, by, paint);
    paint.setStyle(Paint.Style.FILL);
  }

  private void drawBall(Canvas canvas, Ball b) {
    float cx = px(b.x, b.y), cy = py(b.x, b.y, b.z);
    float r = pxLen(b.r);
    if (cy - r < top) {
      top = cy - r;
    }
    paint.setPathEffect(null);
    int hi = gray(MAX_GRAY * b.tone, true);
    int lo = gray(MAX_GRAY * b.tone * 0.55f, true);
    paint.setColor(Color.WHITE);
    paint.setShader(new RadialGradient(cx - r * 0.25f, cy - r * 0.40f, r * 1.45f, hi, lo,
        Shader.TileMode.CLAMP));
    canvas.drawCircle(cx, cy, r, paint);
    paint.setShader(null);
  }

  private void drawDisc(Canvas canvas, Disc w) {
    // 우리 쪽을 향한 바깥 옆면 하나만 보인다. 두 줄 바퀴(차)는 바깥쪽, 한 줄(이륜차)은 양쪽을 본다.
    for (int s = -1; s <= 1; s += 2) {
      if (w.yc != 0f && Math.signum(w.yc) != s) {
        continue;
      }
      float y = w.yc + s * w.hw;
      if (!facing(w.ax, y, w.r, 0f, s, 0f)) {
        continue;
      }
      if (w.ring) {
        circle(w.ax, y, w.r * 0.97f, w.r);
        paint.setPathEffect(null);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, pxLen(0.05f)));
        paint.setColor(gray(MAX_GRAY * T_FRAME * 0.85f, true));
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
      } else {
        paint.setPathEffect(null);
        circle(w.ax, y, w.r, w.r);
        fill(canvas, gray(MAX_GRAY * T_TIRE, false), gray(MAX_GRAY * T_TIRE, false));
        circle(w.ax, y, w.r * 0.58f, w.r);
        fill(canvas, gray(MAX_GRAY * T_HUB, true), gray(MAX_GRAY * T_HUB * 0.65f, true));
      }
    }
  }

  /** 옆면(y 고정) 위의 원. 중심 높이 zc. 원근 때문에 화면에서는 타원이 된다. */
  private void circle(float ax, float y, float r, float zc) {
    path.reset();
    for (int i = 0; i < 20; i++) {
      double t = i * Math.PI / 10;
      float x = ax + (float) (r * Math.cos(t));
      float z = zc + (float) (r * Math.sin(t));
      if (i == 0) {
        path.moveTo(px(x, y), py(x, y, z));
      } else {
        path.lineTo(px(x, y), py(x, y, z));
      }
    }
    path.close();
  }

  /** 위에서 아래로 top -> bottom 명암. 같은 색이면 셰이더를 만들지 않는다. */
  private void fill(Canvas canvas, int topCol, int bottomCol) {
    paint.setStyle(Paint.Style.FILL);
    if (topCol == bottomCol) {
      paint.setShader(null);
      paint.setColor(topCol);
    } else {
      path.computeBounds(bounds, true);
      paint.setColor(Color.WHITE);
      paint.setShader(new LinearGradient(0f, bounds.top, 0f, bounds.bottom, topCol, bottomCol,
          Shader.TileMode.CLAMP));
    }
    canvas.drawPath(path, paint);
    paint.setShader(null);
  }

  /** hx, hy 의 점 n 개로 볼록껍질을 만들어 path 에 담는다(모노톤 체인). */
  private void hullPath(int n) {
    for (int i = 1; i < n; i++) {
      int k = hIdx[i];
      int j = i - 1;
      while (j >= 0 && (hx[hIdx[j]] > hx[k] || (hx[hIdx[j]] == hx[k] && hy[hIdx[j]] > hy[k]))) {
        hIdx[j + 1] = hIdx[j];
        j--;
      }
      hIdx[j + 1] = k;
    }
    int m = 0;
    for (int i = 0; i < n; i++) {
      while (m >= 2 && cross(hOut[m - 2], hOut[m - 1], hIdx[i]) <= 0) {
        m--;
      }
      hOut[m++] = hIdx[i];
    }
    int lower = m + 1;
    for (int i = n - 2; i >= 0; i--) {
      while (m >= lower && cross(hOut[m - 2], hOut[m - 1], hIdx[i]) <= 0) {
        m--;
      }
      hOut[m++] = hIdx[i];
    }
    path.reset();
    path.moveTo(hx[hOut[0]], hy[hOut[0]]);
    for (int i = 1; i < m - 1; i++) {
      path.lineTo(hx[hOut[i]], hy[hOut[i]]);
    }
    path.close();
  }

  private float cross(int o, int a, int b) {
    return (hx[a] - hx[o]) * (hy[b] - hy[o]) - (hy[a] - hy[o]) * (hx[b] - hx[o]);
  }

  private static float sq(float v) {
    return v * v;
  }
}
