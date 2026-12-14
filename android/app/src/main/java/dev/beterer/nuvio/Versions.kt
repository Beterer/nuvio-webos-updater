package dev.beterer.nuvio

fun validTag(tag:String)=Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}").matches(tag)
fun validDigest(value:String)=Regex("sha256:[0-9a-f]{64}").matches(value)
fun newer(candidate:String,current:String):Boolean {
    require(validTag(candidate) && validTag(current))
    val a=candidate.split(".").map(String::toInt)
    val b=current.split(".").map(String::toInt)
    for (i in a.indices) if(a[i]!=b[i])return a[i]>b[i]
    return false
}

fun retryNeeded(latest:String, installed:String, enabled:Boolean, auto:Boolean, hold:Boolean):Boolean =
    enabled && auto && !hold && validTag(latest) && validTag(installed) && newer(latest,installed)
