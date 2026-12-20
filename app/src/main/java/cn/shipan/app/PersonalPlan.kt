package cn.shipan.app

import kotlin.math.round

val activityNames=listOf("少动","轻度","活跃","高强度")
val sexNames=listOf("男","女")

// Health Canada DRI, EER equations for adults 19+, height in cm, weight in kg.
data class Body(val age:String="",val height:String="",val weight:String="",
                val sex:Int=-1,val activity:Int=-1) {
    fun maintenance():Double? {
        val years=age.toIntOrNull()?.takeIf {it in 19..100} ?: return null
        val cm=height.toDoubleOrNull()?.takeIf {it in 120.0..230.0} ?: return null
        val kg=weight.toDoubleOrNull()?.takeIf {it in 30.0..250.0} ?: return null
        if(sex !in sexNames.indices || activity !in activityNames.indices) return null
        val result=if(sex==0) when(activity) {
            0 -> 753.07+6.50*cm+14.10*kg
            1 -> 581.47+8.30*cm+14.94*kg
            2 -> 1004.82+6.52*cm+15.91*kg
            else -> -517.88+15.61*cm+19.11*kg
        } - 10.83*years else when(activity) {
            0 -> 584.90+5.72*cm+11.71*kg
            1 -> 575.77+6.60*cm+12.14*kg
            2 -> 710.25+6.54*cm+12.34*kg
            else -> 511.83+9.07*cm+12.56*kg
        } - 7.01*years
        return result.takeIf {it in 1400.0..5000.0}
    }

    fun suggest(mode:String,ratios:List<Int>):Plan? {
        val base=maintenance() ?: return null
        val kg=weight.toDouble()
        val bmi=kg / (height.toDouble()/100).let {it*it}
        if(mode=="减脂" && (bmi<18.5 || base*.90*.95<1400)) return null
        // Mode offsets and tolerances are editable product defaults.
        val kcal=base*when(mode) {"减脂"->.90; "增肌"->1.05; "维持"->1.0; else->return null}
        val protein=(kg*when(mode) {"增肌"->1.6; "减脂"->1.4; else->1.2})
            .coerceIn(kcal*.12/4,kcal*.25/4)
        val values=listOf(kcal,protein,(kcal*.72-4*protein)/4,kcal*.28/9)
        fun bound(sign:Int)=values.mapIndexed { i,v ->round(v*(1+sign*(if(i==0) .05 else .10))) }
        return Plan(mode,bound(-1),bound(1),ratios)
    }
}
