package com.cinemaai.app.engine
object SpeedRampMath {
    fun create(sourceFps:Int,motion:Float,durationMs:Long):List<Float>{
        if(sourceFps<24 || durationMs<2200L || motion !in 18f..85f) return emptyList()
        val slow=when{sourceFps>=60->.55f;sourceFps>=50->.68f;sourceFps>=30->.88f;else->1f}
        val knots=listOf(1f,1f,1.28f,1.14f,slow,slow,1f,1f)
        return List(24){i->val x=i.toFloat()/23*(knots.size-1);val j=x.toInt().coerceAtMost(knots.lastIndex-1);val t=x-j;val e=t*t*(3-2*t);knots[j]+(knots[j+1]-knots[j])*e}
    }
    fun outputFraction(sourceFraction:Float,speeds:List<Float>):Float {
        val f=sourceFraction.coerceIn(0f,1f);if(speeds.isEmpty())return f
        val x=f*speeds.size;val n=x.toInt().coerceAtMost(speeds.size)
        return ((speeds.take(n).sumOf{1.0/it}+(if(n<speeds.size)(x-n)/speeds[n].toDouble() else 0.0))/speeds.sumOf{1.0/it}).toFloat()
    }
    fun effectiveSpeed(speeds:List<Float>):Float=if(speeds.isEmpty())1f else (1.0/speeds.map{1.0/it.coerceAtLeast(.45f)}.average()).toFloat()
}
