package com.civinb.danmuji.overlay

import android.annotation.SuppressLint
import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.civinb.danmuji.model.DanmakuItem
import com.civinb.danmuji.model.DanmakuKind
import com.civinb.danmuji.overlay.emote.EmoteImageCache
import com.civinb.danmuji.overlay.emote.EmoteSpan
import com.civinb.danmuji.overlay.emote.EmoteText
import com.civinb.danmuji.util.tr

/**
 * 弹幕列表适配器。只做追加和从头部裁剪，不做 DiffUtil（弹幕只增不改，DiffUtil 反而浪费）。
 */
class DanmakuAdapter(private val emotes: EmoteImageCache) : RecyclerView.Adapter<DanmakuAdapter.Holder>() {

    data class Style(
        val textSizeSp: Float = 14f,
        val textColor: Int = Color.WHITE,
        val lineSpacingPx: Int = 8,
        val showUserName: Boolean = true,
        val showVideoTime: Boolean = true,
    )

    class Holder(val text: TextView) : RecyclerView.ViewHolder(text)

    private val items = ArrayList<DanmakuItem>()
    private var style = Style()

    /** Once a yellow-face image has loaded, re-bind only the rows that show it. */
    private val onEmoteLoaded: (String) -> Unit = { url ->
        for (i in items.indices) {
            if (url in items[i].emoteFaces.values) notifyItemChanged(i)
        }
    }

    init {
        emotes.addListener(onEmoteLoaded)
    }

    /** Unregisters from the app-wide emote cache; call when the overlay is destroyed. */
    fun release() {
        emotes.removeListener(onEmoteLoaded)
    }

    /** 长按某条弹幕的回调（悬浮窗据此弹出“屏蔽此用户 / 屏蔽这句”） */
    var onItemLongClick: ((DanmakuItem) -> Unit)? = null

    @SuppressLint("NotifyDataSetChanged")
    fun setStyle(newStyle: Style) {
        if (newStyle == style) return
        style = newStyle
        notifyDataSetChanged()
    }

    /**
     * 追加一批弹幕；超过 [limit] 条时从头部删除最旧的。
     */
    fun append(batch: List<DanmakuItem>, limit: Int) {
        if (batch.isEmpty()) return
        val start = items.size
        items.addAll(batch)
        notifyItemRangeInserted(start, batch.size)
        val overflow = items.size - limit.coerceAtLeast(1)
        if (overflow > 0) {
            items.subList(0, overflow).clear()
            notifyItemRangeRemoved(0, overflow)
        }
    }

    /** 合并重复弹幕：更新已显示那一行的 ×N。只在最近的 [SEARCH_LIMIT] 条里找，找不到（已被裁掉）就忽略。 */
    fun updateRepeat(id: Long, count: Int) {
        val stop = maxOf(0, items.size - SEARCH_LIMIT)
        for (i in items.size - 1 downTo stop) {
            if (items[i].id == id) {
                items[i] = items[i].copy(repeatCount = count)
                notifyItemChanged(i)
                return
            }
        }
    }

    /** 删除满足条件的弹幕（新增屏蔽规则后，把已显示的也清掉）。返回删除条数。 */
    @SuppressLint("NotifyDataSetChanged")
    fun removeWhere(predicate: (DanmakuItem) -> Boolean): Int {
        val before = items.size
        items.removeAll(predicate)
        val removed = before - items.size
        if (removed > 0) notifyDataSetChanged()
        return removed
    }

    fun clear() {
        val n = items.size
        if (n > 0) {
            items.clear()
            notifyItemRangeRemoved(0, n)
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val tv = TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            // 阴影让白字在亮色画面上也看得清
            setShadowLayer(3f, 1f, 1f, 0xCC000000.toInt())
        }
        val holder = Holder(tv)
        tv.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION && pos < items.size) {
                onItemLongClick?.invoke(items[pos])
                true
            } else {
                false
            }
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val tv = holder.text
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.textSizeSp)
        tv.setTextColor(style.textColor)
        val half = style.lineSpacingPx / 2
        tv.setPadding(0, half, 0, style.lineSpacingPx - half)
        tv.text = format(item)
    }

    private fun format(item: DanmakuItem): CharSequence {
        val sb = SpannableStringBuilder()
        val progress = item.progressMs
        if (progress != null && style.showVideoTime) {
            val sec = progress / 1000
            sb.appendColored("%d:%02d ".format(sec / 60, sec % 60), COLOR_TIME)
        }
        when (item.kind) {
            DanmakuKind.SUPER_CHAT -> sb.appendColored(tr("【SC ¥${item.price}】", "[SC ¥${item.price}] "), COLOR_SC)
            DanmakuKind.GIFT -> sb.appendColored(tr("【礼物】", "[Gift] "), COLOR_GIFT)
            DanmakuKind.ENTER -> sb.appendColored(tr("【进场】", "[Enter] "), COLOR_ENTER)
            DanmakuKind.SYSTEM -> sb.appendColored(tr("【系统】", "[System] "), COLOR_SYSTEM)
            DanmakuKind.DANMAKU -> Unit
        }
        val name = item.userName
        if (style.showUserName && !name.isNullOrEmpty()) {
            sb.appendColored(tr("$name：", "$name: "), COLOR_NAME)
        }
        when (item.kind) {
            DanmakuKind.ENTER -> sb.appendColored(item.text, COLOR_ENTER)
            DanmakuKind.SYSTEM -> sb.appendColored(item.text, COLOR_SYSTEM)
            else -> appendWithFaces(sb, item)
        }
        if (item.repeatCount > 1) {
            sb.appendColored("  ×${item.repeatCount}", COLOR_REPEAT)
        }
        return sb
    }

    /** Appends the text; yellow faces whose image is ready become images, the rest stay as text until loaded. */
    private fun appendWithFaces(sb: SpannableStringBuilder, item: DanmakuItem) {
        val base = sb.length
        sb.append(item.text)
        for (face in EmoteText.findFaces(item.text, item.emoteFaces)) {
            val bitmap = emotes.getOrLoad(face.url) ?: continue
            sb.setSpan(EmoteSpan(bitmap), base + face.start, base + face.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun SpannableStringBuilder.appendColored(text: String, color: Int) {
        val start = length
        append(text)
        setSpan(ForegroundColorSpan(color), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private companion object {
        const val SEARCH_LIMIT = 300
        val COLOR_NAME = 0xFF9FD3FF.toInt()
        val COLOR_SC = 0xFFFFD54F.toInt()
        val COLOR_GIFT = 0xFFFFB74D.toInt()
        val COLOR_ENTER = 0xFFB0BEC5.toInt()
        val COLOR_SYSTEM = 0xFF80CBC4.toInt()
        val COLOR_REPEAT = 0xFFFF8A80.toInt()
        val COLOR_TIME = 0x99FFFFFF.toInt()
    }
}
