package com.tanglaile.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 版本比较：只比数字段，v 前缀和 -demo 之类的后缀不参与
class UpdateTest {

    @Test
    fun newerComparesNumberSegments() {
        assertTrue(Update.isNewer("0.1.1", "0.1.0"))
        assertTrue(Update.isNewer("v1.0.0", "0.9.9"))
        assertTrue(Update.isNewer("0.2", "0.1.9"))
        assertFalse(Update.isNewer("0.1.0", "0.1.0"))
        assertFalse(Update.isNewer("0.1.0-demo", "0.1.0"))
        assertFalse(Update.isNewer("0.0.9", "0.1.0"))
    }
}
