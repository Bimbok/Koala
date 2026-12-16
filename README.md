<div align="center">

<img src="art/banner.png" width="100%" alt="Koala Banner" />

# Koala

### Ultra-Lightweight Material 3 PDF Viewer and Utility for Android

Koala is an ultra-fast, minimal PDF viewer and document utility engineered for modern Android devices. Built entirely with Jetpack Compose and Material 3, it adapts dynamically to your system wallpaper colors while maintaining an APK footprint under 1.85 MiB.

<br/>

<p align="center">
  <img src="art/screenshots/app_home.png" width="220" alt="Home Screen" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_viewer.png" width="220" alt="PDF Viewer" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_merger.png" width="220" alt="PDF Merger" />
</p>
<p align="center">
  <img src="art/screenshots/app_split.png" width="220" alt="Split PDF" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_imagetopdf.png" width="220" alt="Image to PDF" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_addimages.png" width="220" alt="Add Images to PDF" />
</p>
<p align="center">
  <img src="art/screenshots/app_pdftoimage.png" width="220" alt="PDF to Image" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_compressor.png" width="220" alt="Compress PDF" />
</p>
<p align="center">
  <img src="art/screenshots/app_reorder.png" width="220" alt="Reorder and Rotate Pages" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_removepages.png" width="220" alt="Remove Pages" />
</p>

---

### Key Features

**Instant Document Opening**  
Powered directly by the native Android platform rendering engine without heavy bundled binaries. Documents open within milliseconds.

**Material You & Dynamic Monochrome Icon**  
Full Material 3 theming that dynamically derives both the app palette and its monochrome adaptive launcher icon from your system wallpaper on Android 12 and above.

**Direct Text Selection & Link Awareness**  
Long-press to select text with draggable selection handles, copy snippets or full pages, and tap external links or internal page jumps directly inside documents on Android 15+.

**Distraction-Free Immersive Mode**  
A single tap on any document cleanly toggles all navigation controls, top bars, and system bars for an edge-to-edge reading canvas.

**Dual Viewing Modes**  
Toggle seamlessly between continuous vertical scrolling and single-page horizontal swipe layouts.

**Fluid Zoom and Pan**  
Multi-touch pinch-to-zoom up to 5x with double-tap zoom toggles and boundary-clamped panning.

**Fast Navigation**  
Jump directly to any page using the page indicator dialog and scrub through multi-hundred-page documents instantly.

---

### Built-in Utilities

**Merge PDFs**  
Combine multiple PDF documents into a single consolidated file with custom document ordering.

**Split PDF**  
Extract custom page ranges or split documents into separate PDF files with live page thumbnail previews.

**Image to PDF**  
Convert multiple gallery photos into a clean PDF document with automatic EXIF orientation detection.

**Add Images to PDF**  
Insert photos into an existing PDF document at the beginning, end, or after any specific page.

**PDF to Image**  
Export individual or ranged PDF pages as crisp PNG or JPEG images.

**Compress PDF**  
Reduce and optimize PDF file sizes using customizable compression presets.

**Reorder & Rotate Pages**  
Inspect live page thumbnail previews, rearrange page sequences, rotate pages in 90-degree increments, or remove unwanted pages.

**Remove Pages**  
Tap visual page thumbnails or enter page ranges to cleanly remove unwanted pages from any PDF.

**Remove Password**  
Unlock and export a permanent, password-free copy of encrypted PDF documents.

**Protect with Password**  
Protect PDF documents with legacy 128-bit RC4 password encryption. This compatibility-focused option is not a substitute for modern AES encryption.

---

### Technical Highlights

| Characteristic | Specification |
| :--- | :--- |
| Application Size | Under 1.88 MiB (Release APK) |
| UI Framework | Jetpack Compose and Material 3 |
| Minimum Android Version | Android 8.0 (API Level 26) |
| Target Android Version | Android 16 (API Level 36) |
| External Native Binaries | 0 KB |
| Code Optimization | Full R8 minification and resource shrinking |

---

### Building from Source

</div>

Prerequisites:
- Android SDK with Platform 36
- JDK 17

```bash
# Clone the repository
git clone git@github.com:Bimbok/Koala.git
cd Koala

# Assemble debug APK
./gradlew assembleDebug

# Assemble an optimized release APK (debug-signed unless production signing is configured)
./gradlew assembleRelease
```

### Production signing

Configure all four values through environment variables:

```bash
export KOALA_RELEASE_STORE_FILE=/absolute/path/to/release-keystore.jks
export KOALA_RELEASE_STORE_PASSWORD='your-store-password'
export KOALA_RELEASE_KEY_ALIAS='your-key-alias'
export KOALA_RELEASE_KEY_PASSWORD='your-key-password'
./gradlew assembleRelease
```

Alternatively, set `koala.release.storeFile`, `koala.release.storePassword`,
`koala.release.keyAlias`, and `koala.release.keyPassword` in the ignored
`local.properties` file. Keep the keystore and all credentials private. Without
these values, release builds remain debug-signed for development only.

<div align="center">

---

### Author

Developed by [bimbok](https://bratikmkj.vercel.app)

Licensed under the Apache License, Version 2.0.

</div>
