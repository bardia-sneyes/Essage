package com.essage.core.intelligence

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What a text is for. Everything but [Marketing] is something people need to see. */
enum class MessagePurpose {
    /** Written by a person, as a conversation. */
    Personal,

    /** A one-time code or password. */
    Otp,

    /** Money that moved: a debit, credit, purchase or payment receipt. */
    Transaction,

    /** The person's own account or obligation: a bill, due date, balance, activation, confirmation. */
    Account,

    /** A parcel or courier update. */
    Delivery,

    /** A public announcement that sells nothing: government, police, outage, safety warning. */
    Notice,

    /** Ads, discounts, gifts, prize draws, offers, campaigns. */
    Marketing,
}

/** [PurposeModel]'s reading of one text. */
class PurposeGuess(
    /** One probability per [MessagePurpose], in its order. */
    val probabilities: FloatArray,
    /** How many of the text's features the model has weights for. */
    val known: Int,
    /** How many features the text has. */
    val total: Int,
) {
    val purpose: MessagePurpose get() = MessagePurpose.entries[probabilities.indices.maxBy { probabilities[it] }]

    val marketing: Float get() = probabilities[MessagePurpose.Marketing.ordinal]

    /** The share of the text the model has seen before; a low value means it is guessing. */
    val coverage: Float get() = if (total == 0) 0f else known.toFloat() / total
}

/**
 * A small text classifier that tells what a message is for ([MessagePurpose]): a linear model
 * (multinomial logistic regression) over [PurposeFeatures]. Stored sparsely: only features seen
 * from several senders in training have weights, eight bits each. Immutable and thread-safe.
 *
 * It is trained off the phone by `PurposeTrainer` (see `core/intelligence/training/README.md`)
 * and shipped as a resource; [bundled] loads it once.
 */
class PurposeModel(
    /** Feature hashes, sorted ascending. */
    private val features: IntArray,
    /** Per feature, one weight per purpose, purpose-major within a feature: `weights[f * C + c]`. */
    private val weights: FloatArray,
    private val bias: FloatArray,
) {
    init {
        require(bias.size == CLASSES && weights.size == features.size * CLASSES)
    }

    val size: Int get() = features.size

    /** Whether the model has a weight for [feature]. */
    fun knows(feature: Int): Boolean = features.binarySearch(feature) >= 0

    fun guess(body: String, sender: String?): PurposeGuess = guess(PurposeFeatures.of(body, sender))

    fun guess(found: IntArray): PurposeGuess {
        val logits = bias.copyOf()
        var known = 0
        val x = scale(found.size)
        for (f in found) {
            val i = features.binarySearch(f)
            if (i < 0) continue
            known++
            val base = i * CLASSES
            for (c in 0 until CLASSES) logits[c] += x * weights[base + c]
        }
        return PurposeGuess(softmax(logits), known, found.size)
    }

    /** Writes the model in the format [read] takes. */
    fun write(out: OutputStream) {
        val data = DataOutputStream(out)
        data.writeInt(MAGIC)
        data.writeInt(VERSION)
        data.writeInt(CLASSES)
        data.writeInt(features.size)
        bias.forEach(data::writeFloat)
        // One scale per purpose, so each column uses all eight bits.
        val scales = FloatArray(CLASSES) { c ->
            var max = 0f
            for (i in features.indices) max = maxOf(max, abs(weights[i * CLASSES + c]))
            if (max == 0f) 1f else max / 127f
        }
        scales.forEach(data::writeFloat)
        features.forEach(data::writeInt)
        for (i in features.indices) {
            for (c in 0 until CLASSES) data.writeByte((weights[i * CLASSES + c] / scales[c]).roundToInt().coerceIn(-127, 127))
        }
        data.flush()
    }

    companion object {
        val CLASSES = MessagePurpose.entries.size
        private const val MAGIC = 0x45504D31 // "EPM1"
        private const val VERSION = 1
        private const val RESOURCE = "/com/essage/core/intelligence/purpose.model"

        /** The model shipped with the app, read once on first use; null when it is missing or unreadable. */
        val bundled: PurposeModel? by lazy {
            try {
                PurposeModel::class.java.getResourceAsStream(RESOURCE)?.use { read(it) }
            } catch (e: Exception) {
                null
            }
        }

        fun read(input: InputStream): PurposeModel {
            val data = DataInputStream(input.buffered())
            require(data.readInt() == MAGIC) { "Not a purpose model" }
            require(data.readInt() == VERSION) { "Unknown purpose model version" }
            require(data.readInt() == CLASSES) { "The model knows other purposes" }
            val n = data.readInt()
            val bias = FloatArray(CLASSES) { data.readFloat() }
            val scales = FloatArray(CLASSES) { data.readFloat() }
            val features = IntArray(n) { data.readInt() }
            val weights = FloatArray(n * CLASSES)
            for (i in 0 until n) {
                for (c in 0 until CLASSES) weights[i * CLASSES + c] = data.readByte() * scales[c]
            }
            return PurposeModel(features, weights, bias)
        }

        /**
         * The value every present feature has: one over the square root of how many the text has,
         * so a long text doesn't outvote a short one, and unknown features dilute the known ones.
         */
        fun scale(count: Int): Float = if (count == 0) 0f else 1f / sqrt(count.toFloat())

        fun softmax(logits: FloatArray): FloatArray {
            val max = logits.max()
            val e = FloatArray(logits.size) { exp(logits[it] - max) }
            val sum = e.sum()
            for (i in e.indices) e[i] /= sum
            return e
        }

        fun logit(p: Float): Float {
            val q = p.coerceIn(1e-6f, 1 - 1e-6f)
            return ln(q / (1 - q))
        }
    }
}
