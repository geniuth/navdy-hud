package kr.geniu.navdyhud;

/**
 * 콤마 좌표계(미터) → HUD 화면 좌표(픽셀) 투영.
 *
 * 앱 안의 좌표는 openpilot 주행 모델 좌표 하나로 통일한다: x 는 전방 거리,
 * y 는 횡방향이고 음수가 왼쪽이다(laneLines[0]=-3.69 바깥좌, [3]=+3.93 바깥우).
 * 레이더 차량 위치(yRel)는 부호가 반대라 HudView 가 받을 때 뒤집는다.
 *
 * 노면 위 높이 camH 에 카메라가 있고 정면을 본다고 두면 핀홀 투영이 된다:
 *     u = cx + f * y / x
 *     v = horizon + f * camH / x
 * x 가 커질수록 두 값이 소실점(cx, horizon)으로 모인다.
 */
public class Projection {

  /**
   * 이보다 가까운 점은 그리지 않는다.
   *
   * 5m 로 올렸더니 화면 아래 절반이 비고 차선이 공중에 뜬 것처럼 보였다.
   * 2m 면 x=3m 지점이 화면 중하단에 오고 자차선이 좌우 폭을 거의 채운다.
   * 더 가까운 점은 화면 밖으로 나가지만 Canvas 가 알아서 잘라내고,
   * 실제로도 차선은 시야 아래 모서리로 빠져나가는 게 맞다.
   */
  private static final float MIN_X = 2.0f;

  /**
   * 가상 카메라 높이(m). 실제 카메라 높이가 아니라 화면 구도를 정하는 값이다.
   *
   * 1.2m 로 뒀더니 3~90m 가 화면 y=168~323 사이에만 몰리고 아래 30% 가 비어
   * 도로가 공중에 뜬 것처럼 보였다. 높이를 올리면 같은 거리들이 세로로 더
   * 넓게 퍼진다.
   *
   * 상하 1/6 이 투사되지 않아 쓸 수 있는 높이가 480 에서 320 으로 줄었으므로
   * 그만큼 낮춘다. 1.65m 면 3m 가 안전영역 바닥, 50m 가 지평선 근처에 놓인다.
   */
  private static final float CAM_H = 1.65f;

  /** 이보다 멀면 지평선에 뭉쳐 한 점이 된다. 멀리 그릴수록 근거리가 눌린다. */
  public static final float MAX_X = 50.0f;

  /**
   * 콤바이너에 제대로 투사되지 않는 상하 여백(화면 높이 비율).
   *
   * 실차에서 위아래 1/6 이 잘려 보인다. 그 밖으로 그린 것은 운전자에게 닿지
   * 않으므로, 도로도 글자도 이 안쪽에만 배치한다.
   */
  public static final float SAFE_MARGIN = 1f / 6f;

  private float cx, horizon, focal, camH = CAM_H;
  private float safeTop, safeBottom;

  public void setViewport(int w, int h) {
    cx = w * 0.5f;
    safeTop = h * SAFE_MARGIN;
    safeBottom = h * (1f - SAFE_MARGIN);
    // 지평선은 안전영역 안에서 위쪽 30% 지점에 둔다.
    horizon = safeTop + (safeBottom - safeTop) * 0.30f;
    // 640 폭 기준 400px 초점거리가 실차에서 차선 간격이 자연스럽게 보이는 값.
    focal = w * 0.625f;
  }

  /** 안전영역 위쪽 경계. 글자를 이 아래에 둔다. */
  public float safeTop() {
    return safeTop;
  }

  /** 안전영역 아래쪽 경계. 자차 아이콘을 이 위에 둔다. */
  public float safeBottom() {
    return safeBottom;
  }

  public void setCameraHeight(float meters) {
    camH = meters;
  }

  public float horizon() {
    return horizon;
  }

  public float centerX() {
    return cx;
  }

  /** 초점거리(px). 3D 차량 모델을 도로와 같은 투영으로 그릴 때 쓴다. */
  public float focal() {
    return focal;
  }

  /** 가상 카메라 높이(m). */
  public float cameraHeight() {
    return camH;
  }

  public boolean visible(float x) {
    return x >= MIN_X;
  }

  /**
   * 횡방향을 화면 가로로 옮긴다. y 음수(왼쪽)가 화면 왼쪽에 온다.
   *
   * 나브디 화면은 운전석에서 좌우가 뒤집혀 보이지 않는다. 글자가 바로
   * 읽히는 것이 증거다. 그러니 화면 왼쪽이 곧 운전자 왼쪽이다.
   *
   * 예전에는 "나브디 광학계가 좌우를 뒤집는다" 고 보고 여기서 부호를
   * 뒤집었다(cx - f*y/x). 실제 원인은 따로 있었다. 차선(모델 좌표, y 양수가
   * 오른쪽)과 차량(레이더 yRel, y 양수가 왼쪽)이 서로 반대 좌표계인데 같은
   * 공식으로 그려서, 어느 부호로 해도 둘 중 하나는 반대로 나왔다. 그래서
   * 고칠 때마다 다른 쪽이 뒤집혔다. 지금은 차량을 받을 때 모델 좌표로 바꾼다
   * (HudView.addDetection).
   *
   * 좌우 시험: adb shell am start -n kr.geniu.navdyhud/.HudActivity
   *            --ez demo true --es demo_mode turn
   * 좌회전 장면에서 신호 화살표, 휘는 도로, 차, 사각지대 색이 모두 같은 쪽이어야
   * 한다. 최종 확인은 실차에서 한다.
   */
  public float screenX(float x, float y) {
    return cx + focal * y / Math.max(MIN_X, x);
  }

  public float screenY(float x) {
    return horizon + focal * camH / Math.max(MIN_X, x);
  }

  /** 높이 z(m)인 점의 화면 y. 차량처럼 높이가 있는 물체를 입체로 그릴 때 쓴다. */
  public float screenY(float x, float z) {
    return horizon + focal * (camH - z) / Math.max(MIN_X, x);
  }

  /** 거리 x 에서 폭 meters 가 화면에서 차지하는 픽셀. 아이콘 크기 조절용. */
  public float scale(float x, float meters) {
    return focal * meters / Math.max(MIN_X, x);
  }
}
