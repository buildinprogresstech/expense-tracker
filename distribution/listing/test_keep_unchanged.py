import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))
from keep_unchanged import keep_unchanged  # noqa: E402

from PIL import Image  # noqa: E402


class KeepUnchangedTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.prev_dir = os.path.join(self.tmp.name, "prev")
        self.new_dir = os.path.join(self.tmp.name, "new")
        os.makedirs(self.prev_dir)
        os.makedirs(self.new_dir)
        self.base = Image.new("RGBA", (20, 20), (200, 200, 200, 255))

    def save(self, folder, name, image, compress_level=6):
        path = os.path.join(folder, name)
        image.save(path, compress_level=compress_level)
        return path

    def read(self, path):
        with open(path, "rb") as f:
            return f.read()

    def test_same_pixels_different_encoding(self):
        prev = self.save(self.prev_dir, "a.png", self.base, compress_level=0)
        new = self.save(self.new_dir, "a.png", self.base, compress_level=9)
        prev_bytes = self.read(prev)
        self.assertNotEqual(prev_bytes, self.read(new))
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), ["a.png"])
        self.assertEqual(self.read(new), prev_bytes)

    def test_one_pixel_changed_kept(self):
        prev = self.save(self.prev_dir, "a.png", self.base)
        changed = self.base.copy()
        changed.putpixel((0, 0), (201, 200, 200, 255))
        new = self.save(self.new_dir, "a.png", changed)
        prev_bytes = self.read(prev)
        self.assertNotEqual(prev_bytes, self.read(new))
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), ["a.png"])
        self.assertEqual(self.read(new), prev_bytes)

    def test_exactly_64_pixels_changed_kept(self):
        prev = self.save(self.prev_dir, "a.png", self.base)
        changed = self.base.copy()
        for y in range(4):
            for x in range(16):
                changed.putpixel((x, y), (201, 200, 200, 255))
        new = self.save(self.new_dir, "a.png", changed)
        prev_bytes = self.read(prev)
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), ["a.png"])
        self.assertEqual(self.read(new), prev_bytes)

    def test_65_pixels_blue_changed_not_kept(self):
        self.save(self.prev_dir, "a.png", self.base)
        changed = self.base.copy()
        for y in range(5):
            for x in range(13):
                changed.putpixel((x, y), (200, 200, 201, 255))
        new = self.save(self.new_dir, "a.png", changed)
        new_bytes = self.read(new)
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), [])
        self.assertEqual(self.read(new), new_bytes)

    def test_different_size_not_kept(self):
        self.save(self.prev_dir, "a.png", self.base)
        wider = Image.new("RGBA", (30, 20), (200, 200, 200, 255))
        new = self.save(self.new_dir, "a.png", wider)
        new_bytes = self.read(new)
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), [])
        self.assertEqual(self.read(new), new_bytes)

    def test_prev_not_a_png_not_kept(self):
        prev = os.path.join(self.prev_dir, "a.png")
        with open(prev, "wb") as f:
            f.write(b"not a png")
        new = self.save(self.new_dir, "a.png", self.base)
        new_bytes = self.read(new)
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), [])
        self.assertEqual(self.read(new), new_bytes)

    def test_new_file_only_not_kept(self):
        new = self.save(self.new_dir, "a.png", self.base)
        new_bytes = self.read(new)
        self.assertEqual(keep_unchanged(self.prev_dir, self.new_dir), [])
        self.assertEqual(self.read(new), new_bytes)

    def test_missing_prev_dir(self):
        new = self.save(self.new_dir, "a.png", self.base)
        new_bytes = self.read(new)
        missing = os.path.join(self.tmp.name, "missing")
        self.assertEqual(keep_unchanged(missing, self.new_dir), [])
        self.assertEqual(self.read(new), new_bytes)


if __name__ == "__main__":
    unittest.main()
