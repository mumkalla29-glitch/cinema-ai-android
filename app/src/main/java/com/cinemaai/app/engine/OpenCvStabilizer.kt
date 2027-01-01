package com.cinemaai.app.engine

import org.opencv.android.OpenCVLoader
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs

/** OpenCV phase correlation refines reliable translation; fall back safely on unsupported devices. */
object OpenCvStabilizer {
    private val available by lazy { runCatching { OpenCVLoader.initLocal() }.getOrDefault(false) }
    fun smooth(frames: List<TranslationStabilizer.GrayFrame>): List<TranslationStabilizer.Correction> {
        if (!available) return TranslationStabilizer.smooth(frames)
        return TranslationStabilizer.smooth(frames, ::estimate)
    }
    private fun estimate(a: TranslationStabilizer.GrayFrame,b: TranslationStabilizer.GrayFrame): TranslationStabilizer.Offset? {
        val block = TranslationStabilizer.estimate(a,b) ?: return null
        val prev=Mat(a.height,a.width,CvType.CV_32FC1); val curr=Mat(b.height,b.width,CvType.CV_32FC1)
        val hann=Mat()
        return try {
            prev.put(0,0,a.pixels.map{it.toFloat()}.toFloatArray())
            curr.put(0,0,b.pixels.map{it.toFloat()}.toFloatArray())
            Imgproc.createHanningWindow(hann,Size(a.width.toDouble(),a.height.toDouble()),CvType.CV_32F)
            val response=DoubleArray(1)
            val delta=Imgproc.phaseCorrelate(prev,curr,hann,response)
            val x=delta.x.toFloat()/a.width; val y=delta.y.toFloat()/a.height
            if (response[0]>=.25 && x.isFinite() && y.isFinite() && abs(x-block.x)<.035f && abs(y-block.y)<.035f)
                TranslationStabilizer.Offset(x,y) else block
        } catch (_: Exception) { block }
        finally { prev.release();curr.release();hann.release() }
    }
}
