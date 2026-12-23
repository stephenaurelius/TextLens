# Changelog

All notable changes to this project are documented here. Versions follow [Semantic Versioning](https://semver.org).

## [1.0.3] - 2026-12-23
### Changed
- New light, minimal design: soft neutral background, charcoal primary buttons and a single blue accent.
- New app icon: a picture with a pencil.
- Clean line icons, a floating toolbar (Gallery, Camera, show/hide boxes, Revert) and a Save button in the top bar.
- Redesigned start screen and edit sheet; the edit sheet shows the kept style (font, weight, size) as small labels.
- Hint shown on the image ("Tap a highlighted line to edit it", or when no text is found).
- The app always uses the light theme, independent of wallpaper colors.
## [1.0.2] - 2026-12-21
### Fixed
- Small printed text (receipts, labels) got a different font and size on every line. Nearby lines of the same height are now measured together and share one font, size, weight and width.
- Upright text could be detected as italic.
- Text printed beside a line (for example vertical text at the edge of a receipt) affected the measured size and weight, and could cut off the last character.
- Text height on small print is fitted by overlap with the photo, so redrawn letters keep the original height.
- Background color was estimated too dark next to dense text, leaving a grey patch after erasing.

### Added
- Bundled typewriter font (Courier Prime, SIL Open Font License) for receipts and similar print.
## [1.0.1] - 2026-12-21
### Fixed
- Edited text no longer changes size, weight or style: the edit sheet now only changes the words, and everything else is kept from the photo.
- Text size was measured too large when noise or a neighbouring line was close to the edited line.
- Regular text (especially serif and monospace) was detected as bold.
- Word spacing in the photo is now measured and kept, so the font is matched correctly and redrawn words sit where the original words were.

### Removed
- Manual font, weight, size, width, italic, alignment and color controls.
- Custom font import.

## [1.0.0] - 2026-12-21
### Added
- Pick an image from the gallery or take a photo with the camera.
- On-device text detection (ML Kit, Latin script) with tappable line boxes and pinch-to-zoom.
- Automatic style matching per line: font family, weight, italic, size, width, color, baseline and rotation.
- Removal of the original text with background reconstruction.
- Line editor with live preview: text, font, weight, size, width, italic, alignment and color.
- Import of custom `.ttf` / `.otf` / `.ttc` fonts.
- Save the edited image to `Pictures/TextLens`.
