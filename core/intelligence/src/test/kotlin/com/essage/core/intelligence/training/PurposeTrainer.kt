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
 * - `--out <file>`: where to write the model. Left out, nothing is written.
 * - `--eval`: also cross-checks the model on senders it never saw (5 folds by sender, real texts
 *   only) and prints how many texts people need each setting would hide, and how many ads it
 *   would catch, with every protection in [AdsJudge] on.
 * - `--forbid <file>`: words (one per line) that must leave no trace: training stops if a text
 *   still contains one, and fails if the model has a word feature for one.
 * - `--min-senders <n>`: see [PurposeTraining.Settings].
 */
fun main(args: Array<String>) {
    val data = ArrayList<File>()
    val madeUp = ArrayList<File>()
    var out: File? = null
    var eval = false
    var forbid: File? = null
    var i = 0
    val set = HashMap<String, String>()
    while (i < args.size) {
        when (args[i]) {
            "--data" -> data += File(args[++i])
            "--made-up" -> madeUp += File(args[++i])
            "--out" -> out = File(args[++i])
            "--eval" -> eval = true
            "--forbid" -> forbid = File(args[++i])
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
    val rows = data.flatMap { Row.read(it, madeUp = false) } + madeUp.flatMap { Row.read(it, madeUp = true) }
    println("${rows.count { !it.madeUp }} real texts: " + rows.filter { !it.madeUp }.groupingBy { it.purpose }.eachCount().toSortedMap())
    println("${rows.count { it.madeUp }} made-up texts: " + rows.filter { it.madeUp }.groupingBy { it.purpose }.eachCount().toSortedMap())

    val forbidden = forbid?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    for (word in forbidden) {
        val key = PurposeFeatures.clean(word)
        val hit = rows.indexOfFirst { key in PurposeFeatures.clean(it.text) }
        if (hit >= 0) fail("A text still contains a forbidden word (row ${hit + 1}); scrub the data first")
    }

    val examples = rows.map { it.example() }
    if (eval) evaluate(rows, examples, settings)
    if (out == null && eval) return

    val started = System.nanoTime()
    val model = PurposeTraining.train(examples, settings).stored()
    println("Model: ${model.size} features, trained in ${(System.nanoTime() - started) / 1_000_000_000} s")
    val leaked = forbidden.filter { model.knows(PurposeFeatures.wordFeature(it)) }
    if (leaked.isNotEmpty()) fail("The model knows ${leaked.size} forbidden word(s)")
    out?.let { file ->
        file.parentFile?.mkdirs()
        file.outputStream().use { model.write(it) }
        println("Wrote ${file.length() / 1024} KB to $file")
    }
}

private class Row(val purpose: MessagePurpose, val sender: String, val count: Int, val text: String, val madeUp: Boolean) {
    val features: IntArray by lazy { PurposeFeatures.of(text, sender) }

    fun example() = TrainingExample(
        features = features,
        purpose = purpose,
        sender = sender,
        // A template sent many times counts a little more, not many times more.
        weight = if (madeUp) madeUpWeight else 1f + 0.25f * ln(count.toFloat()),
        invented = madeUp,
    )

    companion object {
        /** How much one made-up text counts next to a real one. */
        var madeUpWeight = 0.5f

        fun read(file: File, madeUp: Boolean): List<Row> = file.readLines().mapIndexedNotNull { n, line ->
            if (line.isBlank() || line.startsWith("#")) return@mapIndexedNotNull null
            val parts = line.split('\t', limit = 4)
            if (parts.size != 4) fail("${file.name}:${n + 1}: expected 4 tab-separated fields")
            val purpose = MessagePurpose.entries.firstOrNull { it.name.equals(parts[0], ignoreCase = true) }
                ?: fail("${file.name}:${n + 1}: unknown purpose ${parts[0]}")
            Row(purpose, parts[1], parts[2].toIntOrNull() ?: 1, unescape(parts[3]), madeUp)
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
 * judged the way the app does it ([AdsJudge.hides]). Made-up texts are always trained on.
 */
private fun evaluate(rows: List<Row>, examples: List<TrainingExample>, settings: PurposeTraining.Settings) {
    val folds = 5
    val foldOf = rows.map { if (it.madeUp) -1 else Math.floorMod(PurposeFeatures.hash(it.sender), folds) }
    val pool = Executors.newFixedThreadPool(folds)
    val models = (0 until folds).map { k ->
        pool.submit(Callable { PurposeTraining.train(examples.filterIndexed { n, _ -> foldOf[n] != k }, settings).stored() })
    }.map { it.get() }
    pool.shutdown()
    val judged = rows.indices.filter { !rows[it].madeUp }
    val modelOf = HashMap<Int, PurposeModel>()
    val guesses = HashMap<Int, PurposeGuess>()
    for (n in judged) {
        modelOf[n] = models[foldOf[n]]
        guesses[n] = models[foldOf[n]].guess(rows[n].features)
    }
    println("\nHeld-out texts: ${judged.size} (templates), ${judged.sumOf { rows[it].count }} (messages); models of ${models.map { it.size }} features")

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
                bad.joinToString(",") { "${rows[it].purpose.name.lowercase()}#${it + 1}" },
            ),
        )
    }
    fun judge(n: Int, threshold: Float) = AdsJudge.hides(MessageInput(rows[n].text, rows[n].sender), threshold, modelOf[n]) != null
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
    println("Ads missed by All: " + missed.joinToString(",") { "#${it + 1}" })
    println("  of which the model itself is sure of: " + missed.count { guesses[it]!!.marketing >= AdsJudge.THRESHOLD_ALL })

    System.getenv("PURPOSE_DUMP")?.let { path ->
        File(path).printWriter().use { w ->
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
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
