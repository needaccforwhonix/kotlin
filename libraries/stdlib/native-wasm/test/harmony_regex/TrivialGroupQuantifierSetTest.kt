/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package test.text.harmony_regex

import kotlin.test.ExperimentalKotlinTestApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class TrivialGroupQuantifierSetTest {
    private fun assertGroupValues(regex: Regex, input: String, vararg groups: Pair<Int, String>) {
        val match = regex.matchEntire(input)
        assertNotNull(match, "Failed to match $input")
        for ([idx, value] in groups) {
            @OptIn(ExperimentalKotlinTestApi::class)
            assertEquals(value, match.groupValues[idx]) {
                "Given the input \"$input\", group $idx's value should be \"$value\""
            }
        }
    }

    @Test
    fun kt92049() {
        val regex = Regex("(a)?a")
        assertGroupValues(regex, "a", 1 to "")
    }

    @Test
    fun testRollback() {
        assertGroupValues(Regex("([abc])*bc"), "abc", 1 to "a")
        assertGroupValues(Regex("(([ab])*)+(bbb)"), "aabbb", 2 to "a", 3 to "bbb")
        assertGroupValues(Regex("(([ab]){2})+(bbb)"), "aabbb", 2 to "a", 3 to "bbb")
    }

    @Test
    fun testCapture() {
        val regex = Regex("([abc])*d")
        assertGroupValues(regex, "cbaabcbd", 1 to "b")
    }

    @Test
    fun testBoundedGroups() {
        val regex = Regex("([abc]){2,}(aa)")
        assertGroupValues(regex, "baaa", 1 to "a", 2 to "aa")
    }
}
