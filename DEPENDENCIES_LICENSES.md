# DEPENDENCIES & LICENSES MATRIX — CINEMA AI Android v8.0.0

## Evaluated External GitHub Repositories

| # | Repository | Commit SHA | Code License | Weights / Runtime License | Integration Method | Commercial OK | Security / Privacy Review | Test Status |
|---|---|---|---|---|---|---|---|---|
| 1 | [ZiadAbdelkarim/beat-synced-edit](https://github.com/ZiadAbdelkarim/beat-synced-edit) | `48c09c92ee69` | MIT | N/A (Python/ffmpeg CLI) | Clean-room Kotlin port (`MusicIntelligenceEngine.kt`) | YES | Zero network calls, 100% offline | PASSED (Test E) |
| 2 | [alanhuang67/beatcut](https://github.com/alanhuang67/beatcut) | `036c4cb0d169` | **AGPL-3.0** | N/A (Python/WebUI) | **REJECTED code copy** — independent clean-room Kotlin `SceneFitScorer.kt` | NO (AGPL) | Zero code read/copied | Concept only |
| 3 | [Breakthrough/PySceneDetect](https://github.com/Breakthrough/PySceneDetect) | `889a6e7e1128` | BSD-3-Clause | N/A (Python/OpenCV) | Clean-room Kotlin port (`ShotDetectionEngine.kt`) | YES | Zero network calls, 100% offline | PASSED (Test F) |
| 4 | [soCzech/TransNetV2](https://github.com/soCzech/TransNetV2) | `85cef72af9a9` | MIT | Unverified research weights (RAI/BBC/ClipShots) | **NOT bundled** (weight license + mobile TF/PyTorch size) | UNVERIFIED | Avoided unbundled ML runtime | Not integrated |
| 5 | [Zulko/moviepy](https://github.com/Zulko/moviepy) | `211e4b15f6ce` | MIT | N/A (Python/FFmpeg) | **NOT bundled** — Android Media3 Transformer GPU is faster | YES | Zero Python runtime bloat | Benchmarked architecturally |
| 6 | [parkmays/videohighlighter](https://github.com/parkmays/videohighlighter) | `eaff178fd25f` | **AGPL-3.0** | Requires Ollama desktop server | **REJECTED code copy** (AGPL + non-mobile) | NO (AGPL) | Zero code copied | Not integrated |

## Native Android Runtime Dependencies (`app/build.gradle.kts`)
- OpenCV Android (org.opencv:opencv:4.11.0) — **Apache-2.0**; phase-correlation stabilization with a local fallback. Upstream license bundled in app assets. Android device test pending.
- AndroidX Media3 (`media3-transformer`, `media3-effect`, `media3-exoplayer`, `media3-ui`, `media3-common`) `1.4.1` — **Apache-2.0**
- AndroidX Compose / Material3 / Activity / Lifecycle / Core — **Apache-2.0**
- AndroidX Security Crypto (`EncryptedSharedPreferences`) `1.1.0-alpha06` — **Apache-2.0**
- Kotlin Coroutines Android `1.8.1` — **Apache-2.0**
- OkHttp `4.12.0` — **Apache-2.0**
- Coil Compose `2.7.0` — **Apache-2.0**
- Bundled 3D LUTs (`app/src/main/assets/luts/*.cube`, 32 files) — Generated internally by CINEMA AI (`LUT_3D_SIZE 17`).
- Bundled Audio (`app/src/main/res/raw/*.m4a`, 8 music tracks + 3 SFX cues) — Synthesized offline royalty-free tracks for CINEMA AI.
