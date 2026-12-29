# THIRD-PARTY NOTICES — CINEMA AI STUDIO PRO V12

CINEMA AI Android runs 100% natively on Android (Kotlin, Jetpack Compose, **Media3 Transformer**, **Android Camera2**, **OpenGL ES 2.0**, **MediaCodec**).
Zero Python runtimes, zero GPL/AGPL source code, and zero bloated C++ desktop frameworks are bundled inside the ~25 MB offline APK.

---

## 1. Integrated Libraries, Shaders & Clean-Room Algorithmic Acknowledgements

### androidx / media (Media3) — **INTEGRATED**
- **Repository:** https://github.com/androidx/media
- **License:** Apache-2.0
- **Usage:** Hardware-accelerated video decoding/encoding (`media3-transformer:1.4.1`), OpenGL ES effect graph (`media3-effect`), playback (`media3-exoplayer`), and UI (`media3-ui`).

### wysaid / android-gpuimage-plus — **MIT SHADERS INTEGRATED**
- **Repository:** https://github.com/wysaid/android-gpuimage-plus
- **License:** MIT — Copyright (c) 2017-2026 Wang Yang
- **Usage:** Real GLSL algorithms integrated into `CinemaGlCameraRenderer.kt` & `CinematicShaderEffect.kt`:
  - Cubic spline shadow/highlight recovery (`cgeShadowHighlightAdjust.cpp`)
  - Atmospheric dehaze filter (`cgeHazeFilter.cpp`)
  - Luminance-adaptive edge-preserving bilateral denoise (`cgeBilateralBlurFilter.cpp`)
  - 3D LUT `0.015` intensity deadband bypass (`cgeLookupFilter.cpp`)

### android / camera-samples — **APACHE-2.0 PATTERNS INTEGRATED**
- **Repository:** https://github.com/android/camera-samples
- **License:** Apache-2.0 — Copyright 2026 The Android Open Source Project
- **Usage:** Hardware capability querying & recording reliability patterns inside `CinemaCamera2Controller.kt`:
  - Real `OIS` (`LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION`) & `EIS` (`CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES`) stabilization gating
  - API 33+ `10-bit HDR` dynamic range profile scanning (`DynamicRangeProfiles`)
  - Sensor orientation metadata (`SENSOR_ORIENTATION`) & safe `CameraCaptureSession` recording start

### opencv / opencv — **CLEAN-ROOM KOTLIN CV ENGINE**
- **Repository:** https://github.com/opencv/opencv
- **License:** Apache-2.0
- **Usage:** Native Kotlin clean-room implementation inside `CinemaVisionEngine.kt` (avoids +40–90 MB ABI bloat):
  - 3×3 Laplacian variance focus/sharpness metric
  - 3×3 Sobel gradient edge magnitude
  - Coarse 8×8 block-matching optical flow (separates smooth camera pans from handheld shake)
  - Percentile contrast & atmospheric dehaze estimator

### librosa / librosa — **CLEAN-ROOM KOTLIN DSP**
- **Repository:** https://github.com/librosa/librosa
- **License:** ISC — Copyright (c) 2013-2026, librosa development team
- **Usage:** Clean-room Kotlin adaptation inside `MusicBeatAnalyzer.kt`: log-compressed onset strength envelope, Gaussian log-tempo prior centered around 112 BPM, and local-mean adaptive peak picking.

### Breakthrough / PySceneDetect — **CLEAN-ROOM PORT**
- **Repository:** https://github.com/Breakthrough/PySceneDetect
- **License:** BSD-3-Clause — Copyright (C) 2018 Brandon Castellano
- **Usage:** Clean-room Kotlin port in `ShotDetectionEngine.kt` (HSV `ContentDetector`, rolling `AdaptiveDetector`, and two-pass `FlashFilter`).

### ZiadAbdelkarim / beat-synced-edit — **CLEAN-ROOM PORT**
- **Repository:** https://github.com/ZiadAbdelkarim/beat-synced-edit
- **License:** MIT
- **Usage:** Clean-room Kotlin port in `MusicIntelligenceEngine.kt` (`cumsum` best-energy segment finder & `INTRO/BUILD/DROP/VALLEY/OUTRO` slot mapping).

### AcademySoftwareFoundation / OpenTimelineIO — **SCHEMA INTEROP**
- **Repository:** https://github.com/AcademySoftwareFoundation/OpenTimelineIO
- **License:** Apache-2.0
- **Usage:** Native Kotlin JSON exporter (`OpenTimelineExporter.kt`) outputting `Timeline.1` / `Track.1` / `Clip.2` / `RationalTime.1` timelines interoperable with DaVinci Resolve, Premiere Pro & Blender VSE (~35 MB savings).

### AcademySoftwareFoundation / OpenColorIO — **CONCEPTUAL COLOR SCIENCE**
- **Repository:** https://github.com/AcademySoftwareFoundation/OpenColorIO
- **License:** BSD-3-Clause
- **Usage:** Independent GLSL filmic highlight shoulder roll-off, shadow toe curve, and 3D `.cube` trilinear sampling in `CinematicShaderEffect.kt` & `CinemaGlCameraRenderer.kt`.

---

## 2. Evaluated & Deliberately NOT Bundled (License / Size / Android Compatibility)

| Repository | License | Why NOT Bundled in ~25 MB Offline Android APK |
|---|---|---|
| **FFmpeg / FFmpeg** | LGPL-2.1+ / GPL-2.0+ (`libx264`) | Prebuilt `libx264` triggers GPL obligations + adds **30–70 MB** across ABIs + slower CPU encode than hardware `MediaCodec` + `Media3`. |
| **opencv / opencv (native SDK)** | Apache-2.0 | Full `.so` SDK adds **40–90 MB** across ABIs. Clean-room Kotlin `CinemaVisionEngine.kt` covers all current frame metrics in <12 KB. |
| **google-ai-edge / mediapipe** | Apache-2.0 | Bundling vision models adds **15–45 MB** + native libs. Deferred as optional opt-in future module. |
| **JorenSix / TarsosDSP** | **GPL-3.0** | **Strong copyleft** incompatible with proprietary/private APK distribution. **NOT copied**. Replaced by independent `MusicBeatAnalyzer.kt`. |
| **xiph / rnnoise** | BSD-3-Clause | Requires NDK C compilation + 48kHz-locked frame buffers; wind HPF + noise limiter run live in `AudioEnhancerProcessor.kt`. |
| **librosa / librosa (Python runtime)** | ISC | Python-only library requiring NumPy/SciPy/LLVM. Clean-room Kotlin DSP formulas implemented inside `MusicBeatAnalyzer.kt`. |
| **mltframework / mlt** | LGPL-2.1+ | Desktop C++ multimedia framework redundant with hardware-accelerated `Media3 Transformer`. |
| **alanhuang67 / beatcut** | **AGPL-3.0** | Strong copyleft incompatibility; NOT copied. |
| **parkmays / videohighlighter** | **AGPL-3.0** | Strong copyleft + requires desktop Ollama server; NOT copied. |
| **soCzech / TransNetV2** | MIT (code) / Unverified weights | Research-dataset weights lack explicit commercial grant + ~120–250 MB runtime overhead. |
| **Zulko / moviepy** | MIT | Python CPU rendering is vastly slower than Android GPU `Media3 Transformer` + OpenGL ES 2.0. |
