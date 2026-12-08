package com.civinb.danmuji.filter

import com.civinb.danmuji.model.DanmakuItem

/**
 * "Hide live-room emotes":
 *  - the whole danmaku is one big sticker -> drop it;
 *  - room-emote placeholders in the text ([DanmakuItem.emoteTokens], e.g. "[哈哈]") -> remove them and keep
 *    the rest; drop the danmaku if nothing is left.
 * Yellow faces ([DanmakuItem.emoteFaces], e.g. "[热]") are never removed; the overlay renders them as images.
 * Only placeholders from Bilibili's emots table are touched; user-typed brackets and Unicode emoji are kept.
 */
object EmoteFilter {

    /** 返回处理后的弹幕；返回 null 表示整条不显示。 */
    fun apply(item: DanmakuItem): DanmakuItem? {
        if (item.emoteOnly) return null
        if (item.emoteTokens.isEmpty()) return item
        var text = item.text
        for (token in item.emoteTokens) {
            text = text.replace(token, "")
        }
        text = text.trim()
        return if (text.isEmpty()) null else item.copy(text = text, emoteTokens = emptyList())
    }
}
