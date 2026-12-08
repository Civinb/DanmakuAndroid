package com.civinb.danmuji.overlay.emote

/** One yellow-face placeholder found in a danmaku text: [start] inclusive, [end] exclusive. */
data class FaceMatch(val start: Int, val end: Int, val url: String)

object EmoteText {

    /**
     * Finds every occurrence of the placeholders in [faces] (placeholder -> image URL), left to right.
     * A match is skipped over as a whole, so matches never overlap.
     */
    fun findFaces(text: String, faces: Map<String, String>): List<FaceMatch> {
        if (faces.isEmpty()) return emptyList()
        val out = ArrayList<FaceMatch>()
        var i = 0
        while (i < text.length) {
            val hit = faces.entries.firstOrNull { (token, _) -> token.isNotEmpty() && text.startsWith(token, i) }
            if (hit == null) {
                i++
            } else {
                out += FaceMatch(i, i + hit.key.length, hit.value)
                i += hit.key.length
            }
        }
        return out
    }
}
