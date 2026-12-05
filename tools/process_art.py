"""Builds the 4K-grade production character textures, 3D relief normal maps,
drop shadows, and bi-chromatic AOD line art used by Vertical Rescue 3.0.

Run from repository root:
    ~/spidey_env/.venv/bin/python tools/process_art.py
"""
import json
import struct
from pathlib import Path

import cv2
import numpy as np
from PIL import Image
from scipy import ndimage as ndi
from scipy.interpolate import LinearNDInterpolator

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "tools" / "source"
OUT = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"


def load_rgba(path: Path) -> np.ndarray:
    return np.asarray(Image.open(path).convert("RGBA"), dtype=np.float32) / 255.0


def save_rgba(arr: np.ndarray, name: str) -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    u8 = (np.clip(arr, 0.0, 1.0) * 255.0 + 0.5).astype(np.uint8)
    Image.fromarray(u8, "RGBA").save(OUT / name, optimize=True)
    print(f"wrote {name:16s} {u8.shape[1]:4d} x {u8.shape[0]:4d}")


def smoothstep(e0: float, e1: float, x: np.ndarray) -> np.ndarray:
    t = np.clip((x - e0) / max(1e-6, e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def luminance(rgb: np.ndarray) -> np.ndarray:
    return rgb[..., 0] * 0.2126 + rgb[..., 1] * 0.7152 + rgb[..., 2] * 0.0722


def decontaminate(rgb: np.ndarray, alpha: np.ndarray, solid_mask: np.ndarray) -> np.ndarray:
    """Replace semi-transparent fringe colours with nearest clean interior colour."""
    _, (iy, ix) = ndi.distance_transform_edt(~solid_mask, return_indices=True)
    nearest = rgb[iy, ix]
    keep = smoothstep(0.82, 0.99, alpha)[..., None] * solid_mask[..., None]
    return nearest * (1.0 - keep) + rgb * keep


def shock_sharpen(rgb: np.ndarray, radius: int = 3, amount: float = 0.45) -> np.ndarray:
    """Morphological shock filter: compresses blurry transitions without ringing halos."""
    lum = luminance(rgb).astype(np.float32)
    blur = cv2.GaussianBlur(lum, (0, 0), 1.35)
    lap = cv2.Laplacian(blur, cv2.CV_32F, ksize=3)
    kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (radius * 2 + 1, radius * 2 + 1))
    dil = cv2.dilate(rgb, kernel)
    ero = cv2.erode(rgb, kernel)
    weight = np.clip(-lap * 8.5, -1.0, 1.0)[..., None]
    target = np.where(weight >= 0.0, dil, ero)
    blend = np.abs(weight) * amount
    return rgb * (1.0 - blend) + target * blend


def extract_glb_relief(glb_name: str, out_w: int, out_h: int):
    """Rasterizes the front relief surface from a .glb mesh into (nx, ny, nz, height)."""
    with open(SRC / glb_name, "rb") as f:
        f.read(12)
        chunk_len, _ = struct.unpack("<I4s", f.read(8))
        j = json.loads(f.read(chunk_len).decode("utf-8"))
        bin_len, _ = struct.unpack("<I4s", f.read(8))
        bin_data = f.read(bin_len)

    prim = j["meshes"][0]["primitives"][0]

    def read_acc(idx: int) -> np.ndarray:
        acc = j["accessors"][idx]
        bv = j["bufferViews"][acc["bufferView"]]
        off = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
        cnt = acc["count"]
        ctype = {5126: np.float32, 5123: np.uint16, 5125: np.uint32}[acc["componentType"]]
        ncomp = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[acc["type"]]
        arr = np.frombuffer(bin_data, dtype=ctype, count=cnt * ncomp, offset=off)
        return arr.reshape(cnt, ncomp) if ncomp > 1 else arr

    pos = read_acc(prim["attributes"]["POSITION"])
    uv = read_acc(prim["attributes"]["TEXCOORD_0"])
    front = pos[:, 2] >= -1e-4
    gx, gy = np.meshgrid(np.linspace(0.0, 1.0, out_w), np.linspace(0.0, 1.0, out_h))
    interp = LinearNDInterpolator(uv[front], pos[front, 2], fill_value=0.0)
    z_map = ndi.gaussian_filter(interp(gx, gy).astype(np.float32), sigma=1.6)

    span_x = float(pos[:, 0].max() - pos[:, 0].min())
    span_y = float(pos[:, 1].max() - pos[:, 1].min())
    dz_dx = np.gradient(z_map, span_x / out_w, axis=1)
    dz_dy = np.gradient(z_map, span_y / out_h, axis=0)

    nx = -dz_dx * 1.45
    ny = -dz_dy * 1.45
    nz = np.ones_like(z_map)
    inv = 1.0 / np.maximum(1e-5, np.sqrt(nx * nx + ny * ny + nz * nz))
    nx *= inv
    ny *= inv
    nz *= inv
    height = np.clip(z_map / max(1e-4, float(z_map.max())), 0.0, 1.0)
    return nx, ny, nz, height


def hex_weave_pattern(h: int, w: int, nx_hi: np.ndarray, ny_hi: np.ndarray, pitch: float = 4.2) -> np.ndarray:
    """3D normal-warped hexagonal ballistic spandex micro-weave at 4K scale."""
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    # Subtle 3D foreshortening warp from relief normals so fabric wraps curved muscles
    u = (xx + nx_hi * 5.5) / pitch
    v = (yy + ny_hi * 5.5) / pitch
    # Three 60-degree hex wave axes
    k1 = np.cos(u * np.pi * 2.0)
    k2 = np.cos((0.5 * u + 0.8660254 * v) * np.pi * 2.0)
    k3 = np.cos((-0.5 * u + 0.8660254 * v) * np.pi * 2.0)
    cell = (k1 + k2 + k3) / 3.0  # [-0.5, 1.0], peaks at hex centers, valleys on hex borders
    return smoothstep(-0.35, 0.72, cell) - 0.52


def make_shadow(alpha: np.ndarray, scale: float, pad_frac: float, sigma: float):
    h, w = alpha.shape
    sw, sh = max(16, int(round(w * scale))), max(16, int(round(h * scale)))
    small = cv2.resize(alpha, (sw, sh), interpolation=cv2.INTER_AREA)
    pad = int(round(sh * pad_frac))
    canvas = np.zeros((sh + 2 * pad, sw + 2 * pad), np.float32)
    canvas[pad:pad + sh, pad:pad + sw] = small
    canvas = cv2.GaussianBlur(canvas, (0, 0), sigma)
    out = np.zeros(canvas.shape + (4,), np.float32)
    out[..., 3] = np.clip(canvas * 1.12, 0.0, 1.0)
    return out, pad / sh


def make_aod_line_art(rgb: np.ndarray, alpha: np.ndarray, contour_px: int, detail_sigma: float, detail_gain: float, detail_level: float) -> np.ndarray:
    """Rich AOD line art: R = crisp outer rim weight, G = interior seam/fold weight, B = highlight, A = stroke alpha."""
    solid = ndi.binary_opening(alpha > 0.5, iterations=4)
    dist_in = ndi.distance_transform_edt(solid)
    dist_out = ndi.distance_transform_edt(~solid)
    signed = dist_in - dist_out
    # Crisp 2.2px anti-aliased outer contour ring
    contour = np.exp(-((signed - contour_px * 0.42) ** 2) / max(0.8, (contour_px * 0.46) ** 2))
    contour *= (alpha > 0.08)

    lum = cv2.GaussianBlur(luminance(rgb).astype(np.float32), (0, 0), detail_sigma * 0.55)
    wide = cv2.GaussianBlur(lum, (0, 0), detail_sigma * 2.3)
    dog = wide - lum  # dark seams, hair strands, coat folds
    detail = smoothstep(0.010, 0.010 + 0.046 / detail_gain, dog)
    detail *= smoothstep(contour_px * 0.9, contour_px * 2.0, dist_in)
    detail = cv2.GaussianBlur(detail, (0, 0), 0.55)

    rim_w = np.clip(contour * 1.18, 0.0, 1.0)
    det_w = np.clip(detail * detail_level, 0.0, 1.0)
    total_a = np.clip(np.maximum(rim_w, det_w), 0.0, 1.0)

    # Encode rim vs interior ratio in R/G/B (with white fallback) for optional tinting, un-premultiplied
    denom = np.maximum(1e-4, total_a)
    r_ch = np.clip((rim_w * 1.0 + det_w * 0.78) / denom, 0.0, 1.0)
    g_ch = np.clip((rim_w * 0.96 + det_w * 0.86) / denom, 0.0, 1.0)
    b_ch = np.clip((rim_w * 1.0 + det_w * 1.0) / denom, 0.0, 1.0)
    return np.dstack([r_ch, g_ch, b_ch, total_a])


def build_hero():
    src = load_rgba(SRC / "spider_man_relit.png")
    rgb0, a0 = src[..., :3].copy(), src[..., :3][..., 0] * 0.0 + src[..., 3].copy()
    h0, w0 = a0.shape  # 694 x 292

    # 1. Remove leftover grey web stub at bottom of fist (y >= 674) and recolour grey tip pixels to rich glove crimson
    a0[682:, :] = 0.0
    yy0, xx0 = np.mgrid[0:h0, 0:w0]
    sat0 = rgb0.max(axis=-1) - rgb0.min(axis=-1)
    fist_grey = (yy0 >= 668) & (sat0 < 0.25) & (a0 > 0.05)
    a0[yy0 >= 677] *= (1.0 - fist_grey[yy0 >= 677] * 0.85)
    solid_glove = (yy0 >= 640) & (yy0 < 672) & (sat0 > 0.35) & (a0 > 0.95)
    if solid_glove.any():
        _, (giy, gix) = ndi.distance_transform_edt(~solid_glove, return_indices=True)
        rgb0[fist_grey] = rgb0[giy[fist_grey], gix[fist_grey]]

    # 2. Aggressive matte halo decontamination so zero white fringe survives
    solid = ndi.binary_erosion(a0 > 0.96, iterations=3)
    rgb_clean = decontaminate(rgb0, a0, solid)
    a_eroded = ndi.grey_erosion(a0, size=(3, 3))

    # 3. 4x super-resolution (1168 x 2776) with edge-preserving bilateral + multi-pass shock sharpening
    scale = 4
    W, H = w0 * scale, h0 * scale
    up_u8 = (np.clip(rgb_clean, 0.0, 1.0) * 255.0).astype(np.uint8)
    up = cv2.resize(up_u8, (W, H), interpolation=cv2.INTER_LANCZOS4)
    bil = cv2.bilateralFilter(up, d=9, sigmaColor=24, sigmaSpace=8).astype(np.float32) / 255.0
    sharp = shock_sharpen(bil, radius=3, amount=0.38)

    # Crisp SDF-reconstructed alpha silhouette
    au = cv2.resize(a_eroded, (W, H), interpolation=cv2.INTER_CUBIC)
    au = cv2.GaussianBlur(au, (0, 0), 2.0)
    alpha = smoothstep(0.45, 0.63, au)
    sharp = decontaminate(sharp, alpha, alpha > 0.94)

    # 4. Extract 3D relief normals from Spider-Man relief.glb
    nx_lo, ny_lo, nz_lo, h_lo = extract_glb_relief("Spider-Man relief.glb", w0, h0)
    nx_hi = cv2.resize(nx_lo, (W, H), interpolation=cv2.INTER_CUBIC)
    ny_hi = cv2.resize(ny_lo, (W, H), interpolation=cv2.INTER_CUBIC)
    nz_hi = cv2.resize(nz_lo, (W, H), interpolation=cv2.INTER_CUBIC)

    # 5. Hessian ridge reconstruction for crisp 4K raised gunmetal suit webbing
    lum = luminance(sharp).astype(np.float32)
    redness = sharp[..., 0] - np.maximum(sharp[..., 1], sharp[..., 2])
    blueness = sharp[..., 2] - sharp[..., 0] * 0.72
    red_panel = smoothstep(0.09, 0.24, redness) * smoothstep(0.07, 0.19, lum)
    blue_panel = smoothstep(0.02, 0.14, blueness) * (1.0 - red_panel) * smoothstep(0.03, 0.12, lum)

    # Compute maximum positive principal curvature (dark valley ridges = suit web lines!)
    lum_s = cv2.GaussianBlur(lum, (0, 0), 2.8)
    hxx = cv2.Sobel(lum_s, cv2.CV_32F, 2, 0, ksize=3)
    hyy = cv2.Sobel(lum_s, cv2.CV_32F, 0, 2, ksize=3)
    hxy = cv2.Sobel(lum_s, cv2.CV_32F, 1, 1, ksize=3)
    eig_max = 0.5 * (hxx + hyy + np.sqrt(np.maximum(0.0, (hxx - hyy) ** 2 + 4.0 * hxy * hxy)))
    # Narrow crisp ridge core across red suit zones
    in_red_zone = cv2.GaussianBlur(red_panel.astype(np.float32), (0, 0), 7.0)
    web_seam = smoothstep(0.0050, 0.0155, eig_max) * smoothstep(0.32, 0.68, in_red_zone) * (alpha > 0.85)
    web_seam = cv2.GaussianBlur(web_seam.astype(np.float32), (0, 0), 0.65)

    # Detect white reflective eye lenses & dark eye frames inside mask region
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    head_zone = ((yy > H * 0.44) & (yy < H * 0.61) & (xx > W * 0.32) & (xx < W * 0.70)).astype(np.float32)
    lens_raw = head_zone * smoothstep(0.36, 0.58, lum) * (1.0 - smoothstep(0.06, 0.18, redness))
    lens_mask = smoothstep(0.35, 0.68, cv2.GaussianBlur(lens_raw, (0, 0), 1.4))
    lens_rim = np.clip(cv2.dilate(lens_mask, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))) - lens_mask, 0.0, 1.0)

    # Synthesize 3D hex ballistic weave on red panels (suppressed on web seams)
    weave = hex_weave_pattern(H, W, nx_hi, ny_hi, pitch=4.0)
    weave_mod = 1.0 + weave * 0.095 * red_panel * (1.0 - web_seam)

    # Synthesize sleek micro-rib texture on midnight-navy panels
    rib = np.cos(((xx * 0.72 - yy * 0.69) + nx_hi * 4.0) * (2.0 * np.pi / 3.4)) * 0.5
    rib_mod = 1.0 + rib * 0.050 * blue_panel

    # Embossed 3D bevel highlight & satin-gunmetal core on raised web seams
    seam_grad_x = cv2.Sobel(web_seam, cv2.CV_32F, 1, 0, ksize=3)
    seam_grad_y = cv2.Sobel(web_seam, cv2.CV_32F, 0, 1, ksize=3)
    seam_bevel = np.clip(-seam_grad_x * 0.65 - seam_grad_y * 0.75, -0.35, 0.45)

    suited = sharp * weave_mod[..., None] * rib_mod[..., None]
    gunmetal = np.array([0.09, 0.08, 0.11], dtype=np.float32)
    suited = suited * (1.0 - 0.62 * web_seam[..., None]) + gunmetal * (0.62 * web_seam[..., None]) + np.maximum(0.0, seam_bevel)[..., None] * 0.18
    # Crisp matte-black eye frame + silver micro-perf reflective lenses
    suited = suited * (1.0 - 0.72 * lens_rim[..., None]) + np.array([0.04, 0.04, 0.06], np.float32) * (0.72 * lens_rim[..., None])
    lens_grid = 0.92 + 0.10 * np.cos(xx * (2.0 * np.pi / 2.8)) * np.cos(yy * (2.0 * np.pi / 2.8))
    silver_lens = np.clip(np.array([0.88, 0.92, 0.98], np.float32) * lens_grid[..., None], 0.0, 1.0)
    suited = suited * (1.0 - 0.85 * lens_mask[..., None]) + silver_lens * (0.85 * lens_mask[..., None])

    # 3D relief shading + cinematic colour grading
    relief_shade = 0.93 + 0.11 * np.clip(-0.35 * nx_hi - 0.45 * ny_hi + 0.82 * nz_hi, 0.0, 1.0)
    suited *= relief_shade[..., None]
    l2 = luminance(suited)[..., None]
    graded = l2 + (suited - l2) * 1.15
    graded = graded + 0.24 * (graded - cv2.GaussianBlur(graded, (0, 0), 1.1))
    graded = np.clip(graded, 0.0, 1.0) ** 0.95

    save_rgba(np.dstack([graded, alpha]), "hero_tex.png")

    # Build opaque normal+specular map (R=nx, G=ny, B=specular mask, A=1.0) at 2x (584x1388 -> compact 380x904)
    nw, nh = int(round(w0 * 1.5)), int(round(h0 * 1.5))
    seam_n = cv2.resize(web_seam, (nw, nh), interpolation=cv2.INTER_AREA)
    lens_n = cv2.resize(lens_mask, (nw, nh), interpolation=cv2.INTER_AREA)
    blue_n = cv2.resize(blue_panel, (nw, nh), interpolation=cv2.INTER_AREA)
    nx_m = cv2.resize(nx_lo, (nw, nh), interpolation=cv2.INTER_CUBIC) - cv2.Sobel(seam_n, cv2.CV_32F, 1, 0, ksize=3) * 0.18
    ny_m = cv2.resize(ny_lo, (nw, nh), interpolation=cv2.INTER_CUBIC) - cv2.Sobel(seam_n, cv2.CV_32F, 0, 1, ksize=3) * 0.18
    nlen = np.maximum(1e-5, np.sqrt(nx_m * nx_m + ny_m * ny_m + 1.0))
    nx_m /= nlen
    ny_m /= nlen
    spec_mask = np.clip(0.28 + 0.48 * seam_n + 0.65 * lens_n + 0.22 * blue_n, 0.0, 1.0)
    norm_rgba = np.dstack([nx_m * 0.5 + 0.5, ny_m * 0.5 + 0.5, spec_mask, np.ones_like(spec_mask)])
    save_rgba(norm_rgba, "hero_norm.png")

    sh, pad = make_shadow(alpha, 0.22, 0.085, 7.5)
    save_rgba(sh, "hero_shadow.png")
    # Line art at clean 876x2082
    la_w, la_h = w0 * 3, h0 * 3
    la_rgb = cv2.resize(graded, (la_w, la_h), interpolation=cv2.INTER_AREA)
    la_a = cv2.resize(alpha, (la_w, la_h), interpolation=cv2.INTER_AREA)
    save_rgba(make_aod_line_art(la_rgb, la_a, contour_px=5, detail_sigma=2.0, detail_gain=1.15, detail_level=0.72), "hero_line.png")
    return pad


def build_mj():
    src = load_rgba(SRC / "mj_hd.png")
    rgb0, a0 = src[..., :3], src[..., 3]
    h0, w0 = a0.shape  # 1632 x 964

    # Restore solid body opacity while preserving translucent golden hair wisps
    alpha0 = smoothstep(0.025, 0.89, a0)
    solid0 = ndi.binary_erosion(a0 > 0.89, iterations=2)
    rgb_clean = decontaminate(rgb0, alpha0, solid0)

    # Fuse tonal richness & dark-matte edge warmth from Nano Banana remaster if present
    nb_path = SRC / "mj_nano_banana.jpg"
    if nb_path.exists():
        nb = np.asarray(Image.open(nb_path).convert("RGB"), dtype=np.float32) / 255.0
        # mj_input.png placed 964x1632 centered inside 1080x1920 -> crop exact proportional region!
        nb_h, nb_w = nb.shape[:2]
        x0 = int(round((1080 - 964) / 2 / 1080 * nb_w))
        x1 = int(round((1080 + 964) / 2 / 1080 * nb_w))
        y0 = int(round((1920 - 1632) / 2 / 1920 * nb_h))
        y1 = int(round((1920 + 1632) / 2 / 1920 * nb_h))
        nb_crop = cv2.resize(nb[y0:y1, x0:x1], (w0, h0), interpolation=cv2.INTER_LANCZOS4)
        # Blend Nano Banana low/mid tonal grading (32%) with lossless high-frequency detail of mj_hd (68%)
        nb_low = cv2.GaussianBlur(nb_crop, (0, 0), 3.0)
        hd_low = cv2.GaussianBlur(rgb_clean, (0, 0), 3.0)
        hd_high = rgb_clean - hd_low
        fused = np.clip(hd_low * 0.68 + nb_low * 0.32 + hd_high * 1.08, 0.0, 1.0)
        # Also use Nano Banana's dark-slate colour on wispy hair edges to eliminate any white fringe!
        wisp = smoothstep(0.02, 0.75, alpha0) * (1.0 - smoothstep(0.75, 0.96, alpha0))
        rgb_clean = fused * (1.0 - 0.38 * wisp[..., None]) + nb_crop * (0.38 * wisp[..., None])

    # Super-sample 1.35x to 1300 x 2204 (4K-class sprite density) with fine bilateral micro-contrast
    W, H = int(round(w0 * 1.35)), int(round(h0 * 1.35))
    up = cv2.resize(rgb_clean, (W, H), interpolation=cv2.INTER_LANCZOS4)
    alpha = cv2.resize(alpha0, (W, H), interpolation=cv2.INTER_CUBIC)
    alpha = np.clip(alpha, 0.0, 1.0)

    # Crisp hair strand, eyelash, and wool-coat micro-contrast without skin harshness
    fine = up - cv2.GaussianBlur(up, (0, 0), 1.35)
    med = up - cv2.GaussianBlur(up, (0, 0), 5.5)
    enhanced = np.clip(up + 0.42 * fine + 0.14 * med, 0.0, 1.0)
    l2 = luminance(enhanced)[..., None]
    enhanced = np.clip(l2 + (enhanced - l2) * 1.08, 0.0, 1.0)

    save_rgba(np.dstack([enhanced, alpha]), "mj_tex.png")

    # 3D relief normal + specular map from MJ relief.glb
    nw, nh = 360, 610
    nx_lo, ny_lo, _, _ = extract_glb_relief("MJ relief.glb", nw, nh)
    enh_n = cv2.resize(enhanced, (nw, nh), interpolation=cv2.INTER_AREA)
    lum_n = luminance(enh_n)
    # Specular richness on leather boot (bottom), hair highlights, and eyes
    yy = np.linspace(0.0, 1.0, nh)[:, None]
    boot_zone = smoothstep(0.66, 0.76, yy)
    hair_sheen = smoothstep(0.38, 0.78, lum_n) * smoothstep(0.05, 0.22, enh_n[..., 0] - enh_n[..., 2])
    fold_grad_x = cv2.Sobel(lum_n.astype(np.float32), cv2.CV_32F, 1, 0, ksize=3)
    fold_grad_y = cv2.Sobel(lum_n.astype(np.float32), cv2.CV_32F, 0, 1, ksize=3)
    nx_m = nx_lo - fold_grad_x * 0.22
    ny_m = ny_lo - fold_grad_y * 0.22
    nlen = np.maximum(1e-5, np.sqrt(nx_m * nx_m + ny_m * ny_m + 1.0))
    nx_m /= nlen
    ny_m /= nlen
    spec_mask = np.clip(0.22 + 0.46 * boot_zone + 0.36 * hair_sheen, 0.0, 1.0)
    norm_rgba = np.dstack([nx_m * 0.5 + 0.5, ny_m * 0.5 + 0.5, spec_mask, np.ones_like(spec_mask)])
    save_rgba(norm_rgba, "mj_norm.png")

    sh, pad = make_shadow(alpha, 0.20, 0.085, 6.8)
    save_rgba(sh, "mj_shadow2.png")
    la_rgb = cv2.resize(enhanced, (w0, h0), interpolation=cv2.INTER_AREA)
    la_a = cv2.resize(alpha, (w0, h0), interpolation=cv2.INTER_AREA)
    save_rgba(make_aod_line_art(la_rgb, la_a, contour_px=5, detail_sigma=2.2, detail_gain=0.95, detail_level=0.54), "mj_line.png")
    return pad


if __name__ == "__main__":
    print("hero shadow pad:", round(build_hero(), 4))
    print("mj shadow pad:  ", round(build_mj(), 4))
