# Usage: feature.py <icon.png> <bold.ttf> <regular.ttf> <out.png>  Draws the 1024x500 Play feature graphic (ADR 0025).
import sys
from PIL import Image, ImageDraw, ImageFont
W, H = 1024, 500
INDIGO = (0x39, 0x49, 0xAB); DEEP = (0x1A, 0x23, 0x7E); LIGHT = (0xE3, 0xEC, 0xFB)
img = Image.new("RGB", (W, H))
px = img.load()
# diagonal gradient deep indigo -> indigo
for y in range(H):
    for x in range(W):
        t = (x / W * 0.7 + y / H * 0.3)
        px[x, y] = tuple(int(DEEP[i] + (INDIGO[i] - DEEP[i]) * t) for i in range(3))
icon = Image.open(sys.argv[1]).convert("RGB")
# rounded tile for the icon
size = 300
tile = icon.resize((size, size), Image.LANCZOS)
mask = Image.new("L", (size, size), 0)
m = ImageDraw.Draw(mask); r = 64
m.rectangle((r, 0, size - 1 - r, size - 1), fill=255); m.rectangle((0, r, size - 1, size - 1 - r), fill=255)
for cx, cy in ((0, 0), (size - 2 * r - 1, 0), (0, size - 2 * r - 1), (size - 2 * r - 1, size - 2 * r - 1)):
    m.ellipse((cx, cy, cx + 2 * r, cy + 2 * r), fill=255)
ix, iy = 100, (H - size) // 2
img.paste(tile, (ix, iy), mask)
d = ImageDraw.Draw(img)
def font(sz, bold):
    return ImageFont.truetype(sys.argv[2] if bold else sys.argv[3], sz)
tx = ix + size + 70
d.text((tx, 160), "Sumslip", font=font(104, True), fill="white")
d.text((tx, 290), "Receipts, budgets and expenses,", font=font(31, False), fill=LIGHT)
d.text((tx, 332), "on your phone.", font=font(31, False), fill=LIGHT)
img.save(sys.argv[4])
