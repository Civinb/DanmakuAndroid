package com.civinb.danmuji.overlay.emote

import org.junit.Assert.assertEquals
import org.junit.Test

class EmoteTextTest {

    @Test
    fun findsInlineFace() =
        assertEquals(listOf(FaceMatch(6, 9, "u")), EmoteText.findFaces("白花300块[热]", mapOf("[热]" to "u")))

    @Test
    fun findsRepeatedAndMixed() = assertEquals(
        listOf(FaceMatch(0, 3, "a"), FaceMatch(4, 9, "b"), FaceMatch(9, 12, "a")),
        EmoteText.findFaces("[热]哈[dog][热]", mapOf("[热]" to "a", "[dog]" to "b")),
    )

    @Test
    fun ignoresBracketsNotInMap() =
        assertEquals(emptyList<FaceMatch>(), EmoteText.findFaces("[同传] 你好", mapOf("[热]" to "a")))

    @Test
    fun emptyFaceMapFindsNothing() = assertEquals(emptyList<FaceMatch>(), EmoteText.findFaces("[热]", emptyMap()))
}
