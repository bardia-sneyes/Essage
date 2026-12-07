package com.essage.core.intelligence

import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.random.Random

/** One labelled text for [PurposeTraining]. */
class TrainingExample(
    /** [PurposeFeatures.of] the text. */
    val features: IntArray,
    val purpose: MessagePurpose,
    /** Who sent it; a feature needs several different senders to be kept. */
    val sender: String,
    /** How much the example counts (a template seen many times can count a little more). */
    val weight: Float = 1f,
)

/**
 * Trains [PurposeModel] and [PersonalLayer]. Deterministic: the same examples always give the same
 * weights, so a model can be rebuilt and checked, and the phone's own layer is rebuilt from scratch
 * whenever the user teaches it something.
 */
object PurposeTraining {

    /**
     * A [PurposeModel] from [examples]: multinomial logistic regression, AdaGrad, L2.
     *
     * @param minSenders a feature is kept only when at least this many different senders used it,
     *  so nothing one sender alone wrote (a name, an account number) ends up in the model.
     */
    fun train(
        examples: List<TrainingExample>,
        minSenders: Int = 3,
        epochs: Int = 40,
        rate: Float = 0.4f,
        l2: Float = 1e-4f,
    ): PurposeModel {
        val classes = PurposeModel.CLASSES
        val senders = HashMap<Int, MutableSet<String>>()
        for (e in examples) for (f in e.features) senders.getOrPut(f) { HashSet() } += e.sender
        val kept = senders.filterValues { it.size >= minSenders }.keys.toIntArray().also { it.sort() }
        val index = HashMap<Int, Int>(kept.size * 2)
        kept.forEachIndexed { i, f -> index[f] = i }

        // Rare purposes count more, so the few codes don't drown in ads.
        val counts = FloatArray(classes)
        for (e in examples) counts[e.purpose.ordinal] += e.weight
        val classWeight = FloatArray(classes) { c -> if (counts[c] == 0f) 0f else sqrt(counts.max() / counts[c]) }

        val w = FloatArray(kept.size * classes)
        val b = FloatArray(classes)
        val gw = FloatArray(w.size) { 1e-6f }
        val gb = FloatArray(classes) { 1e-6f }
        val rows = examples.map { e -> e.features.asList().mapNotNull { index[it] }.toIntArray() }
        val order = examples.indices.toMutableList()
        val random = Random(SEED)
        repeat(epochs) {
            order.shuffle(random)
            for (n in order) {
                val e = examples[n]
                val row = rows[n]
                val x = PurposeModel.scale(e.features.size)
                val logits = b.copyOf()
                for (i in row) for (c in 0 until classes) logits[c] += x * w[i * classes + c]
                val p = PurposeModel.softmax(logits)
                val k = e.weight * classWeight[e.purpose.ordinal]
                for (c in 0 until classes) {
                    val g = k * (p[c] - if (c == e.purpose.ordinal) 1f else 0f)
                    gb[c] += g * g
                    b[c] -= rate * g / sqrt(gb[c])
                    for (i in row) {
                        val j = i * classes + c
                        val gi = g * x + l2 * w[j]
                        gw[j] += gi * gi
                        w[j] -= rate * gi / sqrt(gw[j])
                    }
                }
            }
        }
        return PurposeModel(kept, w, b)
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
