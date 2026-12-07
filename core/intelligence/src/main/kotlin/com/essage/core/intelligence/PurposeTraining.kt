package com.essage.core.intelligence

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/** One labelled text for [PurposeTraining]. */
class TrainingExample(
    /** [PurposeFeatures.of] the text. */
    val features: IntArray,
    val purpose: MessagePurpose,
    /** Who sent it; a feature of real texts needs several different senders to be kept. */
    val sender: String,
    /** How much the example counts (a template seen many times can count a little more). */
    val weight: Float = 1f,
    /**
     * A made-up text (written for training, not received by anyone). Its features hold nobody's
     * data, so they are kept without the several-senders rule.
     */
    val invented: Boolean = false,
)

/**
 * Trains [PurposeModel] and [PersonalLayer]. Deterministic: the same examples always give the same
 * weights, so a model can be rebuilt and checked, and the phone's own layer is rebuilt from scratch
 * whenever the user teaches it something.
 */
object PurposeTraining {

    /**
     * How [train] works.
     *
     * @param minSenders a feature of real texts is kept only when at least this many different
     *  senders used it, so nothing one sender alone wrote (a name, an account number) ends up in
     *  the model.
     * @param minInvented a feature is also kept when at least this many made-up texts have it.
     * @param dim the network's numbers per feature; 0 (the default, and what ships) trains the
     *  linear part alone. With the network the model scored more ads but was far too sure of
     *  itself: texts people need came out at 0.99 too, so no threshold kept them all.
     * @param hidden the network's hidden units.
     * @param drop the share of a text's features left out on each pass, so the model doesn't lean
     *  on a few of them and copes with texts it only half knows.
     */
    class Settings(
        val minSenders: Int = 3,
        val minInvented: Int = 2,
        val epochs: Int = 30,
        val rate: Float = 0.3f,
        val l2: Float = 1e-3f,
        val dim: Int = 0,
        val hidden: Int = 0,
        val netRate: Float = 0.05f,
        val drop: Float = 0.2f,
        val balance: Float = 0.5f,
    )

    /** The features [examples] let a model keep, sorted; see [Settings.minSenders] and [Settings.minInvented]. */
    fun vocabulary(examples: List<TrainingExample>, minSenders: Int, minInvented: Int): IntArray {
        // (feature, sender) pairs of real texts, sorted: a feature's senders are then neighbours.
        val senderIds = HashMap<String, Int>()
        var realPairs = 0
        var inventedCount = 0
        for (e in examples) if (e.invented) inventedCount += e.features.size else realPairs += e.features.size
        val pairs = LongArray(realPairs)
        val made = IntArray(inventedCount)
        var p = 0
        var m = 0
        for (e in examples) {
            if (e.invented) {
                for (f in e.features) made[m++] = f
            } else {
                val id = senderIds.getOrPut(e.sender) { senderIds.size }
                for (f in e.features) pairs[p++] = (f.toLong() shl 32) or id.toLong()
            }
        }
        pairs.sort()
        made.sort()
        val kept = ArrayList<Int>()
        var i = 0
        while (i < pairs.size) {
            val f = (pairs[i] shr 32).toInt()
            var senders = 0
            var last = -1L
            while (i < pairs.size && (pairs[i] shr 32).toInt() == f) {
                if (pairs[i] != last) senders++
                last = pairs[i]
                i++
            }
            if (senders >= minSenders) kept += f
        }
        i = 0
        while (i < made.size) {
            val f = made[i]
            var count = 0
            while (i < made.size && made[i] == f) {
                count++
                i++
            }
            if (count >= minInvented) kept += f
        }
        return kept.distinct().toIntArray().also { it.sort() }
    }

    /** A linear [PurposeModel] with the old defaults; see [train]. */
    fun train(examples: List<TrainingExample>, minSenders: Int = 3, epochs: Int = 40): PurposeModel =
        train(examples, Settings(minSenders = minSenders, epochs = epochs, dim = 0, hidden = 0, drop = 0f))

    /**
     * A [PurposeModel] from [examples]: the linear part and the network are trained together, by
     * AdaGrad on the cross-entropy, one example at a time in a fixed shuffled order.
     */
    fun train(examples: List<TrainingExample>, settings: Settings): PurposeModel {
        val classes = PurposeModel.CLASSES
        val kept = vocabulary(examples, settings.minSenders, settings.minInvented)
        val index = HashMap<Int, Int>(kept.size * 2)
        kept.forEachIndexed { i, f -> index[f] = i }

        // Rare purposes count more, so the few codes don't drown in ads.
        val counts = FloatArray(classes)
        for (e in examples) counts[e.purpose.ordinal] += e.weight
        val classWeight = FloatArray(classes) { c -> if (counts[c] == 0f) 0f else (counts.max() / counts[c]).pow(settings.balance) }

        val random = Random(SEED)
        val dim = settings.dim
        val hidden = if (dim == 0) 0 else settings.hidden
        val w = FloatArray(kept.size * classes)
        val b = FloatArray(classes)
        val gw = FloatArray(w.size) { 1e-6f }
        val gb = FloatArray(classes) { 1e-6f }
        // The network. Vectors start small and random; so do the layers.
        val vectors = FloatArray(kept.size * dim) { (random.nextFloat() - 0.5f) * 0.2f }
        val gVectors = FloatArray(kept.size) { 1e-3f }
        val inner = FloatArray(hidden * dim) { (random.nextFloat() - 0.5f) * 2f / sqrt(maxOf(dim, 1).toFloat()) }
        val gInner = FloatArray(inner.size) { 1e-3f }
        val innerBias = FloatArray(hidden)
        val gInnerBias = FloatArray(hidden) { 1e-3f }
        val outer = FloatArray(classes * hidden) { (random.nextFloat() - 0.5f) * 2f / sqrt(maxOf(hidden, 1).toFloat()) }
        val gOuter = FloatArray(outer.size) { 1e-3f }

        val rows = examples.map { e -> e.features.asList().mapNotNull { index[it] }.toIntArray() }
        val order = examples.indices.toMutableList()
        val active = IntArray(rows.maxOfOrNull { it.size } ?: 0)
        val sum = FloatArray(dim)
        val act = FloatArray(hidden)
        val gAct = FloatArray(hidden)
        val gSum = FloatArray(dim)
        val logits = FloatArray(classes)
        val g = FloatArray(classes)
        val rate = settings.rate
        val netRate = settings.netRate
        val l2 = settings.l2
        repeat(settings.epochs) {
            order.shuffle(random)
            for (n in order) {
                val e = examples[n]
                val row = rows[n]
                var count = 0
                if (settings.drop > 0f) {
                    for (i in row) if (random.nextFloat() >= settings.drop) active[count++] = i
                } else {
                    row.copyInto(active)
                    count = row.size
                }
                val x = PurposeModel.scale(e.features.size)
                b.copyInto(logits)
                for (a in 0 until count) {
                    val base = active[a] * classes
                    for (c in 0 until classes) logits[c] += x * w[base + c]
                }
                if (dim > 0) {
                    sum.fill(0f)
                    for (a in 0 until count) {
                        val base = active[a] * dim
                        for (d in 0 until dim) sum[d] += vectors[base + d]
                    }
                    for (d in 0 until dim) sum[d] *= x
                    for (h in 0 until hidden) {
                        var v = innerBias[h]
                        val base = h * dim
                        for (d in 0 until dim) v += inner[base + d] * sum[d]
                        act[h] = if (v > 0f) v else 0f
                        if (v > 0f) for (c in 0 until classes) logits[c] += outer[c * hidden + h] * v
                    }
                }
                val prob = PurposeModel.softmax(logits)
                val k = e.weight * classWeight[e.purpose.ordinal]
                for (c in 0 until classes) g[c] = k * (prob[c] - if (c == e.purpose.ordinal) 1f else 0f)
                if (dim > 0) {
                    for (h in 0 until hidden) {
                        var gh = 0f
                        if (act[h] > 0f) {
                            for (c in 0 until classes) {
                                val j = c * hidden + h
                                gh += g[c] * outer[j]
                                val go = g[c] * act[h]
                                gOuter[j] += go * go
                                outer[j] -= netRate * go / sqrt(gOuter[j])
                            }
                        }
                        gAct[h] = gh
                    }
                    gSum.fill(0f)
                    for (h in 0 until hidden) {
                        val gh = gAct[h]
                        if (gh == 0f) continue
                        val base = h * dim
                        for (d in 0 until dim) {
                            gSum[d] += gh * inner[base + d]
                            val gi = gh * sum[d]
                            gInner[base + d] += gi * gi
                            inner[base + d] -= netRate * gi / sqrt(gInner[base + d])
                        }
                        gInnerBias[h] += gh * gh
                        innerBias[h] -= netRate * gh / sqrt(gInnerBias[h])
                    }
                    var square = 0f
                    for (d in 0 until dim) {
                        gSum[d] *= x
                        square += gSum[d] * gSum[d]
                    }
                    if (square > 0f) {
                        for (a in 0 until count) {
                            val i = active[a]
                            gVectors[i] += square
                            val step = netRate / sqrt(gVectors[i])
                            val base = i * dim
                            for (d in 0 until dim) vectors[base + d] -= step * gSum[d]
                        }
                    }
                }
                for (c in 0 until classes) {
                    val gc = g[c]
                    gb[c] += gc * gc
                    b[c] -= rate * gc / sqrt(gb[c])
                    val gx = gc * x
                    for (a in 0 until count) {
                        val j = active[a] * classes + c
                        val gi = gx + l2 * w[j]
                        gw[j] += gi * gi
                        w[j] -= rate * gi / sqrt(gw[j])
                    }
                }
            }
        }
        val net = if (dim == 0) null else PurposeModel.Net(dim, hidden, vectors, inner, innerBias, outer)
        return PurposeModel(kept, w, b, net)
    }

    private const val SEED = 20261208
}

/** One message the user judged: hide it ([hide]) or keep it. */
class Feedback(val features: IntArray, val hide: Boolean)

/**
 * What one phone learned from its owner's "Spam" and "Not spam": weights added to the ad
 * decision's margin, on the same features as [PurposeModel]. It has no bias of its own, so a text
 * it knows nothing about is judged as before. Rebuilt from all of the owner's feedback each time
 * ([train]), so "forget what I taught" is just an empty list. Immutable and thread-safe.
 */
class PersonalLayer private constructor(private val weights: Map<Int, Float>, val examples: Int) {

    val isEmpty: Boolean get() = weights.isEmpty()

    fun knows(feature: Int): Boolean = feature in weights

    /** What the owner's feedback adds to the margin for a text with these features. */
    fun margin(found: IntArray): Float {
        if (weights.isEmpty()) return 0f
        var sum = 0f
        for (f in found) sum += weights[f] ?: continue
        return sum * PurposeModel.scale(found.size)
    }

    companion object {
        val EMPTY = PersonalLayer(emptyMap(), 0)

        private const val EPOCHS = 60
        private const val RATE = 0.5f
        private const val L2 = 0.01f

        /**
         * Logistic regression on [feedback], with [offset] (the margin the shared model already
         * gives a text) as a fixed part of each prediction: the layer only learns what the shared
         * model gets wrong for this person.
         */
        fun train(feedback: List<Feedback>, offset: (IntArray) -> Float): PersonalLayer {
            if (feedback.isEmpty()) return EMPTY
            val w = HashMap<Int, Float>()
            val g = HashMap<Int, Float>()
            val offsets = feedback.map { offset(it.features).coerceIn(-6f, 6f) }
            val order = feedback.indices.toMutableList()
            val random = Random(feedback.size)
            repeat(EPOCHS) {
                order.shuffle(random)
                for (n in order) {
                    val e = feedback[n]
                    val x = PurposeModel.scale(e.features.size)
                    var z = offsets[n]
                    for (f in e.features) z += x * (w[f] ?: 0f)
                    val p = 1f / (1f + exp(-z))
                    val err = p - if (e.hide) 1f else 0f
                    for (f in e.features) {
                        val cur = w[f] ?: 0f
                        val gi = err * x + L2 * cur
                        val acc = (g[f] ?: 1e-6f) + gi * gi
                        g[f] = acc
                        w[f] = cur - RATE * gi / sqrt(acc)
                    }
                }
            }
            return PersonalLayer(w.filterValues { kotlin.math.abs(it) > 1e-4f }, feedback.size)
        }
    }
}
