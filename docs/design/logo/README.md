# FiberSocial logo assets

Source vector art for the app logo and launcher icon — the purple "FS"
yarn-ball-with-needles monogram (brand purple `#7950f2`).

| File | Use |
|------|-----|
| `FiberSocialLogo_clearbackground.svg` | Transparent background — the in-app logo (login screen, feed top bar) and the launcher-icon foreground layer. |
| `FiberSocialLogo_whitebackground.svg`  | Logo on white — light-context marketing/preview use. |
| `FiberSocialLogo_darkmode.svg`         | Logo on dark — dark-context use. |
| `ic_launcher-playstore.png`            | 512×512 Play Store listing icon (lavender `#EEE9FF` background, full square — the Play Store applies its own mask). |
| `feature-graphic.svg` / `feature-graphic.png` | 1024×500 Play Store feature graphic (store listing banner). The PNG is the upload-ready asset (24-bit, no alpha, rendered via `rsvg-convert`); the SVG is the editable source — re-render with `rsvg-convert -w 1024 -h 500 --format=png feature-graphic.svg -o feature-graphic.png` if the copy or layout changes. |
| `feature-graphic-appstore.svg` / `feature-graphic-appstore-3840x1646.png` | App Store 3840×1646 (aspect 2.33) version of the feature graphic. Same design, scaled ×2.5 into the middle of a wider canvas (logo and words stay inside the centre ~55 % width and ~55 % height). Upload-ready PNG: 24-bit RGB, no alpha. |
| `feature-graphic-appstore-5244x2950.svg` / `feature-graphic-appstore-5244x2950.png` | Same for the 5244×2950 (16:9) App Store size, scaled ×3.8. |

The App Store SVGs are the Play SVG's artwork wrapped in a scaled group. The PNGs were rendered with headless Chromium (Playwright), not `rsvg-convert`: Chromium reads the embedded Excalifont (the "FS" letters), and `rsvg-convert` does not. The wordmark uses the `Ubuntu` font, which must be installed on the rendering machine. Re-render each SVG at its own pixel size, for example:

```python
page = browser.new_page(viewport={"width": 3840, "height": 1646})
page.goto("file:///…/feature-graphic-appstore.svg")
page.screenshot(path="feature-graphic-appstore-3840x1646.png")
```

## Launcher icon

Built as an adaptive icon (`res/mipmap-anydpi/ic_launcher.xml`):
a lavender `#EEE9FF` background (`@color/ic_launcher_background`) behind the
transparent logo foreground (`res/mipmap-*/ic_launcher_foreground.png`, the
logo scaled to ~62 % of the 108 dp layer so it sits inside the mask safe zone).

The foreground/logo PNGs are raster because the monogram's "FS" is set in the
Excalifont typeface embedded in the SVG — Android `VectorDrawable` has no font
support, so the SVGs are rendered to PNG at each density instead.

### Debug variant

Android debug builds install as their own app beside the store build
(`applicationIdSuffix`), so they get their own icon from `FiberSocialLogo_darkmode.svg` — the light-purple mark on
`#121212` — to tell the two apart on a home screen. It lives in the Android
`debug` source set (`app/src/debug/res/`, overriding both the background colour
and the foreground layer). iOS has no debug variant and keeps its single icon.

### Regenerating

```bash
scripts/generate_launcher_icons.py               # debug (dark) icon
scripts/generate_launcher_icons.py --variant all # both, if the mark itself changed
```

Needs `rsvg-convert` (librsvg). It only writes the debug icon by default: a
re-render of the release icon under a different librsvg version is
cosmetically identical but byte-different, and there's no reason to churn the
shipped store icon.
