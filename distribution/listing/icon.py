# Usage: icon.py <foreground.webp> <out.png>  Draws the 512 px Play icon from the launcher foreground (ADR 0025).
import sys
from PIL import Image
fg = Image.open(sys.argv[1]).convert("RGBA")
S = 512
bg = Image.new("RGBA", (S, S), (0xE3, 0xEC, 0xFB, 255))
# foreground canvas is the full 108dp layer -> scale to 512
fg = fg.resize((S, S), Image.LANCZOS)
bg.alpha_composite(fg)
bg.convert("RGBA").save(sys.argv[2])
