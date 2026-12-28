# THIRD-PARTY NOTICES — CINEMA AI STUDIO PRO V11

CINEMA AI Android runs 100% natively on Android (Kotlin, Jetpack Compose, **Media3 Transformer**, **OpenGL ES 2.0**, **MediaCodec**).
Zero Python runtimes, zero GPL/AGPL source code, and zero bloated C++ desktop frameworks are bundled inside the ~25 MB offline APK.

---

## 1. Integrated Libraries & Clean-Room Algorithmic Acknowledgements

### androidx / media (Media3) — **INTEGRATED**
- **Repository:** https://github.com/androidx/media
- **License:** Apache-2.0
- **Usage:** Hardware-accelerated video decoding/encoding (`media3-transformer:1.4.1`), OpenGL ES effect graph (`media3-effect`), playback (`media3-exoplayer`), and UI (`media3-ui`).
- **Android Compatibility:** Native first-party Google Android library.
- **Commercial Compatibility:** YES (Apache-2.0).

### Breakthrough / PySceneDetect — **CLEAN-ROOM PORT**
- **Repository:** https://github.com/Breakthrough/PySceneDetect
- **License:** BSD-3-Clause
- **Usage:** Clean-room native Kotlin port in `ShotDetectionEngine.kt` (HSV `ContentDetector`, rolling `AdaptiveDetector`, and two-pass `FlashFilter`).
- **Notice:** Copyright (C) 2018 Brandon Castellano.

### ZiadAbdelkarim / beat-synced-edit — **CLEAN-ROOM PORT**
- **Repository:** https://github.com/ZiadAbdelkarim/beat-synced-edit
- **License:** MIT
- **Usage:** Clean-room native Kotlin port in `MusicIntelligenceEngine.kt` (`cumsum` non-overlapping best-energy segment finder and `INTRO/BUILD/DROP/VALLEY/OUTRO` slot mapping).

### AcademySoftwareFoundation / OpenTimelineIO — **SCHEMA INTEROP**
- **Repository:** https://github.com/AcademySoftwareFoundation/OpenTimelineIO
- **License:** Apache-2.0
- **Usage:** Clean-room native Kotlin JSON schema serializer in `OpenTimelineExporter.kt` exporting genuine `Timeline.1` / `Track.1` / `Clip.2` / `RationalTime.1` timelines interoperable with DaVinci Resolve, Premiere Pro, and Blender VSE without pulling C++/Python native bindings (~35 MB savings).

### AcademySoftwareFoundation / OpenColorIO — **CONCEPTUAL COLOR SCIENCE**
- **Repository:** https://github.com/AcademySoftwareFoundation/OpenColorIO
- **License:** BSD-3-Clause
- **Usage:** Independent GLSL implementation of filmic shoulder highlight roll-off, shadow toe lifting, and 3D `.cube` tetrahedral/trilinear sampling inside `CinematicShaderEffect.kt` (zero OCIO C++ library bloat).

---

## 2. Evaluated & Deliberately NOT Bundled (License / Size / Android Compatibility)

| Repository | License | Why NOT Bundled in ~25 MB Offline Android APK |
|---|---|---|
| **FFmpeg / FFmpeg** | LGPL-2.1+ / GPL-2.0+ (if `libx264` enabled) | Prebuilt `libx264` triggers GPL obligations + adds **30–70 MB** across ABIs + slower CPU encode than hardware `MediaCodec` + `Media3 Transformer`. |
| **opencv / opencv** | Apache-2.0 | Full Android SDK adds **40–90 MB** across ABIs. Native Android `Bitmap` + `FaceDetector` + `ShotDetectionEngine` cover all current frame metrics in <10 KB. |
| **google-ai-edge / mediapipe** | Apache-2.0 | Bundling vision models adds **15–45 MB** + extra native libs. Deferred as optional future plug-in pack only when users opt in. |
| **JorenSix / TarsosDSP** | GPL-3.0 | **GPL-3.0 copyleft** is incompatible with proprietary/private distribution. Our `MusicBeatAnalyzer.kt` performs native `MediaCodec` PCM RMS/onset/autocorrelation BPM detection cleanly in Kotlin. |
| **xiph / rnnoise** | BSD-3-Clause | Requires NDK C compilation + 48kHz-locked frame buffering; lightweight wind HPF (95Hz), soft noise gate & loudness limiter already run in real time inside `AudioEnhancerProcessor.kt`. |
| **librosa / librosa** | ISC | **Python-only** scientific library requiring NumPy/SciPy/LLVM — cannot run natively inside an offline Kotlin APK. |
| **mltframework / mlt** | LGPL-2.1+ | Desktop C++ multimedia framework designed for Shotcut/Kdenlive; heavy cross-compilation overhead and redundant with hardware-accelerated `Media3 Transformer`. |
| **alanhuang67 / beatcut** | **AGPL-3.0** | Strong copyleft incompatibility; NOT copied. Concepts independently written in `SceneFitScorer.kt`. |
| **parkmays / videohighlighter** | **AGPL-3.0** | Strong copyleft + requires desktop Ollama server; NOT copied. |
| **soCzech / TransNetV2** | MIT (code) / Unverified weights | Research-dataset weights lack explicit commercial grant + ~120–250 MB runtime overhead. |
| **Zulko / moviepy** | MIT | Python CPU rendering is vastly slower than Android GPU `Media3 Transformer` + OpenGL ES 2.0. |
