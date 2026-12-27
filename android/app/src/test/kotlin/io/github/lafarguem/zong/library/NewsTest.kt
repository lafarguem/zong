package io.github.lafarguem.zong.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsTest {
    @Test fun `a version is newer by its numbers, not its letters`() {
        assertTrue(News.newer("0.31.0", "0.30.9") && News.newer("0.100.0", "0.31.0") && News.newer("1.0.0", "0.99.9"))
        assertFalse(News.newer("0.31.0", "0.31.0") || News.newer("0.30.9", "0.31.0") || News.newer("next", "0.31.0"))
    }

    @Test fun `a release without the phone's app isn't one for it`() {
        fun release(vararg files: String) = """{"tag_name": "v0.31.0", "assets": [${files.joinToString { """{"name": "$it"}""" }}]}"""
        assertEquals("0.31.0", News.released(release("Zong_0.31.0_aarch64.dmg", "Zong_0.31.0.apk")))
        assertNull(News.released(release("Zong_0.31.0_aarch64.dmg")))
    }
}
