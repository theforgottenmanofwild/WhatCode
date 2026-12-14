package com.whatcode.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ApkAssetTest {
    @Test
    fun takesTheUniversalApkWhereverItIs() {
        val names = listOf("WhatCode.apk.sha256", "WhatCode.apk", "WhatCode-x86.apk")
        assertEquals(1, pickApk(names, "WhatCode.apk"))
    }

    @Test
    fun takesTheApkOfTheDevicesProcessorWhenThereIsOne() {
        val names = listOf("WhatCode-arm64-v8a.apk", "WhatCode-x86.apk", "WhatCode-x86_64.apk", "WhatCode.apk")
        assertEquals(0, pickApk(names, "WhatCode.apk", listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals(2, pickApk(names, "WhatCode.apk", listOf("x86_64", "x86")))
        assertEquals(1, pickApk(names, "WhatCode.apk", listOf("x86")))
    }

    @Test
    fun takesTheNextProcessorTypeOfTheDeviceWhenTheFirstHasNoApk() {
        val names = listOf("WhatCode-armeabi-v7a.apk", "WhatCode.apk")
        assertEquals(0, pickApk(names, "WhatCode.apk", listOf("arm64-v8a", "armeabi-v7a")))
    }

    @Test
    fun fallsBackToTheUniversalApkForAnOldReleaseOrAnUnknownProcessor() {
        assertEquals(0, pickApk(listOf("WhatCode.apk", "WhatCode.apk.sha256"), "WhatCode.apk", listOf("arm64-v8a")))
        val names = listOf("WhatCode-arm64-v8a.apk", "WhatCode.apk")
        assertEquals(1, pickApk(names, "WhatCode.apk", listOf("mips")))
    }

    @Test
    fun nightlyNamesWork() {
        val names = listOf("WhatCode-nightly-arm64-v8a.apk", "WhatCode-nightly.apk")
        assertEquals(0, pickApk(names, "WhatCode-nightly.apk", listOf("arm64-v8a")))
    }

    @Test
    fun takesTheOnlyApkOfAnotherName() {
        assertEquals(0, pickApk(listOf("app.apk", "app.apk.sha256"), "WhatCode.apk"))
    }

    @Test
    fun findsNothingWithoutAnApk() {
        assertEquals(-1, pickApk(listOf("notes.txt"), "WhatCode.apk"))
    }
}
