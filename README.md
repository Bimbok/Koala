<div align="center">

<img src="art/banner.png" width="100%" alt="Koala Banner" />

# Koala

### Ultra-Lightweight Material 3 PDF Viewer and Utility for Android

Koala is an ultra-fast, minimal PDF viewer and document utility engineered for modern Android devices. Built entirely with Jetpack Compose and Material 3, it adapts dynamically to your system wallpaper colors while maintaining an APK footprint under 1.8 MB.

<br/>

<p align="center">
  <img src="art/screenshots/app_home.png" width="220" alt="Home Screen" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_viewer.png" width="220" alt="PDF Viewer" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_merger.png" width="220" alt="PDF Merger" />
</p>
<p align="center">
  <img src="art/screenshots/app_imagetopdf.png" width="220" alt="Image to PDF" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_compressor.png" width="220" alt="Compress PDF" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_reorder.png" width="220" alt="Reorder and Rotate Pages" />
</p>
<p align="center">
  <img src="art/screenshots/app_pdftoimage.png" width="220" alt="PDF to Image" />
  &nbsp;&nbsp;
  <img src="art/screenshots/app_split.png" width="220" alt="Split PDF" />
</p>

---

### Key Features

**Instant Document Opening**  
Powered directly by the native Android platform rendering engine without heavy bundled binaries. Documents open within milliseconds.

**Material You and Dynamic Color**  
Full Material 3 theming that dynamically derives its color palette from your system wallpaper on Android 12 and above.

**Distraction-Free Immersive Mode**  
A single tap on any document hides all navigation controls, top bars, and system bars for an edge-to-edge reading canvas.

**Dual Viewing Modes**  
Toggle seamlessly between continuous vertical scrolling and single-page horizontal swipe layouts.

**Fluid Zoom and Pan**  
Multi-touch pinch-to-zoom up to 5x with double-tap zoom toggles and boundary-clamped panning.

**Fast Navigation**  
Jump directly to any page using the page indicator dialog and scrub through multi-hundred-page documents instantly.

---

### Built-in Utilities

**PDF Merger**  
Combine multiple PDF documents into a single consolidated file with custom page reordering.

**Image to PDF**  
Convert multiple gallery photos into a unified A4 PDF document with automatic EXIF orientation detection.

**Compress PDF**  
Reduce and optimize PDF file sizes using customizable compression presets.

**Reorder and Rotate Pages**  
Rearrange page sequences, rotate pages in 90-degree increments, or remove unwanted pages.

**Remove Password**  
Unlock and export a permanent, password-free copy of encrypted PDF documents.

**Protect with Password**  
Secure any PDF document with standard 128-bit encryption and password protection.

---

### Technical Highlights

| Characteristic | Specification |
| :--- | :--- |
| Application Size | Under 1.85 MB (Release APK) |
| UI Framework | Jetpack Compose and Material 3 |
| Minimum Android Version | Android 8.0 (API Level 26) |
| Target Android Version | Android 15 (API Level 35/36) |
| External Native Binaries | 0 KB |
| Code Optimization | Full R8 minification and resource shrinking |

---

### Building from Source

</div>

Prerequisites:
- Android SDK with Platforms 35 or 36
- JDK 17

```bash
# Clone the repository
git clone git@github.com:Bimbok/Koala.git
cd Koala

# Assemble debug APK
./gradlew assembleDebug

# Assemble optimized signed release APK
./gradlew assembleRelease
```

<div align="center">

---

### Author

Developed by [bimbok](https://bratikmkj.vercel.app)

Licensed under the Apache License, Version 2.0.

</div>
