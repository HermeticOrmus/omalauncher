package dev.omalauncher.widgets.lang

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A model of where the renderer puts each element that has an onTap, for a test of "does a tap here land on a live key".
 * It follows the renderer's rules for what the decisions tile uses: a Column spaces its children by `gap` (4), a Row by
 * `gap` (8) and shares the width left over among its `weight`ed children, a Box overlays its children, `padding: [h, v]`
 * is horizontal h and vertical v, `height`/`width` are fixed, and a Text is a line of [lineHeight] times its font size
 * (times [fontScale]) tall and 0.6 times that wide per character, wrapping up to `maxLines`. It is a model, not the
 * renderer: it ignores bold, letter spacing, the font's real widths and word breaks (a Text wraps by character count), so a
 * test may rely on it only for a relation between two places that holds under any line height, font scale and width.
 */
internal class LayoutModel(
    private val host: TileHost,
    private val program: Program,
    private val fontScale: Double = 1.0,
    private val lineHeight: Double = 1.32,
) {
    data class Hit(
        val x0: Double,
        val y0: Double,
        val x1: Double,
        val y1: Double,
        val label: String,
    ) {
        fun meets(o: Hit) = x0 < o.x1 && o.x0 < x1 && y0 < o.y1 && o.y0 < y1
    }

    private class Child(
        val el: WNode.Element,
        val env: Env,
        val wrapper: Map<String, Ev>?,
    )

    private fun expand(
        nodes: List<WNode>,
        env: Env,
        wrapper: Map<String, Ev>?,
        out: MutableList<Child>,
    ) {
        var w = wrapper
        for (n in nodes) {
            when (n) {
                is WNode.Element -> {
                    out += Child(n, env, w)
                    w = null
                }
                is WNode.If -> expand(if (n.cond(env).truthy) n.then else n.orElse, env, w, out)
                is WNode.For -> Builtins.iterable(n.list(env)).forEachIndexed { i, v -> expand(n.body, env.child(v, Num(i.toDouble())), null, out) }
                is WNode.Lets -> expand(n.children, env.lets(n.values), w, out)
                is WNode.Use -> expand(n.body, Env(host, Env.root(host), Array(n.args.size) { i -> { n.args[i](env) } }), n.wrapper, out)
                is WNode.Draw -> {}
            }
        }
    }

    private fun num(
        c: Child,
        name: String,
    ): Double? = ((c.el.props[name] ?: c.wrapper?.get(name))?.invoke(c.env) as? Num)?.v

    private fun pad(c: Child): DoubleArray {
        val v = c.el.props["padding"]?.invoke(c.env) ?: return DoubleArray(4)
        if (v is Num) return doubleArrayOf(v.v, v.v, v.v, v.v)
        val l = (v as Lst).items.map { (it as Num).v }
        return if (l.size == 2) doubleArrayOf(l[0], l[1], l[0], l[1]) else l.toDoubleArray()
    }

    /** The Texts the last [hits] call laid out with fewer lines than they need, or squeezed to nothing: what a tile that cannot hold its content would cut. */
    val cuts = ArrayList<String>()

    /** The elements with an onTap that the last [hits] call put below the visible room of a bounded scrolling Column: out of view until he scrolls. */
    val hidden = ArrayList<String>()

    private val inf = Double.POSITIVE_INFINITY

    /**
     * Lays out [c] at [x], [y] in at most [w] by [availH] dp. A bounded height follows Compose's Column rule: each child gets
     * the height left after the ones before it (a Text gets the lines that fit, a later child may get 0), the weighted
     * children share what the unweighted ones leave, and a `scroll: true` Column measures its children unbounded and is as
     * tall as the room it has. A box is never taller than the room it is given.
     */
    private fun place(
        c: Child,
        x: Double,
        y: Double,
        w: Double,
        availH: Double,
        out: MutableList<Hit>?,
    ): DoubleArray {
        val p = pad(c)
        val inner = w - p[0] - p[2]
        val innerH = if (availH == inf) inf else max(0.0, availH - p[1] - p[3])
        val kids = ArrayList<Child>().also { expand(c.el.children, c.env, null, it) }
        val cw: Double
        var ch: Double
        when (c.el.kind) {
            "Text" -> {
                val fs = (num(c, "fontSize") ?: 13.0) * fontScale
                val s = (c.el.props["text"]?.invoke(c.env) as? Str)?.v ?: ""
                val chars = max(1.0, floor(inner / (0.6 * fs) + 1e-6))
                val natural = max(1.0, ceil(s.length / chars))
                val need = min(num(c, "maxLines") ?: 1e9, natural)
                // The tolerance: a box given exactly the height it measured must keep its lines (19.6 / 19.6 can floor to 0).
                val fit = if (innerH == inf) need else min(need, floor(innerH / (lineHeight * fs) + 1e-6))
                // A maxLines below what the text needs ends it in an ellipsis: a cut like any other.
                if ((fit < need || need < natural) && out != null) cuts += s
                cw = min(inner, s.length * 0.6 * fs)
                ch = fit * lineHeight * fs
            }
            "Column" -> {
                val gap = num(c, "gap") ?: 4.0
                val scroll = (c.el.props["scroll"]?.invoke(c.env))?.truthy == true
                val room = if (scroll) inf else innerH
                val heights = DoubleArray(kids.size)
                val weights = DoubleArray(kids.size) { num(kids[it], "weight")?.takeIf { w0 -> w0 > 0 } ?: 0.0 }
                var used = 0.0
                var widest = 0.0
                // The unweighted children first, in order; each gets what is left of the room.
                kids.forEachIndexed { i, k ->
                    if (weights[i] == 0.0) {
                        val left = if (room == inf) inf else max(0.0, room - used)
                        val s = place(k, 0.0, 0.0, inner, left, null)
                        heights[i] = s[1]
                        used += s[1] + if (i < kids.size - 1) gap else 0.0
                        widest = max(widest, s[0])
                    } else if (i < kids.size - 1) {
                        used += gap
                    }
                }
                val sumW = weights.sum()
                kids.forEachIndexed { i, k ->
                    if (weights[i] > 0) heights[i] = if (room == inf) place(k, 0.0, 0.0, inner, inf, null)[1] else max(0.0, room - used) * weights[i] / sumW
                }
                var yy = y + p[1]
                val firstHit = out?.size ?: 0
                kids.forEachIndexed { i, k ->
                    val s = place(k, x + p[0], yy, inner, if (room == inf) inf else heights[i], out)
                    yy += (if (weights[i] > 0) heights[i] else s[1]) + if (i < kids.size - 1) gap else 0.0
                    widest = max(widest, s[0])
                }
                cw = widest
                ch = yy - y - p[1]
                if (scroll && innerH != inf) {
                    val seen = y + p[1] + innerH
                    if (out != null) for (h in out.subList(firstHit, out.size)) if (h.y1 > seen + 1e-6) hidden += h.label
                    ch = min(ch, innerH)
                }
            }
            "Row" -> {
                val gap = num(c, "gap") ?: 8.0
                var fixed = 0.0
                var weights = 0.0
                val ws = DoubleArray(kids.size)
                kids.forEachIndexed { i, k ->
                    val wt = num(k, "weight")
                    if (wt != null && wt > 0) {
                        weights += wt
                        ws[i] = -wt
                    } else {
                        ws[i] = place(k, 0.0, 0.0, inner, innerH, null)[0]
                        fixed += ws[i]
                    }
                }
                val left = max(0.0, inner - fixed - gap * max(0, kids.size - 1))
                for (i in ws.indices) if (ws[i] < 0) ws[i] = left * (-ws[i]) / weights
                var tall = 0.0
                kids.forEachIndexed { i, k -> tall = max(tall, place(k, 0.0, 0.0, ws[i], innerH, null)[1]) }
                var xx = x + p[0]
                // Each child centered on the row's height, unless `align` puts it at the top or the bottom (Render.kt's Row).
                val share =
                    when (c.el.props["align"]?.invoke(c.env)?.toString()) {
                        "top", "start" -> 0.0
                        "bottom", "end" -> 1.0
                        else -> 0.5
                    }
                kids.forEachIndexed { i, k ->
                    val kh = place(k, 0.0, 0.0, ws[i], innerH, null)[1]
                    place(k, xx, y + p[1] + (tall - kh) * share, ws[i], innerH, out)
                    xx += ws[i] + gap
                }
                cw = inner
                ch = tall
            }
            // The voice key (Mercurio's): 48 dp wide and 46 dp tall, whatever it holds.
            "VoiceKey" -> {
                cw = 48.0
                ch = 46.0
            }
            // A field and the padding the renderer gives a field (a model, like the rest). It grows from one line to its
            // `lines` as its text wraps, as the renderer's does (Inputs.kt: maxLines = lines, no minLines): the keys
            // under a field move as he types.
            "Input" -> {
                val fs = (num(c, "fontSize") ?: 15.0) * fontScale
                val most = num(c, "lines") ?: 1.0
                val s = (c.el.props["text"]?.invoke(c.env) as? Str)?.v ?: ""
                val chars = max(1.0, floor(inner / (0.6 * fs) + 1e-6))
                val natural = s.split('\n').sumOf { max(1.0, ceil(it.length / chars)) }
                cw = inner
                ch = min(most, natural) * lineHeight * fs + 24
            }
            else -> {
                var wide = 0.0
                var tall = 0.0
                for (k in kids) {
                    val s = place(k, x + p[0], y + p[1], inner, innerH, out)
                    wide = max(wide, s[0])
                    tall = max(tall, s[1])
                }
                cw = wide
                ch = tall
            }
        }
        val fills = c.el.props.containsKey("fill") || num(c, "weight") != null
        val width = num(c, "width") ?: if (c.el.kind == "VoiceKey") 48.0 else if (fills || c.el.kind == "Column") w else cw + p[0] + p[2]
        val height = min(num(c, "height") ?: (ch + p[1] + p[3]), availH)
        if (out != null && c.el.handlers["onTap"] != null) {
            out += Hit(x, y, x + width, y + height, host.lines(listOf(c.el), c.env).joinToString(" "))
        }
        return doubleArrayOf(width, height)
    }

    /** Every element with an onTap, with its rectangle, in a tile whose content is [width] dp wide and [height] dp tall (unbounded when null). */
    fun hits(
        width: Int,
        height: Double? = null,
        nodes: List<WNode> = program.root,
    ): List<Hit> {
        val out = ArrayList<Hit>()
        cuts.clear()
        hidden.clear()
        val top = ArrayList<Child>().also { expand(nodes, Env.root(host), null, it) }
        host.budget.run {
            var y = 0.0
            for (c in top) y += place(c, 0.0, y, width.toDouble(), if (height == null) inf else max(0.0, height - y), out)[1] + 8
        }
        return out
    }
}
