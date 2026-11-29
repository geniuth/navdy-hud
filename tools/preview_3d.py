"""LeadVehicle3DRenderer 를 PC 에서 미리 보기 (같은 모델, 같은 투영, 같은 정렬·컬링).

기기 없이 모양을 확인하려고 만든 이식본이다. 모델 수치는 LeadVehicle3DRenderer.java 와
같아야 한다. 투영은 Projection.java(640x480): cx 320, 지평선 176, 초점 400, 카메라 1.65m.

사용: python tools/preview_3d.py out.png
"""
import math
import sys

from PIL import Image, ImageDraw

W, H = 640, 480
CX, HORIZON, FOCAL, CAMH = 320.0, 176.0, 400.0, 1.65
NEAR_X = 0.6

BODY_TOP, BODY_END, BODY_SIDE, GLASS, TIRE, TAIL, HEAD, MARKER = range(8)
COLORS = {BODY_TOP: (0x9E, 0xA6, 0xB0), BODY_END: (0x86, 0x8E, 0x98), BODY_SIDE: (0x70, 0x78, 0x82),
          GLASS: (0x10, 0x13, 0x18), TIRE: (0x0A, 0x0C, 0x10)}


class Model:
  def __init__(self):
    self.v, self.f = [], []

  def vert(self, x, y, z):
    self.v.append((x, y, z))
    return len(self.v) - 1

  def frustum(self, bx0, bx1, by0, by1, z0, tx0, tx1, ty0, ty1, z1, rear, front, side, top):
    v = [self.vert(bx0, by0, z0), self.vert(bx0, by1, z0), self.vert(bx1, by1, z0), self.vert(bx1, by0, z0),
         self.vert(tx0, ty0, z1), self.vert(tx0, ty1, z1), self.vert(tx1, ty1, z1), self.vert(tx1, ty0, z1)]
    self.f += [((v[0], v[1], v[5], v[4]), rear, 0), ((v[2], v[3], v[7], v[6]), front, 0),
               ((v[1], v[2], v[6], v[5]), side, 0), ((v[3], v[0], v[4], v[7]), side, 0),
               ((v[4], v[5], v[6], v[7]), top, 0)]

  def box(self, x0, x1, y0, y1, z0, z1, rear, front, side, top):
    self.frustum(x0, x1, y0, y1, z0, x0, x1, y0, y1, z1, rear, front, side, top)

  def wheel(self, x0, x1, y0, y1, z0, z1):
    # 렌더러와 같이 바퀴는 레이어 0(맨 먼저), 차체 1, 램프 2.
    first = len(self.f)
    self.box(x0, x1, y0, y1, z0, z1, TIRE, TIRE, TIRE, TIRE)
    self.f[first:] = [(idx, mat, -1) for idx, mat, _ in self.f[first:]]

  def rear_light(self, x, y0, y1, z0, z1, mat):
    v = [self.vert(x, y0, z0), self.vert(x, y1, z0), self.vert(x, y1, z1), self.vert(x, y0, z1)]
    self.f.append((tuple(v), mat, 1))

  def front_light(self, x, y0, y1, z0, z1, mat):
    v = [self.vert(x, y1, z0), self.vert(x, y0, z0), self.vert(x, y0, z1), self.vert(x, y1, z1)]
    self.f.append((tuple(v), mat, 1))


def car():
  b = Model()
  for x0, x1, y0, y1 in ((-1.68, -1.04, -0.92, -0.68), (-1.68, -1.04, 0.68, 0.92), (1.04, 1.68, -0.92, -0.68), (1.04, 1.68, 0.68, 0.92)):
    b.wheel(x0, x1, y0, y1, 0.0, 0.62)
  b.frustum(-2.20, 2.20, -0.92, 0.92, 0.28, -2.10, 2.08, -0.88, 0.88, 0.92, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.frustum(-1.88, 1.05, -0.82, 0.82, 0.92, -1.32, 0.40, -0.66, 0.66, 1.56, GLASS, GLASS, GLASS, BODY_TOP)
  b.rear_light(-2.14, -0.80, -0.14, 0.72, 0.86, TAIL)
  b.rear_light(-2.14, 0.14, 0.80, 0.72, 0.86, TAIL)
  b.rear_light(-1.36, -0.26, 0.26, 1.48, 1.54, TAIL)
  b.front_light(2.12, -0.80, -0.34, 0.66, 0.80, HEAD)
  b.front_light(2.12, 0.34, 0.80, 0.66, 0.80, HEAD)
  return b, 2.20


def truck():
  b = Model()
  for x0, x1, y0, y1 in ((-2.40, -1.55, -1.22, -0.84), (-2.40, -1.55, 0.84, 1.22), (1.65, 2.48, -1.22, -0.88), (1.65, 2.48, 0.88, 1.22)):
    b.wheel(x0, x1, y0, y1, 0.0, 0.88)
  b.box(-3.30, -2.95, -1.18, 1.18, 0.42, 0.82, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.box(-3.30, 1.55, -1.23, 1.23, 0.82, 3.05, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.box(1.60, 3.20, -1.16, 1.16, 0.46, 1.50, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.frustum(1.60, 3.18, -1.14, 1.14, 1.50, 1.60, 2.96, -1.08, 1.08, 2.48, BODY_END, GLASS, GLASS, BODY_TOP)
  b.rear_light(-3.32, -1.08, -0.56, 0.52, 0.72, TAIL)
  b.rear_light(-3.32, 0.56, 1.08, 0.52, 0.72, TAIL)
  b.rear_light(-3.32, -1.14, -0.84, 2.90, 3.00, MARKER)
  b.rear_light(-3.32, 0.84, 1.14, 2.90, 3.00, MARKER)
  b.rear_light(-3.32, -0.22, 0.22, 2.90, 3.00, MARKER)
  b.front_light(3.22, -1.04, -0.58, 0.66, 0.88, HEAD)
  b.front_light(3.22, 0.58, 1.04, 0.66, 0.88, HEAD)
  return b, 3.30


def moto():
  b = Model()
  b.wheel(-0.96, -0.34, -0.12, 0.12, 0.0, 0.60)
  b.wheel(0.34, 0.96, -0.12, 0.12, 0.0, 0.60)
  b.frustum(-0.84, 0.72, -0.20, 0.20, 0.34, -0.78, 0.64, -0.24, 0.24, 0.94, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.box(0.36, 0.48, -0.44, 0.44, 0.94, 1.04, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.frustum(-0.38, 0.10, -0.22, 0.22, 0.88, -0.18, 0.24, -0.28, 0.28, 1.34, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.box(-0.10, 0.20, -0.15, 0.15, 1.34, 1.60, BODY_END, GLASS, BODY_SIDE, BODY_TOP)
  b.rear_light(-0.84, -0.13, 0.13, 0.68, 0.84, TAIL)
  b.front_light(0.70, -0.14, 0.14, 0.72, 0.90, HEAD)
  return b, 0.96


def bike():
  b = Model()
  b.wheel(-0.86, -0.22, -0.05, 0.05, 0.0, 0.68)
  b.wheel(0.22, 0.86, -0.05, 0.05, 0.0, 0.68)
  b.box(-0.48, 0.48, -0.06, 0.06, 0.42, 0.92, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.box(0.36, 0.46, -0.26, 0.26, 0.92, 1.00, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.frustum(-0.34, 0.04, -0.16, 0.16, 0.92, -0.08, 0.24, -0.22, 0.22, 1.38, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.box(0.02, 0.28, -0.11, 0.11, 1.38, 1.60, BODY_END, BODY_END, BODY_SIDE, BODY_TOP)
  b.rear_light(-0.50, -0.06, 0.06, 0.72, 0.86, TAIL)
  return b, 0.86


def draw(dr, model, rear_d, lat, yaw, braking, s=4):
  m, half = model
  wx0, wy0 = rear_d + half * math.cos(yaw), lat + half * math.sin(yaw)
  c, sn = math.cos(yaw), math.sin(yaw)
  wv = [(wx0 + x * c - y * sn, wy0 + x * sn + y * c, z) for x, y, z in m.v]
  vis = []
  for idx, mat, layer in m.f:
    pts = [wv[i] for i in idx]
    if min(p[0] for p in pts) < NEAR_X:
      continue
    uv = [(CX + p[1] * FOCAL / p[0], HORIZON + (CAMH - p[2]) * FOCAL / p[0]) for p in pts]
    a2 = sum((uv[k][0] - uv[0][0]) * (uv[k + 1][1] - uv[0][1]) - (uv[k][1] - uv[0][1]) * (uv[k + 1][0] - uv[0][0])
             for k in range(1, len(uv) - 1))
    if a2 >= -0.25:
      continue
    mx = sum(p[0] for p in pts) / 4
    my = sum(p[1] for p in pts) / 4
    mz = sum(p[2] for p in pts) / 4 - CAMH
    vis.append((layer, -(mx * mx + my * my + mz * mz), uv, mat))
  vis.sort(key=lambda t: (t[0], t[1]))
  sw = max(1, round(max(1.2, min(2.4, FOCAL * 0.032 / max(rear_d + half, 3.0))) * s))
  for _, _, uv, mat in vis:
    poly = [(u * s, v * s) for u, v in uv]
    if mat in (TAIL, MARKER):
      dr.polygon(poly, fill=(0xFF, 0x20, 0x20) if braking else (0x38, 0xC8, 0xE8))
    elif mat == HEAD:
      dr.polygon(poly, fill=(0xE6, 0xFA, 0xFF))
    else:
      dr.polygon(poly, fill=COLORS[mat], outline=None)
      dr.line(poly + [poly[0]], fill=(255, 255, 255), width=sw, joint="curve")


def scene(dr, items, s=4):
  # 차선 4줄(직선 또는 휜 선)
  for y0 in (-5.4, -1.8, 1.8, 5.4):
    pts = []
    for i in range(60):
      x = 2.5 + i * 0.8
      pts.append(((CX + (y0 + items.get("curve", 0) * x * x) * FOCAL / x) * s, (HORIZON + CAMH * FOCAL / x) * s))
    dr.line(pts, fill=(255, 255, 255), width=3 * s // 2)
  for model, d, lat, yaw, braking in sorted(items["cars"], key=lambda t: -t[1]):
    draw(dr, model, d, lat, yaw, braking, s)


def main(out):
  s = 3
  panels = [
    {"cars": [(car(), 14.0, 0.0, 0.0, False), (truck(), 30.0, -3.6, 0.0, False), (moto(), 18.0, 3.6, 0.0, False),
              (bike(), 40.0, 3.4, 0.0, False)]},
    {"cars": [(car(), 14.0, 0.0, 0.0, True), (truck(), 30.0, -3.6, 0.0, True), (moto(), 18.0, 3.6, 0.0, True),
              (bike(), 40.0, 3.4, 0.0, True)]},
    {"curve": 0.004, "cars": [(car(), 22.0, 22 * 22 * 0.004, math.atan(2 * 0.004 * 24.2), False),
                              (truck(), 38.0, 38 * 38 * 0.004 - 3.6, math.atan(2 * 0.004 * 41.3), False)]},
    {"cars": [(car(), 12.0, -4.0, 0.9, False), (car(), 26.0, 4.0, -1.3, False)]},
  ]
  labels = ["rear view (normal)", "braking", "right curve", "turning/crossing (yaw 50/-75 deg)"]
  sheet = Image.new("RGB", (W * s * 2, H * s * 2))
  for i, p in enumerate(panels):
    im = Image.new("RGB", (W * s, H * s), (0, 0, 0))
    dr = ImageDraw.Draw(im)
    scene(dr, p, s)
    dr.text((10 * s, 10 * s), labels[i], fill=(255, 255, 0))
    sheet.paste(im, ((i % 2) * W * s, (i // 2) * H * s))
  sheet = sheet.resize((W * 2, H * 2), Image.LANCZOS)
  sheet.save(out)


if __name__ == "__main__":
  main(sys.argv[1])
