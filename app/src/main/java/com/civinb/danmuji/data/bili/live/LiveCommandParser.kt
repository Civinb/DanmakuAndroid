package com.civinb.danmuji.data.bili.live

import com.civinb.danmuji.data.bili.proto.ProtoMessage
import com.civinb.danmuji.model.DanmakuIds
import com.civinb.danmuji.model.DanmakuItem
import com.civinb.danmuji.model.DanmakuKind
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.Locale
import com.civinb.danmuji.util.tr

/**
 * 把直播信息流里的业务消息（JSON，含 cmd 字段）转换为统一的 [DanmakuItem]。
 * 只处理本应用需要的 cmd，其余返回空列表。
 *
 * 字段依据（2026-09 查证）：
 *  - blivedm `blivedm/handlers.py`、`blivedm/models/web.py`、`blivedm/models/pb.py`（2026-08-15）
 *  - PiliPlus `lib/pages/live_room/controller.dart`（2026-09）
 *  - bilibili-API-collect 存档 `docs/live/message_stream.md`（2026-01-28）
 */
object LiveCommandParser {

    fun parse(json: String): List<DanmakuItem> {
        val obj = JSONObject(json)
        // cmd 可能带后缀，如 "DANMU_MSG:4:0:2:2:2:0"
        val cmd = obj.optString("cmd").substringBefore(':')
        return when (cmd) {
            "DANMU_MSG", "DANMU_MSG_MIRROR" -> listOfNotNull(parseDanmaku(obj))
            "SUPER_CHAT_MESSAGE" -> listOfNotNull(parseSuperChat(obj.optJSONObject("data")))
            "SEND_GIFT" -> listOfNotNull(parseGift(obj.optJSONObject("data")))
            "SEND_GIFT_V2" -> parseGiftV2(obj.optJSONObject("data"))
            "GUARD_BUY" -> listOfNotNull(parseGuardBuy(obj.optJSONObject("data")))
            "INTERACT_WORD_V2" -> listOfNotNull(parseInteractV2(obj.optJSONObject("data")))
            "LOG_IN_NOTICE" -> listOfNotNull(
                obj.optJSONObject("data")?.str("notice_msg")?.let { system(it) },
            )
            "LIVE" -> listOf(system(tr("直播开始了", "Live stream started")))
            "PREPARING" -> listOf(system(tr("主播已下播（准备中）", "Streamer is offline (preparing)")))
            else -> emptyList()
        }
    }

    // ---------------- 弹幕 ----------------

    private fun parseDanmaku(obj: JSONObject): DanmakuItem? {
        val info = obj.optJSONArray("info") ?: return null
        val text = info.optString(1)
        if (text.isEmpty()) return null
        val meta: JSONArray? = info.optJSONArray(0)
        val userArr: JSONArray? = info.optJSONArray(2)
        val modeInfo: JSONObject? = meta?.optJSONObject(15)
        val userObj: JSONObject? = modeInfo?.optJSONObject("user")

        // blivedm 用 info[2][1]；PiliPlus 用 info[0][15].user.base.name，两处都试
        var name = userArr?.strAt(1)
        if (name.isNullOrEmpty()) name = userObj?.optJSONObject("base")?.str("name")
        var uid = userArr?.optLong(0) ?: 0L
        if (uid == 0L) uid = userObj?.optLong("uid") ?: 0L

        // 表情：整条大表情（dm_type=1，info[0][13] 为表情信息）与文字内小表情（extra.emots 的键）
        val extra = modeInfo?.optString("extra")?.let { parseObject(it) }
        val emoteOnly = (meta?.optInt(12) ?: 0) == 1 ||
            extra?.optInt("dm_type") == 1 ||
            meta?.let { objectAt(it, 13) }?.str("emoticon_unique").isNullOrEmpty().not()
        val emotes = splitEmotes(extra?.optJSONObject("emots"))

        return DanmakuItem(
            id = DanmakuIds.next(),
            kind = DanmakuKind.DANMAKU,
            text = text,
            userName = name,
            userId = uid,
            color = meta?.optInt(3, 0xFFFFFF) ?: 0xFFFFFF,
            timestampMs = meta?.optLong(4)?.takeIf { it > 0 } ?: System.currentTimeMillis(),
            emoteOnly = emoteOnly,
            emoteTokens = emotes.roomTokens,
            emoteFaces = emotes.faces,
        )
    }

    /** Inline emotes of one danmaku, split by kind. */
    data class ParsedEmotes(
        /** Yellow-face placeholder -> https image URL. */
        val faces: Map<String, String>,
        /** Room-emote placeholders (controlled by the "hide live-room emotes" setting). */
        val roomTokens: List<String>,
    )

    /**
     * Splits Bilibili's emots table (placeholder -> emote info).
     * Only entries whose emoticon_unique starts with "emoji_" and that carry a URL count as yellow faces;
     * anything else (room_/official_/upower_/empty/unknown/malformed) is treated as a room emote.
     */
    fun splitEmotes(emots: JSONObject?): ParsedEmotes {
        emots ?: return ParsedEmotes(emptyMap(), emptyList())
        val faces = LinkedHashMap<String, String>()
        val room = ArrayList<String>()
        val it = emots.keys()
        while (it.hasNext()) {
            val key = it.next()
            if (key.isEmpty()) continue
            val entry = emots.optJSONObject(key)
            // str() instead of optString(): on Android a JSON null would otherwise become the string "null"
            val unique = entry?.str("emoticon_unique").orEmpty()
            val url = entry?.str("url").orEmpty()
            if (unique.startsWith("emoji_") && url.isNotBlank()) {
                faces[key] = toHttps(url)
            } else {
                room += key
            }
        }
        return ParsedEmotes(faces, room)
    }

    /** Android 9+ blocks cleartext HTTP by default, so emote URLs are upgraded to https. */
    private fun toHttps(url: String): String = when {
        url.startsWith("http://") -> "https://" + url.removePrefix("http://")
        url.startsWith("//") -> "https:$url"
        else -> url
    }

    /** 数组元素可能是 JSON 对象，也可能是 JSON 字符串（blivedm 注释：Union[dict, str]）。 */
    private fun objectAt(arr: JSONArray, index: Int): JSONObject? {
        arr.optJSONObject(index)?.let { return it }
        val s = arr.optString(index)
        return if (s.startsWith("{")) parseObject(s) else null
    }

    private fun parseObject(s: String): JSONObject? = try {
        JSONObject(s)
    } catch (e: Exception) {
        null
    }

    // ---------------- 醒目留言 ----------------

    private fun parseSuperChat(data: JSONObject?): DanmakuItem? {
        data ?: return null
        val message = data.str("message") ?: return null
        return DanmakuItem(
            id = DanmakuIds.next(),
            kind = DanmakuKind.SUPER_CHAT,
            text = message,
            userName = data.optJSONObject("user_info")?.str("uname"),
            userId = data.optLong("uid"),
            price = data.optInt("price"),
        )
    }

    // ---------------- 礼物 ----------------

    private fun parseGift(data: JSONObject?): DanmakuItem? {
        data ?: return null
        val giftName = data.str("giftName") ?: return null
        return giftItem(
            uid = data.optLong("uid"),
            uname = data.str("uname"),
            action = data.str("action") ?: tr("赠送", "sent"),
            giftName = giftName,
            num = data.optInt("num", 1),
            coinType = data.str("coin_type"),
            totalCoin = data.optLong("total_coin"),
        )
    }

    /** 2026-07 起灰度的新礼物消息：data.pb 为 base64 protobuf（字段号见 blivedm models/pb.py）。 */
    private fun parseGiftV2(data: JSONObject?): List<DanmakuItem> {
        val pb = data?.str("pb") ?: return emptyList()
        val msg = ProtoMessage.parse(Base64.getDecoder().decode(pb))
        val uid = msg.long(1)
        val uname = msg.string(2)
        return msg.messages(10).mapNotNull { gift ->
            val giftName = gift.string(2)
            if (giftName.isEmpty()) {
                null
            } else {
                giftItem(
                    uid = uid,
                    uname = uname,
                    action = gift.string(18).ifEmpty { tr("赠送", "sent") },
                    giftName = giftName,
                    num = gift.int(3, 1),
                    coinType = gift.string(8),
                    totalCoin = gift.long(7),
                )
            }
        }
    }

    private fun parseGuardBuy(data: JSONObject?): DanmakuItem? {
        data ?: return null
        val giftName = data.str("gift_name") ?: return null
        return DanmakuItem(
            id = DanmakuIds.next(),
            kind = DanmakuKind.GIFT,
            text = tr("开通了 $giftName ×${data.optInt("num", 1)}", "subscribed to $giftName ×${data.optInt("num", 1)}"),
            userName = data.str("username"),
            userId = data.optLong("uid"),
        )
    }

    private fun giftItem(
        uid: Long,
        uname: String?,
        action: String,
        giftName: String,
        num: Int,
        coinType: String?,
        totalCoin: Long,
    ): DanmakuItem {
        // 1000 金瓜子 = 1 元（blivedm 注释）；银瓜子礼物不显示金额
        val yuan = if (coinType == "gold" && totalCoin > 0) {
            String.format(Locale.US, tr("（¥%.1f）", " (¥%.1f)"), totalCoin / 1000.0)
        } else {
            ""
        }
        return DanmakuItem(
            id = DanmakuIds.next(),
            kind = DanmakuKind.GIFT,
            text = "$action $giftName ×$num$yuan",
            userName = uname,
            userId = uid,
        )
    }

    // ---------------- 进场 / 互动 ----------------

    /** data.pb 为 base64 protobuf：uid=1, uname=2, msg_type=5（1 进入 2 关注 3 分享 4 特别关注 5 互粉 6 点赞）。 */
    private fun parseInteractV2(data: JSONObject?): DanmakuItem? {
        val pb = data?.str("pb") ?: return null
        val msg = ProtoMessage.parse(Base64.getDecoder().decode(pb))
        val text = when (msg.int(5)) {
            1 -> tr("进入直播间", "entered the room")
            2 -> tr("关注了主播", "followed the streamer")
            3 -> tr("分享了直播间", "shared the room")
            4 -> tr("特别关注了主播", "special-followed the streamer")
            5 -> tr("与主播互粉了", "became mutual followers with the streamer")
            6 -> tr("为主播点赞了", "liked the stream")
            else -> return null
        }
        return DanmakuItem(
            id = DanmakuIds.next(),
            kind = DanmakuKind.ENTER,
            text = text,
            userName = msg.string(2),
            userId = msg.long(1),
        )
    }

    // ---------------- 工具 ----------------

    private fun system(text: String) = DanmakuItem(id = DanmakuIds.next(), kind = DanmakuKind.SYSTEM, text = text)

    /** Android 自带的 org.json 对 JSON null 的 optString 会返回 "null"，这里统一处理。 */
    private fun JSONObject.str(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key)

    private fun JSONArray.strAt(index: Int): String? =
        if (index >= length() || isNull(index)) null else optString(index)
}
