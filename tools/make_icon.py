"""Draws the logo: a grass block crumbling away next to a speech bubble. Needs Pillow."""
import pathlib
import random

from PIL import Image

N = 64
SCALE = 8
rnd = random.Random(7)
img = Image.new("RGBA", (N, N), (0, 0, 0, 0))


def dot(x, y, c):
    if 0 <= x < N and 0 <= y < N:
        img.putpixel((x, y), c + (255,))


def inside_card(x, y, r=11):
    cx, cy = min(max(x, r), N - 1 - r), min(max(y, r), N - 1 - r)
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r


# Background: rounded card, dark at the bottom.
for y in range(N):
    for x in range(N):
        if inside_card(x, y):
            t = (y // 4 * 4) / N
            dot(x, y, (int(67 - 34 * t), int(56 - 31 * t), int(120 - 58 * t)))

GRASS = [(116, 190, 74), (101, 174, 63), (130, 203, 86)]
LEFT = [(150, 104, 70), (136, 92, 60), (163, 116, 80)]
RIGHT = [(107, 72, 47), (96, 63, 41), (119, 81, 54)]
CX, TOP, W, H = 29, 22, 20, 17  # centre, top corner, half width, height of the sides

block = {}
for x in range(CX - W, CX + W):
    d = abs(x + 0.5 - CX) / 2
    upper, lower = TOP + d, TOP + W - d
    for y in range(N):
        cell = random.Random((x // 2) * 131 + (y // 2) * 17)
        if upper <= y < lower:
            block[x, y] = cell.choice(GRASS)
        elif lower <= y < lower + H:
            side = LEFT if x < CX else RIGHT
            fringe = 4 + cell.randrange(3)
            if y - lower < fringe:
                block[x, y] = (84, 148, 52) if x < CX else (66, 120, 41)
            else:
                block[x, y] = cell.choice(side)

# The right part breaks into 2x2 crumbs that fly up and away.
for gx in range(0, N, 2):
    for gy in range(0, N, 2):
        cells = {(x, y): block[x, y] for x in (gx, gx + 1) for y in (gy, gy + 1) if (x, y) in block}
        if not cells:
            continue
        gone = (gx - 29) / 20 + (32 - gy) / 60  # 0 = solid, 1 = gone
        if rnd.random() > gone * 1.15:
            for p, c in cells.items():
                dot(*p, c)
        elif rnd.random() < 0.42:
            dx = 2 * round((3 + rnd.random() * 13) * (0.4 + gone / 2) / 2)
            dy = -2 * round(rnd.random() * 13 * (0.3 + gone / 2) / 2)
            c = next(iter(cells.values()))
            for x in (gx, gx + 1):
                for y in (gy, gy + 1):
                    if inside_card(x + dx, y + dy, 13):
                        dot(x + dx, y + dy, c)

# Speech bubble with a sound wave.
WHITE, INK = (250, 250, 255), (92, 70, 190)
for y in range(6, 21):
    for x in range(7, 34):
        corner = (x in (7, 33)) + (y in (6, 20))
        if corner < 2:
            dot(x, y, WHITE)
for i in range(6):
    for x in range(14, 20 - i):
        dot(x, 21 + i, WHITE)
for i, h in enumerate([1, 3, 5, 2, 4, 1]):
    for x in (11 + i * 3 + i // 9, 12 + i * 3):
        for y in range(13 - h, 13 + h + 1):
            dot(x, y, INK)

out = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/voice-block-deleter/icon.png"
out.parent.mkdir(parents=True, exist_ok=True)
img.resize((N * SCALE, N * SCALE), Image.NEAREST).save(out, optimize=True)
print(out)
