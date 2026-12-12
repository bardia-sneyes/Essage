package com.essage.core.intelligence.training

import com.essage.core.intelligence.AdsJudge
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.MessagePurpose
import com.essage.core.intelligence.PurposeFeatures
import com.essage.core.intelligence.PurposeGuess
import com.essage.core.intelligence.PurposeModel
import com.essage.core.intelligence.PurposeTraining
import com.essage.core.intelligence.TrainingExample
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.ln
import kotlin.system.exitProcess

/**
 * Builds the shipped [PurposeModel] (`./gradlew :core:intelligence:trainPurposeModel`, see
 * `core/intelligence/training/README.md`).
 *
 * Arguments:
 * - `--data <file>`, any number: labelled real texts, one per line, tab-separated:
 *   `purpose  sender  count  text` (`purpose` is a [MessagePurpose] name in lower case; `\n`, `\t`
 *   and `\\` escaped in the text).
 * - `--made-up <file>`, any number: made-up texts in the same format (the seed set, synthetic
 *   texts). They are always trained on, never checked on, and their features are kept without the
 *   several-senders rule, since they hold nobody's data.
 * - `--masked <file>`, any number: real texts from a public set whose numbers, links and names were
 *   masked and whose senders are unknown: `purpose  group  lines  text`. Texts of one `group` are
 *   near copies and stay in one fold, like one sender's; `lines` is 0 when the set lost the text's
 *   line breaks. What the set doesn't know (who sent it, how it was laid out, how long its numbers
 *   were) is left out of the features instead of being guessed.
 * - `--out <file>`: where to write the model. Left out, nothing is written.
 * - `--eval`: also cross-checks the model on senders it never saw (5 folds by sender, real texts
 *   only) and prints how many texts people need each setting would hide, and how many ads it
 *   would catch, with every protection in [AdsJudge] on.
 * - `--probes <file>`: texts the finished model must get right ([Probe]). With one wrong, nothing is
 *   written. With `--eval`, nothing is written either when the check on held-out texts is past
 *   [Limits].
 * - `--forbid <file>`: words (one per line) that must leave no trace: training stops if a text
 *   still contains one, and fails if the model has a word feature for one.
 * - `--min-senders <n>`: see [PurposeTraining.Settings].
 */
fun main(args: Array<String>) {
    val data = ArrayList<File>()
    val madeUp = ArrayList<File>()
    val masked = ArrayList<File>()
    var out: File? = null
    var eval = false
    var forbid: File? = null
    var probes: File? = null
    var i = 0
    val set = HashMap<String, String>()
    while (i < args.size) {
        when (args[i]) {
            "--data" -> data += File(args[++i])
            "--made-up" -> madeUp += File(args[++i])
            "--masked" -> masked += File(args[++i])
            "--out" -> out = File(args[++i])
            "--eval" -> eval = true
            "--forbid" -> forbid = File(args[++i])
            "--probes" -> probes = File(args[++i])
            "--min-senders" -> set["minSenders"] = args[++i]
            "--set" -> args[++i].split(',').forEach { kv -> set[kv.substringBefore('=')] = kv.substringAfter('=') }
            else -> fail("Unknown argument ${args[i]}")
        }
        i++
    }
    if (data.isEmpty() && madeUp.isEmpty()) fail("Give at least one --data or --made-up file")
    fun f(key: String, default: Float) = set[key]?.toFloat() ?: default
    fun n(key: String, default: Int) = set[key]?.toInt() ?: default
    val d = PurposeTraining.Settings()
    val settings = PurposeTraining.Settings(
        minSenders = n("minSenders", d.minSenders),
        minInvented = n("minInvented", d.minInvented),
        epochs = n("epochs", d.epochs),
        rate = f("rate", d.rate),
        l2 = f("l2", d.l2),
        dim = n("dim", d.dim),
        hidden = n("hidden", d.hidden),
        netRate = f("netRate", d.netRate),
        drop = f("drop", d.drop),
        balance = f("balance", d.balance),
    )
    Row.madeUpWeight = f("madeUpWeight", Row.madeUpWeight)
    Row.maskedWeight = f("maskedWeight", Row.maskedWeight)
    val rows = data.flatMap { Row.read(it, Source.Real) } + madeUp.flatMap { Row.read(it, Source.MadeUp) } + masked.flatMap { Row.read(it, Source.Masked) }
    for (source in Source.entries) {
        val of = rows.filter { it.source == source }
        println("${of.size} ${source.label} texts: " + of.groupingBy { it.purpose }.eachCount().toSortedMap())
    }

    val forbidden = forbid?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    for (word in forbidden) {
        val key = PurposeFeatures.clean(word)
        val hit = rows.indexOfFirst { key in PurposeFeatures.clean(it.text) }
        if (hit >= 0) fail("A text still contains a forbidden word (row ${hit + 1}); scrub the data first")
    }

    val examples = rows.map { it.example() }
    val past = if (eval) evaluate(rows, examples, settings) else emptyList()
    if (past.isNotEmpty()) {
        past.forEach { println("PAST A LIMIT: $it") }
        if (out != null) fail("Not written: worse than a model may be")
    }
    if (out == null && eval) return

    val started = System.nanoTime()
    val model = PurposeTraining.train(examples.filter { it.weight > 0f }, settings).stored()
    println("Model: ${model.size} features, trained in ${(System.nanoTime() - started) / 1_000_000_000} s")
    val leaked = forbidden.filter { model.knows(PurposeFeatures.wordFeature(it)) }
    if (leaked.isNotEmpty()) fail("The model knows ${leaked.size} forbidden word(s)")
    probes?.let { file ->
        val all = Probe.read(file)
        val wrong = all.filter { !it.passes(model) }
        println("Probes: ${all.size - wrong.size} of ${all.size} right")
        wrong.forEach { println("  WRONG, should ${if (it.hide) "hide" else "keep"} (${"%.2f".format(model.guess(it.text, it.sender).marketing)}): ${it.text.take(90)}") }
        if (wrong.isNotEmpty()) fail("Not written: a probe is wrong")
    }
    out?.let { file ->
        file.parentFile?.mkdirs()
        file.outputStream().use { model.write(it) }
        println("Wrote ${file.length() / 1024} KB to $file")
    }
}

/** One line of `probes.tsv`: a made-up text, and whether "All ads" must hide it. */
internal class Probe(val hide: Boolean, val sender: String, val text: String) {
    fun passes(model: PurposeModel): Boolean = hide == (AdsJudge.hides(MessageInput(text, sender), AdsJudge.THRESHOLD_ALL, model) != null)

    companion object {
        fun read(file: File): List<Probe> = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            val (expected, sender, text) = line.split('\t', limit = 3)
            require(expected == "keep" || expected == "hide") { "keep or hide, not $expected" }
            Probe(expected == "hide", sender, text)
        }
    }
}

/**
 * The worst a model may do on held-out texts under "All ads" and still ship: the share of texts
 * people need that it hides, and the share of ads it catches.
 */
private enum class Limits(val source: Source, val hidden: Double, val caught: Double) {
    OwnTexts(Source.Real, hidden = 0.005, caught = 0.90),

    /** Harder to judge: the set doesn't say who sent a text, and its numbers are stand-ins. */
    PublicSet(Source.Masked, hidden = 0.035, caught = 0.88),
}

private enum class Source(val label: String) { Real("real"), MadeUp("made-up"), Masked("masked") }

private class Row(val purpose: MessagePurpose, val sender: String, val count: Int, val text: String, val source: Source, private val lines: Boolean) {
    val features: IntArray by lazy {
        if (source != Source.Masked) return@lazy PurposeFeatures.of(text, sender)
        PurposeFeatures.of(text, null).filterNot { it in UNKNOWN || (!lines && it in LINES) }.toIntArray()
    }

    /** Who a masked text is judged as coming from: people write from mobile numbers, the rest from bulk lines. */
    val judgedSender: String
        get() = if (source != Source.Masked) sender else if (purpose == MessagePurpose.Personal) "+989121230001" else "+98300012345"

    fun example() = TrainingExample(
        features = features,
        purpose = purpose,
        sender = sender,
        weight = when (source) {
            // A template sent many times counts a little more, not many times more.
            Source.Real -> 1f + 0.25f * ln(count.toFloat())
            Source.MadeUp -> madeUpWeight
            Source.Masked -> maskedWeight
        },
        invented = source == Source.MadeUp,
    )

    companion object {
        /** How much one made-up text counts next to a real one. */
        var madeUpWeight = 0.5f

        /** The same for a masked one; with 0 they are only checked on, to see what they would add. */
        var maskedWeight = 0.5f

        /** What masking took away: who sent it, and how long the numbers were. */
        private val UNKNOWN = (listOf("m:sender=Unknown") + listOf("short", "code", "long", "longer", "none", "many").map { "m:digits=$it" })
            .mapTo(HashSet()) { PurposeFeatures.hash(it) }
        private val LINES = listOf("one", "few", "some", "many").mapTo(HashSet()) { PurposeFeatures.hash("m:lines=$it") }

        fun read(file: File, source: Source): List<Row> = file.readLines().mapIndexedNotNull { n, line ->
            if (line.isBlank() || line.startsWith("#")) return@mapIndexedNotNull null
            val parts = line.split('\t', limit = 4)
            if (parts.size != 4) fail("${file.name}:${n + 1}: expected 4 tab-separated fields")
            val purpose = MessagePurpose.entries.firstOrNull { it.name.equals(parts[0], ignoreCase = true) }
                ?: fail("${file.name}:${n + 1}: unknown purpose ${parts[0]}")
            val masked = source == Source.Masked
            Row(purpose, parts[1], if (masked) 1 else parts[2].toIntOrNull() ?: 1, unescape(parts[3]), source, lines = !masked || parts[2] != "0")
        }

        private fun unescape(s: String): String {
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        else -> sb.append(s[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}

/**
 * Five folds by sender: every real text is judged by a model that never saw its sender, and
 * judged the way the app does it ([AdsJudge.hides]). Made-up texts are always trained on. Masked
 * texts are held out the same way, by group, and reported apart.
 */
private fun evaluate(rows: List<Row>, examples: List<TrainingExample>, settings: PurposeTraining.Settings): List<String> {
    val folds = 5
    val foldOf = rows.map { if (it.source == Source.MadeUp) -1 else Math.floorMod(PurposeFeatures.hash(it.sender), folds) }
    val pool = Executors.newFixedThreadPool(folds)
    val models = (0 until folds).map { k ->
        pool.submit(Callable { PurposeTraining.train(examples.filterIndexed { n, e -> foldOf[n] != k && e.weight > 0f }, settings).stored() })
    }.map { it.get() }
    pool.shutdown()
    return Limits.entries.mapNotNull { limits ->
        val judged = rows.indices.filter { rows[it].source == limits.source }
        if (judged.isEmpty()) null else report(limits, rows, judged) { models[foldOf[it]] }
    }
}

/** Prints how the models do on [judged]; what it says back is which of [limits] they are past, or null. */
private fun report(limits: Limits, rows: List<Row>, judged: List<Int>, trainedWithout: (Int) -> PurposeModel): String? {
    val source = limits.source
    val modelOf = HashMap<Int, PurposeModel>()
    val guesses = HashMap<Int, PurposeGuess>()
    for (n in judged) {
        val model = trainedWithout(n)
        modelOf[n] = model
        // As the app sees it, sender and all.
        guesses[n] = model.guess(if (source == Source.Masked) PurposeFeatures.of(rows[n].text, rows[n].judgedSender) else rows[n].features)
    }
    println("\n=== Held-out ${source.label} texts: ${judged.size} (templates), ${judged.sumOf { rows[it].count }} (messages); models of ${modelOf.values.distinct().map { it.size }} features")

    val confusion = Array(PurposeModel.CLASSES) { IntArray(PurposeModel.CLASSES) }
    for (n in judged) confusion[rows[n].purpose.ordinal][guesses[n]!!.purpose.ordinal]++
    println("Confusion (rows: label, columns: guess) " + MessagePurpose.entries.joinToString(" ") { it.name.take(5) })
    MessagePurpose.entries.forEach { p -> println("  %-12s %s".format(p.name, confusion[p.ordinal].joinToString(" ") { "%5d".format(it) })) }

    val ads = judged.filter { rows[it].purpose == MessagePurpose.Marketing }
    val needed = judged.filter { rows[it].purpose != MessagePurpose.Marketing }
    fun messages(of: List<Int>) = of.sumOf { rows[it].count }
    fun report(name: String, hidden: (Int) -> Boolean) {
        val bad = needed.filter(hidden)
        val caught = ads.filter(hidden)
        println(
            "  %-10s %3d / %4d                %3d of %d (%.1f%%) / %4d of %d (%.1f%%)   wrongly hidden: %s".format(
                name, bad.size, messages(bad), caught.size, ads.size, 100.0 * caught.size / ads.size.coerceAtLeast(1), messages(caught),
                messages(ads), 100.0 * messages(caught) / messages(ads).coerceAtLeast(1),
                if (bad.size > MAX_LISTED) {
                    bad.groupingBy { rows[it].purpose }.eachCount().toString()
                } else {
                    bad.joinToString(",") { "${rows[it].purpose.name.lowercase()}#${it + 1}" }
                },
            ),
        )
    }
    fun judge(n: Int, threshold: Float) = AdsJudge.hides(MessageInput(rows[n].text, rows[n].judgedSender), threshold, modelOf[n]) != null
    println("\nSetting    needed-hidden(tpl/msg)  ads-caught(tpl/msg)  [as the app decides: every protection on]")
    report("All") { judge(it, AdsJudge.THRESHOLD_ALL) }
    report("Balanced") { judge(it, AdsJudge.THRESHOLD_BALANCED) }
    println("Other thresholds, as the app would decide with them:")
    for (t in listOf(0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f, 0.85f, 0.9f, 0.95f, 0.98f)) report("%.2f".format(t)) { judge(it, t) }
    println("The model alone, with no protection:")
    for (t in listOf(0.5f, 0.7f, 0.8f, 0.9f, 0.95f)) report("%.2f".format(t)) { guesses[it]!!.marketing >= t }
    // The best each budget of mistakes can buy: the threshold just above the (k+1)th worst needed text.
    fun score(n: Int): Float = if (judge(n, 0.0001f)) guesses[n]!!.marketing else -1f
    val worst = needed.map(::score).sortedDescending()
    val adScores = ads.map(::score)
    println(
        "FRONTIER " + listOf(0, 1, 2, 4, 8).joinToString("  ") { k ->
            val t = worst.getOrElse(k) { -1f }
            val caught = ads.indices.filter { adScores[it] > t && adScores[it] >= 0f }
            "<=%d: %d (%.1f%%, msg %.1f%%, t>%.3f)".format(k, caught.size, 100.0 * caught.size / ads.size, 100.0 * caught.sumOf { rows[ads[it]].count } / messages(ads), t)
        },
    )
    val missed = ads.filter { !judge(it, AdsJudge.THRESHOLD_ALL) }
    println("Ads missed by All: ${missed.size} " + missed.take(MAX_LISTED).joinToString(",") { "#${it + 1}" })
    println("  of which the model itself is sure of: " + missed.count { guesses[it]!!.marketing >= AdsJudge.THRESHOLD_ALL })

    System.getenv("PURPOSE_DUMP")?.let { path ->
        File("$path.${source.label}").printWriter().use { w ->
            for (n in judged) {
                val g = guesses[n]!!
                w.println(
                    listOf(
                        n, rows[n].purpose.name.lowercase(), g.purpose.name.lowercase(), "%.4f".format(g.marketing), g.known, "%.2f".format(g.coverage),
                        judge(n, AdsJudge.THRESHOLD_ALL), rows[n].count, g.probabilities.joinToString(" ") { "%.3f".format(it) },
                    ).joinToString("\t"),
                )
            }
        }
    }
    val hidden = needed.count { judge(it, AdsJudge.THRESHOLD_ALL) }.toDouble() / needed.size.coerceAtLeast(1)
    val caught = 1 - missed.size.toDouble() / ads.size.coerceAtLeast(1)
    return if (hidden <= limits.hidden && caught >= limits.caught) {
        null
    } else {
        "${source.label} texts: hides %.1f%% of needed (at most %.1f%%), catches %.1f%% of ads (at least %.1f%%)"
            .format(100 * hidden, 100 * limits.hidden, 100 * caught, 100 * limits.caught)
    }
}

/** More rows than this are counted, not listed. */
private const val MAX_LISTED = 40

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
