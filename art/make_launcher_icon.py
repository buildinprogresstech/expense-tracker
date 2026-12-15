"""Builds the launcher foreground images from the artwork.

Run: python3 -I art/make_launcher_icon.py art/launcher-icon.png app/src/main/res

The adaptive icon layer is 108dp square and only the centre 66dp circle always
shows. The artwork reaches its own edges (calculator corner, wallet clasp), so
its longer side (the visible art, see ALPHA_THRESHOLD) is scaled to 56.5dp and
centred. 56.5dp is the largest size whose visible art (alpha > ALPHA_THRESHOLD)
stays inside the 66dp circle: 58dp and 60dp put the calculator's corner outside it.

After writing each density the script re-reads the file and exits with an
error if any pixel with alpha above ALPHA_THRESHOLD is farther from the centre
than the 66dp safe circle (size * 33 / 108 px).

The committed WebPs were made with Pillow 7.2.0 and libwebp 1.1.0. Other
versions may write different bytes for the same pixels.
"""
import math
import os
import sys

from PIL import Image

DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
CONTENT = 56.5 / 108
# The source has a faint border of pixels with alpha 1-8 that nobody can see.
# They are cleared before cropping so they don't widen the crop box and don't
# come back as faint pixels after resizing.
ALPHA_THRESHOLD = 8


def fail(message):
    sys.exit(f"error: {message}")


def max_radius(path, size):
    alpha = Image.open(path).convert("RGBA").getchannel("A")
    px = alpha.load()
    return max(
        (
            math.hypot(x + 0.5 - size / 2, y + 0.5 - size / 2)
            for y in range(size)
            for x in range(size)
            if px[x, y] > ALPHA_THRESHOLD
        ),
        default=0.0,
    )


def main(src, res):
    img = Image.open(src).convert("RGBA")
    alpha = img.getchannel("A").point(lambda a: 0 if a <= ALPHA_THRESHOLD else a)
    img.putalpha(alpha)
    box = alpha.getbbox()
    if box is None:
        fail(f"{src} has no pixels with alpha above {ALPHA_THRESHOLD}")
    if box == (0, 0, img.width, img.height):
        fail(f"{src} has no transparent margin; is it the intended artwork?")
    crop = img.crop(box)
    for name, size in DENSITIES.items():
        scale = size * CONTENT / max(crop.size)
        # floor, not round: rounding up can push a corner past the safe circle
        w, h = int(crop.width * scale), int(crop.height * scale)
        small = crop.resize((w, h), Image.LANCZOS)
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        canvas.paste(small, ((size - w) // 2, (size - h) // 2))
        out = os.path.join(res, f"mipmap-{name}")
        os.makedirs(out, exist_ok=True)
        path = os.path.join(out, "ic_launcher_foreground.webp")
        canvas.save(path, lossless=True)
        limit = size * 33 / 108
        radius = max_radius(path, size)
        if radius > limit:
            fail(f"{name}: art reaches {radius:.2f}px from the centre, safe circle is {limit:.2f}px")
        print(f"{name}: max radius {radius:.2f}px of {limit:.2f}px")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: python3 -I art/make_launcher_icon.py <artwork.png> <res dir>")
    main(sys.argv[1], sys.argv[2])
