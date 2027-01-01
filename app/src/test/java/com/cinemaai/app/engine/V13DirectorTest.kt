package com.cinemaai.app.engine
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
class V13DirectorTest {
    @Test fun density(){assertEquals(96,MomentRanker.sampleCount(42964));assertEquals(120,MomentRanker.sampleCount(600000));assertEquals(4,MomentRanker.sampleCount(500))}
    @Test fun clearMoments(){
        val samples=(0 until 86).map{i->val t=250L+i*500;val good=t in 4000L..7000L||t in 26000L..30000L;val blocked=t in 21000L..24000L
            MomentRanker.Sample(t,if(blocked)55f else 85f,if(good)90f else if(blocked)20f else 55f,if(good)90f else if(blocked)15f else 45f,if(good)75f else 0f,if(good)15f else if(blocked)40f else 2f,if(blocked)45f else 4f,if(blocked)60f else 4f)}
        val picked=MomentRanker.rank(samples,42964,3000,limit=2);assertEquals(2,picked.size);assertTrue(picked.any{it.peakMs in 4000L..7000L});assertTrue(picked.any{it.peakMs in 26000L..30000L});assertTrue(picked.none{it.startMs<24000&&it.endMs>21000})
    }
    @Test fun noCuts(){val points=(0 until 40).map{MomentRanker.Sample(it*250L+125,80f,70f,70f,0f,10f,0f,0f)};val wins=MomentRanker.rank(points,10000,2600,listOf(5000));assertTrue(wins.isNotEmpty());assertTrue(wins.none{it.startMs<5000&&it.endMs>5000});assertTrue(wins.zipWithNext().all{(a,b)->a.endMs<=b.startMs||b.endMs<=a.startMs})}
    @Test fun speed(){val low=SpeedRampMath.create(30,40f,3000);val high=SpeedRampMath.create(60,40f,3000);assertEquals(1f,low.first(),.001f);assertEquals(1f,low.last(),.001f);assertTrue(low.maxOrNull()!!>1.2f);assertTrue(low.minOrNull()!!>=.88f);assertTrue(high.minOrNull()!!<.7f);assertTrue(SpeedRampMath.create(30,3f,3000).isEmpty());assertTrue(abs(high.sumOf{3000.0/high.size/it}-3000.0/SpeedRampMath.effectiveSpeed(high))<.01)}
    @Test fun stabilization(){val w=64;val h=64;val rnd=java.util.Random(42);val pixels=IntArray(w*h){rnd.nextInt(256)}
        fun shifted(dx:Int,dy:Int)=TranslationStabilizer.GrayFrame(IntArray(w*h){n->val x=(n%w-dx).coerceIn(0,w-1);val y=(n/w-dy).coerceIn(0,h-1);pixels[y*w+x]},w,h)
        val shift=TranslationStabilizer.estimate(shifted(0,0),shifted(2,-1))!!;assertEquals(2f/64,shift.x,.001f);assertEquals(-1f/64,shift.y,.001f)
        assertNull(TranslationStabilizer.estimate(TranslationStabilizer.GrayFrame(IntArray(w*h){128},w,h),TranslationStabilizer.GrayFrame(IntArray(w*h){128},w,h)))
        val curve=TranslationStabilizer.smooth(List(9){shifted(if(it%2==0)0 else 2,0)});assertTrue(curve.isNotEmpty());assertTrue(curve.all{abs(it.x)<=.025f&&abs(it.y)<=.025f})
    }
}
