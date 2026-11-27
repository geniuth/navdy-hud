package kr.geniu.navdyhud;

import java.util.ArrayList;

/**
 * 콤마가 보낸 프레임을 화면에 그릴 '장면' 으로 다듬는다.
 *
 * 받은 값을 프레임마다 그대로 그리면 화면이 춤춘다. 레이더 검출은 프레임마다
 * 생겼다 사라지고, 한 차에서 점이 여러 개 잡히고, 차선 신뢰도는 기준값을
 * 넘나든다. 테슬라 화면이 차분한 것은 센서 값이 아니라 추적해서 다듬은 물체를
 * 그리기 때문이다. 여기서 같은 일을 한다.
 *
 *   - 차량: 이전 프레임의 차와 이어 붙이고(추적), 몇 프레임 연속으로 잡혀야
 *     그리기 시작하며, 놓쳐도 잠깐은 유지한다. 위치는 부드럽게 따라간다.
 *   - 차선/경로: 켜는 기준과 끄는 기준을 따로 두고, 점 위치를 평활한다.
 *
 * 안드로이드 API 를 쓰지 않는다. PC 의 JVM 에서 그대로 시험할 수 있다
 * (tools/SceneTest.java).
 */
final class Scene {

  // ---- 차선 / 경로 ----

  static final int MAX_PTS = 16;
  /** 이 이상이면 차선을 켠다. */
  static final float CONF_ON = 0.30f;
  /** 이 밑으로 내려가야 끌 준비를 한다. 사이 구간에서는 지금 상태를 유지한다. */
  static final float CONF_OFF = 0.20f;
  /** 신뢰도가 떨어져도 이만큼은 마지막 모양을 유지한다. */
  static final long LINE_HOLD_MS = 600;
  /** 새 값이 반영되는 비율(프레임당). 낮을수록 차분하고 늦다. */
  static final float LINE_ALPHA = 0.4f;

  static final class Line {
    final float[] x = new float[MAX_PTS];
    final float[] y = new float[MAX_PTS];
    int n;
    boolean on;
    private long lastGoodMs;

    void ingest(float[] nx, float[] ny, int nn, float conf, long now) {
      boolean usable = nn >= 2 && conf >= CONF_OFF;
      if (nn >= 2 && conf >= CONF_ON) {
        on = true;
      }
      if (usable) {
        if (on) {
          lastGoodMs = now;
        }
        blend(nx, ny, nn, on);
      } else if (on && now - lastGoodMs > LINE_HOLD_MS) {
        on = false;
        n = 0;
      }
    }

    private void blend(float[] nx, float[] ny, int nn, boolean smooth) {
      boolean sameGrid = smooth && n == nn;
      for (int i = 0; sameGrid && i < nn; i++) {
        sameGrid = Math.abs(x[i] - nx[i]) < 0.6f;
      }
      for (int i = 0; i < nn; i++) {
        y[i] = sameGrid ? y[i] + LINE_ALPHA * (ny[i] - y[i]) : ny[i];
        x[i] = nx[i];
      }
      n = nn;
    }

    /** x 지점의 기울기 dy/dx. 선 끝을 넘으면 끝 구간 기울기. 못 구하면 NaN. */
    float slopeAt(float qx) {
      float slope = Float.NaN;
      for (int i = 1; i < n; i++) {
        if (x[i] - x[i - 1] > 0.1f) {
          slope = (y[i] - y[i - 1]) / (x[i] - x[i - 1]);
          if (qx <= x[i]) {
            return slope;
          }
        }
      }
      return slope;
    }

    /** x 지점의 y. 선 밖은 끝 구간을 이어 그은 값. 못 구하면 NaN. */
    float yAt(float qx) {
      if (n < 2) {
        return Float.NaN;
      }
      int i = 1;
      while (i < n - 1 && qx > x[i]) {
        i++;
      }
      float dx = x[i] - x[i - 1];
      if (dx < 0.1f) {
        return y[i];
      }
      return y[i - 1] + (y[i] - y[i - 1]) * (qx - x[i - 1]) / dx;
    }
  }

  final Line[] lanes = {new Line(), new Line(), new Line(), new Line()};
  final Line path = new Line();

  /**
   * 차를 차선 가운데 쪽으로 당긴 횡위치.
   *
   * 레이더 횡위치는 반사점에 따라 좌우로 흔들린다. 자차선 양쪽 차선으로 차로
   * 폭과 중심을 구해, 그 차가 속한 차로의 가운데로 SNAP 만큼 당긴다. 전부
   * 붙이지 않는 것은 차선을 바꾸는 차가 순간이동하지 않게 하기 위해서다.
   */
  static final float SNAP = 0.6f;

  float snapY(float d, float y) {
    Line l = lanes[1], r = lanes[2];
    if (!l.on || !r.on) {
      return y;
    }
    float yl = l.yAt(d), yr = r.yAt(d);
    float w = Math.abs(yr - yl);
    if (Float.isNaN(w) || w < 2.6f || w > 4.5f) {
      return y;
    }
    float c = (yl + yr) * 0.5f;
    float center = c + Math.round((y - c) / w) * w;
    return y + SNAP * (center - y);
  }

  // ---- 차량 ----

  /** 이 횟수만큼 잡혀야 그린다. 10Hz 에서 0.3초. 한두 프레임짜리 헛검출을 거른다. */
  static final int CONFIRM_HITS = 3;
  /** 놓친 뒤 유지하는 시간. 확인된 차 / 아직 확인 안 된 차. */
  static final long COAST_MS = 600;
  static final long TENTATIVE_MS = 250;
  /** 같은 차로 보는 범위(m). 차 한 대 크기다. 이 안의 검출은 하나로 합친다. */
  static final float MERGE_D = 4.5f;
  static final float MERGE_Y = 1.4f;
  /** 이전 프레임의 차와 이어 붙이는 범위(m). */
  static final float GATE_D = 5.0f;
  static final float GATE_Y = 1.6f;
  /** 검출값이 목표 위치에 반영되는 비율(프레임당). */
  static final float POS_ALPHA_D = 0.5f;
  static final float POS_ALPHA_Y = 0.35f;
  static final float VAL_ALPHA = 0.4f;
  /** 화면 위치가 목표를 따라가는 시정수(초). 프레임 사이를 이어 준다. */
  static final float EASE_S = 0.15f;
  /** 차 방향이 따라가는 시정수(초). 위치보다 느리게 둬 도리도리를 막는다. */
  static final float HEADING_EASE_S = 0.5f;
  /** 브레이크등. 켜는 기준과 끄는 기준을 따로 두고 최소 이만큼은 켜 둔다. */
  static final float BRAKE_ON = -0.8f;
  static final float BRAKE_OFF = -0.3f;
  static final long BRAKE_HOLD_MS = 600;
  /**
   * 물체 종류(콤마가 보내는 k). 0 모름, 2 트럭, 3 승용차, 4 오토바이, 5 자전거.
   * 순정 ACC 가 앞차 하나만 분류하므로 앞차가 바뀌거나 정보가 잠깐 비어도
   * 이만큼은 마지막 종류를 유지한다(모양이 깜빡이지 않게).
   */
  static final long KIND_HOLD_MS = 3000;

  static final class Car {
    /** 화면에 그릴 위치(m). 목표(td, ty)를 부드럽게 따라간다. */
    float d, y;
    float td, ty;
    /** 상대속도(km/h)와 가속도(m/s^2), 평활값. */
    float v, a;
    float heading;
    int hits;
    long lastSeenMs;
    boolean primary;
    boolean braking;
    /** 물체 종류. KIND_HOLD_MS 동안 새 값이 없으면 0 으로 돌아간다. */
    int kind;
    private long kindMs;
    private long brakeMs;
    private boolean matched;

    boolean confirmed() {
      return hits >= CONFIRM_HITS;
    }
  }

  final ArrayList<Car> cars = new ArrayList<Car>();
  private long lastIngestMs;
  private long lastStepMs;
  /** 이번 프레임에 방향 같은 느린 값이 목표로 다가가는 비율. step 이 채운다. */
  float slowK;

  private final boolean[] dropped = new boolean[32];

  /**
   * 새 프레임의 검출을 반영한다.
   *
   * @param n          검출 수. 배열 앞쪽일수록 우선이다(주된 앞차가 맨 앞).
   * @param primaryIdx 주된 앞차의 인덱스. 없으면 -1.
   */
  void ingestCars(float[] dd, float[] yy, float[] vv, float[] aa, int n, int primaryIdx, long now) {
    ingestCars(dd, yy, vv, aa, null, n, primaryIdx, now);
  }

  /** @param kk 검출별 물체 종류. null 이면 모두 모름. */
  void ingestCars(float[] dd, float[] yy, float[] vv, float[] aa, int[] kk, int n, int primaryIdx, long now) {
    n = Math.min(n, dropped.length);
    float dt = lastIngestMs == 0 ? 0f : Math.min(0.3f, (now - lastIngestMs) / 1000f);
    lastIngestMs = now;

    // 목표 위치를 상대속도만큼 미리 옮겨 둔다. 놓친 차도 그 속도로 흘러간다.
    for (int t = 0; t < cars.size(); t++) {
      Car c = cars.get(t);
      c.td += c.v / 3.6f * dt;
      c.matched = false;
    }

    // 한 차에서 잡힌 여러 점을 합친다. 앞선(우선) 검출을 남긴다.
    for (int i = 0; i < n; i++) {
      dropped[i] = false;
      for (int j = 0; j < i && !dropped[i]; j++) {
        dropped[i] = !dropped[j] && Math.abs(dd[i] - dd[j]) < MERGE_D
            && Math.abs(yy[i] - yy[j]) < MERGE_Y;
      }
    }

    for (int i = 0; i < n; i++) {
      if (dropped[i]) {
        continue;
      }
      Car best = null;
      float bestCost = Float.MAX_VALUE;
      for (int t = 0; t < cars.size(); t++) {
        Car c = cars.get(t);
        float ed = Math.abs(dd[i] - c.td), ey = Math.abs(yy[i] - c.ty);
        if (c.matched || ed >= GATE_D || ey >= GATE_Y) {
          continue;
        }
        float cost = ed / GATE_D + ey / GATE_Y;
        if (cost < bestCost) {
          bestCost = cost;
          best = c;
        }
      }
      boolean primary = i == primaryIdx;
      if (best == null) {
        best = new Car();
        best.d = best.td = dd[i];
        best.y = best.ty = yy[i];
        best.v = vv[i];
        best.a = aa[i];
        // 주된 앞차는 콤마가 이미 걸러 낸 것이라 바로 그린다.
        best.hits = primary ? CONFIRM_HITS : 1;
        cars.add(best);
      } else {
        best.td += POS_ALPHA_D * (dd[i] - best.td);
        best.ty += POS_ALPHA_Y * (yy[i] - best.ty);
        best.v += VAL_ALPHA * (vv[i] - best.v);
        best.a += VAL_ALPHA * (aa[i] - best.a);
        best.hits = primary ? Math.max(CONFIRM_HITS, best.hits + 1) : best.hits + 1;
      }
      best.matched = true;
      best.primary = primary;
      best.lastSeenMs = now;
      int k = kk == null ? 0 : kk[i];
      if (k > 0) {
        best.kind = k;
        best.kindMs = now;
      } else if (best.kind != 0 && now - best.kindMs > KIND_HOLD_MS) {
        best.kind = 0;
      }
      if (best.a < BRAKE_ON) {
        best.braking = true;
        best.brakeMs = now;
      } else if (best.braking && best.a > BRAKE_OFF && now - best.brakeMs > BRAKE_HOLD_MS) {
        best.braking = false;
      }
    }

    for (int t = cars.size() - 1; t >= 0; t--) {
      Car c = cars.get(t);
      if (c.matched) {
        continue;
      }
      c.primary = false;
      if (now - c.lastSeenMs > (c.confirmed() ? COAST_MS : TENTATIVE_MS)) {
        cars.remove(t);
      }
    }
  }

  /** 그리기 직전에 부른다. 화면 위치를 목표 쪽으로 옮기고 먼 차부터 정렬한다. */
  void step(long now) {
    float dt = lastStepMs == 0 ? 0f : Math.min(0.2f, (now - lastStepMs) / 1000f);
    lastStepMs = now;
    float k = 1f - (float) Math.exp(-dt / EASE_S);
    slowK = 1f - (float) Math.exp(-dt / HEADING_EASE_S);
    for (int t = 0; t < cars.size(); t++) {
      Car c = cars.get(t);
      c.d += (c.td - c.d) * k;
      c.y += (c.ty - c.y) * k;
    }
    // 먼 차부터 그려야 가까운 차가 위에 온다. 몇 대뿐이라 삽입 정렬로 충분하다.
    for (int i = 1; i < cars.size(); i++) {
      Car c = cars.get(i);
      int j = i - 1;
      while (j >= 0 && cars.get(j).d < c.d) {
        cars.set(j + 1, cars.get(j));
        j--;
      }
      cars.set(j + 1, c);
    }
  }

  /** 링크가 끊겼다. 낡은 차와 차선이 다시 붙었을 때 되살아나지 않게 비운다. */
  void clear() {
    cars.clear();
    for (Line l : lanes) {
      l.on = false;
      l.n = 0;
    }
    path.on = false;
    path.n = 0;
    lastIngestMs = 0;
    lastStepMs = 0;
  }
}
