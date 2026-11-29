package kr.geniu.navdyhud;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.ArrayList;

/**
 * Navdy HUD용 경량 소프트웨어 3D 차량 렌더러 (Android Canvas / API 22, Zero-GC).
 *
 * 월드 좌표계 (Projection.java 동일):
 *   +X : 전방 거리 (m)
 *   +Y : 우측 횡방향 (m, 음수가 좌측)
 *   +Z : 지면 기준 높이 (m)
 *   yawRad : 0 = 자차와 같은 방향(+X), 양수(+) = 우회전(시계방향), 음수(-) = 좌회전
 *
 * 모델 원점은 차체 한가운데다. 콤마가 주는 거리(dRel)는 뒤범퍼까지라
 * HudView 가 rearOffset 만큼 앞으로 옮겨서 넘긴다.
 */
public final class LeadVehicle3DRenderer {

    // MEB_ACC_01.Lead_Type (k값)
    public static final int KIND_UNKNOWN    = 0;
    public static final int KIND_TRUCK      = 2; // 트럭 (버스 포함)
    public static final int KIND_CAR        = 3; // 승용차 (기본)
    public static final int KIND_MOTORCYCLE = 4; // 오토바이
    public static final int KIND_BICYCLE    = 5; // 자전거

    // 면 재질 타입
    private static final byte MAT_BODY_TOP   = 0; // 지붕·상판 (가장 밝은 화이트 채움)
    private static final byte MAT_BODY_END   = 1; // 전·후면 (중간 화이트 채움)
    private static final byte MAT_BODY_SIDE  = 2; // 측면 (약간 어두운 화이트 채움 → 3D 입체감)
    private static final byte MAT_GLASS      = 3; // 유리창 (어두운 컷아웃)
    private static final byte MAT_TIRE       = 4; // 타이어
    private static final byte MAT_TAILLIGHT  = 5; // 후미등 (평소 시안/은은, 급제동 시 강렬한 레드)
    private static final byte MAT_HEADLIGHT  = 6; // 전조등 (회전·역주행 시 전면 식별)
    private static final byte MAT_MARKER     = 7; // 트럭 상단 차폭등

    // 레이어 (고체 본체 먼저 정렬 렌더링 → 카메라를 향한 램프류 후렌더링, Z-fighting 방지)
    // 바퀴는 차체 안쪽에 반쯤 묻힌 상자라, 거리순 정렬에 맡기면 차가 옆으로 틀어졌을 때
    // 바퀴가 차체 옆면 앞에 그려진다. 바퀴를 맨 먼저 깔고 차체가 덮게 한다.
    private static final byte LAYER_TIRE  = 0;
    private static final byte LAYER_SOLID = 1;
    private static final byte LAYER_LIGHT = 2;

    // ── 콤바이너 HUD 색상 튜닝 포인트 ──
    private static final int COLOR_BODY_TOP    = 0xFF9EA6B0; // 상판 (~63% 화이트)
    private static final int COLOR_BODY_END    = 0xFF868E98; // 전후면 (~54% 화이트)
    private static final int COLOR_BODY_SIDE   = 0xFF707882; // 측면 (~46% 화이트)
    private static final int COLOR_GLASS       = 0xFF101318; // 유리 (어둡게 비워 명암 분리)
    private static final int COLOR_TIRE        = 0xFF0A0C10; // 타이어
    private static final int COLOR_OUTLINE     = 0xFFFFFFFF; // 100% 순백 외곽선
    private static final int COLOR_HEADLIGHT   = 0xFFE6FAFF; // 전조등 (밝은 화이트-시안)
    private static final int COLOR_TAIL_NORMAL = 0xFF38C8E8; // 일반 주행 후미등 포인트 (시안)
    private static final int COLOR_BRAKE_GLOW  = 0x58FF1818; // 급제동 레드 후광
    private static final int COLOR_BRAKE_MAIN  = 0xFFFF2020; // 급제동 메인 레드
    private static final int COLOR_BRAKE_CORE  = 0xFFFFA0A0; // 급제동 LED 코어

    // 근접 클리핑 평면 (옆을 스쳐 지나가는 차량 깨짐 방지)
    private static final float NEAR_X = 0.6f;
    // 이보다 먼 차는 생략. HUD 는 주된 앞차를 거리와 무관하게 그려 왔으므로 넉넉히 둔다.
    private static final float FAR_X = 150f;

    // 작업 버퍼 상한 (프레임당 객체 할당 0)
    private static final int MAX_VERTS = 128;
    private static final int MAX_FACES = 96;

    // 사전 빌드된 4종 3D 모델
    private final Model3D modelTruck;
    private final Model3D modelCar;
    private final Model3D modelMoto;
    private final Model3D modelBike;

    // 재사용 Paint & Path
    private final Paint fillPaint      = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brakeGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brakeCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path  polyPath       = new Path();

    // 정점 월드 변환 버퍼
    private final float[] wX = new float[MAX_VERTS];
    private final float[] wY = new float[MAX_VERTS];
    private final float[] wZ = new float[MAX_VERTS];

    // 클리핑 입력·출력 버퍼 (사각형 1평면 절단 시 최대 5정점)
    private final float[] inX = new float[4];
    private final float[] inY = new float[4];
    private final float[] inZ = new float[4];
    private final float[] clipX = new float[6];
    private final float[] clipY = new float[6];
    private final float[] clipZ = new float[6];

    // 가시 면 투영 캐시 (정렬 후 한 번에 드로잉)
    private final int[]   visCount  = new int[MAX_FACES];
    private final float[] visU      = new float[MAX_FACES * 6];
    private final float[] visV      = new float[MAX_FACES * 6];
    private final float[] visDistSq = new float[MAX_FACES];
    private final byte[]  visMat    = new byte[MAX_FACES];
    private final byte[]  visLayer  = new byte[MAX_FACES];
    private final int[]   sortIdx   = new int[MAX_FACES];

    public LeadVehicle3DRenderer() {
        fillPaint.setStyle(Paint.Style.FILL);

        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setColor(COLOR_OUTLINE);
        outlinePaint.setStrokeJoin(Paint.Join.ROUND);
        outlinePaint.setStrokeCap(Paint.Cap.ROUND);

        brakeGlowPaint.setStyle(Paint.Style.STROKE);
        brakeGlowPaint.setColor(COLOR_BRAKE_GLOW);
        brakeGlowPaint.setStrokeJoin(Paint.Join.ROUND);
        brakeGlowPaint.setStrokeCap(Paint.Cap.ROUND);

        brakeCorePaint.setStyle(Paint.Style.STROKE);
        brakeCorePaint.setColor(COLOR_BRAKE_CORE);
        brakeCorePaint.setStrokeJoin(Paint.Join.ROUND);
        brakeCorePaint.setStrokeCap(Paint.Cap.ROUND);

        modelTruck = buildTruckModel();
        modelCar   = buildCarModel();
        modelMoto  = buildMotorcycleModel();
        modelBike  = buildBicycleModel();
    }

    /** 모델 원점(차체 중심)에서 가장 뒤 끝까지의 거리(m). dRel(뒤범퍼 거리)을 중심으로 옮길 때 쓴다. */
    public static float rearOffset(int kind) {
        switch (kind) {
            case KIND_TRUCK:      return 3.30f;
            case KIND_MOTORCYCLE: return 0.96f;
            case KIND_BICYCLE:    return 0.86f;
            default:              return 2.20f;
        }
    }

    /** 모델의 가장 높은 곳(m). 거리 글자를 그 위에 놓는다. */
    public static float heightOf(int kind) {
        switch (kind) {
            case KIND_TRUCK: return 3.05f;
            case KIND_MOTORCYCLE:
            case KIND_BICYCLE: return 1.60f;
            default:         return 1.56f;
        }
    }

    /**
     * Projection.java의 기본 투영 상수를 사용해 단일 3D 차량을 렌더링합니다.
     *
     * @param canvas   HudView Canvas
     * @param viewW    HUD 화면 폭 (640)
     * @param viewH    HUD 화면 높이 (480)
     * @param x        차량 중심 전방 거리 (m)
     * @param y        차량 중심 횡방향 거리 (m, 좌측 음수 / 우측 양수)
     * @param yawRad   차량 진행 각도 (rad, 0=직진, +=우회전, -=좌회전)
     * @param kind     MEB_ACC_01.Lead_Type (2=트럭, 3=승용차, 4=오토바이, 5=자전거)
     * @param braking  급감속/제동 여부
     */
    public void draw(Canvas canvas, int viewW, int viewH,
                     float x, float y, float yawRad, int kind, boolean braking) {
        float cx       = viewW * 0.5f;
        float horizonY = viewH * 0.30f; // Projection.java 기본 지평선
        float focalPx  = viewW * 0.625f; // Projection.java 기본 초점거리
        float camH     = 2.2f;           // Projection.java 기본 가상 카메라 높이
        draw(canvas, cx, horizonY, focalPx, camH, x, y, yawRad, kind, braking);
    }

    /**
     * Projection 파라미터를 직접 지정해 3D 차량을 렌더링합니다.
     * 여러 대의 차량을 동시에 그릴 때는 원거리 → 근거리(x*x + y*y 내림차순) 순서로 호출하세요.
     */
    public void draw(Canvas canvas,
                     float cx, float horizonY, float focalPx, float camH,
                     float worldX, float worldY, float yawRad,
                     int kind, boolean braking) {

        Model3D m = selectModel(kind);

        // 차량 전체가 카메라 뒤에 있거나 너무 멀면 생략
        if (worldX + m.boundRadius < NEAR_X || worldX > FAR_X) return;

        // 1. 모든 로컬 정점을 yaw 회전 + 월드 좌표 이동 (좌수계: +X전방, +Y우측, +Z상방)
        float cos = (float) Math.cos(yawRad);
        float sin = (float) Math.sin(yawRad);
        int nv = m.vertCount;
        for (int i = 0; i < nv; i++) {
            float lx = m.vx[i];
            float ly = m.vy[i];
            wX[i] = worldX + lx * cos - ly * sin;
            wY[i] = worldY + lx * sin + ly * cos;
            wZ[i] = m.vz[i];
        }

        // 2. 면 단위 근접 클리핑 → 투영 → 백페이스 컬링
        int visTotal = 0;
        int nf = m.faceCount;
        for (int f = 0; f < nf; f++) {
            int i0 = m.f0[f], i1 = m.f1[f], i2 = m.f2[f], i3 = m.f3[f];

            int cCount = clipQuadNearPlane(
                    wX[i0], wY[i0], wZ[i0],
                    wX[i1], wY[i1], wZ[i1],
                    wX[i2], wY[i2], wZ[i2],
                    wX[i3], wY[i3], wZ[i3]
            );
            if (cCount < 3) continue;

            int base = visTotal * 6;
            float sumX = 0f, sumY = 0f, sumZ = 0f;
            for (int k = 0; k < cCount; k++) {
                float px = clipX[k];
                float py = clipY[k];
                float pz = clipZ[k];
                float invX = focalPx / px;
                visU[base + k] = cx + py * invX;
                visV[base + k] = horizonY + (camH - pz) * invX;
                sumX += px;
                sumY += py;
                sumZ += pz;
            }

            // 화면 공간 부호 넓이 기반 백페이스 컬링 (외부에서 CCW 정의 → 가시면은 area2 < 0)
            float u0 = visU[base];
            float v0 = visV[base];
            float area2 = 0f;
            for (int k = 1; k < cCount - 1; k++) {
                float du1 = visU[base + k] - u0;
                float dv1 = visV[base + k] - v0;
                float du2 = visU[base + k + 1] - u0;
                float dv2 = visV[base + k + 1] - v0;
                area2 += (du1 * dv2 - dv1 * du2);
            }
            if (area2 >= -0.25f) continue;

            float invN = 1f / cCount;
            float mx = sumX * invN;
            float my = sumY * invN;
            float mz = sumZ * invN - camH;

            visCount[visTotal]  = cCount;
            visDistSq[visTotal] = mx * mx + my * my + mz * mz;
            visMat[visTotal]    = m.faceMat[f];
            visLayer[visTotal]  = m.faceLayer[f];
            sortIdx[visTotal]   = visTotal;
            visTotal++;
        }

        if (visTotal == 0) return;

        // 3. 삽입 정렬 (레이어 오름차순 → 같은 레이어 내 카메라 거리 내림차순: 먼 면 먼저)
        for (int i = 1; i < visTotal; i++) {
            int key = sortIdx[i];
            byte keyLayer = visLayer[key];
            float keyDist = visDistSq[key];
            int j = i - 1;
            while (j >= 0) {
                int cur = sortIdx[j];
                byte curLayer = visLayer[cur];
                boolean shouldSwap = (curLayer > keyLayer)
                        || (curLayer == keyLayer && visDistSq[cur] < keyDist);
                if (!shouldSwap) break;
                sortIdx[j + 1] = cur;
                j--;
            }
            sortIdx[j + 1] = key;
        }

        // 거리에 따른 외곽선 굵기 (원거리에서도 뭉개지지 않게 1.2~2.4px 클램핑)
        float distRef = Math.max(worldX, 3.0f);
        float strokeW = clamp((focalPx * 0.032f) / distRef, 1.2f, 2.4f);
        outlinePaint.setStrokeWidth(strokeW);
        brakeGlowPaint.setStrokeWidth(strokeW * 3.4f);
        brakeCorePaint.setStrokeWidth(strokeW * 0.65f);

        // 4. 정렬된 면 렌더링
        for (int s = 0; s < visTotal; s++) {
            int idx = sortIdx[s];
            int cnt = visCount[idx];
            int base = idx * 6;
            byte mat = visMat[idx];

            polyPath.rewind();
            polyPath.moveTo(visU[base], visV[base]);
            for (int k = 1; k < cnt; k++) {
                polyPath.lineTo(visU[base + k], visV[base + k]);
            }
            polyPath.close();

            if (mat == MAT_TAILLIGHT || mat == MAT_MARKER) {
                if (braking) {
                    canvas.drawPath(polyPath, brakeGlowPaint);
                    fillPaint.setColor(COLOR_BRAKE_MAIN);
                    canvas.drawPath(polyPath, fillPaint);
                    canvas.drawPath(polyPath, brakeCorePaint);
                } else {
                    fillPaint.setColor(COLOR_TAIL_NORMAL);
                    canvas.drawPath(polyPath, fillPaint);
                }
            } else if (mat == MAT_HEADLIGHT) {
                fillPaint.setColor(COLOR_HEADLIGHT);
                canvas.drawPath(polyPath, fillPaint);
            } else {
                fillPaint.setColor(colorForMaterial(mat));
                canvas.drawPath(polyPath, fillPaint);
                canvas.drawPath(polyPath, outlinePaint);
            }
        }
    }

    /** Sutherland-Hodgman 단일 평면(x >= NEAR_X) 클리핑 */
    private int clipQuadNearPlane(
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3) {

        inX[0] = x0; inX[1] = x1; inX[2] = x2; inX[3] = x3;
        inY[0] = y0; inY[1] = y1; inY[2] = y2; inY[3] = y3;
        inZ[0] = z0; inZ[1] = z1; inZ[2] = z2; inZ[3] = z3;

        int outCount = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            float ax = inX[i], ay = inY[i], az = inZ[i];
            float bx = inX[j], by = inY[j], bz = inZ[j];
            boolean inA = (ax >= NEAR_X);
            boolean inB = (bx >= NEAR_X);

            if (inA) {
                clipX[outCount] = ax;
                clipY[outCount] = ay;
                clipZ[outCount] = az;
                outCount++;
            }
            if (inA != inB) {
                float t = (NEAR_X - ax) / (bx - ax);
                clipX[outCount] = NEAR_X;
                clipY[outCount] = ay + t * (by - ay);
                clipZ[outCount] = az + t * (bz - az);
                outCount++;
            }
        }
        return outCount;
    }

    private Model3D selectModel(int kind) {
        switch (kind) {
            case KIND_TRUCK:      return modelTruck;
            case KIND_MOTORCYCLE: return modelMoto;
            case KIND_BICYCLE:    return modelBike;
            case KIND_CAR:
            case KIND_UNKNOWN:
            default:              return modelCar;
        }
    }

    private static int colorForMaterial(byte mat) {
        switch (mat) {
            case MAT_BODY_TOP:  return COLOR_BODY_TOP;
            case MAT_BODY_END:  return COLOR_BODY_END;
            case MAT_BODY_SIDE: return COLOR_BODY_SIDE;
            case MAT_GLASS:     return COLOR_GLASS;
            case MAT_TIRE:      return COLOR_TIRE;
            default:            return COLOR_BODY_END;
        }
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    // =========================================================================
    // 3D 모델 빌더 (실측 미터 단위: 승용차 4.5m×1.85m, 트럭 6.6m×2.45m 등)
    // =========================================================================

    /** k=3 / 0: CAR (VW ID.4 / 모던 해치백-SUV 비율: 길이 4.4m, 폭 1.84m, 높이 1.58m) */
    private static Model3D buildCarModel() {
        ModelBuilder b = new ModelBuilder();

        // 4륜 타이어
        b.addWheel(-1.68f, -1.04f, -0.92f, -0.68f, 0.0f, 0.62f);
        b.addWheel(-1.68f, -1.04f,  0.68f,  0.92f, 0.0f, 0.62f);
        b.addWheel( 1.04f,  1.68f, -0.92f, -0.68f, 0.0f, 0.62f);
        b.addWheel( 1.04f,  1.68f,  0.68f,  0.92f, 0.0f, 0.62f);

        // 하단 차체 (앞쪽 후드가 살짝 낮아지는 스포티한 실루엣)
        b.addFrustum(
                -2.20f, 2.20f, -0.92f, 0.92f, 0.28f,
                -2.10f, 2.08f, -0.88f, 0.88f, 0.92f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP
        );

        // 상단 캐빈 (앞·뒤·측면 다크 글라스 + 밝은 화이트 루프)
        b.addFrustum(
                -1.88f, 1.05f, -0.82f, 0.82f, 0.92f,
                -1.32f, 0.40f, -0.66f, 0.66f, 1.56f,
                MAT_GLASS, MAT_GLASS, MAT_GLASS, MAT_BODY_TOP
        );

        // 후면 일체형 LED 테일램프 + 상단 보조제동등 (후면 외측에 2cm 띄워 배치)
        b.addRearLight(-2.14f, -0.80f, -0.14f, 0.72f, 0.86f, MAT_TAILLIGHT);
        b.addRearLight(-2.14f,  0.14f,  0.80f, 0.72f, 0.86f, MAT_TAILLIGHT);
        b.addRearLight(-1.36f, -0.26f,  0.26f, 1.48f, 1.54f, MAT_TAILLIGHT);

        // 전면 LED 헤드라이트 (좌·우회전 또는 교차로 진입 시 전면 즉시 식별)
        b.addFrontLight(2.12f, -0.80f, -0.34f, 0.66f, 0.80f, MAT_HEADLIGHT);
        b.addFrontLight(2.12f,  0.34f,  0.80f, 0.66f, 0.80f, MAT_HEADLIGHT);

        return b.build(2.6f);
    }

    /** k=2: TRUCK (상용 탑차/버스 비율: 길이 6.5m, 폭 2.46m, 높이 3.05m) */
    private static Model3D buildTruckModel() {
        ModelBuilder b = new ModelBuilder();

        // 대형 복륜 타이어 4개
        b.addWheel(-2.40f, -1.55f, -1.22f, -0.84f, 0.0f, 0.88f);
        b.addWheel(-2.40f, -1.55f,  0.84f,  1.22f, 0.0f, 0.88f);
        b.addWheel( 1.65f,  2.48f, -1.22f, -0.88f, 0.0f, 0.88f);
        b.addWheel( 1.65f,  2.48f,  0.88f,  1.22f, 0.0f, 0.88f);

        // 하단 후면 범퍼
        b.addBox(-3.30f, -2.95f, -1.18f, 1.18f, 0.42f, 0.82f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 대형 화물 탑차 박스
        b.addBox(-3.30f, 1.55f, -1.23f, 1.23f, 0.82f, 3.05f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 전면 운전석(캡) 하부
        b.addBox(1.60f, 3.20f, -1.16f, 1.16f, 0.46f, 1.50f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 전면 운전석(캡) 상부 유리창 + 루프
        b.addFrustum(
                1.60f, 3.18f, -1.14f, 1.14f, 1.50f,
                1.60f, 2.96f, -1.08f, 1.08f, 2.48f,
                MAT_BODY_END, MAT_GLASS, MAT_GLASS, MAT_BODY_TOP
        );

        // 후면 하단 직사각 브레이크등 + 상단 차폭등
        b.addRearLight(-3.32f, -1.08f, -0.56f, 0.52f, 0.72f, MAT_TAILLIGHT);
        b.addRearLight(-3.32f,  0.56f,  1.08f, 0.52f, 0.72f, MAT_TAILLIGHT);
        b.addRearLight(-3.32f, -1.14f, -0.84f, 2.90f, 3.00f, MAT_MARKER);
        b.addRearLight(-3.32f,  0.84f,  1.14f, 2.90f, 3.00f, MAT_MARKER);
        b.addRearLight(-3.32f, -0.22f,  0.22f, 2.90f, 3.00f, MAT_MARKER);

        // 전면 헤드라이트
        b.addFrontLight(3.22f, -1.04f, -0.58f, 0.66f, 0.88f, MAT_HEADLIGHT);
        b.addFrontLight(3.22f,  0.58f,  1.04f, 0.66f, 0.88f, MAT_HEADLIGHT);

        return b.build(3.8f);
    }

    /** k=4: MOTORCYCLE (오토바이 + 라이더: 길이 2.1m, 폭 0.84m, 높이 1.60m) */
    private static Model3D buildMotorcycleModel() {
        ModelBuilder b = new ModelBuilder();

        // 두꺼운 전·후 단일 타이어
        b.addWheel(-0.96f, -0.34f, -0.12f, 0.12f, 0.0f, 0.60f);
        b.addWheel( 0.34f,  0.96f, -0.12f, 0.12f, 0.0f, 0.60f);

        // 차체 페어링·연료탱크
        b.addFrustum(
                -0.84f, 0.72f, -0.20f, 0.20f, 0.34f,
                -0.78f, 0.64f, -0.24f, 0.24f, 0.94f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP
        );

        // 핸들바
        b.addBox(0.36f, 0.48f, -0.44f, 0.44f, 0.94f, 1.04f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 라이더 상체 (살짝 전경 자세)
        b.addFrustum(
                -0.38f, 0.10f, -0.22f, 0.22f, 0.88f,
                -0.18f, 0.24f, -0.28f, 0.28f, 1.34f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP
        );

        // 헬멧
        b.addBox(-0.10f, 0.20f, -0.15f, 0.15f, 1.34f, 1.60f,
                MAT_BODY_END, MAT_GLASS, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 후미등 + 전조등
        b.addRearLight(-0.84f, -0.13f, 0.13f, 0.68f, 0.84f, MAT_TAILLIGHT);
        b.addFrontLight(0.70f, -0.14f, 0.14f, 0.72f, 0.90f, MAT_HEADLIGHT);

        return b.build(1.3f);
    }

    /** k=5: BICYCLE (슬림 자전거 + 사이클리스트: 길이 1.75m, 폭 0.52m, 높이 1.60m) */
    private static Model3D buildBicycleModel() {
        ModelBuilder b = new ModelBuilder();

        // 슬림한 전·후 타이어
        b.addWheel(-0.86f, -0.22f, -0.05f, 0.05f, 0.0f, 0.68f);
        b.addWheel( 0.22f,  0.86f, -0.05f, 0.05f, 0.0f, 0.68f);

        // 프레임 본체
        b.addBox(-0.48f, 0.48f, -0.06f, 0.06f, 0.42f, 0.92f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 슬림 핸들바
        b.addBox(0.36f, 0.46f, -0.26f, 0.26f, 0.92f, 1.00f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 사이클리스트 상체 (전방 숙임)
        b.addFrustum(
                -0.34f, 0.04f, -0.16f, 0.16f, 0.92f,
                -0.08f, 0.24f, -0.22f, 0.22f, 1.38f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP
        );

        // 에어로 헬멧
        b.addBox(0.02f, 0.28f, -0.11f, 0.11f, 1.38f, 1.60f,
                MAT_BODY_END, MAT_BODY_END, MAT_BODY_SIDE, MAT_BODY_TOP);

        // 후방 안전등
        b.addRearLight(-0.50f, -0.06f, 0.06f, 0.72f, 0.86f, MAT_TAILLIGHT);

        return b.build(1.1f);
    }

    // ── 내부 정적 메시 컨테이너 & 빌더 ───────────────────────────────────────

    private static final class Model3D {
        final int vertCount, faceCount;
        final float boundRadius;
        final float[] vx, vy, vz;
        final int[] f0, f1, f2, f3;
        final byte[] faceMat, faceLayer;

        Model3D(float[] vx, float[] vy, float[] vz,
                int[] f0, int[] f1, int[] f2, int[] f3,
                byte[] faceMat, byte[] faceLayer, float boundRadius) {
            this.vertCount = vx.length;
            this.faceCount = f0.length;
            this.vx = vx; this.vy = vy; this.vz = vz;
            this.f0 = f0; this.f1 = f1; this.f2 = f2; this.f3 = f3;
            this.faceMat = faceMat; this.faceLayer = faceLayer;
            this.boundRadius = boundRadius;
        }
    }

    private static final class ModelBuilder {
        private final ArrayList<float[]> verts = new ArrayList<float[]>();
        private final ArrayList<int[]>   faces = new ArrayList<int[]>();

        private int addVert(float x, float y, float z) {
            int idx = verts.size();
            verts.add(new float[]{ x, y, z });
            return idx;
        }

        private void addFace(int i0, int i1, int i2, int i3, byte mat, byte layer) {
            faces.add(new int[]{ i0, i1, i2, i3, mat, layer });
        }

        void addWheel(float x0, float x1, float y0, float y1, float z0, float z1) {
            int first = faces.size();
            addBox(x0, x1, y0, y1, z0, z1, MAT_TIRE, MAT_TIRE, MAT_TIRE, MAT_TIRE);
            for (int i = first; i < faces.size(); i++) {
                faces.get(i)[5] = LAYER_TIRE;
            }
        }

        void addBox(float x0, float x1, float y0, float y1, float z0, float z1,
                    byte matRear, byte matFront, byte matSide, byte matTop) {
            addFrustum(x0, x1, y0, y1, z0, x0, x1, y0, y1, z1,
                    matRear, matFront, matSide, matTop);
        }

        /**
         * 사각뿔대(Frustum) 추가 — 모든 면은 외부에서 보았을 때 반시계(CCW) 와인딩.
         * 하단면은 지면 방향(카메라보다 아래라 불가시)이므로 생략해 연산량 절감.
         */
        void addFrustum(float bx0, float bx1, float by0, float by1, float z0,
                        float tx0, float tx1, float ty0, float ty1, float z1,
                        byte matRear, byte matFront, byte matSide, byte matTop) {
            int v0 = addVert(bx0, by0, z0); // Rear-Bottom-Left
            int v1 = addVert(bx0, by1, z0); // Rear-Bottom-Right
            int v2 = addVert(bx1, by1, z0); // Front-Bottom-Right
            int v3 = addVert(bx1, by0, z0); // Front-Bottom-Left
            int v4 = addVert(tx0, ty0, z1); // Rear-Top-Left
            int v5 = addVert(tx0, ty1, z1); // Rear-Top-Right
            int v6 = addVert(tx1, ty1, z1); // Front-Top-Right
            int v7 = addVert(tx1, ty0, z1); // Front-Top-Left

            addFace(v0, v1, v5, v4, matRear,  LAYER_SOLID); // 후면 (-X)
            addFace(v2, v3, v7, v6, matFront, LAYER_SOLID); // 전면 (+X)
            addFace(v1, v2, v6, v5, matSide,  LAYER_SOLID); // 우측면 (+Y)
            addFace(v3, v0, v4, v7, matSide,  LAYER_SOLID); // 좌측면 (-Y)
            addFace(v4, v5, v6, v7, matTop,   LAYER_SOLID); // 상면 (+Z)
        }

        /** 후면(-X 방향) 부착 램프 */
        void addRearLight(float x, float y0, float y1, float z0, float z1, byte mat) {
            int v0 = addVert(x, y0, z0);
            int v1 = addVert(x, y1, z0);
            int v2 = addVert(x, y1, z1);
            int v3 = addVert(x, y0, z1);
            addFace(v0, v1, v2, v3, mat, LAYER_LIGHT);
        }

        /** 전면(+X 방향) 부착 램프 */
        void addFrontLight(float x, float y0, float y1, float z0, float z1, byte mat) {
            int v0 = addVert(x, y1, z0);
            int v1 = addVert(x, y0, z0);
            int v2 = addVert(x, y0, z1);
            int v3 = addVert(x, y1, z1);
            addFace(v0, v1, v2, v3, mat, LAYER_LIGHT);
        }

        Model3D build(float boundRadius) {
            int nv = verts.size();
            int nf = faces.size();
            float[] vx = new float[nv], vy = new float[nv], vz = new float[nv];
            for (int i = 0; i < nv; i++) {
                float[] v = verts.get(i);
                vx[i] = v[0]; vy[i] = v[1]; vz[i] = v[2];
            }
            int[] f0 = new int[nf], f1 = new int[nf], f2 = new int[nf], f3 = new int[nf];
            byte[] fm = new byte[nf], fl = new byte[nf];
            for (int i = 0; i < nf; i++) {
                int[] f = faces.get(i);
                f0[i] = f[0]; f1[i] = f[1]; f2[i] = f[2]; f3[i] = f[3];
                fm[i] = (byte) f[4]; fl[i] = (byte) f[5];
            }
            return new Model3D(vx, vy, vz, f0, f1, f2, f3, fm, fl, boundRadius);
        }
    }
}
