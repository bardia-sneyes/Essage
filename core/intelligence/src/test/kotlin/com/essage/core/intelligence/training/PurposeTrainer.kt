package com.essage.core.intelligence.training

import com.essage.core.intelligence.AdsJudge
import com.essage.core.intelligence.MessagePurpose
import com.essage.core.intelligence.PurposeFeatures
import com.essage.core.intelligence.PurposeModel
import com.essage.core.intelligence.PurposeTraining
import com.essage.core.intelligence.TrainingExample
import com.essage.core.otp.OtpDetector
import java.io.File
import kotlin.math.ln
import kotlin.system.exitProcess

/**
 * Builds the shipped [PurposeModel] (`./gradlew :core:intelligence:trainPurposeModel`, see
 * `core/intelligence/training/README.md`).
 *
 * Arguments:
 * - `--data <file>`, any number: labelled texts, one per line, tab-separated:
 *   `purpose  sender  count  text` (`purpose` is a [MessagePurpose] name in lower case; `\n`, `\t`
 *   and `\\` escaped in the text).
 * - `--out <file>`: where to write the model. Left out, nothing is written.
 * - `--eval`: also cross-checks the model on senders it never saw (5 folds by sender) and prints
 *   how many texts people need each setting would hide, and how many ads it would catch.
 * - `--forbid <file>`: words (one per line) that must leave no trace: training stops if a text
 *   still contains one, and fails if the model has a word feature for one.
 * - `--min-senders <n>`: see [PurposeTraining.train].
 */
fun main(args: Array<String>) {
    val data = ArrayList<File>()
    var out: File? = null
    var eval = false
    var forbid: File? = null
    var minSenders = 3
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--data" -> data += File(args[++i])
            "--out" -> out = File(args[++i])
            "--eval" -> eval = true
            "--forbid" -> forbid = File(args[++i])
            "--min-senders" -> minSenders = args[++i].toInt()
            else -> fail("Unknown argument ${args[i]}")
        }
        i++
    }
    if (data.isEmpty()) fail("Give at least one --data file")
    val rows = data.flatMap { Row.read(it) }
    println("${rows.size} texts: " + rows.groupingBy { it.purpose }.eachCount().toSortedMap())

    val forbidden = forbid?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    for (word in forbidden) {
        val key = PurposeFeatures.clean(word)
        val hit = rows.indexOfFirst { key in PurposeFeatures.clean(it.text) }
        if (hit >= 0) fail("A text still contains a forbidden word (row ${hit + 1}); scrub the data first")
    }

    if (eval) evaluate(rows, minSenders)

    val model = PurposeTraining.train(rows.map { it.example() }, minSenders)
    println("Model: ${model.size} features")
    val leaked = forbidden.filter { model.knows(PurposeFeatures.wordFeature(it)) }
    if (leaked.isNotEmpty()) fail("The model knows ${leaked.size} forbidden word(s)")
    out?.let { file ->
        file.parentFile?.mkdirs()
        file.outputStream().use { model.write(it) }
        println("Wrote ${file.length() / 1024} KB to $file")
    }
}

private class Row(val purpose: MessagePurpose, val sender: String, val count: Int, val text: String, val seed: Boolean) {
    fun example() = TrainingExample(
        features = PurposeFeatures.of(text, sender),
        purpose = purpose,
        sender = sender,
        // A template sent many times counts a little more, not many times more.
        weight = 1f + 0.25f * ln(count.toFloat()),
    )

    companion object {
        fun read(file: File): List<Row> = file.readLines().mapIndexedNotNull { n, line ->
            if (line.isBlank() || line.startsWith("#")) return@mapIndexedNotNull null
            val parts = line.split('\t', limit = 4)
            if (parts.size != 4) fail("${file.name}:${n + 1}: expected 4 tab-separated fields")
            val purpose = MessagePurpose.entries.firstOrNull { it.name.equals(parts[0], ignoreCase = true) }
                ?: fail("${file.name}:${n + 1}: unknown purpose ${parts[0]}")
            Row(purpose, parts[1], parts[2].toIntOrNull() ?: 1, unescape(parts[3]), seed = file.name.startsWith("seed"))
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

/** Five folds by sender: every text is judged by a model that never saw its sender. Seed texts are always trained on. */
private fun evaluate(rows: List<Row>, minSenders: Int) {
    val folds = 5
    val guesses = arrayOfNulls<com.essage.core.intelligence.PurposeGuess>(rows.size)
    val foldOf = rows.map { Math.floorMod(PurposeFeatures.hash(it.sender), folds) }
    for (k in 0 until folds) {
        val train = rows.indices.filter { foldOf[it] != k || rows[it].seed }
        val model = PurposeTraining.train(train.map { rows[it].example() }, minSenders)
        for (n in rows.indices) {
            if (foldOf[n] == k && !rows[n].seed) guesses[n] = model.guess(rows[n].text, rows[n].sender)
        }
    }
    val judged = rows.indices.filter { guesses[it] != null }
    println("\nHeld-out texts: ${judged.size} (templates), ${judged.sumOf { rows[it].count }} (messages)")

    val confusion = Array(PurposeModel.CLASSES) { IntArray(PurposeModel.CLASSES) }
    for (n in judged) confusion[rows[n].purpose.ordinal][guesses[n]!!.purpose.ordinal]++
    println("Confusion (rows: label, columns: guess) " + MessagePurpose.entries.joinToString(" ") { it.name.take(5) })
    MessagePurpose.entries.forEach { p -> println("  %-12s %s".format(p.name, confusion[p.ordinal].joinToString(" ") { "%5d".format(it) })) }

    println("\nThreshold  needed-hidden(tpl/msg)  ads-caught(tpl/msg)  [guard and code checks on; coverage gate on]")
    val ads = judged.filter { rows[it].purpose == MessagePurpose.Marketing }
    val needed = judged.filter { rows[it].purpose != MessagePurpose.Marketing }
    for (t in listOf(0.5f, 0.6f, 0.7f, 0.75f, 0.8f, 0.9f)) {
        fun hidden(n: Int): Boolean {
            val g = guesses[n]!!
            val r = rows[n]
            if (g.known < AdsJudge.MIN_KNOWN || g.coverage < AdsJudge.MIN_COVERAGE) return false
            val otp = OtpDetector.detect(r.text, r.sender)
            if (otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD) return false
            if (AdsJudge.looksPersonalAccount(r.text)) return false
            return g.marketing >= t
        }
        val bad = needed.filter(::hidden)
        val caught = ads.filter(::hidden)
        println(
            "  %.2f      %3d / %4d                %3d of %d / %4d of %d   wrongly hidden: %s".format(
                t, bad.size, bad.sumOf { rows[it].count }, caught.size, ads.size, caught.sumOf { rows[it].count },
                ads.sumOf { rows[it].count },
                bad.joinToString(",") { "${rows[it].purpose.name.lowercase()}#${it + 1}" },
            ),
        )
    }
    val guard = ads.count { AdsJudge.looksPersonalAccount(rows[it].text) }
    val code = ads.count { r -> OtpDetector.detect(rows[r].text, rows[r].sender)?.let { it.confidence >= OtpDetector.POPUP_THRESHOLD } == true }
    val unknown = ads.count { guesses[it]!!.known < AdsJudge.MIN_KNOWN || guesses[it]!!.coverage < AdsJudge.MIN_COVERAGE }
    println("Ads let through by: the money/bill guard $guard, the code check $code, the coverage gate $unknown")
    println("Texts people need that the guard protects: " + needed.count { AdsJudge.looksPersonalAccount(rows[it].text) })
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
