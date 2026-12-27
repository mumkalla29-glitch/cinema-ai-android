# THIRD-PARTY NOTICES — CINEMA AI Android

CINEMA AI Android runs 100% natively on Android (Kotlin, Jetpack Compose, Media3 Transformer, OpenGL ES2).
Zero Python runtimes and zero AGPL-3.0 source code are bundled or copied into this application.

## 1. Algorithmic Clean-Room Acknowledgements (Permissive Licenses)

### Breakthrough / PySceneDetect
- **Repository:** https://github.com/Breakthrough/PySceneDetect
- **Evaluated Commit:** `889a6e7e1128` (2026-12-23)
- **License:** BSD-3-Clause
- **Usage in CINEMA AI:** Clean-room native Kotlin algorithmic port in `ShotDetectionEngine.kt` implementing HSV weighted `ContentDetector`, rolling-window `AdaptiveDetector`, and single-frame `FlashFilter` concepts without Python or OpenCV dependencies.
- **Commercial Compatibility:** YES (BSD-3-Clause).
- **Notice:** Copyright (C) 2018 Brandon Castellano. Redistribution and use in source and binary forms, with or without modification, are permitted under the BSD 3-Clause License conditions.

### ZiadAbdelkarim / beat-synced-edit
- **Repository:** https://github.com/ZiadAbdelkarim/beat-synced-edit
- **Evaluated Commit:** `48c09c92ee69` (2026-08-08)
- **License:** MIT
- **Usage in CINEMA AI:** Clean-room native Kotlin algorithmic port in `MusicIntelligenceEngine.kt` incorporating cumsum non-overlapping best-energy segment extraction (`beat_map.py`) and energy-level-to-beat matching strategy (`plan_edit.py`).
- **Commercial Compatibility:** YES (MIT).
- **Notice:** MIT License — Copyright (c) ZiadAbdelkarim.

## 2. Evaluated & NOT Copied / NOT Bundled

### alanhuang67 / beatcut
- **Repository:** https://github.com/alanhuang67/beatcut
- **Evaluated Commit:** `036c4cb0d169` (2026-05-05)
- **License:** **AGPL-3.0**
- **Decision:** **NOT copied or linked.** Strong copyleft (AGPL-3.0) conflicts with CINEMA AI's private/proprietary distribution model. Only high-level published concepts (scene-fit scoring, multi-version outputs) were independently engineered from scratch in `SceneFitScorer.kt`.

### parkmays / videohighlighter
- **Repository:** https://github.com/parkmays/videohighlighter
- **Evaluated Commit:** `eaff178fd25f` (2026-11-14)
- **License:** **AGPL-3.0**
- **Decision:** **NOT copied or linked.** AGPL-3.0 incompatibility + requires desktop Ollama server runtime unsuitable for offline Android devices.

### soCzech / TransNetV2
- **Repository:** https://github.com/soCzech/TransNetV2
- **Evaluated Commit:** `85cef72af9a9` (2021-07-28)
- **Code License:** MIT
- **Model Weights License:** Not separately licensed under an explicit commercial weights grant; trained on RAI/BBC/ClipShots research datasets.
- **Decision:** **NOT bundled.** TensorFlow/PyTorch weights and mobile inference overhead (~120–250 MB runtime) are excessive for this lightweight ~25 MB offline Android APK without verified commercial weight licensing. Retained classical HSV+Adaptive `ShotDetectionEngine.kt` instead.

### Zulko / moviepy
- **Repository:** https://github.com/Zulko/moviepy
- **Evaluated Commit:** `211e4b15f6ce` (2026-08-26)
- **License:** MIT
- **Decision:** **NOT bundled.** Python CPU rendering is significantly slower and heavier than Android's hardware-accelerated `Media3 Transformer` + OpenGL ES2 `CinematicShaderEffect` already powering CINEMA AI.
