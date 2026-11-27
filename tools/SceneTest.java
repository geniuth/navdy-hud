package kr.geniu.navdyhud;

/**
 * Scene 의 추적/평활 규칙 시험. 안드로이드 없이 PC 에서 돈다.
 *
 *   javac -encoding UTF-8 -d build/scenetest src/kr/geniu/navdyhud/Scene.java tools/SceneTest.java
 *   java -cp build/scenetest kr.geniu.navdyhud.SceneTest
 */
public final class SceneTest {

  private static void check(boolean ok, String what) {
    if (!ok) {
      throw new AssertionError(what);
    }
    System.out.println("ok " + what);
  }

  private static int confirmed(Scene s) {
    int n = 0;
    for (Scene.Car c : s.cars) {
      n += c.confirmed() ? 1 : 0;
    }
    return n;
  }

  public static void main(String[] args) {
    float[] d = new float[8], y = new float[8], v = new float[8], a = new float[8];

    // 한두 프레임짜리 헛검출은 그려지지 않는다.
    Scene s = new Scene();
    d[0] = 30; y[0] = 3.5f;
    s.ingestCars(d, y, v, a, 1, -1, 1000);
    s.ingestCars(d, y, v, a, 1, -1, 1100);
    check(confirmed(s) == 0, "두 프레임만 잡힌 차는 안 그린다");
    s.ingestCars(d, y, v, a, 1, -1, 1200);
    check(confirmed(s) == 1, "세 프레임 연속이면 그린다");

    // 잠깐 놓쳐도 유지하고, 오래 놓치면 지운다.
    s.ingestCars(d, y, v, a, 0, -1, 1300);
    s.ingestCars(d, y, v, a, 0, -1, 1700);
    check(confirmed(s) == 1, "0.5초 놓친 차는 유지한다");
    s.ingestCars(d, y, v, a, 0, -1, 1900);
    check(s.cars.isEmpty(), "0.7초 놓친 차는 지운다");

    // 물체 종류: 앞차에 붙고, 잠깐 비어도 유지하다가 오래 비면 모름으로 돌아간다.
    s = new Scene();
    int[] k = new int[8];
    d[0] = 25; y[0] = 0; k[0] = 4;
    s.ingestCars(d, y, v, a, k, 1, 0, 1000);
    check(s.cars.get(0).kind == 4, "앞차에 오토바이 종류가 붙는다");
    k[0] = 0;
    s.ingestCars(d, y, v, a, k, 1, 0, 2000);
    check(s.cars.get(0).kind == 4, "종류 정보가 1초 비어도 유지한다");
    s.ingestCars(d, y, v, a, k, 1, 0, 4500);
    check(s.cars.get(0).kind == 0, "3초 넘게 비면 모름으로 돌아간다");
    k[0] = 2;
    s.ingestCars(d, y, v, a, k, 1, 0, 4600);
    check(s.cars.get(0).kind == 2, "새 종류가 오면 바로 바뀐다");

    // 한 차에서 잡힌 여러 점은 하나로 합친다.
    s = new Scene();
    d[0] = 20; y[0] = 3.4f; d[1] = 22.5f; y[1] = 3.9f; d[2] = 23f; y[2] = 2.9f;
    for (int i = 0; i < 4; i++) {
      s.ingestCars(d, y, v, a, 3, -1, 1000 + i * 100);
    }
    check(s.cars.size() == 1, "차 한 대 크기 안의 검출 셋은 한 대다");

    // 주된 앞차는 바로 그리고, 검출이 튀어도 화면 위치는 조금씩 따라간다.
    s = new Scene();
    d[0] = 10; y[0] = 0;
    s.ingestCars(d, y, v, a, 1, 0, 1000);
    s.step(1000);
    check(confirmed(s) == 1 && s.cars.get(0).primary, "주된 앞차는 첫 프레임부터 그린다");
    d[0] = 12; y[0] = 0.8f;
    s.ingestCars(d, y, v, a, 1, 0, 1100);
    s.step(1100);
    Scene.Car lead = s.cars.get(0);
    check(s.cars.size() == 1 && lead.d > 10f && lead.d < 11f && lead.y < 0.3f,
        "튄 검출은 같은 차로 잇고 위치는 일부만 따라간다");
    for (int i = 0; i < 20; i++) {
      s.ingestCars(d, y, v, a, 1, 0, 1200 + i * 100);
      s.step(1200 + i * 100);
    }
    check(Math.abs(lead.d - 12f) < 0.1f && Math.abs(lead.y - 0.8f) < 0.05f, "계속 그 값이면 결국 도착한다");

    // 브레이크등은 기준 근처에서 깜빡이지 않는다.
    a[0] = -1.0f;
    for (int i = 0; i < 5; i++) {
      s.ingestCars(d, y, v, a, 1, 0, 4000 + i * 100);
    }
    check(lead.braking, "급감속이면 켠다");
    a[0] = -0.5f;
    for (int i = 0; i < 10; i++) {
      s.ingestCars(d, y, v, a, 1, 0, 4500 + i * 100);
    }
    check(lead.braking, "끄는 기준(-0.3) 위로 올라오기 전에는 켜 둔다");
    a[0] = 0f;
    for (int i = 0; i < 12; i++) {
      s.ingestCars(d, y, v, a, 1, 0, 5500 + i * 100);
    }
    check(!lead.braking, "감속이 끝나면 끈다");
    a[0] = 0f;

    // 먼 차부터 그리도록 정렬한다.
    s = new Scene();
    d[0] = 10; y[0] = 0; d[1] = 40; y[1] = 3.5f; d[2] = 25; y[2] = -3.5f;
    for (int i = 0; i < 3; i++) {
      s.ingestCars(d, y, v, a, 3, 0, 1000 + i * 100);
    }
    s.step(1300);
    check(s.cars.get(0).d > s.cars.get(1).d && s.cars.get(1).d > s.cars.get(2).d, "먼 차부터 정렬한다");

    // 차선: 신뢰도가 기준을 넘나들어도 깜빡이지 않는다.
    float[] lx = {0, 10, 20, 30}, ly = {1.8f, 1.8f, 1.8f, 1.8f};
    Scene.Line line = new Scene.Line();
    line.ingest(lx, ly, 4, 0.25f, 1000);
    check(!line.on, "켜는 기준(0.30) 밑에서는 안 켠다");
    line.ingest(lx, ly, 4, 0.35f, 1100);
    line.ingest(lx, ly, 4, 0.22f, 1200);
    check(line.on, "켜진 뒤에는 끄는 기준(0.20) 위에서 유지한다");
    line.ingest(lx, ly, 4, 0.05f, 1500);
    check(line.on, "신뢰도가 떨어져도 0.6초는 유지한다");
    line.ingest(lx, ly, 4, 0.05f, 1900);
    check(!line.on, "그 뒤에는 끈다");

    // 차선 점은 튀는 값을 일부만 따라간다.
    line.ingest(lx, ly, 4, 0.9f, 2000);
    float[] jump = {2.8f, 2.8f, 2.8f, 2.8f};
    line.ingest(lx, jump, 4, 0.9f, 2100);
    check(line.y[1] > 1.8f && line.y[1] < 2.4f, "차선 점은 조금씩 따라간다");
    check(Math.abs(line.yAt(15f) - line.y[1]) < 0.01f && Math.abs(line.slopeAt(15f)) < 0.01f,
        "yAt/slopeAt 은 구간을 보간한다");

    // 차로 가운데로 당긴다.
    s = new Scene();
    float[] left = {-1.75f, -1.75f, -1.75f, -1.75f}, right = {1.75f, 1.75f, 1.75f, 1.75f};
    s.lanes[1].ingest(lx, left, 4, 0.9f, 1000);
    s.lanes[2].ingest(lx, right, 4, 0.9f, 1000);
    check(Math.abs(s.snapY(20f, 0.5f) - 0.2f) < 0.01f, "자차로 차는 가운데(0)로 60% 당긴다");
    check(Math.abs(s.snapY(20f, 3.0f) - 3.3f) < 0.01f, "옆 차로 차는 그 차로 가운데(3.5)로 당긴다");

    System.out.println("all ok");
  }
}
