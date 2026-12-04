"""Builds the production character textures used by the renderer.

Run from the repository root:  python tools/process_art.py

Inputs  (reference art, kept in tools/source/):
    spider_man_relit.png   292 x 694   relief-lit Spider-Man cutout
    mj_hd.png              964 x 1632  MJ cutout

Outputs (app/src/main/res/drawable-nodpi/):
    hero_tex.png / mj_tex.png        cleaned, de-haloed, upscaled colour sprites
    hero_shadow.png / mj_shadow2.png soft drop-shadow masks (quarter resolution)
    hero_line.png / mj_line.png      white line art for the Always-on / outline mode
"""
from pathlib import Path

import numpy as np
from PIL import Image
from scipy import ndimage as ndi

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "tools" / "source"
OUT = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"


def load(name):
    return np.asarray(Image.open(SRC / name).convert("RGBA")).astype(np.float32) / 255.0


def save(arr, name):
    Image.fromarray((np.clip(arr, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA").save(OUT / name, optimize=True)
    print("wrote", name, arr.shape[1], "x", arr.shape[0])


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)


def resize(ch, w, h):
    return np.asarray(Image.fromarray(ch.astype(np.float32), "F").resize((w, h), Image.LANCZOS))


def decontaminate(rgb, alpha, solid):
    """Replace edge colours with the nearest solid interior colour, removing matte halos."""
    _, (iy, ix) = ndi.distance_transform_edt(~solid, return_indices=True)
    nearest = rgb[iy, ix]
    keep = smoothstep(0.80, 1.0, alpha)[..., None] * solid[..., None]
    return nearest * (1 - keep) + rgb * keep


def luminance(rgb):
    return rgb[..., 0] * 0.2126 + rgb[..., 1] * 0.7152 + rgb[..., 2] * 0.0722


def line_art(rgb, alpha, contour_px, detail_sigma, detail_gain, detail_level):
    """White strokes: a crisp silhouette contour plus the strongest interior detail lines."""
    # Contour the body mass only; fine hair wisps are carried by the detail lines instead.
    solid = ndi.binary_opening(alpha > 0.5, iterations=5)
    outer = ndi.binary_dilation(solid, iterations=max(1, contour_px // 2))
    inner = ndi.binary_erosion(solid, iterations=max(1, contour_px - contour_px // 2))
    contour = ndi.gaussian_filter((outer & ~inner).astype(np.float32), 0.8)
    lum = ndi.gaussian_filter(luminance(rgb), detail_sigma * 0.6)
    dog = ndi.gaussian_filter(lum, detail_sigma * 2.2) - lum  # positive on dark valleys (seams, folds)
    detail = smoothstep(0.012, 0.012 + 0.05 / detail_gain, dog)
    detail *= ndi.binary_erosion(alpha > 0.5, iterations=contour_px * 2)
    detail = ndi.gaussian_filter(detail, 0.6)
    a = np.clip(np.maximum(contour * 1.15, detail * detail_level), 0, 1)
    out = np.ones(alpha.shape + (4,), np.float32)
    out[..., 3] = a
    return out


def shadow(alpha, scale, pad_frac, sigma):
    h, w = alpha.shape
    sw, sh = int(w * scale), int(h * scale)
    small = resize(alpha, sw, sh)
    pad = int(sh * pad_frac)
    canvas = np.zeros((sh + 2 * pad, sw + 2 * pad), np.float32)
    canvas[pad:pad + sh, pad:pad + sw] = small
    canvas = ndi.gaussian_filter(canvas, sigma)
    out = np.zeros(canvas.shape + (4,), np.float32)
    out[..., 3] = np.clip(canvas * 1.1, 0, 1)
    return out, pad / sh


def hero():
    src = load("spider_man_relit.png")
    rgb, a = src[..., :3], src[..., 3]
    # The source matte carries a 1-2 px light halo: pull the silhouette in and rebuild edge colour.
    solid = ndi.binary_erosion(a > 0.97, iterations=3)
    rgb = decontaminate(rgb, a, solid)
    a = ndi.grey_erosion(a, size=(3, 3))
    scale = 3
    h, w = a.shape
    W, H = w * scale, h * scale
    up = np.stack([resize(rgb[..., i], W, H) for i in range(3)], -1)
    # Gentle denoise, then two-band sharpening: fine suit webbing and broader muscle form.
    soft = ndi.gaussian_filter(up, (0.9, 0.9, 0))
    fine = soft + 0.9 * (soft - ndi.gaussian_filter(soft, (2.2, 2.2, 0)))
    form = fine + 0.28 * (fine - ndi.gaussian_filter(fine, (14, 14, 0)))
    # Rich, cinematic suit colour without clipping highlights.
    lum = luminance(form)[..., None]
    graded = lum + (form - lum) * 1.12
    graded = np.clip(graded, 0, 1) ** 0.96
    au = ndi.gaussian_filter(resize(a, W, H), 2.2)
    alpha = smoothstep(0.42, 0.66, au)
    out = np.dstack([graded, alpha])
    save(out, "hero_tex.png")
    sh, pad = shadow(alpha, 0.25, 0.08, 7)
    save(sh, "hero_shadow.png")
    save(line_art(graded, alpha, contour_px=6, detail_sigma=2.0, detail_gain=1.0, detail_level=0.62), "hero_line.png")
    return pad


def mj():
    src = load("mj_hd.png")
    rgb, a = src[..., :3], src[..., 3]
    # The cutout tops out near 94% opacity: restore a fully opaque body while keeping hair wisps.
    alpha = smoothstep(0.03, 0.90, a)
    solid = a > 0.9
    rgb = decontaminate(rgb, a, ndi.binary_erosion(solid, iterations=1))
    sharp = rgb + 0.35 * (rgb - ndi.gaussian_filter(rgb, (1.6, 1.6, 0)))
    out = np.dstack([np.clip(sharp, 0, 1), alpha])
    save(out, "mj_tex.png")
    sh, pad = shadow(alpha, 0.25, 0.08, 6)
    save(sh, "mj_shadow2.png")
    save(line_art(sharp, alpha, contour_px=6, detail_sigma=2.4, detail_gain=0.8, detail_level=0.42), "mj_line.png")
    return pad


if __name__ == "__main__":
    print("hero shadow pad", round(hero(), 4))
    print("mj shadow pad", round(mj(), 4))
