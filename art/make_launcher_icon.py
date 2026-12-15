"""Builds the launcher foreground images from the artwork.

Run: python3 -I art/make_launcher_icon.py art/launcher-icon.png app/src/main/res

The adaptive icon layer is 108dp square and only the centre 66dp circle always
shows. The artwork reaches its own edges (calculator corner, wallet clasp), so
its longer side is scaled to 60dp and centred. 58dp looked small in the circle,
and 62dp put corner pixels outside the 66dp circle, so 60dp is the largest size
that keeps the corners inside it.
"""
import os
import sys

from PIL import Image

DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
CONTENT = 60 / 108


def main(src, res):
    img = Image.open(src).convert("RGBA")
    box = img.getchannel("A").getbbox()
    crop = img.crop(box)
    for name, size in DENSITIES.items():
        scale = size * CONTENT / max(crop.size)
        w, h = round(crop.width * scale), round(crop.height * scale)
        small = crop.resize((w, h), Image.LANCZOS)
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        canvas.paste(small, ((size - w) // 2, (size - h) // 2))
        out = os.path.join(res, f"mipmap-{name}")
        os.makedirs(out, exist_ok=True)
        canvas.save(os.path.join(out, "ic_launcher_foreground.webp"), lossless=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
