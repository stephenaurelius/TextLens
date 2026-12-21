# TextLens

Android app to pick or take a photo, detect the text in it, and replace that text with new text in a matching style. Then save the result to the gallery.

## Features
- **Image source**: system photo picker (no permission needed) or the camera app.
- **Text detection**: Google ML Kit on-device text recognition (Latin script, fully offline). Each detected line is highlighted; tap a line to edit it. Pinch to zoom.
- **Style matching**: for the tapped line the app measures the ink and picks the closest font:
  - background and text color (median background, Otsu ink threshold)
  - exact ink bounds, so the new text sits at the same baseline, angle (rotated text supported) and left edge
  - font family, weight (300–900) and italic, chosen by drawing the detected text with every candidate font and keeping the best glyph-shape overlap (IoU)
  - text size and horizontal width scale
- **Text removal**: the original letters are erased by rebuilding the background from the pixels around them (fill → smoothing → matching grain), and the new text is drawn on top.
- **Manual control**: change the text, font, weight, size, width, italic, alignment (left/center/right) and color, with a live preview. Use Reset to go back to the detected values.
- **Your own fonts**: *Font → Import font file* accepts `.ttf/.otf/.ttc`. If you know (or can find) the exact font in the photo, import it to get a true match. Imported fonts stay available in later sessions.
- **Save**: JPEG written to `Pictures/TextLens` via MediaStore.

## Limitations (by design, be aware)
- Exact font identification from a photo isn't possible on-device. Matching picks the closest of the fonts the app has (system fonts plus any you import). For logos and decorative or handwritten fonts, import the real font, or expect a close-but-not-identical look.
- Editing works per line, not per word, and multi-line edits aren't supported.
- On busy or textured backgrounds the erased area can look smoothed. Flat or lightly textured backgrounds (documents, signs, posters) give the best results.
- Perspective distortion (text photographed at a steep angle) is treated as rotation only.
- Only Latin script is detected. For Chinese, Devanagari, Japanese or Korean, add the matching `com.google.mlkit:text-recognition-<script>` dependency.

## Install
Download `TextLens-<version>.apk` from the [Releases](https://github.com/stephenaurelius/TextLens/releases) page and open it on your phone (allow "Install unknown apps" for your browser or file manager when prompted).

## Build
Requirements: Android Studio (Ladybug or newer) or JDK 17 + Android SDK 35. Supported devices: Android 10 (API 29) and up.

```
gradlew assembleDebug          # APK -> app/build/outputs/apk/debug/app-debug.apk
gradlew testDebugUnitTest      # Robolectric tests for font matching / erasing / rendering
```
Or open the folder in Android Studio and press Run.

## Versioning
The project uses [Semantic Versioning](https://semver.org): `MAJOR.MINOR.PATCH`.
- **PATCH** (1.0.1): bug fixes only.
- **MINOR** (1.1.0): new features, backwards compatible.
- **MAJOR** (2.0.0): breaking changes.

Every release bumps `versionName` and increments `versionCode` in `app/build.gradle.kts`, adds an entry to [CHANGELOG.md](CHANGELOG.md), and is tagged `vX.Y.Z` with the APK attached to the GitHub release.

## Code map
| File | Purpose |
|---|---|
| `EditorViewModel.kt` | Load → OCR → analyse on tap → live re-render → save |
| `text/StyleAnalyzer.kt` | Color, ink bounds, font/weight/italic/size matching |
| `text/Inpainter.kt` | Removes the original text and rebuilds the background |
| `text/TextRenderer.kt` | Draws edited lines at the original baseline/angle |
| `text/FontLibrary.kt` | System fonts + imported font files |
| `ui/` | Compose screens: zoomable image with line boxes, edit sheet |
