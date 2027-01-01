package com.cinemaai.app.engine

import kotlin.math.abs
import kotlin.math.roundToInt

object MomentRanker {
    data class Sample(val timeMs: Long, val exposure: Float, val detail: Float, val composition: Float,
        val faceProminence: Float, val motion: Float, val badExposure: Float, val shake: Float)
    data class Moment(val startMs: Long, val endMs: Long, val peakMs: Long, val score: Int, val motion: Float, val human: Float)
    fun sampleCount(durationMs: Long): Int = ((durationMs.coerceAtLeast(1L)+449L)/450L).toInt().coerceIn(4,120)
    private fun quality(s: Sample): Float {
        val usefulMotion = (s.motion*2.2f).coerceIn(0f,22f) - ((s.motion-35f).coerceAtLeast(0f)*0.35f)
        return (s.exposure*.22f + s.detail*.23f + s.composition*.15f + s.faceProminence*.28f +
            usefulMotion - s.badExposure*.24f - s.shake*.22f + 12f).coerceIn(0f,100f)
    }
    fun rank(samples: List<Sample>, durationMs: Long, targetMs: Long, boundaries: List<Long> = emptyList(), limit: Int = 6): List<Moment> {
        if(samples.isEmpty() || durationMs<=0) return emptyList()
        val ordered=samples.sortedBy{it.timeMs}
        val edges=(listOf(0L,durationMs)+boundaries.filter{it in 1 until durationMs}).distinct().sorted()
        val candidates=mutableListOf<Moment>()
        for(i in 0 until edges.lastIndex) {
            val lo=edges[i]; val hi=edges[i+1]; val len=minOf(targetMs.coerceAtLeast(1200L),hi-lo)
            if(len<minOf(900L,durationMs)) continue
            val local=ordered.filter{it.timeMs>=lo && it.timeMs<hi}
            for(center in local) {
                val start=(center.timeMs-len/2).coerceIn(lo,hi-len); val end=start+len
                val inside=local.filter{it.timeMs in start until end}
                if(inside.isEmpty()) continue
                val scores=inside.map(::quality); val peak=inside.maxByOrNull(::quality)?:center
                val score=(scores.average().toFloat()*.60f+scores.sorted()[scores.size/4]*.20f+quality(peak)*.20f).roundToInt().coerceIn(0,100)
                candidates.add(Moment(start,end,peak.timeMs,score,inside.map{it.motion}.average().toFloat(),inside.map{it.faceProminence}.average().toFloat()))
            }
        }
        val selected=mutableListOf<Moment>()
        for(c in candidates.sortedWith(compareByDescending<Moment>{it.score}.thenBy{it.startMs})) {
            if(selected.none{c.startMs<it.endMs && c.endMs>it.startMs}) {
                selected.add(c); if(selected.size>=limit) break
            }
        }
        return selected
    }
}
