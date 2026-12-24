"""Generate the original DTBO Toolbox adaptive launcher icon and preview images.

Art direction: a bright teal hexagonal "device-tree chip" with stacked overlay layers,
carrying a custom dark-navy D monogram and a single warm amber tuning indicator.
All shapes are generated here; no third-party artwork or fonts are used in the icon.
"""
from __future__ import annotations

import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "app" / "src" / "main" / "res"
DOCS = ROOT / "docs" / "icon"
N = 864  # 8x supersampled 108 dp adaptive canvas
S = N / 108.0


def px(v: float) -> int:
    return round(v * S)


def hexagon(cx: float, cy: float, radius: float, rotation: float = -90.0) -> list[tuple[float, float]]:
    return [
        (cx + radius * math.cos(math.radians(rotation + i * 60)),
         cy + radius * math.sin(math.radians(rotation + i * 60)))
        for i in range(6)
    ]


def rounded_polygon(points: list[tuple[float, float]], radius: float, steps: int = 14) -> list[tuple[float, float]]:
    out: list[tuple[float, float]] = []
    count = len(points)
    for i in range(count):
        prev = points[(i - 1) % count]
        cur = points[i]
        nxt = points[(i + 1) % count]
        v1 = (prev[0] - cur[0], prev[1] - cur[1])
        v2 = (nxt[0] - cur[0], nxt[1] - cur[1])
        l1, l2 = math.hypot(*v1), math.hypot(*v2)
        u1 = (v1[0] / l1, v1[1] / l1)
        u2 = (v2[0] / l2, v2[1] / l2)
        dot = max(-1.0, min(1.0, u1[0] * u2[0] + u1[1] * u2[1]))
        interior = math.acos(dot)
        dist = radius / math.tan(interior / 2.0)
        dist = min(dist, l1 * 0.45, l2 * 0.45)
        start = (cur[0] + u1[0] * dist, cur[1] + u1[1] * dist)
        end = (cur[0] + u2[0] * dist, cur[1] + u2[1] * dist)
        for step in range(steps + 1):
            t = step / steps
            a = (1 - t) ** 2
            b = 2 * (1 - t) * t
            c = t ** 2
            out.append((a * start[0] + b * cur[0] + c * end[0],
                        a * start[1] + b * cur[1] + c * end[1]))
    return out


def scaled(points: list[tuple[float, float]]) -> list[tuple[int, int]]:
    return [(px(x), px(y)) for x, y in points]


def polygon_mask(points: list[tuple[float, float]]) -> Image.Image:
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).polygon(scaled(points), fill=255)
    return mask


def lerp_color(a: tuple[int, int, int], b: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def make_background() -> Image.Image:
    """Deep petrol radial light with a cool glow behind the emblem."""
    # Render using Pillow's radial gradient trick: small field upscaled with bicubic.
    small = Image.new("RGB", (256, 256))
    p = small.load()
    outer = (3, 24, 33)
    mid = (5, 48, 61)
    glow = (14, 105, 116)
    for y in range(256):
        for x in range(256):
            nx = (x + 0.5) / 256 * 108
            ny = (y + 0.5) / 256 * 108
            d = math.sqrt(((nx - 44.0) / 76.0) ** 2 + ((ny - 34.0) / 70.0) ** 2)
            t = max(0.0, min(1.0, d))
            if t < 0.38:
                color = lerp_color(glow, mid, t / 0.38)
            else:
                color = lerp_color(mid, outer, (t - 0.38) / 0.62)
            # gentle bottom vignette
            vignette = max(0.0, (ny - 62.0) / 46.0)
            color = lerp_color(color, (2, 18, 26), min(0.42, vignette * 0.32))
            p[x, y] = color
    return small.resize((N, N), Image.Resampling.BICUBIC).convert("RGB")


def make_hex_gradient(top_left: tuple[int, int, int], bottom_right: tuple[int, int, int]) -> Image.Image:
    # build a compact diagonal gradient then resize (smooth, fast)
    g = Image.new("RGB", (256, 256))
    gp = g.load()
    for y in range(256):
        for x in range(256):
            t = max(0.0, min(1.0, ((x / 255.0) * 0.46 + (y / 255.0) * 0.54)))
            gp[x, y] = lerp_color(top_left, bottom_right, t)
    return g.resize((N, N), Image.Resampling.BICUBIC)


def d_letter_mask() -> Image.Image:
    """Custom geometric D: straight stem with softly rounded left corners and a semicircular bowl."""
    top, bottom, left = 37.8, 70.2, 41.6
    cy = (top + bottom) / 2.0
    right_center = 50.0
    outer_r = (bottom - top) / 2.0  # 16.2
    corner_r = 2.7

    outer: list[tuple[float, float]] = [(left + corner_r, top), (right_center, top)]
    for i in range(41):
        a = math.radians(-90 + i * 180 / 40)
        outer.append((right_center + outer_r * math.cos(a), cy + outer_r * math.sin(a)))
    outer.append((left + corner_r, bottom))
    # rounded bottom-left
    for i in range(1, 9):
        a = math.radians(90 + i * 90 / 8)
        outer.append((left + corner_r + corner_r * math.cos(a), bottom - corner_r + corner_r * math.sin(a)))
    # rounded top-left
    for i in range(0, 9):
        a = math.radians(180 + i * 90 / 8)
        outer.append((left + corner_r + corner_r * math.cos(a), top + corner_r + corner_r * math.sin(a)))
    outer_mask = polygon_mask(outer)

    # counter (hole): top/bottom thickness 6.8, right bowl stroke ~8.3
    itop, ibottom, ileft = 44.6, 63.4, 48.4
    irc = 9.4
    icy = (itop + ibottom) / 2.0
    inner: list[tuple[float, float]] = [(ileft, itop), (right_center, itop)]
    for i in range(41):
        a = math.radians(-90 + i * 180 / 40)
        inner.append((right_center + irc * math.cos(a), icy + irc * math.sin(a)))
    inner.append((ileft, ibottom))
    inner_mask = polygon_mask(inner)

    d = outer_mask.copy()
    d.paste(0, (0, 0), inner_mask)
    return d


def make_foreground() -> Image.Image:
    fg = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    center = (54.0, 54.0)

    # Two offset translucent overlay layers: the "DTBO" stacked-overlay idea.
    for offset, color in [((3.1, -2.9), (116, 255, 224, 52)), ((-2.8, 2.8), (24, 196, 177, 72))]:
        pts = rounded_polygon(hexagon(center[0] + offset[0], center[1] + offset[1], 29.2), 4.4)
        layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        layer.paste(color, (0, 0), polygon_mask(pts))
        fg.alpha_composite(layer)

    main_pts = rounded_polygon(hexagon(54.0, 54.0, 29.5), 4.6)
    main_mask = polygon_mask(main_pts)

    # Soft contact shadow below the chip.
    shadow_mask = Image.new("L", (N, N), 0)
    shadow_mask.paste(main_mask, (0, px(2.3)))
    shadow_mask = shadow_mask.filter(ImageFilter.GaussianBlur(px(2.5)))
    shadow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    shadow.paste((0, 9, 14, 135), (0, 0), shadow_mask)
    fg.alpha_composite(shadow)

    # Main bright teal chip.
    grad = make_hex_gradient((91, 248, 220), (12, 158, 148))
    chip = grad.convert("RGBA")
    chip.putalpha(main_mask)
    fg.alpha_composite(chip)

    # Glassy top sheen inside the chip.
    sheen = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    sheen_arr = sheen.load()
    for y in range(px(24), px(58)):
        t = (px(58) - y) / max(1, px(34))
        alpha = round(48 * t * t)
        for x in range(px(24), px(84)):
            sheen_arr[x, y] = (255, 255, 255, alpha)
    sheen.putalpha(Image.composite(sheen.getchannel("A"), Image.new("L", (N, N), 0), main_mask))
    fg.alpha_composite(sheen)

    # Subtle internal rim highlight.
    rim = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(rim).line(scaled(main_pts + [main_pts[0]]), fill=(224, 255, 246, 72), width=max(1, px(0.55)), joint="curve")
    fg.alpha_composite(rim)

    # Dark navy custom D monogram.
    d_mask = d_letter_mask()
    d_fill = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d_fill.paste((4, 41, 51, 255), (0, 0), d_mask)
    # tiny lower edge gradient for depth
    d_overlay = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d_overlay.paste((2, 29, 39, 60), (0, 0), Image.composite(d_mask, Image.new("L", (N, N), 0), Image.linear_gradient("L").resize((N, N)).point(lambda v: max(0, v - 110))))
    fg.alpha_composite(d_fill)
    fg.alpha_composite(d_overlay)

    # Single warm amber "tuning" indicator inside the D counter.
    dot = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    dd = ImageDraw.Draw(dot)
    cx, cy, r = px(53.2), px(54.0), px(2.45)
    # soft glow
    glow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((cx - px(4.4), cy - px(4.4), cx + px(4.4), cy + px(4.4)), fill=(255, 179, 71, 86))
    glow = glow.filter(ImageFilter.GaussianBlur(px(1.7)))
    fg.alpha_composite(glow)
    dd.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(255, 188, 81, 255))
    dd.ellipse((cx - px(1.45), cy - px(1.55), cx + px(0.55), cy + px(0.45)), fill=(255, 230, 172, 155))
    fg.alpha_composite(dot)
    return fg


def make_monochrome() -> Image.Image:
    """White-on-transparent mask for themed icons: hex outline + D silhouette + indicator dot."""
    mono = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    outer = polygon_mask(rounded_polygon(hexagon(54.0, 54.0, 29.5), 4.6))
    inner = polygon_mask(rounded_polygon(hexagon(54.0, 54.0, 26.8), 3.2))
    ring = outer.copy()
    ring.paste(0, (0, 0), inner)
    mono.paste((255, 255, 255, 255), (0, 0), ring)
    d = d_letter_mask()
    mono.paste((255, 255, 255, 255), (0, 0), d)
    dot = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(dot).ellipse((px(50.9), px(51.7), px(55.5), px(56.3)), fill=(255, 255, 255, 255))
    mono.alpha_composite(dot)
    return mono


def squircle_mask(size: int, exponent: float = 4.6) -> Image.Image:
    """Anti-aliased superellipse mask (render 2x then downsample)."""
    big = size * 2
    mask = Image.new("L", (big, big), 0)
    mp = mask.load()
    for y in range(big):
        ny = (y + 0.5) / big * 2 - 1
        for x in range(big):
            nx = (x + 0.5) / big * 2 - 1
            if abs(nx) ** exponent + abs(ny) ** exponent <= 1.0:
                mp[x, y] = 255
    return mask.resize((size, size), Image.Resampling.LANCZOS)


def circle_mask(size: int) -> Image.Image:
    big = size * 2
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, big - 1, big - 1), fill=255)
    return mask.resize((size, size), Image.Resampling.LANCZOS)


def visible_icon(bg: Image.Image, fg: Image.Image, size: int, shape: str = "squircle") -> Image.Image:
    """Crop the central 72 dp of the 108 dp adaptive layers and apply a launcher mask."""
    full = bg.convert("RGBA")
    full.alpha_composite(fg)
    margin = N * 18 // 108
    cropped = full.crop((margin, margin, N - margin, N - margin)).resize((size, size), Image.Resampling.LANCZOS)
    mask = squircle_mask(size) if shape == "squircle" else circle_mask(size)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(cropped, (0, 0), mask)
    return out


def make_preview(bg: Image.Image, fg: Image.Image) -> None:
    DOCS.mkdir(parents=True, exist_ok=True)
    # Standalone master icon.
    visible_icon(bg, fg, 1024).save(DOCS / "ic_launcher_master_1024.png")

    sheet = Image.new("RGB", (1600, 940), (232, 239, 237))
    d = ImageDraw.Draw(sheet)
    # quiet background panels
    d.rounded_rectangle((64, 156, 664, 830), radius=56, fill=(244, 248, 247))
    d.rounded_rectangle((720, 156, 1536, 830), radius=56, fill=(248, 250, 249))
    try:
        font_title = ImageFont.truetype(r"C:\Windows\Fonts\arialbd.ttf", 44)
        font_sub = ImageFont.truetype(r"C:\Windows\Fonts\segoeui.ttf", 25)
        font_small = ImageFont.truetype(r"C:\Windows\Fonts\segoeui.ttf", 20)
    except OSError:
        font_title = font_sub = font_small = ImageFont.load_default()
    d.text((74, 54), "DTBO Toolbox", font=font_title, fill=(6, 48, 57))
    d.text((76, 110), "Launcher icon · stacked-overlay chip / custom D monogram", font=font_sub, fill=(60, 96, 101))

    big = visible_icon(bg, fg, 440, "squircle")
    sheet.paste(big, (144, 225), big)
    d.text((232, 692), "Adaptive icon · squircle mask", font=font_sub, fill=(50, 86, 91))

    circle = visible_icon(bg, fg, 250, "circle")
    sheet.paste(circle, (782, 222), circle)
    d.text((778, 502), "Circle mask", font=font_sub, fill=(50, 86, 91))

    x = 1048
    y = 226
    for size in (140, 100, 72, 52, 40):
        icon = visible_icon(bg, fg, size, "squircle")
        sheet.paste(icon, (x, y), icon)
        d.text((x, y + size + 7), f"{size}px", font=font_small, fill=(80, 108, 112))
        x += size + 22
    # dark backdrop comparison strip
    d.rounded_rectangle((760, 560, 1480, 800), radius=34, fill=(7, 35, 45))
    d.text((804, 584), "Small-size / dark-background legibility", font=font_sub, fill=(198, 224, 221))
    x = 820
    for size in (104, 72, 52):
        icon = visible_icon(bg, fg, size, "circle")
        sheet.paste(icon, (x, 654 + (104 - size) // 2), icon)
        x += size + 48
    sheet.save(DOCS / "icon_preview_sheet.png")


def main() -> None:
    bg = make_background()
    fg = make_foreground()
    mono = make_monochrome()
    make_preview(bg, fg)

    # Adaptive layer bitmaps per density (108 dp canvas).
    densities = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
    for bucket, scale in densities.items():
        folder = RES / f"mipmap-{bucket}"
        folder.mkdir(parents=True, exist_ok=True)
        size = round(108 * scale)
        bg.resize((size, size), Image.Resampling.LANCZOS).save(folder / "ic_launcher_bg.png", optimize=True)
        fg.resize((size, size), Image.Resampling.LANCZOS).save(folder / "ic_launcher_fg.png", optimize=True)
        mono.resize((size, size), Image.Resampling.LANCZOS).save(folder / "ic_launcher_mono.png", optimize=True)

    anydpi26 = RES / "mipmap-anydpi-v26"
    anydpi33 = RES / "mipmap-anydpi-v33"
    anydpi26.mkdir(parents=True, exist_ok=True)
    anydpi33.mkdir(parents=True, exist_ok=True)
    base_xml = "\n".join([
        '<?xml version="1.0" encoding="utf-8"?>',
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">',
        '    <background android:drawable="@mipmap/ic_launcher_bg" />',
        '    <foreground android:drawable="@mipmap/ic_launcher_fg" />',
        '</adaptive-icon>',
        '',
    ])
    mono_xml = "\n".join([
        '<?xml version="1.0" encoding="utf-8"?>',
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">',
        '    <background android:drawable="@mipmap/ic_launcher_bg" />',
        '    <foreground android:drawable="@mipmap/ic_launcher_fg" />',
        '    <monochrome android:drawable="@mipmap/ic_launcher_mono" />',
        '</adaptive-icon>',
        '',
    ])
    (anydpi26 / "ic_launcher.xml").write_text(base_xml, encoding="utf-8")
    (anydpi26 / "ic_launcher_round.xml").write_text(base_xml, encoding="utf-8")
    (anydpi33 / "ic_launcher.xml").write_text(mono_xml, encoding="utf-8")
    (anydpi33 / "ic_launcher_round.xml").write_text(mono_xml, encoding="utf-8")
    print("Generated icon layers and previews in", DOCS)


if __name__ == "__main__":
    main()
