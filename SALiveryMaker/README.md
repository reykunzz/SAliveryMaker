# SA Livery Maker

Android landscape starter project for designing GTA San Andreas vehicle livery concepts.

**Developer label:** Rey xsa  
**Package:** `com.reyxsa.saliverymaker`  
**Version:** 1.0.0

## Current features
- Landscape dark gaming UI with emerald accents.
- Vehicle concept preview with drag-to-rotate angle and angle slider.
- Add text layer, racing stripe layer, and image-reference layer.
- Select layers and adjust layer scale.
- Change vehicle body color and selected decal color.
- Export a 2048x1024 PNG concept image to `Pictures/SALiveryMaker`.
- GitHub Actions workflow builds a debug APK.

## Important current limitations
This is the first functional UI/editor foundation, not yet a production GTA vehicle texture pipeline:
- The vehicle preview is a stylized concept drawing, not a loaded DFF 3D model.
- Imported images currently create a placeholder layer; image compositing is not implemented yet.
- PNG export is a concept preview, not a UV-mapped texture.
- DFF parsing, UV extraction, TXD import/export, and direct GTA SA installation are not implemented yet.

These are planned engineering stages. The project deliberately does not claim that a PNG preview is already a valid GTA SA TXD.

## Build with GitHub Actions
1. Create an empty GitHub repository named `SALiveryMaker`.
2. Upload/push the contents of this folder to its `main` branch.
3. Open **Actions**.
4. Run **Build SA Livery Maker APK** or push a commit.
5. Download artifact `SA-Livery-Maker-debug`.

The workflow uses JDK 17 and Gradle 8.9. No local Termux Gradle build is required.

## Termux push
After extracting this ZIP:
```bash
cd ~/SALiveryMaker
git init
git add .
git commit -m "Initial SA Livery Maker project"
git branch -M main
git remote add origin https://github.com/USERNAME/SALiveryMaker.git
git push -u origin main
```
Replace `USERNAME` with your GitHub username.

## Next development milestones
1. Real text rendering and draggable decal positioning on a 2D UV canvas.
2. PNG import and image compositing.
3. Save/load project files.
4. Real DFF model loading and UV mapping.
5. TXD texture import/export.
