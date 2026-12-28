#!/usr/bin/env python3
"""Prepares the files the "Update store listing" workflow uploads (#790).

It talks to no store. The workflow runs it to read the listing text from
docs/design/screenshots/store-listing.md and to check and stage the images in
docs/design/screenshots/ and docs/design/logo/. Every check fails before any
upload starts.

  store_listing.py description {ios|android} OUT_DIR
  store_listing.py stage-ios {all|iphone-69|iphone-medium|ipad} DEST_DIR
  store_listing.py stage-android IMAGES_DIR
  store_listing.py set-ios-description VERSION_ID   (calls App Store Connect; env ASC_KEY_PATH, ASC_KEY_ID, ASC_ISSUER_ID)

Run from the repository root.
"""
import glob
import os
import re
import shutil
import struct
import sys

SHOTS = "docs/design/screenshots"
LISTING = os.path.join(SHOTS, "store-listing.md")
FEATURE_GRAPHIC = "docs/design/logo/feature-graphic.png"

DESCRIPTION_LIMIT = 4000
SHORT_DESCRIPTION_LIMIT = 80
PLACEHOLDER = "Not recorded yet"

# set name -> file prefixes. Display types are the ones deliver 2.243.0 picks
# from the pixel size (deliver/lib/deliver/app_screenshot.rb).
IOS_SETS = {
    "all": ["ios-", "iphone-medium-", "ipad-"],
    "iphone-69": ["ios-"],
    "iphone-medium": ["iphone-medium-"],
    "ipad": ["ipad-"],
}
# Prefixes that need at least one file when named alone. In "all" the medium
# iPhone set is optional: it is uploaded when its files exist.
IOS_OPTIONAL_IN_ALL = {"iphone-medium-"}
# prefix -> (label, allowed sizes)
IOS_SIZES = {
    "ios-": ("iPhone 6.9in", [(1320, 2868)]),
    "iphone-medium-": ("iPhone 6.3in/6.1in", [(1206, 2622), (1179, 2556)]),
    "ipad-": ("iPad 13in", [(2064, 2752)]),
}

# Google Play: each side 320 to 3840 px (support.google.com/googleplay/android-developer/answer/9866151).
PLAY_MIN_SIDE = 320
PLAY_MAX_SIDE = 3840
# Play: "the maximum dimension can't be more than 2.3 times the minimum" (same page) and 8 MB per screenshot.
PLAY_MAX_RATIO = 2.3
PLAY_MAX_BYTES = 8 * 1024 * 1024
FEATURE_GRAPHIC_SIZE = (1024, 500)


class ListingError(Exception):
    pass


def section(text, heading):
    """Body under the first heading line that starts with `heading`, up to the next heading."""
    lines = text.splitlines()
    start = None
    for i, line in enumerate(lines):
        if line.startswith(heading):
            start = i + 1
            break
    if start is None:
        raise ListingError(f"'{heading}' is missing from {LISTING}")
    body = []
    for line in lines[start:]:
        if line.startswith("#"):
            break
        body.append(line)
    return "\n".join(body)


def parse_block(body):
    """The text of a section: without the 'Length: ...' line, trimmed."""
    kept = [line for line in body.splitlines() if not re.match(r"^Length: ", line)]
    return "\n".join(kept).strip()


def section_after(text, h2):
    """The part of the text from the `## ` heading `h2` to the next `## ` heading."""
    lines = text.splitlines()
    out, inside = [], False
    for line in lines:
        if line.startswith("## "):
            inside = line.startswith(h2)
            continue
        if inside:
            out.append(line)
    if not out:
        raise ListingError(f"'{h2}' is missing from {LISTING}")
    return "\n".join(out)


def extract(text, store):
    """Returns {"description": str, "short_description": str or None}."""
    if store == "ios":
        body = section_after(text, "## App Store")
        description = parse_block(section(body, "### Description"))
        short = None
    elif store == "android":
        body = section_after(text, "## Google Play")
        description = parse_block(section(body, "### Full description"))
        try:
            short = parse_block(section(body, "### Short description"))
        except ListingError:
            short = None
    else:
        raise ListingError(f"Unknown store: {store}")
    if not description or description.startswith(PLACEHOLDER):
        raise ListingError(f"The {store} description in {LISTING} is empty or not recorded")
    if len(description) > DESCRIPTION_LIMIT:
        raise ListingError(
            f"The {store} description is {len(description)} characters, the limit is {DESCRIPTION_LIMIT}")
    if short is not None and (not short or short.startswith(PLACEHOLDER)):
        short = None  # not recorded: the field stays as it is in the store
    if short is not None and len(short) > SHORT_DESCRIPTION_LIMIT:
        raise ListingError(
            f"The short description is {len(short)} characters, the limit is {SHORT_DESCRIPTION_LIMIT}")
    return {"description": description, "short_description": short}


def png_size(path):
    with open(path, "rb") as f:
        head = f.read(26)
    if head[:8] != b"\x89PNG\r\n\x1a\n":
        raise ListingError(f"{os.path.basename(path)} is not a PNG")
    return struct.unpack(">II", head[16:24]), head[25]  # (w, h), color type


def stage_ios(set_name, dest, shots=SHOTS):
    if set_name not in IOS_SETS:
        raise ListingError(f"Unknown set: {set_name}")
    os.makedirs(dest, exist_ok=True)
    staged = []
    for prefix in IOS_SETS[set_name]:
        files = sorted(glob.glob(os.path.join(shots, prefix + "0*.png")))
        if not files:
            if set_name == "all" and prefix in IOS_OPTIONAL_IN_ALL:
                continue
            raise ListingError(f"No files match {prefix}0*.png")
        label, sizes = IOS_SIZES[prefix]
        for f in files:
            name = os.path.basename(f)
            size, _ = png_size(f)
            if size not in sizes:
                want = " or ".join(f"{w}x{h}" for w, h in sizes)
                raise ListingError(f"{name} is {size[0]}x{size[1]}, {label} needs {want}")
            shutil.copy(f, os.path.join(dest, name))
            staged.append(name)
    return staged


def to_rgb(src, dst):
    """Writes src as a PNG without an alpha channel (Play wants 24-bit PNG).

    Fails if a pixel is transparent: flattening would then change the picture.
    """
    from PIL import Image  # installed by the workflow
    with Image.open(src) as img:
        if img.mode in ("RGBA", "LA", "PA") or "transparency" in img.info:
            alpha = img.convert("RGBA").getchannel("A")
            if alpha.getextrema() != (255, 255):
                raise ListingError(f"{os.path.basename(src)} has transparent pixels")
        img.convert("RGB").save(dst, "PNG")


def stage_android(images_dir, shots=SHOTS, feature_graphic=FEATURE_GRAPHIC):
    """Lays out images/phoneScreenshots/*.png and images/featureGraphic.png the way supply reads them."""
    phone = os.path.join(images_dir, "phoneScreenshots")
    os.makedirs(phone, exist_ok=True)
    files = sorted(glob.glob(os.path.join(shots, "android-0*.png")))
    if not files:
        raise ListingError("No files match android-0*.png")
    if not 2 <= len(files) <= 8:
        raise ListingError(f"Play takes 2 to 8 phone screenshots, found {len(files)}")
    for f in files:
        name = os.path.basename(f)
        (w, h), _ = png_size(f)
        if not (PLAY_MIN_SIDE <= min(w, h) and max(w, h) <= PLAY_MAX_SIDE):
            raise ListingError(
                f"{name} is {w}x{h}, each side must be {PLAY_MIN_SIDE} to {PLAY_MAX_SIDE} px")
        if max(w, h) > PLAY_MAX_RATIO * min(w, h):
            raise ListingError(
                f"{name} is {w}x{h}, the longer side may be at most {PLAY_MAX_RATIO} times the shorter")
        if os.path.getsize(f) > PLAY_MAX_BYTES:
            raise ListingError(f"{name} is over {PLAY_MAX_BYTES // (1024 * 1024)} MB")
        to_rgb(f, os.path.join(phone, name))
    (w, h), _ = png_size(feature_graphic)
    if (w, h) != FEATURE_GRAPHIC_SIZE:
        raise ListingError(
            f"{os.path.basename(feature_graphic)} is {w}x{h}, the feature graphic needs "
            f"{FEATURE_GRAPHIC_SIZE[0]}x{FEATURE_GRAPHIC_SIZE[1]}")
    to_rgb(feature_graphic, os.path.join(images_dir, "featureGraphic.png"))
    return [os.path.basename(f) for f in files]


def set_ios_description(client, version_id, description, locale="en-US"):
    """Sets the description of one locale of an App Store version, and nothing else.

    deliver cannot do this alone: with phased_release and reset_ratings left at
    their default (false) its metadata upload deletes an existing phased release
    and reset-ratings request (fastlane 2.243.0 deliver/lib/deliver/upload_metadata.rb).
    A PATCH with only `description` in its attributes touches no other field.
    """
    if not description or len(description) > DESCRIPTION_LIMIT:
        raise ListingError(f"The description must be 1 to {DESCRIPTION_LIMIT} characters")
    path = f"/v1/appStoreVersions/{version_id}/appStoreVersionLocalizations"
    found = client.call("GET", path, {"limit": "200"})["data"]
    ids = [x["id"] for x in found if x["attributes"].get("locale") == locale]
    if len(ids) != 1:
        raise ListingError(f"Expected one {locale} localization on version {version_id}, found {len(ids)}")
    client.call("PATCH", f"/v1/appStoreVersionLocalizations/{ids[0]}", body={
        "data": {"type": "appStoreVersionLocalizations", "id": ids[0],
                 "attributes": {"description": description}}})
    return ids[0]


def run_set_ios_description(version_id):
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # python -I drops the script directory
    import asc_release as asc
    with open(LISTING, encoding="utf-8") as f:
        found = extract(f.read(), "ios")
    client = asc.Client(None, token_factory=lambda: asc.make_token(
        os.environ["ASC_KEY_PATH"], os.environ["ASC_KEY_ID"], os.environ["ASC_ISSUER_ID"]))
    try:
        set_ios_description(client, version_id, found["description"])
    except asc.AscError as e:
        raise ListingError(f"App Store Connect: {e}") from None
    return len(found["description"])


def write_description(store, out_dir):
    with open(LISTING, encoding="utf-8") as f:
        found = extract(f.read(), store)
    os.makedirs(out_dir, exist_ok=True)
    names = {"ios": "description.txt", "android": "full_description.txt"}
    written = []
    path = os.path.join(out_dir, names[store])
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(found["description"])
    written.append((os.path.basename(path), len(found["description"])))
    if found["short_description"] is not None:
        path = os.path.join(out_dir, "short_description.txt")
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(found["short_description"])
        written.append(("short_description.txt", len(found["short_description"])))
    return written


def main(argv):
    try:
        if len(argv) == 4 and argv[1] == "description":
            for name, n in write_description(argv[2], argv[3]):
                print(f"{name}: {n} characters")
        elif len(argv) == 4 and argv[1] == "stage-ios":
            for name in stage_ios(argv[2], argv[3]):
                print(name)
        elif len(argv) == 3 and argv[1] == "set-ios-description":
            print(f"description: {run_set_ios_description(argv[2])} characters")
        elif len(argv) == 3 and argv[1] == "stage-android":
            for name in stage_android(argv[2]):
                print(name)
        else:
            print(__doc__)
            return 2
    except ListingError as e:
        print(f"::error::{e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
