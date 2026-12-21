# Changelog

All notable changes to this project are documented here. Versions follow [Semantic Versioning](https://semver.org).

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
