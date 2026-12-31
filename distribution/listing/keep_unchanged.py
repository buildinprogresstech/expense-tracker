"""Keep the previous `listing-images` bytes for PNGs that differ by <= max_pixels pixels.

Two CI builds of the same screens differed by one pixel, which made the listing
images look changed when nothing on screen had changed (ADR 0028).
"""

import os
import shutil
import sys
from PIL import Image, ImageChops


def differing_pixels(prev_path, new_path):
    """Number of pixels whose RGBA differs, or None if either can't be read or the sizes differ."""
    try:
        with Image.open(prev_path) as p, Image.open(new_path) as n:
            a, b = p.convert("RGBA"), n.convert("RGBA")
    except Exception:
        return None
    if a.size != b.size:
        return None
    r, g, bl, al = ImageChops.difference(a, b).split()
    m = ImageChops.lighter(ImageChops.lighter(r, g), ImageChops.lighter(bl, al))
    return sum(m.histogram()[1:])


def keep_unchanged(prev_dir, new_dir, max_pixels=64) -> list[str]:
    if not os.path.isdir(prev_dir):
        print("no previous images")
        return []

    kept = []
    new_names = sorted(
        name for name in os.listdir(new_dir)
        if name.endswith(".png") and os.path.isfile(os.path.join(new_dir, name))
    )
    for name in new_names:
        new_path = os.path.join(new_dir, name)
        prev_path = os.path.join(prev_dir, name)
        if not os.path.isfile(prev_path):
            print(f"changed {name} (new file)")
            continue
        n = differing_pixels(prev_path, new_path)
        if n is None:
            print(f"changed {name} (unreadable or other size)")
        elif n <= max_pixels:
            shutil.copyfile(prev_path, new_path)
            kept.append(name)
            print(f"kept {name} ({n} pixels differ)")
        else:
            print(f"changed {name} ({n} pixels differ)")
    return kept


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("Usage: keep_unchanged.py <prev-dir> <new-dir>", file=sys.stderr)
        sys.exit(2)
    keep_unchanged(sys.argv[1], sys.argv[2])
    sys.exit(0)
