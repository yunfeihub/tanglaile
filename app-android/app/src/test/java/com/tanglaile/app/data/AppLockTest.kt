package com.tanglaile.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

// 输错等待的红线：前 5 次不罚，之后翻倍、封顶 4 分钟；进不了这一步就算错
class AppLockTest {

    @Test
    fun firstFiveTriesWaitNothing() {
        for (n in 0 until AppLock.FREE_TRIES) {
            assertEquals("第 $n 次不罚", 0L, AppLock.lockoutMillis(n))
        }
    }

    @Test
    fun lockoutDoublesAndCaps() {
        assertEquals(30_000L, AppLock.lockoutMillis(5))
        assertEquals(60_000L, AppLock.lockoutMillis(6))
        assertEquals(120_000L, AppLock.lockoutMillis(7))
        assertEquals(240_000L, AppLock.lockoutMillis(8))
        assertEquals(240_000L, AppLock.lockoutMillis(9))
        assertEquals(240_000L, AppLock.lockoutMillis(50))
    }
}
