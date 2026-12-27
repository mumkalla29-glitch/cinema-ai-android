package com.cinemaai.app.engine

import com.cinemaai.app.model.*

/**
 * Compatibility facade forwarding to CinemaDirectorPlanner v3.0
 */
object EditPlanner {
    fun buildAndValidatePlan(
        clips: List<ClipItem>,
        analyses: List<ClipAnalysis>,
        settings: ProjectSettings,
        geminiUsedCount: Int,
        privacyNoteAr: String,
        musicAnalysis: MusicAnalysis? = null,
        lutFilePath: String? = null
    ): Pair<EditPlan, String> = CinemaDirectorPlanner.buildAndValidatePlan(
        clips = clips,
        analyses = analyses,
        settings = settings,
        musicAnalysis = musicAnalysis,
        geminiUsedCount = geminiUsedCount,
        privacyNoteAr = privacyNoteAr,
        lutFilePath = lutFilePath
    )
}
