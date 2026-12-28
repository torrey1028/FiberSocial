"""Tests for scripts/store_listing.py. No store is called. Run from the repository root:
python3 -m unittest scripts/test_store_listing.py
"""
import os
import struct
import sys
import tempfile
import unittest
import zlib
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import store_listing as sl  # noqa: E402

try:
    import PIL  # noqa: F401
    HAVE_PIL = True
except ImportError:
    HAVE_PIL = False


def png(path, w, h, color_type=2, alpha=255):
    """A minimal PNG of the given size and color type (2 = RGB, 6 = RGBA)."""
    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    px = bytes([10, 20, 30]) + (bytes([alpha]) if color_type == 6 else b"")
    raw = b"".join(b"\x00" + px * w for _ in range(h))
    data = (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, color_type, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
    with open(path, "wb") as f:
        f.write(data)


def listing(ios_desc="App text.\n\nLine two.", android_desc="App text.", short=None):
    short_block = short if short is not None else "Not recorded yet — copy from the store console."
    return f"""# Store listing text

## Google Play

### App name (limit 30)

Not recorded yet — copy from the store console.

### Short description (limit 80)

{short_block}

### Full description (limit 4000)

Length: 8 characters. Fits.

{android_desc}

## App Store

### Name (limit 30)

Not recorded yet.

### Description (limit 4000)

Length: 8 characters.

{ios_desc}

### Keywords (limit 100 bytes)

Not recorded yet.
"""


class ExtractTest(unittest.TestCase):
    def test_ios_description_exact(self):
        got = sl.extract(listing(ios_desc="First.\n\nSecond • item."), "ios")
        self.assertEqual(got["description"], "First.\n\nSecond • item.")
        self.assertIsNone(got["short_description"])

    def test_android_full_and_unrecorded_short(self):
        got = sl.extract(listing(android_desc="Full text."), "android")
        self.assertEqual(got["description"], "Full text.")
        self.assertIsNone(got["short_description"])

    def test_android_short_when_recorded(self):
        got = sl.extract(listing(short="Short one."), "android")
        self.assertEqual(got["short_description"], "Short one.")

    def test_short_over_limit(self):
        with self.assertRaises(sl.ListingError):
            sl.extract(listing(short="x" * 81), "android")

    def test_over_limit(self):
        with self.assertRaises(sl.ListingError):
            sl.extract(listing(ios_desc="x" * 4001), "ios")
        self.assertEqual(len(sl.extract(listing(ios_desc="x" * 4000), "ios")["description"]), 4000)

    def test_placeholder_or_missing(self):
        with self.assertRaises(sl.ListingError):
            sl.extract(listing(ios_desc="Not recorded yet — copy."), "ios")
        with self.assertRaises(sl.ListingError):
            sl.extract("# nothing here\n", "ios")
        with self.assertRaises(sl.ListingError):
            sl.extract(listing(), "web")

    def test_other_fields_not_picked_up(self):
        got = sl.extract(listing(ios_desc="Only this."), "ios")
        self.assertNotIn("Keywords", got["description"])
        self.assertNotIn("Not recorded", got["description"])

    def test_real_listing_file(self):
        root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        with open(os.path.join(root, "docs/design/screenshots/store-listing.md"), encoding="utf-8") as f:
            text = f.read()
        for store in ("ios", "android"):
            got = sl.extract(text, store)
            self.assertTrue(got["description"].startswith("FiberSocial is an independent"))
            self.assertFalse(got["description"].startswith("Length:"))
            self.assertLessEqual(len(got["description"]), 4000)


class DescriptionFilesTest(unittest.TestCase):
    def test_writes_only_description_files(self):
        with tempfile.TemporaryDirectory() as d:
            old = sl.LISTING
            src = os.path.join(d, "l.md")
            with open(src, "w", encoding="utf-8") as f:
                f.write(listing())
            sl.LISTING = src
            try:
                out = os.path.join(d, "out")
                sl.write_description("ios", out)
                self.assertEqual(os.listdir(out), ["description.txt"])
                with open(os.path.join(out, "description.txt"), encoding="utf-8") as f:
                    self.assertEqual(f.read(), "App text.\n\nLine two.")
                out2 = os.path.join(d, "out2")
                sl.write_description("android", out2)
                self.assertEqual(os.listdir(out2), ["full_description.txt"])
            finally:
                sl.LISTING = old


class StageIosTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.shots = os.path.join(self.tmp.name, "shots")
        os.makedirs(self.shots)
        self.dest = os.path.join(self.tmp.name, "dest")

    def tearDown(self):
        self.tmp.cleanup()

    def put(self, name, w, h):
        png(os.path.join(self.shots, name), w, h)

    def test_all_without_medium_set(self):
        self.put("ios-01-a.png", 1320, 2868)
        self.put("ipad-01-a.png", 2064, 2752)
        self.assertEqual(sl.stage_ios("all", self.dest, self.shots), ["ios-01-a.png", "ipad-01-a.png"])

    def test_all_with_both_medium_sizes(self):
        self.put("ios-01-a.png", 1320, 2868)
        self.put("iphone-medium-01-a.png", 1206, 2622)
        self.put("iphone-medium-02-b.png", 1179, 2556)
        self.put("ipad-01-a.png", 2064, 2752)
        got = sl.stage_ios("all", self.dest, self.shots)
        self.assertEqual(got, ["ios-01-a.png", "iphone-medium-01-a.png", "iphone-medium-02-b.png", "ipad-01-a.png"])

    def test_medium_alone_needs_files(self):
        with self.assertRaises(sl.ListingError):
            sl.stage_ios("iphone-medium", self.dest, self.shots)

    def test_medium_alone_stages_only_medium(self):
        self.put("ios-01-a.png", 1320, 2868)
        self.put("iphone-medium-01-a.png", 1206, 2622)
        self.assertEqual(sl.stage_ios("iphone-medium", self.dest, self.shots), ["iphone-medium-01-a.png"])
        self.assertEqual(os.listdir(self.dest), ["iphone-medium-01-a.png"])

    def test_wrong_size(self):
        self.put("iphone-medium-01-a.png", 1320, 2868)
        with self.assertRaises(sl.ListingError):
            sl.stage_ios("iphone-medium", self.dest, self.shots)

    def test_all_needs_the_required_sets(self):
        self.put("ios-01-a.png", 1320, 2868)
        with self.assertRaises(sl.ListingError):
            sl.stage_ios("all", self.dest, self.shots)

    def test_unknown_set(self):
        with self.assertRaises(sl.ListingError):
            sl.stage_ios("both", self.dest, self.shots)

    def test_not_a_png(self):
        with open(os.path.join(self.shots, "ios-01-a.png"), "wb") as f:
            f.write(b"x" * 40)
        with self.assertRaises(sl.ListingError):
            sl.stage_ios("iphone-69", self.dest, self.shots)


class FakeClient:
    def __init__(self, locs):
        self.locs, self.calls = locs, []

    def call(self, method, path, params=None, body=None):
        self.calls.append((method, path, params, body))
        if method == "GET":
            return {"data": self.locs}
        return {}


class SetIosDescriptionTest(unittest.TestCase):
    def locs(self, *locales):
        return [{"id": f"id-{l}", "attributes": {"locale": l}} for l in locales]

    def test_patches_only_description_of_en_us(self):
        c = FakeClient(self.locs("de-DE", "en-US"))
        got = sl.set_ios_description(c, "V1", "Hello")
        self.assertEqual(got, "id-en-US")
        self.assertEqual(c.calls[0][:2], ("GET", "/v1/appStoreVersions/V1/appStoreVersionLocalizations"))
        method, path, _, body = c.calls[1]
        self.assertEqual((method, path), ("PATCH", "/v1/appStoreVersionLocalizations/id-en-US"))
        self.assertEqual(body, {"data": {"type": "appStoreVersionLocalizations", "id": "id-en-US",
                                         "attributes": {"description": "Hello"}}})
        self.assertEqual(len(c.calls), 2)

    def test_no_or_two_localizations(self):
        for locs in (self.locs("de-DE"), self.locs("en-US", "en-US")):
            c = FakeClient(locs)
            with self.assertRaises(sl.ListingError):
                sl.set_ios_description(c, "V1", "Hello")
            self.assertEqual([x[0] for x in c.calls], ["GET"])

    def test_length_check_before_any_call(self):
        for text in ("", "x" * (sl.DESCRIPTION_LIMIT + 1)):
            c = FakeClient(self.locs("en-US"))
            with self.assertRaises(sl.ListingError):
                sl.set_ios_description(c, "V1", text)
            self.assertEqual(c.calls, [])

    def test_limit_boundary(self):
        c = FakeClient(self.locs("en-US"))
        sl.set_ios_description(c, "V1", "x" * sl.DESCRIPTION_LIMIT)
        self.assertEqual(c.calls[1][3]["data"]["attributes"]["description"], "x" * sl.DESCRIPTION_LIMIT)


@unittest.skipUnless(HAVE_PIL, "Pillow is not installed")
class StageAndroidTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.shots = os.path.join(self.tmp.name, "shots")
        os.makedirs(self.shots)
        self.fg = os.path.join(self.tmp.name, "fg.png")
        png(self.fg, 1024, 500)
        self.out = os.path.join(self.tmp.name, "images")

    def tearDown(self):
        self.tmp.cleanup()

    def shots_of(self, n, w=1080, h=2412, color_type=6, alpha=255):
        for i in range(1, n + 1):
            png(os.path.join(self.shots, f"android-0{i}-x.png"), w, h, color_type, alpha)

    def test_layout_and_no_alpha(self):
        from PIL import Image
        self.shots_of(3)
        got = sl.stage_android(self.out, self.shots, self.fg)
        self.assertEqual(len(got), 3)
        self.assertEqual(sorted(os.listdir(self.out)), ["featureGraphic.png", "phoneScreenshots"])
        for name in got:
            with Image.open(os.path.join(self.out, "phoneScreenshots", name)) as img:
                self.assertEqual(img.mode, "RGB")
                self.assertEqual(img.size, (1080, 2412))

    def test_transparent_pixels_refused(self):
        self.shots_of(2, alpha=0)
        with self.assertRaises(sl.ListingError):
            sl.stage_android(self.out, self.shots, self.fg)

    def test_side_limits(self):
        self.shots_of(2, w=300, h=2412)
        with self.assertRaises(sl.ListingError):
            sl.stage_android(self.out, self.shots, self.fg)

    def test_ratio_limit(self):
        self.shots_of(2, w=1000, h=2301)  # 2.301 times
        with self.assertRaises(sl.ListingError):
            sl.stage_android(self.out, self.shots, self.fg)

    def test_ratio_at_limit_accepted(self):
        self.shots_of(2, w=1000, h=2300)
        self.assertEqual(len(sl.stage_android(self.out, self.shots, self.fg)), 2)

    def test_size_limit(self):
        self.shots_of(2)
        with mock.patch.object(sl, "PLAY_MAX_BYTES", 10):
            with self.assertRaises(sl.ListingError):
                sl.stage_android(self.out, self.shots, self.fg)

    def test_count_limits(self):
        self.shots_of(1)
        with self.assertRaises(sl.ListingError):
            sl.stage_android(self.out, self.shots, self.fg)

    def test_feature_graphic_size(self):
        self.shots_of(2)
        png(self.fg, 1000, 500)
        with self.assertRaises(sl.ListingError):
            sl.stage_android(self.out, self.shots, self.fg)

    def test_real_files(self):
        root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        got = sl.stage_android(
            self.out,
            os.path.join(root, "docs/design/screenshots"),
            os.path.join(root, "docs/design/logo/feature-graphic.png"))
        self.assertEqual(len(got), 6)


if __name__ == "__main__":
    unittest.main()
