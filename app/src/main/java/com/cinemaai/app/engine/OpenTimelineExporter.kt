package com.cinemaai.app.engine

import com.cinemaai.app.model.BuiltinMusicTrack
import com.cinemaai.app.model.EditPlan
import com.cinemaai.app.model.TransitionKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * V11.0 Clean-Room Native Kotlin OpenTimelineIO (OTIO Timeline.1) JSON Exporter.
 * Schema reference: AcademySoftwareFoundation/OpenTimelineIO (Apache-2.0).
 * Exports real multi-track timelines (V1 Video, A1 Unified Music, A2 SFX) using
 * exact RationalTime values so projects are interoperable with DaVinci Resolve,
 * Premiere Pro, Blender VSE, and standard studio pipelines — with ZERO C++/Python bloat!
 */
object OpenTimelineExporter {

    private fun rationalTime(frames: Double, rate: Int): JSONObject = JSONObject().apply {
        put("OTIO_SCHEMA", "RationalTime.1")
        put("rate", rate.toDouble())
        put("value", frames)
    }

    private fun timeRange(startMs: Long, durationMs: Long, rate: Int): JSONObject = JSONObject().apply {
        put("OTIO_SCHEMA", "TimeRange.1")
        put("start_time", rationalTime((startMs / 1000.0) * rate, rate))
        put("duration", rationalTime((durationMs / 1000.0) * rate, rate))
    }

    fun exportOtioJson(plan: EditPlan): String {
        val fps = plan.targetFps.coerceIn(24, 60)

        // Track V1: Video clips with exact source trims, speed effects & transitions
        val v1Children = JSONArray()
        plan.clips.forEachIndexed { idx, shot ->
            if (idx > 0 && shot.transitionKind != TransitionKind.HARD_CUT && shot.transitionDurationMs > 0L) {
                v1Children.put(JSONObject().apply {
                    put("OTIO_SCHEMA", "Transition.1")
                    put("name", shot.transitionKind.id)
                    put("transition_type", shot.transitionKind.labelAr)
                    val halfFrames = ((shot.transitionDurationMs / 2000.0) * fps).coerceAtLeast(1.0)
                    put("in_offset", rationalTime(halfFrames, fps))
                    put("out_offset", rationalTime(halfFrames, fps))
                })
            }
            val effects = JSONArray().apply {
                put(JSONObject().apply {
                    put("OTIO_SCHEMA", "LinearTimeWarp.1")
                    put("name", "speed_warp")
                    put("effect_name", "LinearTimeWarp")
                    put("time_scalar", shot.speed.toDouble())
                })
                put(JSONObject().apply {
                    put("OTIO_SCHEMA", "Effect.1")
                    put("name", "color_grade")
                    put("effect_name", shot.styleId)
                    put("metadata", JSONObject().apply {
                        put("lutRef", plan.lutRefUsed ?: JSONObject.NULL)
                        put("exposureOffset", shot.exposureOffset.toDouble())
                        put("whiteBalanceTemp", shot.whiteBalanceTemp.toDouble())
                        put("saturationTrim", shot.saturationTrim.toDouble())
                        put("contrastTrim", shot.contrastTrim.toDouble())
                        put("highlightRollOff", plan.shaderFx.highlightRollOff.toDouble())
                        put("originalAudioMuted", shot.originalAudioMuted)
                    })
                })
            }
            v1Children.put(JSONObject().apply {
                put("OTIO_SCHEMA", "Clip.2")
                put("name", shot.shotLabelAr)
                put("media_references", JSONObject().apply {
                    put("DEFAULT_MEDIA", JSONObject().apply {
                        put("OTIO_SCHEMA", "ExternalReference.1")
                        put("target_url", "clip://${shot.clipId}")
                        put("available_range", timeRange(0L, shot.sourceDurationMs, fps))
                    })
                })
                put("active_media_reference_key", "DEFAULT_MEDIA")
                put("source_range", timeRange(shot.trimStartMs, (shot.trimEndMs - shot.trimStartMs).coerceAtLeast(450L), fps))
                put("effects", effects)
                put("metadata", JSONObject().apply {
                    put("cinemaAi", JSONObject().apply {
                        put("shotIndex", shot.shotIndex)
                        put("userOrder", shot.userOrder)
                        put("subShotIndex", shot.subShotIndex)
                        put("storyRole", shot.storyRole.id)
                        put("score", shot.scoreOutOf100)
                        put("beatSynced", shot.beatSynced)
                        put("zoomStart", shot.zoomStart.toDouble())
                        put("zoomEnd", shot.zoomEnd.toDouble())
                        put("editingRule", shot.editingRule)
                        put("originalAudioReason", shot.originalAudioReasonAr)
                    })
                })
            })
        }

        val tracks = JSONArray().apply {
            // V1 Video Track
            put(JSONObject().apply {
                put("OTIO_SCHEMA", "Track.1")
                put("name", "V1_MainVideo")
                put("kind", "Video")
                put("children", v1Children)
            })

            // A1 Unified Continuous Music Track
            if (plan.musicTrack != BuiltinMusicTrack.NONE && plan.musicVolume > 0.02f) {
                val a1Children = JSONArray().put(JSONObject().apply {
                    put("OTIO_SCHEMA", "Clip.2")
                    put("name", plan.musicTitle ?: plan.musicTrack.labelAr)
                    put("source_range", timeRange(0L, plan.totalDurationMs, fps))
                    put("metadata", JSONObject().apply {
                        put("bpm", plan.musicBpm)
                        put("volume", plan.musicVolume.toDouble())
                        put("continuous", true)
                        put("license", plan.musicLicenseAr)
                    })
                })
                put(JSONObject().apply {
                    put("OTIO_SCHEMA", "Track.1")
                    put("name", "A1_UnifiedMusic")
                    put("kind", "Audio")
                    put("children", a1Children)
                })
            }

            // A2 SFX Track
            if (plan.sfxCues.isNotEmpty() && plan.sfxVolume >= 0.08f) {
                val a2Children = JSONArray()
                var cursor = 0L
                plan.sfxCues.sortedBy { it.timestampMs }.forEach { cue ->
                    if (cue.timestampMs > cursor) {
                        a2Children.put(JSONObject().apply {
                            put("OTIO_SCHEMA", "Gap.1")
                            put("source_range", timeRange(0L, cue.timestampMs - cursor, fps))
                        })
                    }
                    a2Children.put(JSONObject().apply {
                        put("OTIO_SCHEMA", "Clip.2")
                        put("name", cue.labelAr)
                        put("source_range", timeRange(0L, 600L, fps))
                        put("metadata", JSONObject().apply {
                            put("type", cue.sfxType)
                            put("volume", cue.volume.toDouble())
                        })
                    })
                    cursor = cue.timestampMs + 600L
                }
                put(JSONObject().apply {
                    put("OTIO_SCHEMA", "Track.1")
                    put("name", "A2_SFX")
                    put("kind", "Audio")
                    put("children", a2Children)
                })
            }
        }

        val root = JSONObject().apply {
            put("OTIO_SCHEMA", "Timeline.1")
            put("name", "CINEMA AI PRO V11 — ${plan.appliedDnaLabelAr}")
            put("global_start_time", rationalTime(0.0, fps))
            put("tracks", JSONObject().apply {
                put("OTIO_SCHEMA", "Stack.1")
                put("name", "tracks")
                put("children", tracks)
            })
            put("metadata", JSONObject().apply {
                put("cinemaAiVersion", "11.0.0")
                put("edlHash", plan.edlHash)
                put("productionMode", plan.productionMode.id)
                put("resolution", "${plan.targetWidth}x${plan.targetHeight}")
                put("fps", fps)
                put("lutRefUsed", plan.lutRefUsed ?: JSONObject.NULL)
                put("originalAudioMutedAll", plan.clips.all { it.originalAudioMuted })
            })
        }
        return root.toString(2)
    }
}
