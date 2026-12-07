package dev.omalauncher.widgets.lang

import org.junit.Assert.assertTrue

/**
 * A made-up launcher for an Ormus tile test: the widget's program on a feed [f] (the http source with `status`), the
 * clock [now], the tile's size, and what a person does to it: a tap on the key that reads so, a submit in the field that
 * asks so, a trigger the engine fires (`on x`). What the widget asked the launcher to do is in [actions].
 */
internal class TileHost(
    private val program: Program,
    f: Value,
    private val height: Int? = 600,
    private val width: Int? = 360,
    now: Double = 1_794_166_000.0,
    /**
     * Run the widget's `when` triggers (once as their condition turns true) and its `on` triggers (on each change) as the
     * engine does; off by default so older tests keep their meaning. With it on, `set` of a source runs its `on` too, and
     * `tileShown` is null until [shown] is set: a widget that reads `tileShown` in a trigger needs [shown] set to test the
     * tile in view.
     */
    private val runWhen: Boolean = false,
) : Host {
    private val slots = Array<Value>(program.globals.size) { Null }

    /** A top-level let once read, kept until a slot changes: the engine keeps its lets per frame the same way. */
    private val frame = HashMap<Int, Value>()

    /** What the tile asked the launcher to do, as "name args"; a `run` is "run <command>". */
    val actions = ArrayList<String>()

    init {
        program.globals.forEachIndexed { i, g -> if (g is Global.State) slots[i] = g.init(Env.root(this)) }
        slots[slot("f")] = f
        if (program.globals.any { it.name == "now" }) slots[slot("now")] = Num(now)
        if (program.globals.any { it.name == "tick" }) slots[slot("tick")] = Num(now)
    }

    fun slot(name: String) = program.globals.indexOfFirst { it.name == name }.also { assertTrue("no global $name", it >= 0) }

    fun let(name: String): Value = budget.run { read(slot(name)) }

    fun text(name: String) = (let(name) as Str).v

    fun set(
        name: String,
        value: Value,
    ) = write(slot(name), value)

    /** The `on x` trigger whose `x` is the given global, fired as the engine fires it: the new value is written first. */
    fun fire(
        global: String,
        value: Value,
        old: Value = Null,
    ) {
        slots[slot(global)] = value
        frame.clear()
        val i = program.triggers.indexOfFirst { it.kind == TriggerKind.ON && it.expr(Env.root(this)) == value }
        assertTrue("no `on $global` trigger", i >= 0)
        // The engine saw this value: the host's own run of `on` triggers (see settle) does not run it a second time.
        onWas[i] = value
        program.triggers[i].action.run(Env.root(this), listOf(value, old))
        settle()
    }

    override val budget = Budget()

    private val whenWas = HashMap<Int, Boolean>()

    /** The last value each `on x` trigger saw (see settle). */
    private val onWas = HashMap<Int, Value>()
    private var settling = false

    /**
     * The engine's `when x { }`: each trigger whose condition turns true runs once, and what it writes can turn another
     * true. Called after every write, tap and read of the screen, as the engine's snapshot flow would.
     */
    private fun settle() {
        if (!runWhen || settling) return
        settling = true
        try {
            repeat(10) {
                var fired = false
                program.triggers.forEachIndexed { i, t ->
                    if (t.kind == TriggerKind.WHEN) {
                        val on = budget.run { t.expr(Env.root(this)).truthy }
                        val was = whenWas[i] ?: false
                        whenWas[i] = on
                        if (on && !was) {
                            t.action.run(Env.root(this), emptyList())
                            fired = true
                        }
                    } else if (t.kind == TriggerKind.ON && t.each == null && !t.dictation) {
                        // The engine's `on x { }`: each time x changes, with (the value, the old one); null (loading) is no
                        // change; `on x first` also runs for the first value. `on said.final` runs from dictated(), as the
                        // engine runs it only as a dictation ends.
                        val v = budget.run { t.expr(Env.root(this)) }
                        if (v != Null) {
                            val old = onWas[i]
                            onWas[i] = v
                            if (old != null && old != v) {
                                t.action.run(Env.root(this), listOf(v, old))
                                fired = true
                            } else if (old == null && t.first) {
                                t.action.run(Env.root(this), listOf(v, Null))
                                fired = true
                            }
                        }
                    }
                }
                if (!fired) return
            }
        } finally {
            settling = false
        }
    }

    override fun read(slot: Int): Value = (program.globals[slot] as? Global.Let)?.value?.let { v -> frame.getOrPut(slot) { v.invoke(Env.root(this)) } } ?: slots[slot]

    override fun write(
        slot: Int,
        value: Value,
    ) {
        slots[slot] = value
        frame.clear()
        settle()
    }

    override fun theme(name: String) = null

    /** What `time` reads in a handler: the seconds since the tile started drawing, set by the test. */
    var clock = 0.0
        set(v) {
            // A new frame: what was read at the old time is read again, and the `when` triggers see the new time.
            field = v
            frame.clear()
            settle()
        }

    /** How many times the widget read `time`: the frame clock keeps running for as long as a draw-time read is there. */
    var timeReads = 0

    override fun time(): Double {
        timeReads++
        return clock
    }

    /** What `tileShown` reads (Omalauncher Ormus): whether the tile is in view; null, as before a tile draws it, unless set. */
    var shown: Value = Null
        set(v) {
            field = v
            frame.clear()
            settle()
        }

    override fun tile(name: String): Value =
        when {
            name == "tileShown" -> shown
            // `uptime` (Omalauncher Ormus): the phone's seconds, one base everywhere; here the test's clock.
            name == "uptime" -> Num(clock)
            name == "tileHeight" && height != null -> Num(height.toDouble())
            name == "tileWidth" && width != null -> Num(width.toDouble())
            name == "screenWidth" -> Num(360.0)
            else -> Null
        }

    override fun act(
        name: String,
        args: List<Value>,
    ) {
        actions += "$name ${args.joinToString()}"
    }

    override fun runInto(
        command: String,
        slot: Int,
    ) {
        actions += "run $command"
    }

    /** A `post(...)` in a handler, as "post <url> <body as JSON>"; the answer is the test's to write into the slot. */
    override fun post(
        url: String,
        body: Value,
        headers: Map<String, String>,
        slot: Int?,
        method: String,
        pin: String?,
    ) {
        actions += "post $url ${Json.write(body, 10_000)}"
    }

    private fun jsonText(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    /**
     * What a `source [source] = android.speech` reads now: {available, listening, text, final, busy, error}. `text` is
     * what has been heard so far and `final` all of it once the dictation ended (the engine's own fields; the Ormus
     * build's voice keeps `text` empty and says `busy` while sg works on the take).
     */
    fun hear(
        source: String,
        listening: Boolean = false,
        text: String = "",
        final: String = "",
        busy: Boolean = false,
        error: String? = null,
        available: Boolean = true,
    ) = write(
        slot(source),
        Json.parse("""{"available": $available, "listening": $listening, "text": ${jsonText(text)}, "final": ${jsonText(final)}, "busy": $busy, "error": ${error?.let { jsonText(it) } ?: "null"}}"""),
    )

    /** A dictation ends with [text]: the source reads it as `final`, and every `on <source>.final` trigger runs with it, as the engine runs them. */
    fun dictated(
        source: String,
        text: String,
    ) {
        hear(source, final = text)
        program.triggers.filter { it.kind == TriggerKind.ON && it.dictation }.forEach { it.action.run(Env.root(this), listOf(Str(text), Str(""))) }
    }

    /** Runs every element's onTap in the env it renders in, in order; the actions they asked for. */
    fun tapAll(nodes: List<WNode>): List<String> {
        settle()
        actions.clear()
        budget.run { visit(nodes, Env.root(this)) { n, env -> n.handlers["onTap"]?.run?.invoke(env, emptyList()) } }
        return actions.toList()
    }

    /** Taps the one element with an onTap whose Texts read [word] (all of them joined with a space), and returns what that asked for. */
    fun tap(
        nodes: List<WNode>,
        word: String,
    ): List<String> {
        settle()
        actions.clear()
        var hit = 0
        budget.run { visit(nodes, Env.root(this)) { n, env -> if (n.handlers["onTap"] != null && lines(listOf(n), env).joinToString(" ") == word) { hit++; n.handlers["onTap"]!!.run.invoke(env, emptyList()) } } }
        assertTrue("$hit elements to tap read \"$word\"", hit >= 1)
        return actions.toList()
    }

    /** The color the first Text reading [text] has, as the renderer would be told (a theme name or a color), or null with no such Text. */
    fun colorOfText(
        nodes: List<WNode>,
        text: String,
    ): String? {
        var out: String? = null
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (out == null && n.kind == "Text" && ((n.props["text"]?.invoke(env) as? Str)?.v ?: "") == text) out = n.props["color"]?.invoke(env)?.toString() ?: "default"
            }
        }
        return out
    }

    /** What drawing does: every top-level let, then every property and animation of every node, and the `when` conditions. */
    fun drawEverything(nodes: List<WNode>) {
        settle()
        budget.run {
            program.globals.forEachIndexed { i, g -> if (g is Global.Let) read(i) }
            visit(nodes, Env.root(this)) { n, env ->
                n.props.values.forEach { it(env) }
                n.animations.values.forEach { it(env) }
            }
        }
    }

    /** The words of every element with an onTap in the innermost Row around the one that reads [word]; just [word] in no Row. */
    fun rowOf(
        nodes: List<WNode>,
        word: String,
    ): List<String> {
        settle()
        var out: List<String>? = null
        var read = false
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (n.handlers["onTap"] != null && lines(listOf(n), env).joinToString(" ") == word) read = true
                if (n.kind == "Row") {
                    val taps = ArrayList<String>()
                    visit(n.children, env) { c, e -> if (c.handlers["onTap"] != null) taps += lines(listOf(c), e).joinToString(" ") }
                    if (word in taps) out = taps // an inner Row is visited after the one around it
                }
            }
        }
        assertTrue("nothing to tap reads \"$word\"", read)
        return out ?: listOf(word)
    }

    /** Whether the first Text reading [text] was given the property [prop] (a `maxLines` would be a cut). */
    fun textHasProp(
        nodes: List<WNode>,
        text: String,
        prop: String,
    ): Boolean {
        var found: Boolean? = null
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (found == null && n.kind == "Text" && ((n.props["text"]?.invoke(env) as? Str)?.v ?: "") == text) found = n.props.containsKey(prop)
            }
        }
        return found ?: error("no Text reads that")
    }

    /**
     * The keys of the `for` loops that hold a scrolling Column, one per item it lists now. A scroll position lives in the
     * slot of its Column, and Compose keeps a slot per `for` key: a key that names the ask gives each ask its own.
     */
    fun scrollKeys(nodes: List<WNode>): List<String> {
        val out = ArrayList<String>()
        fun holdsScroll(ns: List<WNode>): Boolean =
            ns.any { n ->
                when (n) {
                    is WNode.Element -> (n.kind == "Column" && n.props.containsKey("scroll")) || holdsScroll(n.children)
                    is WNode.If -> holdsScroll(n.then) || holdsScroll(n.orElse)
                    is WNode.For -> holdsScroll(n.body)
                    is WNode.Lets -> holdsScroll(n.children)
                    is WNode.Use -> holdsScroll(n.body)
                    is WNode.Draw -> false
                }
            }
        fun walk(ns: List<WNode>, env: Env) {
            for (n in ns) {
                when (n) {
                    is WNode.Element -> walk(n.children, env)
                    is WNode.If -> walk(if (n.cond(env).truthy) n.then else n.orElse, env)
                    is WNode.For -> {
                        Builtins.iterable(n.list(env)).forEachIndexed { i, v ->
                            val e = env.child(v, Num(i.toDouble()))
                            if (holdsScroll(n.body)) out += n.key?.invoke(e)?.let { (it as? Str)?.v ?: "$it" } ?: "(no key)"
                            walk(n.body, e)
                        }
                    }
                    is WNode.Lets -> walk(n.children, env.lets(n.values))
                    is WNode.Use -> walk(n.body, Env(this, Env.root(this), Array(n.args.size) { i -> { n.args[i](env) } }))
                    is WNode.Draw -> {}
                }
            }
        }
        budget.run { walk(nodes, Env.root(this)) }
        return out
    }

    /** A drag of [dx] dp along an element with onDrag (what its handler reads as `dx`). */
    fun drag(
        nodes: List<WNode>,
        dx: Double,
    ) {
        settle()
        var hit = 0
        budget.run { visit(nodes, Env.root(this)) { n, env -> n.handlers["onDrag"]?.let { hit++; it.run.invoke(env, listOf(Num(dx), Num(0.0), Num(0.0), Num(0.0))) } } }
        assertTrue("$hit elements take a drag", hit >= 1)
    }

    /** The opacity of the first Box that has an opacity and reads [word], or null with none. */
    fun opacityOf(
        nodes: List<WNode>,
        word: String,
    ): Double? {
        var out: Double? = null
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (out == null && (n.kind == "Box" || n.kind == "VoiceKey") && n.props["opacity"] != null && lines(listOf(n), env).joinToString(" ") == word) out = (n.props["opacity"]!!.invoke(env) as? Num)?.v
            }
        }
        return out
    }

    /** Whether a key (an element with an onTap) reads [word]. */
    fun hasKey(
        nodes: List<WNode>,
        word: String,
    ): Boolean {
        var hit = false
        budget.run { visit(nodes, Env.root(this)) { n, env -> if (n.handlers["onTap"] != null && lines(listOf(n), env).joinToString(" ") == word) hit = true } }
        return hit
    }

    /** Submits [value] in every Input whose placeholder starts with [placeholder]; how many there were. */
    fun submit(
        nodes: List<WNode>,
        placeholder: String,
        value: String,
    ): Int {
        actions.clear()
        var hit = 0
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (n.kind == "Input" && ((n.props["placeholder"]?.invoke(env) as? Str)?.v ?: "").startsWith(placeholder)) {
                    hit++
                    n.handlers["onSubmit"]!!.run.invoke(env, listOf(Str(value)))
                }
            }
        }
        return hit
    }

    /** Types [value] in every Input whose placeholder starts with [placeholder] (its onChange); how many there were. */
    fun change(
        nodes: List<WNode>,
        placeholder: String,
        value: String,
    ): Int {
        var hit = 0
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (n.kind == "Input" && ((n.props["placeholder"]?.invoke(env) as? Str)?.v ?: "").startsWith(placeholder)) {
                    hit++
                    n.handlers["onChange"]!!.run.invoke(env, listOf(Str(value)))
                }
            }
        }
        return hit
    }

    /**
     * The handler of the element that reads [word] (onTap) or of the Input whose placeholder starts with [word]
     * (onSubmit, with [value]), found in this frame and run later: as a tap or a send lands after a feed read changed
     * state but before the tile is drawn again. Returns what it asked for when run.
     */
    fun drawnNow(
        nodes: List<WNode>,
        word: String,
        value: String? = null,
    ): () -> List<String> {
        var found: (() -> Unit)? = null
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (found != null) return@visit
                if (value == null && n.handlers["onTap"] != null && lines(listOf(n), env).joinToString(" ") == word) {
                    found = { n.handlers["onTap"]!!.run.invoke(env, emptyList()) }
                } else if (value != null && n.kind == "Input" && ((n.props["placeholder"]?.invoke(env) as? Str)?.v ?: "").startsWith(word)) {
                    found = { n.handlers["onSubmit"]!!.run.invoke(env, listOf(Str(value))) }
                }
            }
        }
        val run = found ?: error("nothing reads \"$word\"")
        return {
            actions.clear()
            budget.run { run() }
            actions.toList()
        }
    }

    /** The onChange of the Input whose placeholder starts with [placeholder], found in this frame and run later with [value]. */
    fun drawnChange(
        nodes: List<WNode>,
        placeholder: String,
        value: String,
    ): () -> Unit {
        var found: (() -> Unit)? = null
        budget.run {
            visit(nodes, Env.root(this)) { n, env ->
                if (found == null && n.kind == "Input" && ((n.props["placeholder"]?.invoke(env) as? Str)?.v ?: "").startsWith(placeholder)) {
                    found = { n.handlers["onChange"]!!.run.invoke(env, listOf(Str(value))) }
                }
            }
        }
        val run = found ?: error("no field asks \"$placeholder\"")
        return { budget.run { run() } }
    }

    /** The voice key's look in words, from the widget's `voice` source: the mic, bars that follow the voice, bars sweeping. */
    private fun voiceKeyWord(): String {
        val i = program.globals.indexOfFirst { it.name == "voice" }
        val f = (if (i >= 0) slots[i] as? Obj else null)?.fields ?: emptyMap()
        return when {
            f["available"]?.truthy == false -> "no mic"
            f["listening"]?.truthy == true -> "⏹ stop"
            f["busy"]?.truthy == true -> "…"
            else -> "🎤 speak"
        }
    }

    /** How many VoiceKey nodes the nodes show. */
    fun voiceKeys(nodes: List<WNode>): Int {
        var n = 0
        budget.run { visit(nodes, Env.root(this)) { e, _ -> if (e.kind == "VoiceKey") n++ } }
        return n
    }

    /** How many Inputs the nodes show. */
    fun inputs(nodes: List<WNode>): Int {
        var n = 0
        budget.run { visit(nodes, Env.root(this)) { e, _ -> if (e.kind == "Input") n++ } }
        return n
    }

    private fun visit(
        nodes: List<WNode>,
        env: Env,
        each: (WNode.Element, Env) -> Unit,
    ) {
        for (n in nodes) {
            when (n) {
                is WNode.Element -> {
                    each(n, env)
                    visit(n.children, env, each)
                }
                is WNode.If -> visit(if (n.cond(env).truthy) n.then else n.orElse, env, each)
                is WNode.For -> Builtins.iterable(n.list(env)).forEachIndexed { i, v -> visit(n.body, env.child(v, Num(i.toDouble())), each) }
                is WNode.Lets -> visit(n.children, env.lets(n.values), each)
                is WNode.Use -> visit(n.body, Env(this, Env.root(this), Array(n.args.size) { i -> { n.args[i](env) } }), each)
                is WNode.Draw -> {}
            }
        }
    }

    /** Every Text, in order, as the renderer walks it. */
    fun lines(
        nodes: List<WNode>,
        env: Env = Env.root(this),
    ): List<String> {
        settle()
        return ArrayList<String>().also { budget.run { walk(nodes, env, it) } }
    }

    /** The end of a horizontal drag of an element with onDragEnd, at the speed [vx] (what the handler reads as `vx`); the state `dragX` is the test's to set first. */
    fun dragEnd(
        nodes: List<WNode>,
        vx: Double,
    ) {
        settle()
        var hit = 0
        budget.run { visit(nodes, Env.root(this)) { n, env -> n.handlers["onDragEnd"]?.let { hit++; it.run.invoke(env, listOf(Num(vx), Num(0.0))) } } }
        assertTrue("$hit elements end a drag", hit >= 1)
    }

    private fun walk(
        nodes: List<WNode>,
        env: Env,
        out: MutableList<String>,
    ) {
        for (n in nodes) {
            when (n) {
                is WNode.Element -> {
                    if (n.kind == "Text") out += n.props["text"]?.invoke(env)?.let { (it as? Str)?.v ?: "$it" } ?: ""
                    // The voice key draws no text: this is what its look says (a mic, bars, bars sweeping), as words.
                    if (n.kind == "VoiceKey") out += voiceKeyWord()
                    walk(n.children, env, out)
                }
                is WNode.If -> walk(if (n.cond(env).truthy) n.then else n.orElse, env, out)
                is WNode.For -> Builtins.iterable(n.list(env)).forEachIndexed { i, v -> walk(n.body, env.child(v, Num(i.toDouble())), out) }
                is WNode.Lets -> walk(n.children, env.lets(n.values), out)
                is WNode.Use -> walk(n.body, Env(this, Env.root(this), Array(n.args.size) { i -> { n.args[i](env) } }), out)
                is WNode.Draw -> {}
            }
        }
    }
}
