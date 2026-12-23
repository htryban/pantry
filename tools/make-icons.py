#!/usr/bin/env python3
"""Generates every Pantry icon from docs/icon.png (the original artwork, corners transparent). Needs Pillow and numpy.

The artwork is taken apart and put back together to suit an app icon:
- the hat and book are lifted off as they are and only scaled (GLYPH_WIDTH of the icon's width);
- the green gradient behind them is a smooth surface fitted to the card where neither they nor their shadow cover it;
- the card's glossy border is sampled all the way round and laid along the icon's own outline, so no mask cuts it off.
"""
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

GLYPH_WIDTH = 0.72

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res/drawable-xxxhdpi"
WEB = ROOT / "web/icons"
art = Image.open(ROOT / "docs/icon.png").convert("RGBA")
W, H = art.size
TURN = np.linspace(-math.pi, math.pi, 1441)  # directions from the centre


def squircle(steps=24):
    """The launcher mask of the phone this is made for (android:string/config_icon_mask), as points around (0, 0), -1..1."""
    curves = [
        ((41.8, 0), (47, 0), (53, 0), (58.2, 0)), ((58.2, 0), (72.1, 0), (77.6, 1.5), (83, 4.4)),
        ((83, 4.4), (88.4, 7.3), (92.7, 11.6), (95.6, 17)), ((95.6, 17), (98.5, 22.4), (100, 28), (100, 41.7)),
        ((100, 41.7), (100, 47), (100, 53), (100, 58.1)), ((100, 58.1), (100, 71.8), (98.5, 77.4), (95.6, 82.8)),
        ((95.6, 82.8), (92.7, 88.2), (88.4, 92.5), (83, 95.4)), ((83, 95.4), (77.6, 98.3), (72, 100), (58.3, 100)),
        ((58.3, 100), (53, 100), (47, 100), (41.8, 100)), ((41.8, 100), (28, 100), (22.5, 98.5), (17.1, 95.6)),
        ((17.1, 95.6), (11.7, 92.7), (7.4, 88.5), (4.4, 83.1)), ((4.4, 83.1), (1.5, 77.7), (0, 72), (0, 58.3)),
        ((0, 58.3), (0, 53), (0, 47), (0, 41.9)), ((0, 41.9), (0, 28.1), (1.5, 22.6), (4.4, 17.2)),
        ((4.4, 17.2), (7.3, 11.8), (11.6, 7.4), (17, 4.5)), ((17, 4.5), (22.4, 1.6), (28.1, 0), (41.8, 0)),
    ]
    out = []
    for a, b, c, d in curves:
        for i in range(steps):
            t, u = i / steps, 1 - i / steps
            out.append([(u**3 * a[k] + 3 * u * u * t * b[k] + 3 * u * t * t * c[k] + t**3 * d[k]) / 50 - 1 for k in (0, 1)])
    return np.array(out)


def by_angle(points):
    """Distance from the centre to an outline, for every direction in TURN."""
    a = np.arctan2(points[:, 1], points[:, 0])
    return np.interp(TURN, *(lambda o: (a[o], np.hypot(*points[o].T)))(np.argsort(a)), period=2 * math.pi)


def smooth(v, n):
    pad = np.concatenate([v[-n - 1:-1], v, v[1:n + 1]])
    return np.apply_along_axis(lambda c: np.convolve(c, np.ones(2 * n + 1) / (2 * n + 1), "valid"), 0, pad)


def rounded(inset, radius):
    m = Image.new("L", art.size, 0)
    ImageDraw.Draw(m).rounded_rectangle((inset, inset, W - 1 - inset, H - 1 - inset), radius=radius, fill=255)
    return m


def lift_glyph():
    """The hat and book, cut out: the copper parts (red well above green) inside the border."""
    r, g, _ = art.convert("RGB").split()
    a = ImageChops.subtract(r, g.point(lambda v: v * 0.75)).point(lambda v: max(0, min(255, (v - 14) * 9)))
    a = ImageChops.multiply(a, rounded(W * 0.045, W * 0.2)).filter(ImageFilter.MedianFilter(3)).point(lambda v: 0 if v < 40 else v)
    out = art.copy()
    out.putalpha(a)
    return out


def fit_gradient(glyph, n=200, degree=4):
    """The card's gradient without hat, book or shadows, as coefficients per color. Pixels darker than the surface are
    mostly shadow and count for little."""
    small = np.asarray(art.convert("RGB").resize((n, n), Image.BOX), float)
    near = glyph.getchannel("A").point(lambda v: 255 if v > 30 else 0).filter(ImageFilter.GaussianBlur(12)).point(lambda v: 255 if v > 3 else 0)
    use = (np.asarray(rounded(36, 200).resize((n, n), Image.BOX)) > 254) & (np.asarray(near.resize((n, n), Image.BOX)) == 0)
    y, x = np.mgrid[0:n, 0:n] / (n - 1) * 2 - 1
    terms = [(i, j) for i in range(degree + 1) for j in range(degree + 1 - i)]
    b = surface_terms(x[use], y[use], terms)
    damp = np.diag([0.3 * (i + j) ** 2 for i, j in terms])
    coef = []
    for c in range(3):
        t, w = np.sqrt(small[use][:, c]), np.ones(use.sum())
        for _ in range(60):
            q = np.linalg.solve((b * w[:, None]).T @ b + damp, (b * w[:, None]).T @ t)
            w = np.where(t - b @ q > 0, 0.95, 0.05)
        coef.append(q)
    return terms, coef


def surface_terms(x, y, terms):
    cheb = lambda v, k: np.cos(k * np.arccos(np.clip(v, -1, 1)))
    return np.stack([cheb(x, i) * cheb(y, j) for i, j in terms], -1)


def sample_border(depth=34):
    """The border's colors: one row per direction, one column per pixel inwards from the card's edge."""
    px = np.asarray(art.convert("RGB"), float)
    padded = Image.new("L", (W + 40, H + 40), 0)  # the card reaches the image's edges
    padded.paste(art.getchannel("A"), (20, 20))
    gy, gx = (g[20:-20, 20:-20] for g in np.gradient(np.asarray(padded.filter(ImageFilter.GaussianBlur(6)), float)))
    solid, cx, cy = np.asarray(art.getchannel("A")) == 255, (W - 1) / 2, (H - 1) / 2
    rows = []
    for a in TURN:
        dx, dy = math.cos(a) * cx, math.sin(a) * cy
        k = 1.5
        while not (abs(k * dx) <= cx and abs(k * dy) <= cy and solid[int(cy + k * dy), int(cx + k * dx)]):
            k -= 0.0005
        x, y = cx + k * dx, cy + k * dy
        n = np.array([gx[int(y), int(x)], gy[int(y), int(x)]])
        n = n / np.hypot(*n)
        rows.append([px[int(np.clip(y + n[1] * d, 0, H - 1)), int(np.clip(x + n[0] * d, 0, W - 1))] for d in range(2, depth + 2)])
    return smooth(np.array(rows), 6)


def backdrop(size, visible):
    """A size x size square: gradient and border, the middle `visible` pixels of it being what the mask lets through."""
    s, vis = size * 2, visible * 2
    y, x = np.mgrid[0:s, 0:s] - (s - 1) / 2
    r, a = np.hypot(x, y), np.arctan2(y, x)
    edge = squircle() * vis / 2 * 0.996
    # gradient, following the outline outwards from the middle
    k = np.minimum(r / np.interp(a, TURN, by_angle(edge)), 1)
    box = 1 / np.maximum(np.maximum(abs(np.cos(a)), abs(np.sin(a))), 1e-9)
    reach = np.minimum(box, 1.18)  # the card's own corners are rounded
    terms, coef = GRADIENT
    b = surface_terms(k * reach * np.cos(a) * 0.96, k * reach * np.sin(a) * 0.96, terms)
    rgb = np.stack([np.clip(b @ q, 0, 16) ** 2 for q in coef], -1)
    # border, by distance to the outline
    scale = W / vis
    band = np.argwhere(k > 0.88)
    pts = np.stack([x[band[:, 0], band[:, 1]], y[band[:, 0], band[:, 1]]], -1)
    dense = np.concatenate([edge + (np.roll(edge, -1, 0) - edge) * f for f in (0, 0.25, 0.5, 0.75)])
    for i in range(0, len(pts), 4000):
        p, at = pts[i:i + 4000], band[i:i + 4000]
        d2 = (p[:, None, 0] - dense[None, :, 0]) ** 2 + (p[:, None, 1] - dense[None, :, 1]) ** 2
        j = d2.argmin(1)
        depth = np.sqrt(d2[np.arange(len(p)), j]) * scale
        depth[np.hypot(*p.T) > np.hypot(*dense[j].T)] = 0
        row = (np.arctan2(dense[j, 1], dense[j, 0]) + math.pi) / (2 * math.pi) * (len(TURN) - 1)
        d = np.minimum(depth, BORDER.shape[1] - 1.001)
        lo = d.astype(int)
        line = BORDER[row.round().astype(int)]
        n = np.arange(len(p))
        color = line[n, lo] * (1 - (d - lo))[:, None] + line[n, lo + 1] * (d - lo)[:, None]
        mix = np.clip((26 - depth) / 8, 0, 1)[:, None]
        rgb[at[:, 0], at[:, 1]] = color * mix + rgb[at[:, 0], at[:, 1]] * (1 - mix)
    return Image.fromarray(rgb.clip(0, 255).astype("uint8")).resize((size, size), Image.LANCZOS).convert("RGBA")


def place(img, width, size):
    """img scaled to the given width, centred on a transparent size x size square."""
    g = img.resize((round(width), round(img.height * width / img.width)), Image.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(g, ((size - g.width) // 2, (size - g.height) // 2))
    return out


def with_shadow(layer, visible):
    """The hat and book with the soft dark shadow they have in the artwork."""
    u, a = visible / 288, layer.getchannel("A")
    wide = ImageChops.offset(a, 0, round(2.2 * u)).filter(ImageFilter.GaussianBlur(5 * u)).point(lambda v: int(min(255, v * 1.25) * 0.8))
    tight = ImageChops.offset(a, round(0.6 * u), round(1.2 * u)).filter(ImageFilter.GaussianBlur(1.2 * u)).point(lambda v: int(v * 0.8))
    out = Image.new("RGBA", layer.size, (0, 4, 1, 0))
    out.putalpha(ImageChops.lighter(wide, tight))
    out.alpha_composite(layer)
    return out


def white(layer):
    out = Image.new("RGBA", layer.size, (255, 255, 255, 0))
    out.putalpha(layer.getchannel("A"))
    return out


def outline_mask(size):
    m = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(m).polygon([tuple(p) for p in (squircle() + 1) * size * 2], fill=255)
    return m.resize((size, size), Image.LANCZOS)


def save(img, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)
    print(path.relative_to(ROOT), img.size)


glyph = lift_glyph()
GRADIENT = fit_gradient(glyph)
BORDER = sample_border()
glyph = glyph.crop(glyph.getchannel("A").point(lambda v: 255 if v > 128 else 0).getbbox())

# Android adaptive icon: 108dp layers at xxxhdpi (432px), the launcher shows the middle 72dp (288px)
save(backdrop(432, 288).convert("RGB"), RES / "ic_launcher_back.png")
save(with_shadow(place(glyph, 288 * GLYPH_WIDTH, 432), 288), RES / "ic_launcher_art.png")
save(white(place(glyph, 288 * 0.68, 432)), RES / "ic_launcher_mono.png")
save(white(place(glyph, 88, 96)), RES / "ic_stat_pantry.png")

# Web app
full = backdrop(512, 512)
full.alpha_composite(with_shadow(place(glyph, 512 * GLYPH_WIDTH, 512), 512))
save(full.convert("RGB"), WEB / "icon-maskable-512.png")
full.putalpha(outline_mask(512))
save(full, WEB / "icon-512.png")
save(full.resize((192, 192), Image.LANCZOS), WEB / "icon-192.png")
