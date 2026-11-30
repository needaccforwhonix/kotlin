/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package test.text.harmony_regex

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TrivialGroupQuantifierSetTest {
    @Test
    fun kt92049() {
        val regex = Regex("(a)?a")
        val match = regex.matchEntire("a")
        assertNotNull(match)
        assertNull(match.groups[1])
    }

    @Test
    fun testRollback() {
        val regex = Regex("([abc])*bc")
        val input = "abc"
        val m = regex.matchEntire(input)
        assertNotNull(m)
        assertEquals("a", m.groupValues[1])
    }

    @Test
    fun testCapture() {
        val regex = Regex("([abc])*d")
        val m = regex.matchEntire("cbaabcbd")
        assertNotNull(m)
        assertEquals("b", m.groupValues[1])
    }

    @Test
    fun testBoundedGroups() {
        val regex = Regex("([abc]){2,}(aa)")
        val m = regex.matchEntire("baaa")
        assertNotNull(m)
        assertEquals("a", m.groupValues[1])
        assertEquals("aa", m.groupValues[2])
    }
}
