package kr.geniu.navdyhud;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 콤마 없이 모든 화면 상태를 순회하는 데모.
 *
 * 사각지대 빨간 표시는 깜빡이를 켠 채 옆 차선에 차가 있어야 하고, 과속카메라
 * 표지는 단속 구간에 들어가야 뜬다. 그런 상태를 실차에서 우연히 만나길
 * 기다리면 디자인 작업이 몇 주 늘어진다. 여기서 합성 데이터로 돌려본다.
 *
 * 중요한 것은 콤마가 보내는 것과 **같은 모양의 패킷**을 만들어 같은 렌더
 * 경로로 넣는 점이다. 데모 전용 그리기를 따로 두면 여기서 예쁜 것이 실차에서
 * 다르게 나온다.
 *
 * 실행:  adb shell am start -n kr.geniu.navdyhud/.HudActivity --ez demo true
 *
 * 좌우 확인용 장면만 돌리려면 --es demo_mode turn 을 붙인다. 좌회전과 우회전을
 * 6초씩 번갈아 보여 준다. 한 장면 안에서 방향 단서를 여러 개 같은 쪽으로 낸다:
 * TMAP 신호 화살표, 휘는 도로와 그 위의 앞차, 깜빡이 + 사각지대 차선 색.
 * 화면 아래 글자가 지금 장면이 어느 쪽인지 알려 준다. 운전석에서 볼 때 모든
 * 단서가 그 글자와 같은 쪽을 가리켜야 한다(Projection.screenX 설명).
 *
 * 앞차 모양 확인은 --es demo_mode kinds. 승용차, 트럭, 오토바이, 자전거를
 * 3초씩 보여 준다. 앞차 하나와 왼쪽 차로에 같은 종류 하나를 둬서 뒷모습과
 * 옆모습을 함께 본다. 종류 번호는 송신 쪽(MEB_ACC_01.Lead_Type)과 같다.
 */
public class DemoSource {

  /** 장면 하나의 길이(ms). 한 바퀴 약 40초. */
  private static final int SCENE_MS = 5000;
  private static final int TICK_MS = 100;          // 콤마와 같은 10Hz
  private static final int SCENES = 10;
  private static final int TURN_SCENE_MS = 6000;
  private static final int KIND_SCENE_MS = 3000;
  private static final int[] KINDS = {3, 2, 4, 5};
  private static final String[] KIND_NAMES = {"승용차(3)", "트럭(2)", "오토바이(4)", "자전거(5)"};

  /** 좌우 확인 장면만 돈다. */
  private final boolean turnOnly;
  /** 앞차 종류 확인 장면만 돈다. */
  private final boolean kindsOnly;
  private int lastKindScene = -1;
  private int lastTurnScene = -1;

  private final HudView view;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private boolean running;
  private int tick;

  public DemoSource(HudView view) {
    this(view, null);
  }

  /** @param mode null 이면 전체 장면, "turn" 은 좌우 확인, "kinds" 는 앞차 종류 확인. */
  public DemoSource(HudView view, String mode) {
    this.view = view;
    this.turnOnly = "turn".equals(mode);
    this.kindsOnly = "kinds".equals(mode);
  }

  public void start() {
    running = true;
    view.setLinkState("데모");
    handler.post(loop);
  }

  public void stop() {
    running = false;
    handler.removeCallbacks(loop);
  }

  private final Runnable loop = new Runnable() {
    @Override public void run() {
      if (!running) {
        return;
      }
      if (kindsOnly) {
        int scene = (tick * TICK_MS / KIND_SCENE_MS) % KINDS.length;
        if (scene != lastKindScene) {
          lastKindScene = scene;
          view.showHint("시험: 앞차 종류 " + KIND_NAMES[scene], KIND_SCENE_MS - 200);
        }
        view.update(buildKind(KINDS[scene]));
        tick++;
        handler.postDelayed(this, TICK_MS);
        return;
      }
      if (turnOnly) {
        int scene = (tick * TICK_MS / TURN_SCENE_MS) % 2;
        float t = (tick * TICK_MS % TURN_SCENE_MS) / (float) TURN_SCENE_MS;
        if (scene != lastTurnScene) {
          lastTurnScene = scene;
          view.showHint(scene == 0 ? "시험: 좌회전 (모두 왼쪽이어야 함)"
              : "시험: 우회전 (모두 오른쪽이어야 함)", TURN_SCENE_MS - 200);
        }
        view.update(buildTurn(scene == 0, t));
        tick++;
        handler.postDelayed(this, TICK_MS);
        return;
      }
      int scene = (tick * TICK_MS / SCENE_MS) % SCENES;
      float t = (tick * TICK_MS % SCENE_MS) / (float) SCENE_MS;   // 장면 내 0~1
      // 8번 장면은 "신호 끊김"이라 일부러 아무것도 보내지 않는다.
      // 그러면 HudView 의 stale 처리가 동작하는 것까지 확인된다.
      if (scene != 7) {
        view.update(build(scene, t));
      }
      tick++;
      handler.postDelayed(this, TICK_MS);
    }
  };

  // ---- 장면 ----

  private JSONObject build(int scene, float t) {
    JSONObject p = new JSONObject();
    try {
      int speed = 62;
      float curve = 0f;
      p.put("lanes", lanes(0.97, curve));
      p.put("edges", edges(curve));
      p.put("path", path(curve));

      switch (scene) {
        case 0:   // 정속 주행, 앞차가 서서히 가까워진다. 앞차 종류가 승용차 -> 트럭 -> 오토바이 -> 자전거로 바뀐다
          JSONObject l0 = lead(60f - 25f * t, 0.05f, -4f, -0.1f);
          l0.put("k", new int[] {3, 2, 4, 5}[Math.min(3, (int) (t * 4f))]);
          p.put("lead", l0);
          break;
        case 1:   // 앞차 급감속 -> 후미등 빨강
          p.put("lead", lead(35f - 12f * t, 0f, -22f, -2.4f));
          break;
        case 2:   // 사각지대 점유, 깜빡이 안 켬 -> 그 쪽 차선 노랑
          p.put("leftBsd", true);
          p.put("lead", lead(48f, 0f, 0f, 0f));
          break;
        case 3:   // 사각지대 점유 + 그 방향 깜빡이 -> 그 쪽 차선 빨강
          p.put("leftBsd", true);
          p.put("leftBlinker", true);
          p.put("lead", lead(48f, 0f, 0f, 0f));
          break;
        case 4:   // 과속카메라 접근 200m -> 40m
          p.put("camera", 50);
          p.put("cameraDist", Math.round(200 - 160 * t));
          speed = 74;
          break;
        case 5:   // 구간단속
          p.put("camera", 80);
          p.put("cameraDist", Math.round(1200 - 400 * t));
          p.put("cameraSection", true);
          speed = 83;
          break;
        case 6:   // 과속방지턱 + 우측 깜빡이/사각지대 점유
          p.put("bumpDist", Math.round(60 - 45 * t));
          p.put("rightBlinker", true);
          p.put("rightBsd", true);
          speed = 34;
          break;
        case 8:   // 디스인게이지: 경로 띠가 흰색이어야 한다
          p.put("lead", lead(45f, 0f, -3f, 0f));
          break;
        case 9:   // 커브 감속. 주황색 한 줄이 뜬다
          p.put("vTurnSpeed", 45);
          p.put("desiredSpeed", 45);
          speed = 68;
          break;
        default:
          break;
      }
      // 좌 점선 흰색(10), 우 실선 흰색(11). 색*10 + 0점선/1실선 규약.
      p.put("laneL", 10);
      p.put("laneR", 11);
      p.put("speed", speed);
      p.put("limit", scene == 5 ? 80 : 60);
      // 8번만 해제 상태로 두어 경로 띠 색이 갈리는 것을 본다.
      p.put("enabled", scene != 8);
      p.put("set", 70);
      // 목적지까지 32분. 도착 예정시각과 남은 시간이 왼쪽 아래에 뜬다.
      p.put("goTime", 32 * 60);
    } catch (Exception ignored) {
      // JSONObject.put 은 값이 NaN 일 때만 던진다. 여기서는 나올 수 없다.
    }
    return p;
  }

  /**
   * 좌우 확인 장면. left 면 모든 단서가 왼쪽이다.
   *
   * 도로와 차의 좌우는 콤마 데이터 규약(y 음수가 왼쪽, Projection 설명)으로
   * 만든다. 실제 콤마 패킷과 같은 규약이어야 이 시험이 실차를 대변한다.
   */
  private JSONObject buildTurn(boolean left, float t) {
    JSONObject p = new JSONObject();
    try {
      float side = left ? -1f : 1f;
      float curve = side * 2.5f;
      p.put("lanes", lanes(0.97, curve));
      p.put("edges", edges(curve));
      p.put("path", path(curve));

      // 휘는 차선 가운데에 앞차, 그 장면 쪽 옆 차로에 한 대 더. 차는 도로를 따라
      // 꺾여야 한다. 차량 y 는 콤마처럼 레이더 yRel 규약(양수가 왼쪽)으로 넣는다.
      float d = 28f;
      p.put("lead", lead(d, -(curve * d * d * 0.002f), -2f, 0f));
      float d2 = 45f;
      JSONArray others = new JSONArray();
      others.put(lead(d2, -(curve * d2 * d2 * 0.002f + side * 3.6f), 0f, 0f));
      p.put("others", others);

      p.put(left ? "leftBlinker" : "rightBlinker", true);
      p.put(left ? "leftBsd" : "rightBsd", true);

      JSONObject sig = new JSONObject();
      sig.put("l", left ? "left" : "right");
      sig.put("s", 12 - (int) (t * 6f));
      sig.put("d", Math.round(150 - 80 * t));
      p.put("tmapSignal", sig);

      p.put("laneL", 10);
      p.put("laneR", 10);
      p.put("speed", 55);
      p.put("limit", 60);
      p.put("enabled", true);
      p.put("set", 60);
    } catch (Exception ignored) {
      // JSONObject.put 은 값이 NaN 일 때만 던진다. 여기서는 나올 수 없다.
    }
    return p;
  }

  /** 앞차 종류 확인 장면. 곧은 길, 앞차 20m 와 왼쪽 차로 32m 에 같은 종류. */
  private JSONObject buildKind(int kind) {
    JSONObject p = new JSONObject();
    try {
      p.put("lanes", lanes(0.97, 0f));
      p.put("edges", edges(0f));
      p.put("path", path(0f));
      JSONObject lead = lead(20f, 0f, -3f, 0f);
      lead.put("k", kind);
      p.put("lead", lead);
      JSONArray others = new JSONArray();
      JSONObject side = lead(32f, 3.6f, 0f, 0f);   // yRel 양수 = 왼쪽 차로
      side.put("k", kind);
      others.put(side);
      p.put("others", others);
      p.put("laneL", 10);
      p.put("laneR", 10);
      p.put("speed", 50);
      p.put("limit", 60);
      p.put("enabled", true);
      p.put("set", 60);
    } catch (Exception ignored) {
      // JSONObject.put 은 값이 NaN 일 때만 던진다. 여기서는 나올 수 없다.
    }
    return p;
  }

  // ---- 합성 기하 ----

  /** 콤마와 같은 거리 배열. 가까운 쪽을 촘촘히 둔다. */
  private static final float[] XS = {
      3f, 4.7f, 6.8f, 9.2f, 12f, 15.2f, 18.8f, 22.7f, 27f, 31.7f, 36.8f, 50f, 70f};

  private JSONArray lanes(double conf, float curve) throws Exception {
    JSONArray out = new JSONArray();
    float[] offsets = {-5.4f, -1.8f, 1.8f, 5.4f};
    double[] confs = {conf * 0.6, conf, conf, conf * 0.5};
    for (int i = 0; i < offsets.length; i++) {
      JSONObject lane = new JSONObject();
      lane.put("p", line(offsets[i], curve));
      lane.put("c", Math.round(confs[i] * 100) / 100.0);
      out.put(lane);
    }
    return out;
  }

  private JSONArray edges(float curve) throws Exception {
    JSONArray out = new JSONArray();
    for (float y : new float[]{-7.2f, 7.2f}) {
      JSONObject e = new JSONObject();
      e.put("p", line(y, curve));
      out.put(e);
    }
    return out;
  }

  private JSONArray path(float curve) throws Exception {
    JSONArray out = new JSONArray();
    for (float x : XS) {
      JSONArray pt = new JSONArray();
      pt.put(x);
      pt.put(curve * x * x * 0.002f);
      pt.put(0);
      out.put(pt);
    }
    return out;
  }

  /** 거리에 따라 2차로 휘는 선. curve=0 이면 직선. */
  private JSONArray line(float offset, float curve) throws Exception {
    JSONArray pts = new JSONArray();
    for (float x : XS) {
      JSONArray pt = new JSONArray();
      pt.put(Math.round(x * 100) / 100.0);
      pt.put(Math.round((offset + curve * x * x * 0.002f) * 100) / 100.0);
      pts.put(pt);
    }
    return pts;
  }

  private JSONObject lead(float d, float y, float v, float a) throws Exception {
    JSONObject o = new JSONObject();
    o.put("d", Math.round(d * 10) / 10.0);
    o.put("y", y);
    o.put("v", v);
    o.put("a", a);
    o.put("src", "R");
    o.put("p", 1.0);
    return o;
  }
}
