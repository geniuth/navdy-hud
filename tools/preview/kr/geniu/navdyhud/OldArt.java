package kr.geniu.navdyhud;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;

/** 미리보기 비교용: 재설계 전(eb72c38) 차량 그리기를 그대로 옮긴 것. */
final class OldArt {
  private static final int COL_DANGER = Color.rgb(255, 60, 60);
  private final Projection proj;
  OldArt(Projection proj) { this.proj = proj; }

  float draw(Canvas canvas, int kind, float d, float lat, float heading, float target, boolean braking) {

    // 실제 차폭을 그 거리에서의 픽셀로 환산하고, 너무 작거나 크면 뒤범퍼 바닥
    // 중앙을 기준으로 통째로 키우거나 줄인다. 모양과 원근은 그대로 둔다.
    float wpx = proj.scale(d, CAR_HW * 2f);
    Model m = modelFor(kind);
    carModel = m;
    carD = d;
    carLat = lat;
    carAx = proj.screenX(d, lat);
    carAy = proj.screenY(d);
    carK = target / wpx;
    // 차 한가운데 지점의 도로 방향으로 돌린다. 방향은 위치보다 천천히 따라간다.
    carCos = (float) Math.cos(heading);
    carSin = (float) Math.sin(heading);

    // 켜고 끄는 판단은 Scene 이 한다(기준 근처에서 깜빡이지 않게).

    // 옆면은 우리 쪽을 향한 것만 보인다. 정면에 있으면 양쪽 다 안 보인다.
    // 차가 돌아가 있으면 차 축 기준 횡위치로 따진다. 커브의 앞차는 차선 한가운데
    // 있어도 옆면이 보인다.
    float side = lat * carCos - d * carSin;
    float sideY = 0f;
    if (side + m.hw < -0.05f) {
      sideY = m.hw;
    } else if (side - m.hw > 0.05f) {
      sideY = -m.hw;
    }

    // 0. 뒷바퀴. 뒤범퍼 아래로 보이는 부분만 필요하므로 차체보다 먼저 깔고
    //    차체가 위를 덮게 한다. 바퀴 뒷면(차축 - 반지름)에 놓는다.
    shade.setPathEffect(new CornerPathEffect(target * 0.05f));
    float tx = m.axleRear - m.wheelR;
    for (int s = -1; s <= 1; s += 2) {
      // 이륜차는 가운데 바퀴 하나를 양쪽 반씩으로 그린다.
      float in = m.singleTrack ? 0f : s * (m.hw - m.tireW - 0.06f);
      float out = m.singleTrack ? s * m.tireW * 0.5f : s * (m.hw - 0.06f);
      face(carPath, tx, in, 0f, tx, out, 0f, tx, out, m.z0 + 0.10f, tx, in, m.z0 + 0.10f);
      fillShaded(canvas, carPath, SH_TIRE, SH_TIRE);
    }

    // 1. 덩어리
    float hullTop = hull(carPath);
    shade.setPathEffect(new CornerPathEffect(target * 0.20f));
    fillShaded(canvas, carPath, SH_HULL_TOP, SH_HULL_BOTTOM);

    shade.setPathEffect(new CornerPathEffect(target * 0.13f));
    // 2. 데크(트렁크/보닛 윗면)
    face(carPath, 0, -m.hw, m.z1, 0, m.hw, m.z1, m.l, m.hw, m.z1, m.l, -m.hw, m.z1);
    fillShaded(canvas, carPath, SH_DECK, SH_DECK);
    // 3. 차체 옆면
    if (sideY != 0f) {
      face(carPath, 0, sideY, m.z0, m.l, sideY, m.z0, m.l, sideY, m.z1, 0, sideY, m.z1);
      fillShaded(canvas, carPath, SH_SIDE_TOP, SH_SIDE_BOTTOM);
      // 옆면 바퀴. 타이어는 어둡게, 휠은 밝게 두어 작은 크기에서도 원으로 읽힌다.
      // 옆면보다 살짝 바깥에 놓아 차체 색에 묻히지 않게 한다.
      float wy = sideY * 1.01f;
      shade.setPathEffect(null);
      for (float ax : m.axles) {
        wheel(carPath, ax, wy, m.wheelR);
        fillShaded(canvas, carPath, SH_TIRE, SH_TIRE);
        wheel(carPath, ax, wy, m.wheelR * 0.55f);
        fillShaded(canvas, carPath, SH_HUB_TOP, SH_HUB_BOTTOM);
      }
      shade.setPathEffect(new CornerPathEffect(target * 0.13f));
    }
    // 4. 차체 뒷면
    face(carPath, 0, -m.hw, m.z0, 0, m.hw, m.z0, 0, m.hw, m.z1, 0, -m.hw, m.z1);
    fillShaded(canvas, carPath, SH_REAR_TOP, SH_REAR_BOTTOM);
    // 5. 캐빈 옆면
    if (sideY != 0f) {
      float s = Math.signum(sideY);
      face(carPath, m.cabX0, s * m.cabHw, m.z1, m.cabX1, s * m.cabHw, m.z1,
          m.cabTx1, s * m.roofHw, m.roofZ, m.cabTx0, s * m.roofHw, m.roofZ);
      fillShaded(canvas, carPath, SH_CAB_SIDE_TOP, SH_CAB_SIDE_BOTTOM);
    }
    // 6. 캐빈 뒷면(누운 뒷유리 자리)
    face(carPath, m.cabX0, -m.cabHw, m.z1, m.cabX0, m.cabHw, m.z1,
        m.cabTx0, m.roofHw, m.roofZ, m.cabTx0, -m.roofHw, m.roofZ);
    fillShaded(canvas, carPath, SH_CAB_REAR_TOP, SH_CAB_REAR_BOTTOM);
    // 7. 지붕
    face(carPath, m.cabTx0, -m.roofHw, m.roofZ, m.cabTx0, m.roofHw, m.roofZ,
        m.cabTx1, m.roofHw, m.roofZ, m.cabTx1, -m.roofHw, m.roofZ);
    fillShaded(canvas, carPath, SH_ROOF, SH_ROOF);
    // 8. 급감속 램프 띠
    if (braking) {
      shade.setPathEffect(new CornerPathEffect(target * 0.04f));
      face(carPath, 0, -m.lampHw, m.lampZ0, 0, m.lampHw, m.lampZ0,
          0, m.lampHw, m.lampZ1, 0, -m.lampHw, m.lampZ1);
      fillShaded(canvas, carPath, COL_DANGER, COL_DANGER);
    }
    shade.setPathEffect(null);
    return hullTop;
  }

  // ---- 차량 3D 모델 ----
  // 뒤범퍼 바닥 중앙이 원점. x 는 앞, y 는 좌우, z 는 위(m).
  // 비율은 중형 SUV. 창문과 바퀴는 그리지 않는다(테슬라 시각화와 같은 추상도).
  // 캐빈을 차체 폭에 가깝게, 뒷경사를 길게 두어 차체와 한 덩어리로 이어지게 한다.

  /**
   * 물체 종류별 3D 모델. 뒤범퍼 바닥 중앙이 원점, 단위 m.
   * 차체(z0~z1 상자) 위에 캐빈(밑변 cabX0~cabX1, 지붕 cabTx0~cabTx1, 높이 roofZ)을 얹는
   * 같은 구조로 승용차, 트럭, 이륜차를 모두 그린다. 이륜차의 "캐빈"은 탄 사람이다.
   * 콤마가 보내는 k: 2 트럭(버스 포함, 순정 ACC 가 구분하지 않는다), 3 승용차,
   * 4 오토바이, 5 자전거. 그 밖에는 승용차로 그린다.
   */
  static final class Model {
    final float l, hw, z0, z1, cabX0, cabX1, cabTx0, cabTx1, cabHw, roofHw, roofZ;
    final float wheelR, tireW, axleRear;
    final float[] axles;
    /** 이륜차는 바퀴가 가운데 한 줄이다. */
    final boolean singleTrack;
    final float lampZ0, lampZ1, lampHw;
    final float[][] hullPts;

    Model(float l, float hw, float z0, float z1, float cabX0, float cabX1, float cabTx0, float cabTx1,
          float cabHw, float roofHw, float roofZ, float wheelR, float tireW, float axleRear, float wheelbase,
          boolean singleTrack, float lampZ0, float lampZ1) {
      this.l = l; this.hw = hw; this.z0 = z0; this.z1 = z1;
      this.cabX0 = cabX0; this.cabX1 = cabX1; this.cabTx0 = cabTx0; this.cabTx1 = cabTx1;
      this.cabHw = cabHw; this.roofHw = roofHw; this.roofZ = roofZ;
      this.wheelR = wheelR; this.tireW = tireW; this.axleRear = axleRear;
      this.axles = new float[] {axleRear, axleRear + wheelbase};
      this.singleTrack = singleTrack;
      this.lampZ0 = lampZ0; this.lampZ1 = lampZ1; this.lampHw = hw * 0.86f;
      // 볼록껍질을 만들 꼭짓점. 차체 8 + 캐빈 8. 모델마다 한 번만 만든다.
      this.hullPts = new float[][] {
          {0, -hw, z0}, {0, hw, z0}, {0, -hw, z1}, {0, hw, z1},
          {l, -hw, z0}, {l, hw, z0}, {l, -hw, z1}, {l, hw, z1},
          {cabX0, -cabHw, z1}, {cabX0, cabHw, z1}, {cabX1, -cabHw, z1}, {cabX1, cabHw, z1},
          {cabTx0, -roofHw, roofZ}, {cabTx0, roofHw, roofZ}, {cabTx1, -roofHw, roofZ}, {cabTx1, roofHw, roofZ},
      };
    }
  }

  // 승용차: 중형 SUV. 휠베이스 2.9m, 바퀴 지름 0.68m. 바퀴가 차체 하단보다 내려와
  // 차가 땅에 붙어 보인다.
  static final Model CAR = new Model(4.6f, 0.93f, 0.22f, 0.80f, 0.70f, 3.60f, 1.60f, 3.05f,
      0.88f, 0.70f, 1.38f, 0.34f, 0.26f, 0.85f, 2.9f, false, 0.52f, 0.66f);
  // 트럭/버스: 높은 상자. 캐빈은 상자 지붕과 같은 높이로 접어 보이지 않게 한다.
  static final Model TRUCK = new Model(8.5f, 1.25f, 0.50f, 3.00f, 6.80f, 8.30f, 6.90f, 8.20f,
      1.20f, 1.20f, 3.01f, 0.50f, 0.36f, 1.30f, 5.2f, false, 0.85f, 1.05f);
  // 오토바이: 좁은 차체 위에 탄 사람.
  static final Model MOTORCYCLE = new Model(2.1f, 0.42f, 0.30f, 0.95f, 0.55f, 1.35f, 0.75f, 1.15f,
      0.30f, 0.22f, 1.60f, 0.31f, 0.14f, 0.35f, 1.4f, true, 0.75f, 0.85f);
  // 자전거: 가는 프레임 위에 탄 사람.
  static final Model BICYCLE = new Model(1.75f, 0.30f, 0.40f, 0.75f, 0.45f, 1.15f, 0.60f, 0.95f,
      0.24f, 0.18f, 1.70f, 0.34f, 0.06f, 0.35f, 1.05f, true, 0.55f, 0.62f);

  static Model modelFor(int kind) {
    switch (kind) {
      case 2: return TRUCK;
      case 4: return MOTORCYCLE;
      case 5: return BICYCLE;
      default: return CAR;
    }
  }

  // 화면 크기 기준은 언제나 승용차 폭이다. 그래야 트럭은 크게, 이륜차는 좁게 보인다.
  private static final float CAR_HW = CAR.hw;

  // 명암. 위가 밝고 아래가 어둡다. 가장 어두운 값도 콤바이너에서 사라지지
  // 않도록 100 아래로 내리지 않는다.
  private static final int SH_HULL_TOP = Color.rgb(222, 222, 222);
  private static final int SH_HULL_BOTTOM = Color.rgb(112, 112, 112);
  private static final int SH_ROOF = Color.rgb(236, 236, 236);
  private static final int SH_DECK = Color.rgb(222, 222, 222);
  private static final int SH_CAB_REAR_TOP = Color.rgb(226, 226, 226);
  private static final int SH_CAB_REAR_BOTTOM = Color.rgb(200, 200, 200);
  private static final int SH_CAB_SIDE_TOP = Color.rgb(196, 196, 196);
  private static final int SH_CAB_SIDE_BOTTOM = Color.rgb(158, 158, 158);
  private static final int SH_REAR_TOP = Color.rgb(208, 208, 208);
  private static final int SH_REAR_BOTTOM = Color.rgb(126, 126, 126);
  private static final int SH_SIDE_TOP = Color.rgb(172, 172, 172);
  private static final int SH_SIDE_BOTTOM = Color.rgb(104, 104, 104);
  // 타이어는 차체보다 확실히 어둡게. 그래도 0 이면 투사되지 않아 바퀴 자리가
  // 구멍으로 보이므로 조금은 밝혀 둔다.
  private static final int SH_TIRE = Color.rgb(58, 58, 58);
  private static final int SH_HUB_TOP = Color.rgb(176, 176, 176);
  private static final int SH_HUB_BOTTOM = Color.rgb(120, 120, 120);

  private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path carPath = new Path();
  private final android.graphics.RectF carBounds = new android.graphics.RectF();
  private final float[] hx = new float[16];
  private final float[] hy = new float[16];
  private final int[] hIdx = new int[16];
  private final int[] hOut = new int[34];

  // 지금 그리는 차의 위치, 방향, 배율, 모델. drawVehicle 이 채운다.
  private float carD, carLat, carAx, carAy, carK;
  private Model carModel = CAR;
  private float carCos = 1f, carSin = 0f;

  /** 차 모델 좌표(x 앞, y 옆)를 도로 방향으로 돌렸을 때의 전방 거리. */
  private float carWorldX(float x, float y) {
    return carD + x * carCos - y * carSin;
  }

  private float carX(float x, float y) {
    float wy = carLat + x * carSin + y * carCos;
    return carAx + (proj.screenX(carWorldX(x, y), wy) - carAx) * carK;
  }

  private float carY(float x, float y, float z) {
    return carAy + (proj.screenY(carWorldX(x, y), z) - carAy) * carK;
  }

  /** 3D 사각형 면 하나를 화면 경로로 만든다. */
  private void face(Path p,
      float x0, float y0, float z0, float x1, float y1, float z1,
      float x2, float y2, float z2, float x3, float y3, float z3) {
    p.reset();
    p.moveTo(carX(x0, y0), carY(x0, y0, z0));
    p.lineTo(carX(x1, y1), carY(x1, y1, z1));
    p.lineTo(carX(x2, y2), carY(x2, y2, z2));
    p.lineTo(carX(x3, y3), carY(x3, y3, z3));
    p.close();
  }

  /** 옆면(y 고정) 위의 원을 투영한다. 원근 때문에 화면에서는 타원이 된다. */
  private void wheel(Path p, float axleX, float y, float r) {
    p.reset();
    for (int i = 0; i < 20; i++) {
      double t = i * Math.PI / 10;
      float x = axleX + (float) (r * Math.cos(t));
      float z = carModel.wheelR + (float) (r * Math.sin(t));
      if (i == 0) {
        p.moveTo(carX(x, y), carY(x, y, z));
      } else {
        p.lineTo(carX(x, y), carY(x, y, z));
      }
    }
    p.close();
  }

  /** 위에서 아래로 top -> bottom 명암을 준다. 같은 색이면 셰이더를 만들지 않는다. */
  private void fillShaded(Canvas canvas, Path p, int top, int bottom) {
    shade.setStyle(Paint.Style.FILL);
    if (top == bottom) {
      shade.setShader(null);
      shade.setColor(top);
    } else {
      p.computeBounds(carBounds, true);
      shade.setColor(Color.WHITE);
      shade.setShader(new android.graphics.LinearGradient(0f, carBounds.top, 0f, carBounds.bottom,
          top, bottom, android.graphics.Shader.TileMode.CLAMP));
    }
    canvas.drawPath(p, shade);
    shade.setShader(null);
  }

  /**
   * 차체와 캐빈의 꼭짓점 16개로 볼록껍질을 만들어 p 에 담는다(모노톤 체인).
   * 차는 거의 볼록하므로 껍질이 곧 덩어리의 외곽이 된다.
   *
   * @return 껍질의 가장 위 y. 거리 글자를 그 위에 둔다.
   */
  private float hull(Path p) {
    int n = 0;
    float top = Float.MAX_VALUE;
    for (float[] q : carModel.hullPts) {
      hx[n] = carX(q[0], q[1]);
      hy[n] = carY(q[0], q[1], q[2]);
      top = Math.min(top, hy[n]);
      hIdx[n] = n;
      n++;
    }
    // x, 다음 y 순 삽입 정렬. 16개라 이걸로 충분하다.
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
    p.reset();
    p.moveTo(hx[hOut[0]], hy[hOut[0]]);
    for (int i = 1; i < m - 1; i++) {
      p.lineTo(hx[hOut[i]], hy[hOut[i]]);
    }
    p.close();
    return top;
  }

  private float cross(int o, int a, int b) {
    return (hx[a] - hx[o]) * (hy[b] - hy[o]) - (hy[a] - hy[o]) * (hx[b] - hx[o]);
  }

}
