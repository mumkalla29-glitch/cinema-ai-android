package com.cinemaai.app.engine
import kotlin.math.abs
import kotlin.math.sqrt
object TranslationStabilizer {
    data class GrayFrame(val pixels:IntArray,val width:Int,val height:Int)
    data class Offset(val x:Float,val y:Float)
    data class Correction(val position:Float,val x:Float,val y:Float)
    fun estimate(a:GrayFrame,b:GrayFrame):Offset? {
        val w=a.width;val h=a.height
        if(w!=b.width||h!=b.height||w<48||h<48)return null
        val matches=mutableListOf<Pair<Int,Int>>()
        val radius=4;val patch=6
        for(cy in listOf(h/4,h/2,h*3/4))for(cx in listOf(w/4,w/2,w*3/4)){
            if(cx-patch-radius<0||cy-patch-radius<0||cx+patch+radius>=w||cy+patch+radius>=h)continue
            var texture=0
            for(y in cy-patch until cy+patch step 2)for(x in cx-patch until cx+patch step 2)texture+=abs(a.pixels[y*w+x]-a.pixels[y*w+x+1])
            if(texture<160)continue
            var best=Int.MAX_VALUE;var second=Int.MAX_VALUE;var bx=0;var by=0
            for(dy in -radius..radius)for(dx in -radius..radius){
                var error=0
                for(y in cy-patch until cy+patch step 2)for(x in cx-patch until cx+patch step 2) error+=abs(a.pixels[y*w+x]-b.pixels[(y+dy)*w+x+dx])
                if(error<best){second=best;best=error;bx=dx;by=dy}else if(error<second)second=error
            }
            if(best<36*24&&second>best*1.15f+5f)matches.add(bx to by)
        }
        if(matches.size<4)return null
        val mx=matches.map{it.first}.sorted()[matches.size/2];val my=matches.map{it.second}.sorted()[matches.size/2]
        if(matches.count{abs(it.first-mx)<=1&&abs(it.second-my)<=1}<maxOf(4,matches.size*2/3))return null
        return Offset(mx.toFloat()/w,my.toFloat()/h)
    }
    fun smooth(frames:List<GrayFrame>, estimator:(GrayFrame,GrayFrame)->Offset? = ::estimate):List<Correction>{
        if(frames.size<5)return emptyList()
        val trajectory=mutableListOf(Offset(0f,0f));var valid=0
        for(i in 1 until frames.size){val m=estimator(frames[i-1],frames[i]);if(m!=null)valid++;val p=trajectory.last();trajectory.add(Offset(p.x+(m?.x?:0f),p.y+(m?.y?:0f)))}
        if(valid<(frames.size-1)*.65f)return emptyList()
        val result=trajectory.mapIndexed{i,p->val neighbors=trajectory.subList((i-2).coerceAtLeast(0),(i+3).coerceAtMost(trajectory.size));Correction(i.toFloat()/trajectory.lastIndex,(p.x-neighbors.map{it.x}.average().toFloat()).coerceIn(-.025f,.025f),(p.y-neighbors.map{it.y}.average().toFloat()).coerceIn(-.025f,.025f))}
        return if(result.maxOf{sqrt(it.x*it.x+it.y*it.y)}>=.006f)result else emptyList()
    }
}
