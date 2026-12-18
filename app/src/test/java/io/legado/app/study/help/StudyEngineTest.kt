package io.legado.app.study.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyEngineTest {

    private fun candidate(
        word: String,
        inWordBook: Boolean = false,
        mastered: Boolean = false,
    ) = StudyDict.Candidate(
        word = word,
        meaningIndex = 0,
        frq = 1000,
        mastered = mastered,
        inWordBook = inWordBook,
    )

    @Test
    fun `matchAt picks longest chinese phrase by default`() {
        val table = mapOf(
            "学习" to listOf(candidate("study")),
            "学习中文" to listOf(candidate("learn Chinese")),
        )

        val pick = StudyEngine.matchAt(
            text = "学习中文很难",
            index = 0,
            table = table,
            preferWordBook = false,
            alts = emptyMap(),
        )

        assertEquals(4, pick?.length)
        assertEquals("learn Chinese", pick?.word)
        assertFalse(pick?.inWordBook == true)
    }

    @Test
    fun `matchAt falls back to shorter word from word book when longer phrase is not in it`() {
        val table = mapOf(
            "学习" to listOf(candidate("study", inWordBook = true)),
            "学习中文" to listOf(candidate("learn Chinese")),
        )

        val preferred = StudyEngine.matchAt(
            text = "学习中文很难",
            index = 0,
            table = table,
            preferWordBook = true,
            alts = emptyMap(),
        )
        val normal = StudyEngine.matchAt(
            text = "学习中文很难",
            index = 0,
            table = table,
            preferWordBook = false,
            alts = emptyMap(),
        )

        assertEquals(2, preferred?.length)
        assertEquals("study", preferred?.word)
        assertTrue(preferred?.inWordBook == true)
        assertEquals(4, normal?.length)
        assertEquals("learn Chinese", normal?.word)
    }

    @Test
    fun `matchAt puts user selected alternative first`() {
        val table = mapOf(
            "学习" to listOf(
                candidate("study"),
                candidate("learn"),
                candidate("review"),
            ),
        )

        val pick = StudyEngine.matchAt(
            text = "学习",
            index = 0,
            table = table,
            preferWordBook = false,
            alts = mapOf("学习" to "learn"),
        )

        assertEquals("learn", pick?.word)
        assertEquals(listOf("learn", "study", "review"), pick?.ordered)
    }

    @Test
    fun `matchAt ignores unknown alternative and keeps default order`() {
        val table = mapOf(
            "学习" to listOf(candidate("study"), candidate("learn")),
        )

        val pick = StudyEngine.matchAt(
            text = "学习",
            index = 0,
            table = table,
            preferWordBook = false,
            alts = mapOf("学习" to "missing"),
        )

        assertEquals("study", pick?.word)
        assertEquals(listOf("study", "learn"), pick?.ordered)
    }

    @Test
    fun `matchAt never matches single characters or placeholder windows`() {
        val table = mapOf(
            "学" to listOf(candidate("study")),
            "袮学" to listOf(candidate("placeholder")),
            "学习" to listOf(candidate("study")),
        )

        assertNull(
            StudyEngine.matchAt("学", 0, table, preferWordBook = false, alts = emptyMap())
        )
        assertNull(
            StudyEngine.matchAt("袮学习", 0, table, preferWordBook = false, alts = emptyMap())
        )
        assertNull(
            StudyEngine.matchAt("学习", 1, table, preferWordBook = false, alts = emptyMap())
        )
    }

    @Test
    fun `shouldShowMastered honors 0 and 100 boundaries`() {
        assertFalse(StudyEngine.shouldShowMastered("study", "学习", 0, 0))
        assertTrue(StudyEngine.shouldShowMastered("study", "学习", 0, 100))
    }

    @Test
    fun `shouldShowMastered is deterministic for same position`() {
        val first = StudyEngine.shouldShowMastered("study", "学习", 7, 50)
        val second = StudyEngine.shouldShowMastered("study", "学习", 7, 50)

        assertEquals(first, second)
        var hits = 0
        for (offset in 0 until 200) {
            if (StudyEngine.shouldShowMastered("study", "学习", offset, 30)) hits++
        }
        assertTrue(hits in 1 until 200)
    }

    @Test
    fun `buildReverseIndex prefers first candidate of a chinese word`() {
        val table = mapOf(
            "学习" to listOf(candidate("study"), candidate("learn")),
            "研究" to listOf(candidate("research"), candidate("study")),
        )

        val index = StudyEngine.buildReverseIndex(table)

        assertEquals("学习", index["study"])
        assertEquals("学习", index["learn"])
        assertEquals("研究", index["research"])
        assertNull(index["missing"])
    }

    @Test
    fun `replace rules let word book words bypass repeat window`() {
        assertFalse(
            StudyEngine.isBlockedByRules(
                word = "study",
                zh = "学习",
                offset = 0,
                fromWordBook = true,
                windowBlocked = true,
                mastered = emptySet(),
                masteredFrequency = 100,
            )
        )
        assertTrue(
            StudyEngine.isBlockedByRules(
                word = "study",
                zh = "学习",
                offset = 0,
                fromWordBook = false,
                windowBlocked = true,
                mastered = emptySet(),
                masteredFrequency = 100,
            )
        )
    }

    @Test
    fun `replace rules hide mastered words unless frequency allows`() {
        assertTrue(
            StudyEngine.isBlockedByRules(
                word = "study",
                zh = "学习",
                offset = 0,
                fromWordBook = false,
                windowBlocked = false,
                mastered = setOf("study"),
                masteredFrequency = 0,
            )
        )
        assertFalse(
            StudyEngine.isBlockedByRules(
                word = "study",
                zh = "学习",
                offset = 0,
                fromWordBook = false,
                windowBlocked = false,
                mastered = setOf("study"),
                masteredFrequency = 100,
            )
        )
    }

    @Test
    fun `phrase filter rejects cross-boundary fragments and long windows`() {
        assertTrue(StudyDict.isReplaceable("学习"))
        assertTrue(StudyDict.isReplaceable("获得"))
        assertFalse(StudyDict.isReplaceable("得自"))
        assertTrue(StudyDict.isReplaceable("学习中文"))
        assertFalse(StudyDict.isReplaceable("一二三四五"))
        assertFalse(StudyDict.isReplaceable("abc"))
        assertFalse(StudyDict.isReplaceable("学"))
    }
}
