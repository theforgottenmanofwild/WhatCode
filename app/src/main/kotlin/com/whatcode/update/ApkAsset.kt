package com.whatcode.update

/**
 * Which file of a release the app updates from, as an index into [names], or -1 when there is no APK. [universal] is
 * the APK for every processor type; a release also carries one for each type, named like the universal one with the
 * type before .apk (WhatCode-arm64-v8a.apk). [abis] are this device's processor types, best first: the first one with
 * its own APK wins. Without any, the universal APK is taken, and without that, the last APK.
 */
fun pickApk(names: List<String>, universal: String, abis: List<String> = emptyList()): Int {
    val base = universal.removeSuffix(".apk")
    for (abi in abis) {
        val own = names.indexOf("$base-$abi.apk")
        if (own >= 0) return own
    }
    val exact = names.indexOf(universal)
    return if (exact >= 0) exact else names.indexOfLast { it.endsWith(".apk") }
}
