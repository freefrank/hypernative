"""Render adaptive-icon layers (432x432 = 108dp @ xxxhdpi) into res/drawable-nodpi.
Usage: python -I tools/make_icons.py   (needs Pillow)"""
import os

from PIL import Image, ImageDraw

S = 432          # final layer size
K = 4            # supersampling factor
OUT = os.path.join(os.path.dirname(__file__), "..", "res", "drawable-nodpi")


def gradient(top, bottom):
    img = Image.new("RGBA", (S, S))
    px = img.load()
    for y in range(S):
        for x in range(S):
            t = (x + y) / (2 * (S - 1))  # diagonal
            px[x, y] = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,)
    return img


def canvas():
    return Image.new("RGBA", (S * K, S * K), (0, 0, 0, 0))


def finish(img):
    return img.resize((S, S), Image.LANCZOS)


def u(v):
    """dp-ish units in the 108-unit adaptive grid -> supersampled pixels."""
    return int(v * S * K / 108)


def draw_key(d, cx, cy, scale, color, hole):
    """Horizontal key: ring bow on the left, shaft with two teeth to the right."""
    r = u(9 * scale)
    w = u(4.2 * scale)
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=color)
    hr = u(4.2 * scale)
    d.ellipse([cx - hr, cy - hr, cx + hr, cy + hr], fill=hole)
    x0 = cx + r - u(1 * scale)
    x1 = cx + r + u(20 * scale)
    d.rounded_rectangle([x0, cy - w // 2, x1, cy + w // 2], radius=w // 4, fill=color)
    for tx, th in ((x1 - u(3.5 * scale), 7), (x1 - u(10 * scale), 5)):
        d.rounded_rectangle([tx - u(1.6 * scale), cy, tx + u(1.6 * scale), cy + u(th * scale)],
                            radius=u(0.8 * scale), fill=color)


def hypernative_fg():
    img = canvas()
    d = ImageDraw.Draw(img)
    white = (255, 255, 255, 255)
    # document with folded corner, centred in the 66-unit safe zone
    l, t, r, b = u(36), u(28), u(72), u(80)
    fold = u(11)
    d.rounded_rectangle([l, t, r, b], radius=u(4), fill=white)
    d.polygon([(r - fold, t), (r + u(1), t), (r + u(1), t + fold + u(1))], fill=(0, 0, 0, 0))
    d.polygon([(r - fold, t), (r - fold, t + fold), (r, t + fold)], fill=(208, 224, 255, 255))
    # key across the page
    draw_key(d, u(46), u(60), 0.72, (26, 115, 232, 255), white)
    # two text lines above the key
    for y, w in ((38, 18), (44, 12)):
        d.rounded_rectangle([u(41), u(y), u(41 + w), u(y + 2.6)], radius=u(1.3), fill=(26, 115, 232, 140))
    return finish(img)


def passwords_fg():
    img = canvas()
    d = ImageDraw.Draw(img)
    white = (255, 255, 255, 255)
    draw_key(d, u(40), u(48), 1.15, white, (0, 0, 0, 0))
    # password dots below
    for i in range(4):
        cx = u(38 + i * 10.5)
        d.ellipse([cx - u(3), u(68) - u(3), cx + u(3), u(68) + u(3)], fill=white)
    return finish(img)


def main():
    os.makedirs(OUT, exist_ok=True)
    gradient((66, 133, 244), (13, 71, 161)).save(os.path.join(OUT, "ic_bg.png"))
    gradient((171, 71, 188), (74, 20, 140)).save(os.path.join(OUT, "ic_passwords_bg.png"))
    hypernative_fg().save(os.path.join(OUT, "ic_fg.png"))
    passwords_fg().save(os.path.join(OUT, "ic_passwords_fg.png"))
    print("icons written to", os.path.normpath(OUT))


if __name__ == "__main__":
    main()
