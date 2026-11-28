package kr.geniu.navdyhud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 콤마 텔레메트리를 HUD 화면에 그린다.
 *
 * 콤바이너 HUD 는 검은색을 투사하지 않는다. 배경은 항상 검게 두고, 실제로
 * 보여야 하는 것만 밝게 그린다. 회색 톤은 흐릿하게 보이므로 쓰지 않는다.
 *
 * 색과 투명도에 대한 두 가지 원칙:
 *
 * 1. 색은 의미 하나에만 쓴다. 노란색이 앞차도 되고 사각지대도 되고 방지턱도
 *    되면 색을 봐도 성격을 알 수 없다. 아래 다섯 가지로 고정한다.
 * 2. 투명도로 정보를 표현하지 않는다. 콤바이너에서 밝기를 낮추는 것은
 *    "흐리게"가 아니라 "안 보이게"다. 확신이 덜한 것은 흐리게 그리는 게
 *    아니라 그리지 않고, 중요도 차이는 굵기나 채움/외곽선으로 낸다.
 */
public class HudView extends View {

  // ---- 색: 의미 하나에 하나씩 ----

  /** 노면 사실. 카메라가 실제로 읽은 차선과 인식된 물체. */
  private static final int COL_ROAD        = Color.WHITE;
  /** 노면이 실제로 노란색일 때만. 경고가 아니다. */
  private static final int COL_ROAD_YELLOW = Color.rgb(255, 220, 80);
  /** openpilot 의 의도. 가려는 경로와 자차. */
  private static final int COL_SYSTEM      = Color.rgb(80, 255, 120);
  /** 주의. 옆에 차가 있다, 방지턱이 온다. */
  private static final int COL_CAUTION     = Color.rgb(255, 200, 40);
  /** 위험. 지금 차선을 바꾸면 안 된다, 앞차가 급감속한다, 신호가 끊겼다. */
  private static final int COL_DANGER      = Color.rgb(255, 60, 60);
  /**
   * 검출된 차량.
   *
   * 회색이다. 다만 콤바이너에서 회색은 휘도가 낮아 주간에 먼저 사라지는
   * 색이라, 중간 회색이 아니라 밝은 회색으로 둔다. 주간 주행에서 앞차가
   * 안 보이면 이 값을 흰색까지 올리는 것으로 먼저 대응한다.
   */
  private static final int COL_OBJECT      = Color.rgb(200, 200, 200);
  /** 내비/커브 감속 안내. 경고가 아니라 '곧 이렇게 된다'는 예고다. */
  private static final int COL_NAV         = Color.rgb(255, 150, 40);

  // ---- 타이포: 속도가 1차 정보다 ----

  private static final float SZ_SPEED = 58f;   // 주행 속도. 힐끗 봐서 읽혀야 한다
  private static final float SZ_UNIT  = 20f;   // 단위는 한 번 익히면 안 읽는다
  private static final float SZ_LABEL = 20f;   // 거리, 상태 문구
  private static final float SZ_SIGN  = 30f;   // 표지 안 숫자
  private static final float SZ_ALERT = 38f;   // 상태 경고. 속도보다 작게 둔다
  private static final float SZ_SET   = 22f;   // 인게이지 속도. 속도에 딸린 값
  private static final float SZ_NAV   = 21f;   // 커브/경로 감속 예고
  /** 도착 정보. 라벨보다 1.3배. 아래쪽에 혼자 있어 작으면 안 읽힌다. */
  private static final float SZ_DEST  = 26f;

  /**
   * 좌상단 속도 묶음과 우상단 표지를 화면 가장자리에서 띄우는 거리(px).
   *
   * 16px 일 때 실차에서 구석에 붙어 잘 안 보였다. 표지를 10px 당긴 것으로도
   * 모자라 양쪽 다 이만큼 안쪽으로 들인다.
   */
  private static final float EDGE_X = 56f;

  /** 제한속도를 이만큼 넘으면 속도 숫자가 주의색이 된다. GPS 오차와 계기 오차를 뺀 값. */
  private static final int OVER_MARGIN = 2;

  /**
   * 도로 경계선.
   *
   * 주행 판단에 쓰이지 않는데 화면의 선 개수만 늘린다. 어두운 색으로 그리면
   * 주간에 사라지고, 밝게 그리면 차선과 경쟁한다. 실차에서 필요하다고
   * 판단되면 되살릴 수 있게 코드는 남겨둔다.
   */
  private static final boolean SHOW_EDGES = false;

  private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint speedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint labelHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint signPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint setPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint navPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint destPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint destHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Projection proj = new Projection();
  private final Path scratch = new Path();

  /**
   * 받은 값을 다듬은 장면. 차량 추적, 차선 평활은 여기서 한다.
   * 화면은 패킷이 아니라 이 장면을 그린다.
   */
  private final Scene scene = new Scene();
  /** 장면에 이미 반영한 패킷. 같은 패킷을 두 번 넣지 않는다. */
  private JSONObject ingested;
  private volatile long lastDrawMs = 0;

  /**
   * 그리기 주기(ms). 데이터는 10Hz 로 오지만 그 사이를 이어 그려야 차가
   * 미끄러지듯 움직인다. 20fps 면 충분히 부드럽고, 이 기기의 CPU 로도 남는다.
   */
  private static final long FRAME_MS = 50;

  /**
   * 이보다 오래된 데이터는 주행 상황을 반영하지 않는다고 본다.
   * 10Hz 로 오므로 1.5초면 15프레임을 놓친 것이다.
   */
  private static final long STALE_MS = 1500;

  /**
   * 잠깐 띄우는 안내 문구.
   *
   * Toast 를 쓰려다 앱이 죽었다. 이 펌웨어에는 NotificationManager 서비스가
   * 없어서 Toast.show() 가 NPE 를 던진다. 화면은 우리가 그리고 있으니
   * 여기에 직접 그린다.
   */
  private volatile String hint = "";
  private volatile long hintUntil = 0;

  private volatile JSONObject packet;
  private volatile String linkState = "시작중";
  private volatile long packets = 0;
  private volatile long lastPacketMs = 0;
  /** 이번 프레임의 자차 속도(km/h). 검출 차량 속도 계산에 쓴다. */
  private int egoSpeed = 0;

  public HudView(Context c) {
    super(c);
    stroke.setStyle(Paint.Style.STROKE);
    stroke.setStrokeCap(Paint.Cap.ROUND);
    fill.setStyle(Paint.Style.FILL);

    speedPaint.setColor(COL_ROAD);
    speedPaint.setTextSize(SZ_SPEED);
    speedPaint.setFakeBoldText(true);

    unitPaint.setColor(COL_ROAD);
    unitPaint.setTextSize(SZ_UNIT);

    labelPaint.setColor(COL_ROAD);
    labelPaint.setTextSize(SZ_LABEL);

    // 글자 둘레를 검게 두른다. 검은색은 투사되지 않으므로 경로 띠나 차선 위에
    // 글자가 놓여도 둘레가 '빈 곳'이 되어 배경과 갈린다.
    labelHalo.setStyle(Paint.Style.STROKE);
    labelHalo.setStrokeWidth(4f);
    labelHalo.setColor(Color.BLACK);
    labelHalo.setTextSize(SZ_LABEL);

    signPaint.setColor(COL_ROAD);
    signPaint.setTextSize(SZ_SIGN);
    signPaint.setFakeBoldText(true);

    setPaint.setColor(COL_SYSTEM);
    setPaint.setTextSize(SZ_SET);
    setPaint.setFakeBoldText(true);

    navPaint.setColor(COL_NAV);
    navPaint.setTextSize(SZ_NAV);
    navPaint.setFakeBoldText(true);

    destPaint.setColor(COL_ROAD);
    destPaint.setTextSize(SZ_DEST);
    destPaint.setFakeBoldText(true);

    destHalo.setStyle(Paint.Style.STROKE);
    destHalo.setStrokeWidth(5f);
    destHalo.setColor(Color.BLACK);
    destHalo.setTextSize(SZ_DEST);
    destHalo.setFakeBoldText(true);
  }

  public void update(JSONObject p) {
    long now = android.os.SystemClock.elapsedRealtime();
    packet = p;
    packets++;
    lastPacketMs = now;
    // 평소에는 onDraw 가 스스로 다음 프레임을 예약한다. 그 고리가 멈춰 있을
    // 때(끊겼다 다시 붙음, 화면이 가려졌다 돌아옴)만 여기서 깨운다.
    if (now - lastDrawMs > 2 * FRAME_MS) {
      postInvalidate();
    }
  }

  private boolean stale() {
    return lastPacketMs == 0
        || android.os.SystemClock.elapsedRealtime() - lastPacketMs > STALE_MS;
  }

  /** 문구를 ms 동안 화면 아래에 띄운다. */
  public void showHint(String text, long ms) {
    hint = text == null ? "" : text;
    hintUntil = android.os.SystemClock.elapsedRealtime() + ms;
    postInvalidate();
    postInvalidateDelayed(ms + 50);
  }

  private void drawHint(Canvas canvas) {
    if (hint.isEmpty() || android.os.SystemClock.elapsedRealtime() > hintUntil) {
      return;
    }
    float w = labelPaint.measureText(hint);
    float x = proj.centerX() - w * 0.5f;
    float y = proj.safeBottom() - 8f;
    drawLabel(canvas, hint, x, y, COL_ROAD);
  }

  public void setLinkState(String s) {
    linkState = s;
    postInvalidate();
  }

  @Override
  protected void onSizeChanged(int w, int h, int ow, int oh) {
    super.onSizeChanged(w, h, ow, oh);
    proj.setViewport(w, h);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth();
    canvas.drawColor(Color.BLACK);

    JSONObject p = packet;
    long now = android.os.SystemClock.elapsedRealtime();
    lastDrawMs = now;
    if (stale()) {
      scene.clear();
      ingested = null;
    } else if (p != ingested) {
      ingested = p;
      // 검출 차량의 속도를 상대속도에서 복원하는 데 쓴다.
      egoSpeed = p.optInt("speed", 0);
      ingest(p, now);
    }
    scene.step(now);
    advanceTravel();
    if (p == null) {
      labelPaint.setColor(COL_ROAD);
      canvas.drawText("링크: " + linkState, 16f, proj.safeTop() + SZ_LABEL, labelPaint);
      drawHint(canvas);
      postInvalidateDelayed(500);
      return;
    }

    // 링크가 끊겨도 마지막 화면이 그대로 남으면, 주행 중에 낡은 차선과 앞차를
    // 실시간인 것처럼 보게 된다. 오래된 데이터면 움직이는 것들은 전부 감춘다.
    if (!stale()) {
      if (SHOW_EDGES) {
        drawEdges(canvas, p.optJSONArray("edges"));
      }
      drawLanes(canvas, p);
      drawPath(canvas, p.optBoolean("enabled", false));
      drawVehicles(canvas);
      drawSign(canvas, p, w);
      drawTraffic(canvas, p);
    }
    drawStatus(canvas, p);
    drawDest(canvas, p);
    drawHint(canvas);

    // 다음 프레임을 스스로 예약한다. 끊겼을 때는 경과 시간만 갱신하면 되므로
    // 천천히 돈다.
    postInvalidateDelayed(stale() ? 500 : FRAME_MS);
  }

  // ---- 0. 패킷 -> 장면 ----

  private final float[] tmpX = new float[Scene.MAX_PTS];
  private final float[] tmpY = new float[Scene.MAX_PTS];
  private final float[] detD = new float[12];
  private final float[] detY = new float[12];
  private final float[] detV = new float[12];
  private final float[] detA = new float[12];
  private final int[] detK = new int[12];

  /** [[x, y], ...] 를 tmpX/tmpY 에 풀고 점 개수를 돌려준다. */
  private int unpack(JSONArray pts) {
    int n = 0;
    for (int i = 0; pts != null && i < pts.length() && n < Scene.MAX_PTS; i++) {
      JSONArray pt = pts.optJSONArray(i);
      if (pt == null || pt.length() < 2) {
        continue;
      }
      tmpX[n] = (float) pt.optDouble(0, 0);
      tmpY[n] = (float) pt.optDouble(1, 0);
      n++;
    }
    return n;
  }

  private int addDetection(JSONObject v, int n, boolean primary) {
    if (v == null || n >= detD.length) {
      return n;
    }
    float d = (float) v.optDouble("d", 0);
    if (!primary && d > OTHER_MAX_M) {
      return n;
    }
    detD[n] = d;
    // 송신 쪽은 레이더 yRel 을 그대로 보낸다. yRel 은 양수가 왼쪽이고, 차선과
    // 경로(모델 좌표)는 양수가 오른쪽이다. 부호를 뒤집어 차선과 같은 좌표로 맞춘다.
    // 이걸 안 해서 차선과 차 중 한쪽이 늘 좌우 반대로 그려졌다.
    float y = -(float) v.optDouble("y", 0);
    // 차선을 먼저 넣어 뒀으므로 이번 프레임의 차선으로 당긴다.
    detY[n] = scene.snapY(d, y);
    detV[n] = (float) v.optDouble("v", 0);
    detA[n] = (float) v.optDouble("a", 0);
    detK[n] = v.optInt("k", 0);
    return n + 1;
  }

  private void ingest(JSONObject p, long now) {
    JSONArray lanes = p.optJSONArray("lanes");
    for (int i = 0; i < scene.lanes.length; i++) {
      JSONObject lane = lanes == null ? null : lanes.optJSONObject(i);
      int n = lane == null ? 0 : unpack(lane.optJSONArray("p"));
      scene.lanes[i].ingest(tmpX, tmpY, n, lane == null ? 0f : (float) lane.optDouble("c", 0.0), now);
    }
    int pn = unpack(p.optJSONArray("path"));
    scene.path.ingest(tmpX, tmpY, pn, pn >= 2 ? 1f : 0f, now);

    // 우선순위 순으로 넣는다. 겹치는 검출은 앞선 것이 남는다.
    JSONObject lead = p.optJSONObject("lead");
    int n = addDetection(lead, 0, true);
    int primaryIdx = n > 0 ? 0 : -1;
    n = addDetection(p.optJSONObject("lead2"), n, false);
    JSONArray others = p.optJSONArray("others");
    for (int i = 0; others != null && i < others.length(); i++) {
      n = addDetection(others.optJSONObject(i), n, false);
    }
    scene.ingestCars(detD, detY, detV, detA, detK, n, primaryIdx, now);
  }

  // ---- 1. 차선 / 도로경계 / 경로 ----

  // ---- 차선 원근 ----
  //
  // 화면 좌표에서 굵기를 고정하고 DashPathEffect 로 점선을 만들면, 먼 차선도
  // 가까운 차선과 같은 굵기로 그려지고 점선 간격도 거리와 무관해진다. 그래서
  // 도로가 누워 보이지 않고 벽처럼 선다.
  //
  // 대신 월드 좌표(m)에서 일정 간격으로 다시 샘플링해 조각마다 그 거리의
  // 굵기로 긋고, 점선도 실제 노면 규격(m)으로 끊는다. 원근은 투영이 알아서
  // 만들어 준다.

  /** 실제 노면 표시 폭(m). 자차선을 조금 굵게 둬 중요도를 낸다. */
  private static final float MARK_INNER_M = 0.16f;
  private static final float MARK_OUTER_M = 0.11f;
  /** 도심 백색 점선 규격: 표시 3m + 공백 5m. */
  private static final float DASH_ON_M = 3.0f;
  private static final float DASH_OFF_M = 5.0f;
  /** 너무 가늘면 콤바이너에서 사라지고, 너무 굵으면 가까운 쪽이 뭉갠다. */
  private static final float MARK_MIN_PX = 2.0f;
  private static final float MARK_MAX_PX = 14f;
  /** 월드에서 이 간격으로 잘라 그린다. 곡선과 굵기 변화가 계단지지 않을 만큼. */
  private static final float STEP_M = 0.75f;

  /**
   * 지금까지 달린 거리(m).
   *
   * 차선 점선은 차량 기준 좌표로 오기 때문에, x 만으로 점선 위상을 정하면
   * 달리는 중에도 점선이 화면에 붙박여 있는다. 속도를 적분해 위상을 밀어
   * 실제처럼 다가오게 한다.
   */
  private float travelM = 0f;
  private long travelMs = 0;

  private void advanceTravel() {
    long now = android.os.SystemClock.elapsedRealtime();
    if (travelMs != 0) {
      float dt = Math.min(0.5f, (now - travelMs) / 1000f);
      travelM += egoSpeed / 3.6f * dt;
      // 주기의 정수배로 접어 float 정밀도가 떨어지는 것을 막는다.
      float period = DASH_ON_M + DASH_OFF_M;
      if (travelM > period * 1000f) {
        travelM -= period * 1000f;
      }
    }
    travelMs = now;
  }

  private void drawLanes(Canvas canvas, JSONObject p) {
    // 자차선 종류는 카메라가 읽은 실제 노면 표시다(색*10 + 0점선/1실선/2미상).
    // 모델 차선(laneLines)에는 없는 정보라 여기서만 얻을 수 있다.
    int typeL = p.optInt("laneL", -1);
    int typeR = p.optInt("laneR", -1);

    stroke.setAlpha(255);
    for (int i = 0; i < scene.lanes.length; i++) {
      Scene.Line lane = scene.lanes[i];
      // 확신이 낮은 차선은 흐리게가 아니라 아예 그리지 않는다. 반투명하게
      // 그리면 콤바이너에서는 어차피 안 보이고, 보일 때는 있는 차선처럼 보인다.
      // 켜고 끄는 판단은 Scene.Line 이 한다(기준을 넘나들어도 깜빡이지 않게).
      if (!lane.on) {
        continue;
      }
      boolean inner = (i == 1 || i == 2);
      // 슬롯 1 이 실제 왼쪽 자차선이므로 leftLaneLine 을 쓴다. laneColor 의
      // 좌우와 같은 매핑이어야 점선/실선이 제 차선에 그려진다.
      int type = inner ? (i == 1 ? typeL : typeR) : -1;

      stroke.setColor(laneColor(p, i, type));
      // 종류를 아는 자차선만 점선/실선을 구분한다. 바깥 차선은 정보가 없으므로
      // 실선으로 그려 없는 노면 표시를 지어내지 않는다.
      boolean dash = type >= 0 && type % 10 == 0;
      drawLaneLine(canvas, lane, dash, inner ? MARK_INNER_M : MARK_OUTER_M);
    }
  }

  /**
   * 차선 색. 기본은 흰색이고, 사각지대에 차가 있을 때만 그 쪽 차선이 경고색이 된다.
   *
   * 깜빡이를 안 켰으면 주의색(옆에 차가 있다), 그 방향으로 깜빡이를 켰으면
   * 위험색(지금 들어가면 위험하다). 화살표 같은 별도 기호 없이 차선 자체를
   * 물들이면 시선이 도로에서 떨어지지 않는다.
   */
  private int laneColor(JSONObject p, int index, int type) {
    // laneLines 는 왼쪽부터 0,1,2,3 이므로 슬롯 0,1 이 실제 왼쪽 차선이다
    // (기기 실측: index 0 의 y=-3.69, index 3 의 y=+3.93).
    //
    // 화면상 어느 쪽에 그려지는지는 여기서 따지지 않는다. 슬롯 번호(실제 좌우)로만
    // 판단하고, 화면 배치는 Projection.screenX 가 맡는다.
    // 여기가 >= 2 로 돼 있어서 사각지대 경고가 늘 반대편에 칠해졌다.
    boolean leftSide = index <= 1;
    boolean bsd = p.optBoolean(leftSide ? "leftBsd" : "rightBsd", false);
    if (bsd) {
      boolean blinker = p.optBoolean(leftSide ? "leftBlinker" : "rightBlinker", false);
      return blinker ? COL_DANGER : COL_CAUTION;
    }
    // 노란 차선은 실제 노면이 노란색이라는 뜻이므로 그대로 살린다(색 코드 2x).
    if (type >= 20 && type < 30) {
      return COL_ROAD_YELLOW;
    }
    return COL_ROAD;
  }

  /**
   * 차선 한 줄. 월드 좌표에서 잘라 조각마다 그 거리의 굵기로 긋는다.
   *
   * @param dash  점선이면 true. 노면 규격(3m+5m)대로 끊고, 주행거리만큼
   *              위상을 밀어 실제처럼 다가오게 한다.
   * @param markM 실제 노면 표시 폭(m).
   */
  private void drawLaneLine(Canvas canvas, Scene.Line line, boolean dash, float markM) {
    final float period = DASH_ON_M + DASH_OFF_M;
    float px = Float.NaN, py = 0f;
    for (int i = 0; i < line.n; i++) {
      float x = line.x[i], y = line.y[i];
      if (Float.isNaN(px)) {
        px = x;
        py = y;
        continue;
      }
      float dx = x - px, dy = y - py;
      float len = (float) Math.sqrt(dx * dx + dy * dy);
      int steps = Math.max(1, (int) Math.ceil(len / STEP_M));
      for (int k = 0; k < steps; k++) {
        float t0 = k / (float) steps, t1 = (k + 1) / (float) steps;
        float ax = px + dx * t0, ay = py + dy * t0;
        float bx = px + dx * t1, by = py + dy * t1;
        float mx = (ax + bx) * 0.5f;
        if (!proj.visible(mx) || mx > Projection.MAX_X) {
          continue;
        }
        if (dash) {
          // 위상은 노면에 고정돼야 한다. 차량 기준 거리 mx 에 주행거리를 더하면
          // 달릴수록 패턴이 다가온다.
          float phase = (mx + travelM) % period;
          if (phase < 0f) {
            phase += period;
          }
          if (phase >= DASH_ON_M) {
            continue;
          }
        }
        float wpx = proj.scale(mx, markM);
        stroke.setStrokeWidth(Math.max(MARK_MIN_PX, Math.min(MARK_MAX_PX, wpx)));
        canvas.drawLine(proj.screenX(ax, ay), proj.screenY(ax),
            proj.screenX(bx, by), proj.screenY(bx), stroke);
      }
      px = x;
      py = y;
    }
  }

  private void drawEdges(Canvas canvas, JSONArray edges) {
    if (edges == null) {
      return;
    }
    stroke.setColor(COL_ROAD);
    stroke.setAlpha(255);
    stroke.setStrokeWidth(2f);
    for (int i = 0; i < edges.length(); i++) {
      JSONObject e = edges.optJSONObject(i);
      if (e != null) {
        strokePolyline(canvas, e.optJSONArray("p"));
      }
    }
  }

  /**
   * openpilot 이 가려는 경로.
   *
   * 선 한 줄로 그으면 굵기가 일정해서 수직 막대처럼 보이고 길로 읽히지 않는다.
   * 실제 폭을 거리마다 투영해 좌우 가장자리를 만들고 그 사이를 채우면
   * 가까울수록 넓어지는 띠가 되어 원근이 생긴다.
   *
   * 인게이지 중에는 무지개, 해제 중에는 흰색이다. 색이 곧 상태라 따로 읽을
   * 글자가 없고, 시선이 도로에서 떨어지지 않는다.
   */
  // 넓게 채우면 HUD 에서 뒤의 실제 도로를 가린다. 자차 폭이 아니라
  // 진행 방향만 알려주는 가는 띠로 둔다.
  private static final float PATH_WIDTH_M = 0.7f;
  private static final float PATH_MAX_X = 35f;   // 너무 멀리 가면 실처럼 가늘어진다

  private final float[] pathU = new float[Scene.MAX_PTS];
  private final float[] pathV = new float[Scene.MAX_PTS];
  private final float[] pathHw = new float[Scene.MAX_PTS];

  private void drawPath(Canvas canvas, boolean engaged) {
    Scene.Line path = scene.path;
    if (!path.on || path.n < 2) {
      return;
    }
    // 자차 아이콘을 없앴으므로 띠는 안전영역 바닥까지 내려온다.
    float bottom = proj.safeBottom();
    // 좌측 가장자리는 가까운 쪽부터, 우측은 먼 쪽부터 넣어 닫힌 다각형을 만든다.
    float[] us = pathU, vs = pathV, hw = pathHw;
    int n = 0;
    for (int i = 0; i < path.n; i++) {
      float x = path.x[i], y = path.y[i];
      if (!proj.visible(x) || x > PATH_MAX_X) {
        continue;
      }
      float v = proj.screenY(x);
      if (v > bottom) {
        continue;   // 투사되지 않는 아래 여백
      }
      us[n] = proj.screenX(x, y);
      vs[n] = v;
      hw[n] = proj.scale(x, PATH_WIDTH_M) * 0.5f;
      n++;
    }
    if (n < 2) {
      return;
    }
    scratch.reset();
    scratch.moveTo(us[0] - hw[0], vs[0]);
    for (int i = 1; i < n; i++) {
      scratch.lineTo(us[i] - hw[i], vs[i]);
    }
    for (int i = n - 1; i >= 0; i--) {
      scratch.lineTo(us[i] + hw[i], vs[i]);
    }
    scratch.close();
    // 채움은 정보가 아니라 '면'을 만들기 위한 것이다. 뒤의 실제 도로가 비쳐야
    // 하므로 옅게 두고, 형태는 또렷한 외곽선이 책임진다.
    float near = vs[0], far = vs[n - 1];
    android.graphics.Shader shader = engaged ? rainbow(near, far) : null;

    // 해제 중에는 채우지 않는다. 반투명 흰색은 결국 회색이고, 회색은 주간
    // 콤바이너에서 가장 먼저 사라진다. 형태는 외곽선이 책임진다.
    // 인게이지 중에만 무지개로 채워, 채움 자체가 상태 표시가 되게 한다.
    if (engaged) {
      fill.setShader(shader);
      fill.setAlpha(120);
      canvas.drawPath(scratch, fill);
      fill.setShader(null);
      fill.setAlpha(255);
    }

    stroke.setShader(shader);
    stroke.setColor(COL_ROAD);
    stroke.setAlpha(255);
    stroke.setStrokeWidth(3f);
    stroke.setPathEffect(null);
    canvas.drawPath(scratch, stroke);
    stroke.setShader(null);
  }

  /**
   * 인게이지 중 경로 띠에 쓰는 무지개.
   *
   * 색 자체에 뜻은 없다. "지금 openpilot 이 몰고 있다"를 한눈에 알리는 표시다.
   * 흐르는 느낌을 주려고 시간에 따라 색상을 밀어 준다. 어차피 10Hz 로 다시
   * 그리므로 추가 비용이 없다.
   *
   * 색상은 한 바퀴 다 돌리지 않는다. 360도를 그대로 쓰면 남색과 보라가
   * 섞이는데, 콤바이너에서 그 구간은 휘도가 낮아 띠가 중간중간 끊겨 보인다.
   * 노랑~청록(40~200도)만 왕복시키면 어디서 끊어도 밝고, 왕복이라 이음매가
   * 생기지 않는다.
   */
  private static final int RAINBOW_STEPS = 9;
  private static final float HUE_MIN = 40f;    // 주황빛 노랑
  private static final float HUE_MAX = 200f;   // 청록
  private final int[] rainbowColors = new int[RAINBOW_STEPS];
  private final float[] rainbowStops = new float[RAINBOW_STEPS];
  private final float[] hsv = new float[]{0f, 0.80f, 1f};

  private android.graphics.Shader rainbow(float nearY, float farY) {
    // 2 초에 한 왕복. 더 빠르면 시선을 끌고, 더 느리면 멈춰 보인다.
    float phase = (android.os.SystemClock.elapsedRealtime() % 2000L) / 2000f;
    for (int i = 0; i < RAINBOW_STEPS; i++) {
      float t = i / (float) (RAINBOW_STEPS - 1);
      // 삼각파: 0->1->0. 양 끝 색이 같아 반복해도 이음매가 없다.
      float u = (t + phase) % 1f;
      float tri = u < 0.5f ? u * 2f : (1f - u) * 2f;
      hsv[0] = HUE_MIN + (HUE_MAX - HUE_MIN) * tri;
      rainbowColors[i] = Color.HSVToColor(hsv);
      rainbowStops[i] = t;
    }
    return new android.graphics.LinearGradient(0f, nearY, 0f, farY,
        rainbowColors, rainbowStops, android.graphics.Shader.TileMode.CLAMP);
  }

  private void strokePolyline(Canvas canvas, JSONArray pts) {
    if (pts == null || pts.length() < 2) {
      return;
    }
    scratch.reset();
    boolean started = false;
    for (int i = 0; i < pts.length(); i++) {
      JSONArray pt = pts.optJSONArray(i);
      if (pt == null || pt.length() < 2) {
        continue;
      }
      float x = (float) pt.optDouble(0, 0), y = (float) pt.optDouble(1, 0);
      if (!proj.visible(x) || x > Projection.MAX_X) {
        continue;
      }
      float u = proj.screenX(x, y), v = proj.screenY(x);
      if (!started) {
        scratch.moveTo(u, v);
        started = true;
      } else {
        scratch.lineTo(u, v);
      }
    }
    if (started) {
      canvas.drawPath(scratch, stroke);
    }
  }

  // ---- 2. 인식한 차량 ----

  /**
   * openpilot 이 검출한 차량. 앞차, 그 앞차, 옆차선 차를 모두 같은 모양과
   * 같은 색으로 그린다.
   *
   * 종류마다 색을 바꾸면 색이 다시 의미를 잃는다. 어느 차인지는 화면 위
   * 위치가 알려주므로 색은 "검출된 물체" 하나로 족하다. 급감속할 때만
   * 위험색으로 바뀌어 후미등처럼 동작한다.
   *
   * 차체 바로 아래에 삼각형 커서를 두어 노면 위 어느 지점인지 못박고,
   * 그 아래에 속도를 적는다. 차체만 있으면 거리감이 떠 보인다.
   */
  private static final float LEAD_MIN_PX = 26f;
  private static final float OTHER_MIN_PX = 20f;
  /**
   * 이보다 멀면 지평선에 뭉쳐 앞차와 겹친다.
   *
   * 검출 차량을 전부 보여 달라는 요청으로 60m 에서 늘렸다. 더 멀면 차가 몇
   * 픽셀 안에 겹쳐 대수도 셀 수 없다.
   */
  private static final float OTHER_MAX_M = 80f;
  /** 차 방향 한계(rad). 차선 끝 기울기가 튀어도 차가 옆으로 눕지 않게 막는다. */
  private static final float MAX_HEADING = 0.6f;

  /** 옆 차의 최대 화면 폭(px). 바로 옆에 붙은 차가 화면을 덮지 않게 한다. */
  private static final float OTHER_MAX_PX = 110f;
  /**
   * 이보다 가까운 옆 차는 그리지 않는다.
   *
   * 나란히 선 차는 전방 투영에서 화면 1/3 을 덮는 덩어리가 된다. 그 거리의
   * 차는 눈으로 이미 보이고, 위험은 사각지대 차선 색이 알린다.
   */
  private static final float OTHER_MIN_M = 6f;
  /** 이 속도(km/h) 아래에서는 차 방향을 돌리지 않는다. 그 위로 FULL 까지 서서히 푼다. */
  private static final float HEADING_MIN_KMH = 10f;
  private static final float HEADING_FULL_KMH = 40f;

  private void drawVehicles(Canvas canvas) {
    // Scene.step 이 먼 차부터 정렬해 뒀다. 주된 앞차는 맨 위에 오도록 마지막에 그린다.
    Scene.Car lead = null;
    for (int i = 0; i < scene.cars.size(); i++) {
      Scene.Car c = scene.cars.get(i);
      if (c.primary) {
        lead = c;
      } else {
        drawVehicle(canvas, c);
      }
    }
    if (lead != null) {
      drawVehicle(canvas, lead);
    }
  }

  /**
   * 거리 x 에서 도로가 향하는 방향(rad, 차량 좌표). 모르면 0.
   *
   * 차 모델을 늘 정면으로만 그리면 커브에서 앞차가 반대로 꺾여 보인다. 원근
   * 때문에 정면을 향한 차는 소실점(화면 가운데) 쪽으로 기우는데, 커브 길은
   * 바깥으로 휘어 나가기 때문이다. 그 거리의 차선 기울기만큼 차를 돌려 놓으면
   * 도로를 따라 꺾인다.
   *
   * 자차선 양쪽 차선이 먼저다. 경로는 차선 변경 중에 도로와 다른 쪽을 가리키므로
   * 차선이 없을 때만 쓴다. 차선과 차가 같은 좌표계라 화면 좌우 반전과 무관하다.
   *
   * 저속에서는 돌리지 않는다. 정체 구간에서는 차선 모양이 프레임마다 흔들려
   * 차가 도리도리를 하고, 그 속도에서는 커브를 따라 꺾일 일도 없다.
   */
  private float roadHeading(float x) {
    float gain = (egoSpeed - HEADING_MIN_KMH) / (HEADING_FULL_KMH - HEADING_MIN_KMH);
    if (gain <= 0f) {
      return 0f;
    }
    float sum = 0f;
    int n = 0;
    for (int i = 1; i <= 2; i++) {
      float s = scene.lanes[i].on ? scene.lanes[i].slopeAt(x) : Float.NaN;
      if (!Float.isNaN(s)) {
        sum += s;
        n++;
      }
    }
    if (n == 0 && scene.path.on) {
      float s = scene.path.slopeAt(x);
      if (!Float.isNaN(s)) {
        sum += s;
        n++;
      }
    }
    if (n == 0) {
      return 0f;
    }
    float h = (float) Math.atan(sum / n) * Math.min(1f, gain);
    return Math.max(-MAX_HEADING, Math.min(MAX_HEADING, h));
  }

  /**
   * 차 한 대. 테슬라 주행 시각화처럼 창문도 램프도 없는 매끈한 회색 덩어리로 그린다.
   *
   * 박스를 평면으로 그리지 않고 실제 차 크기의 3D 모델을 도로와 같은 투영으로
   * 찍는다. 그래서 앞차는 뒷면과 살짝 내려다보이는 지붕만, 옆차선 차는 우리
   * 쪽을 향한 옆면까지 보인다. 앞차와 옆차의 모양 차이는 원근이 만든다.
   *
   * 매끈함은 두 가지로 낸다.
   *   - 모든 꼭짓점의 볼록껍질을 크게 둥글린 덩어리를 먼저 깔고
   *   - 그 위에 면을 작게 둥글려 얹는다. 면 사이 틈으로 바닥 덩어리가 비쳐
   *     모서리가 부드럽게 이어진다.
   * 명암은 위에서 빛이 온다고 보고 윗면일수록 밝게, 아래로 갈수록 어둡게 둔다.
   *
   * 차체는 급감속해도 회색으로 남고, 뒷면의 램프 띠만 빨갛게 켜진다. 차 전체를
   * 칠하면 모양이 사라져 어느 차인지보다 빨간 덩어리가 먼저 보인다.
   *
   * 모든 차에 속도(아래)와 거리(위)를 적는다. 예전에는 주된 앞차만 거리를,
   * 45m 안쪽 차만 속도를 적었는데 검출 차량 정보를 전부 보고 싶다는 요청으로
   * 바꿨다.
   *
   * @param primary 주된 앞차. 거리와 무관하게 그리고 최소 크기가 크다.
   */
  private void drawVehicle(Canvas canvas, Scene.Car c) {
    boolean primary = c.primary;
    float d = c.d;
    float lat = c.y;
    if (!c.confirmed() || !proj.visible(d)) {
      return;   // 아직 확인 안 된 검출이거나, 전방 투영으로 그릴 수 없는 거리
    }
    if (!primary && d < OTHER_MIN_M) {
      return;
    }

    // 실제 차폭을 그 거리에서의 픽셀로 환산하고, 너무 작거나 크면 뒤범퍼 바닥
    // 중앙을 기준으로 통째로 키우거나 줄인다. 모양과 원근은 그대로 둔다.
    float wpx = proj.scale(d, CAR_HW * 2f);
    float target = Math.max(primary ? LEAD_MIN_PX : OTHER_MIN_PX,
        Math.min(primary ? 200f : OTHER_MAX_PX, wpx));
    Model m = modelFor(c.kind);
    carModel = m;
    carD = d;
    carLat = lat;
    carAx = proj.screenX(d, lat);
    carAy = proj.screenY(d);
    carK = target / wpx;
    // 차 한가운데 지점의 도로 방향으로 돌린다. 방향은 위치보다 천천히 따라간다.
    c.heading += (roadHeading(d + m.l * 0.5f) - c.heading) * scene.slowK;
    carCos = (float) Math.cos(c.heading);
    carSin = (float) Math.sin(c.heading);

    // 켜고 끄는 판단은 Scene 이 한다(기준 근처에서 깜빡이지 않게).
    boolean braking = c.braking;
    int color = braking ? COL_DANGER : COL_OBJECT;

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

    // 노면 위 위치를 못박는 삼각형 커서. 꼭짓점이 차를 가리킨다.
    fill.setColor(color);
    fill.setAlpha(255);
    float cw = Math.max(10f, target * 0.36f);
    float ch = cw * 0.80f;
    float cTop = carAy + 4f;
    scratch.reset();
    scratch.moveTo(carAx, cTop);
    scratch.lineTo(carAx - cw * 0.5f, cTop + ch);
    scratch.lineTo(carAx + cw * 0.5f, cTop + ch);
    scratch.close();
    canvas.drawPath(scratch, fill);

    // 속도는 커서 아래. 숫자만 적는다. 단위가 붙으면 화면에 km/h 가 여럿 된다.
    // 상대속도(km/h)에 자차 속도를 더한다. 송신 쪽이 이미 km/h 로 바꿔 보낸다.
    String s = String.valueOf(Math.round(Math.max(0f, egoSpeed + c.v)));
    drawLabel(canvas, s, carAx - labelPaint.measureText(s) * 0.5f, cTop + ch + SZ_LABEL, color);

    // 거리는 차 위.
    String label = distText(Math.round(d));
    drawLabel(canvas, label, carAx - labelPaint.measureText(label) * 0.5f, hullTop - 8f, color);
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

  /**
   * 거리 표기. 999m 까지는 m, 1000m 부터는 km 로 소수 한 자리.
   *
   * 구간단속은 1200m 처럼 네 자리가 나오는데, 자릿수가 갑자기 늘면 힐끗 볼 때
   * 1200 과 120 을 헷갈린다. 1.2km 는 자릿수가 늘 같다.
   */
  private static String distText(int meters) {
    if (meters < 1000) {
      return meters + "m";
    }
    return String.format("%.1fkm", meters / 1000f);
  }

  /** 도로 위에 놓이는 글자. 검은 테두리를 먼저 그려 배경과 갈라놓는다. */
  private void drawLabel(Canvas canvas, String s, float x, float y, int color) {
    canvas.drawText(s, x, y, labelHalo);
    labelPaint.setColor(color);
    canvas.drawText(s, x, y, labelPaint);
    labelPaint.setColor(COL_ROAD);
  }

  // ---- 4. 제한속도 표지 / 방지턱 ----

  /**
   * 화면 우상단 표지 하나로 제한속도를 모은다.
   *
   * 예전에는 좌상단에 "제한 60", 우상단에 과속카메라 표지가 따로 있었다.
   * 같은 성격의 숫자가 두 곳에 흩어지면 좌상단이 두 줄이 되고 속도 숫자의
   * 존재감이 죽는다. 자리는 하나로 두고, 단속 지점일 때만 위험색 테두리와
   * 남은 거리를 붙인다.
   *
   * 흰 원을 채우지 않고 테두리만 그린다. 콤바이너에서 지름 60px 의 흰 면은
   * 야간에 화면에서 가장 밝은 물체가 되어 도로를 가린다.
   */
  /** 표지 아래 문구는 표지 중앙에 맞추되 화면 밖으로 나가지 않게 당긴다. */
  private float labelLeft(float centerX, float width, int w) {
    return Math.min(centerX - width * 0.5f, w - EDGE_X - width);
  }

  private void drawSign(Canvas canvas, JSONObject p, int w) {
    int camera = p.optInt("camera", 0);
    int dist = p.optInt("cameraDist", 0);
    boolean section = p.optBoolean("cameraSection", false);
    int limit = p.optInt("limit", 0);
    int bump = p.optInt("bumpDist", 0);

    boolean enforced = camera > 0 && dist > 0;
    int value = enforced ? camera : limit;
    // 화면 오른쪽 끝에 너무 붙어 있어 잘 안 보인다는 실차 피드백. 원 오른쪽 끝이
    // 좌상단 속도와 같은 여백(EDGE_X)에 오게 둔다.
    float cx = w - EDGE_X - 28f, cy = proj.safeTop() + 42f;
    float labelY = cy + 58f;

    if (value > 0) {
      stroke.setColor(enforced ? COL_DANGER : COL_ROAD);
      stroke.setAlpha(255);
      stroke.setStrokeWidth(enforced ? 7f : 4f);
      stroke.setPathEffect(null);
      canvas.drawCircle(cx, cy, 28f, stroke);

      signPaint.setColor(COL_ROAD);
      String s = String.valueOf(value);
      canvas.drawText(s, cx - signPaint.measureText(s) * 0.5f, cy + 11f, signPaint);

      if (enforced) {
        labelPaint.setColor(COL_ROAD);
        String label = (section ? "구간 " : "") + distText(dist);
        canvas.drawText(label, labelLeft(cx, labelPaint.measureText(label), w), labelY, labelPaint);
        labelY += 26f;
      }
    }

    if (bump > 0) {
      labelPaint.setColor(COL_CAUTION);
      String label = "방지턱 " + distText(bump);
      canvas.drawText(label, labelLeft(cx, labelPaint.measureText(label), w),
          value > 0 ? labelY : cy, labelPaint);
      labelPaint.setColor(COL_ROAD);
    }
  }

  // ---- 4-1. 신호등 ----

  /**
   * TMAP 안내의 신호등. 화면 위 가운데, 지평선 위 빈 하늘에 둔다.
   *
   *   (●) 23     켜진 등과 남은 초
   *    140m      교차로까지 거리
   *
   * 송신 쪽 tmapSignal = {l: 등, s: 남은 초, d: 거리}. 등은 red/green/left/
   * right/uturn 중 켜진 것 하나다. TMAP 이 신호 정보를 가진 교차로에서만 온다.
   *
   * openpilot 모델의 신호 추정(trafficState)은 그리지 않는다. 모델은 신호등을
   * 분류하지 않고 경로가 멈추는지만 보므로, 실제 신호처럼 보여 주면 오해를 산다.
   *
   * 진행 신호(초록, 좌·우회전, 유턴)는 초록 원 안을 검게 뚫어 방향을 낸다.
   * 검은색은 투사되지 않으므로 원 안의 빈 모양으로 읽힌다.
   */
  private static final float TL_R = 15f;
  private final Path tlPath = new Path();

  private void drawTraffic(Canvas canvas, JSONObject p) {
    JSONObject sig = p.optJSONObject("tmapSignal");
    if (sig == null) {
      return;
    }
    String lamp = sig.optString("l", "");
    int remain = sig.optInt("s", 0);
    int dist = sig.optInt("d", 0);
    boolean red = "red".equals(lamp);
    if (remain <= 0 || !(red || "green".equals(lamp) || "left".equals(lamp)
        || "right".equals(lamp) || "uturn".equals(lamp))) {
      return;
    }

    String sec = String.valueOf(remain);
    float textW = signPaint.measureText(sec);
    float total = TL_R * 2f + 10f + textW;
    float lx = proj.centerX() - total * 0.5f + TL_R;
    float cy = proj.safeTop() + TL_R + 8f;

    fill.setColor(red ? COL_DANGER : COL_SYSTEM);
    fill.setAlpha(255);
    canvas.drawCircle(lx, cy, TL_R, fill);
    fill.setColor(Color.BLACK);
    if ("left".equals(lamp) || "right".equals(lamp)) {
      // 화살표. 글자와 같은 화면 좌표로 그리므로 글자가 바로 읽히는 한 방향도 맞다.
      float dir = "left".equals(lamp) ? -1f : 1f;
      float r = TL_R * 0.62f;
      tlPath.reset();
      tlPath.moveTo(lx + dir * r, cy);
      tlPath.lineTo(lx + dir * r * 0.05f, cy - r * 0.8f);
      tlPath.lineTo(lx + dir * r * 0.05f, cy - r * 0.3f);
      tlPath.lineTo(lx - dir * r, cy - r * 0.3f);
      tlPath.lineTo(lx - dir * r, cy + r * 0.3f);
      tlPath.lineTo(lx + dir * r * 0.05f, cy + r * 0.3f);
      tlPath.lineTo(lx + dir * r * 0.05f, cy + r * 0.8f);
      tlPath.close();
      canvas.drawPath(tlPath, fill);
    } else if ("uturn".equals(lamp)) {
      labelPaint.setColor(Color.BLACK);
      labelPaint.setFakeBoldText(true);
      canvas.drawText("U", lx - labelPaint.measureText("U") * 0.5f, cy + SZ_LABEL * 0.36f, labelPaint);
      labelPaint.setFakeBoldText(false);
      labelPaint.setColor(COL_ROAD);
    }
    fill.setColor(COL_ROAD);

    // 남은 초는 등 색으로. 무엇이 몇 초 남았는지가 한 덩어리로 읽힌다.
    signPaint.setColor(red ? COL_DANGER : COL_SYSTEM);
    canvas.drawText(sec, lx + TL_R + 10f, cy + SZ_SIGN * 0.36f, signPaint);
    signPaint.setColor(COL_ROAD);

    if (dist > 0) {
      String s = distText(dist);
      drawLabel(canvas, s, proj.centerX() - labelPaint.measureText(s) * 0.5f,
          cy + TL_R + SZ_LABEL + 4f, COL_ROAD);
    }
  }

  // ---- 5. 속도와 링크 상태 ----

  /**
   * 좌상단.
   *
   * 정상일 때는 속도 하나만 크게 둔다. 제한속도는 우상단 표지로 옮겼고,
   * 수신 카운터는 개발용 잡음이라 평소에는 그리지 않는다.
   *
   * 신호가 끊기면 속도를 흐리게 하지 않고 아예 지운다. 흐린 숫자는
   * 콤바이너에서 "의심스러운 값"이 아니라 그냥 안 보이는 값이고, 운이 나쁘면
   * 읽히는데 낡은 값이다.
   */
  private void drawStatus(Canvas canvas, JSONObject p) {
    float top = proj.safeTop();
    float baseline = top + SZ_SPEED;

    if (stale()) {
      long ago = lastPacketMs == 0 ? 0
          : (android.os.SystemClock.elapsedRealtime() - lastPacketMs) / 1000;
      // 속도 숫자보다 작게 둔다. 크게 외칠수록 잘 읽히는 게 아니라, 도로를
      // 가리고 시선을 오래 잡는다. 색만으로도 평소와 다른 상태인 줄 안다.
      speedPaint.setTextSize(SZ_ALERT);
      speedPaint.setColor(COL_DANGER);
      canvas.drawText("신호 끊김", EDGE_X, top + SZ_ALERT, speedPaint);
      speedPaint.setTextSize(SZ_SPEED);
      speedPaint.setColor(COL_ROAD);

      labelPaint.setColor(COL_DANGER);
      canvas.drawText(ago + "초 · " + linkState, EDGE_X, top + SZ_ALERT + 26f, labelPaint);
      labelPaint.setColor(COL_ROAD);
      return;
    }

    int speed = p.optInt("speed", 0);
    int limit = p.optInt("limit", 0);
    // 제한속도를 넘으면 숫자 자체가 주의색이 된다. 눈이 이미 가 있는 곳에서
    // 알려주는 것이라 새로 볼 것이 늘지 않는다.
    boolean over = limit > 0 && speed > limit + OVER_MARGIN;
    speedPaint.setColor(over ? COL_CAUTION : COL_ROAD);
    unitPaint.setColor(over ? COL_CAUTION : COL_ROAD);

    String num = String.valueOf(speed);
    canvas.drawText(num, EDGE_X, baseline, speedPaint);
    canvas.drawText("km/h", EDGE_X + speedPaint.measureText(num) + 8f, baseline, unitPaint);

    speedPaint.setColor(COL_ROAD);
    unitPaint.setColor(COL_ROAD);

    // 인게이지 속도. 주행 속도에 딸린 값이라 바로 아래에 작게 둔다.
    // 해제 중에는 지운다 - 안 쓰이는 설정값이 계속 떠 있으면 지금 그 속도로
    // 가고 있는 줄 안다.
    float y = baseline + SZ_SET + 6f;
    int set = p.optInt("set", 0);
    if (p.optBoolean("enabled", false) && set > 0) {
      canvas.drawText("SET " + set, EDGE_X, y, setPaint);
    }

    drawNav(canvas, p, y + SZ_NAV + 6f);
  }

  /**
   * 목적지 도착 예정시각과 남은 시간. 화면 왼쪽 세로 가운데.
   *
   * 경로가 없으면(goTime 0) 아무것도 그리지 않는다. 자리만 차지하는
   * "--:--" 를 띄워 두지 않는다.
   *
   * 처음에는 안전영역 바닥에 뒀는데 너무 낮아 시선이 크게 내려갔다.
   * 세로 가운데로 올리면 속도(위)와도, 도로(가운데)와도 겹치지 않으면서
   * 눈만 옆으로 돌려 읽을 수 있다. 라벨보다 크게 둔 것도 같은 이유다.
   *
   * 색은 흰색이다. 주황은 '곧 느려진다' 예고에만 쓰기로 했고, 도착 정보는
   * 예고가 아니라 사실이라 그 뜻을 빌려오면 안 된다.
   */
  private void drawDest(Canvas canvas, JSONObject p) {
    int sec = p.optInt("goTime", 0);
    if (sec <= 0) {
      return;
    }
    String s = arrivalAt(sec) + " 도착 · " + remainText(sec);
    float y = (proj.safeTop() + proj.safeBottom()) * 0.5f + SZ_DEST * 0.35f;
    canvas.drawText(s, 16f, y, destHalo);
    canvas.drawText(s, 16f, y, destPaint);
  }

  /** 지금부터 sec 초 뒤의 시각. 24시간제. */
  private static String arrivalAt(int sec) {
    java.util.Calendar c = java.util.Calendar.getInstance();
    c.add(java.util.Calendar.SECOND, sec);
    return String.format("%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY),
        c.get(java.util.Calendar.MINUTE));
  }

  /** 남은 시간. 분 단위로 반올림하고, 한 시간이 넘으면 시간을 앞에 붙인다. */
  private static String remainText(int sec) {
    int m = (sec + 30) / 60;
    if (m < 60) {
      return m + "분";
    }
    return (m / 60) + "시간 " + (m % 60) + "분";
  }

  /**
   * 커브/경로 감속 예고. 속도 아래 한 줄에 주황색으로 모은다.
   *
   *   VT 45     시야 커브에서 낼 수 있는 속도
   *   ↰ 120m    다음 경로 안내와 남은 거리
   *   ▼ 50      최종 목표속도
   *
   * 셋 다 "곧 느려진다"는 같은 얘기라 한 줄에 묶었다. 경고색(노랑/빨강)을
   * 쓰지 않는 이유는 지금 위험한 게 아니라 예고이기 때문이다.
   */
  private void drawNav(Canvas canvas, JSONObject p, float y) {
    int vturn = p.optInt("vTurnSpeed", 0);
    int desired = p.optInt("desiredSpeed", 0);

    // 커브 감속만 남긴다. 경로 안내 화살표(좌회전 120m 같은)는 뺐다 -
    // 내비 화면이 이미 하는 일이고, HUD 에서는 읽을 것만 늘렸다.
    //
    // 실제로 속도를 누를 때만 적는다. 지금 속도나 설정 속도보다 높은 값은
    // 감속과 무관한데 계속 바뀌어서(5km/h 로 기는데 VT 165, 168, 170 ...)
    // 화면만 어지럽혔다.
    int speed = p.optInt("speed", 0);
    int set = p.optBoolean("enabled", false) ? p.optInt("set", 0) : 0;
    if (vturn <= 0 || vturn >= Math.max(speed, set)) {
      return;
    }
    StringBuilder sb = new StringBuilder("VT ").append(vturn);
    // 목표속도는 커브가 있을 때만 적는다. 평소 주행에서는 제한속도와 같은
    // 값이 계속 떠 있어 읽을 것만 늘린다.
    if (desired > 0 && desired < Math.max(speed, set)) {
      sb.append("  ▼ ").append(desired);
    }
    canvas.drawText(sb.toString(), EDGE_X, y, navPaint);
  }

}
