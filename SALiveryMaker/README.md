# SA Livery Maker V3

Android landscape livery texture editor. Package: `com.reyxsa.saliverymaker`.

## V3 updates
- Version 3.0.0 / versionCode 3.
- New no-text automotive app icon from the user-selected artwork, plus matching launch splash background.
- Save and load editable `.salivery.json` projects using Android document picker. Imported image layers are embedded as PNG Base64 data in the project file.
- Undo / Redo history for layer changes (up to 30 snapshots).
- Existing V2 features retained: 1024x512 transparent PNG export, text/stripe/image layers, layer selection, size/rotation controls, vehicle concept preview, and image import.

## Build
Run `gradle :app:assembleDebug` from this directory. GitHub Actions workflow is in the repository root `.github/workflows/build.yml`.

## Limitations
The vehicle preview is a conceptual vector preview, not a real GTA SA DFF/UV renderer. Export is a generic 1024x512 PNG texture; TXD/DFF import/export is not included.
