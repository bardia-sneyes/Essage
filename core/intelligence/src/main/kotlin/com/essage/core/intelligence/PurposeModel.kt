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
 * The text classifier that tells what a message is for ([MessagePurpose]), over [PurposeFeatures].
 * The shipped model is the linear part alone; the trainer can add the network (see
 * [PurposeTraining.Settings.dim]). Two parts are added together:
 * - a linear part (multinomial logistic regression): one weight per feature and purpose;
 * - a small network: each feature has a short vector, the vectors of a text are summed, and one
 *   hidden layer reads the sum. It sees combinations the linear part cannot ("a greeting" from
 *   "a public body").
 *
 * Only features seen from several senders in training, or in made-up training texts, have weights;
 * every other feature of a text is unknown to the model. Stored with eight bits per weight.
 * Immutable and thread-safe.
 *
 * It is trained off the phone by `PurposeTrainer` (see `core/intelligence/training/README.md`)
 * and shipped as a resource; [bundled] loads it once.
 */
class PurposeModel internal constructor(
    /** Feature hashes, sorted ascending. */
    private val features: IntArray,
    /** Per feature, one weight per purpose: `weights[f * CLASSES + c]`. */
    private val weights: FloatArray,
    private val bias: FloatArray,
    /** The network, or null for a linear model. */
    private val net: Net?,
) {
    /** The small network: [dim] numbers per feature, [hidden] units. */
    internal class Net(
        val dim: Int,
        val hidden: Int,
        /** `vectors[f * dim + d]`. */
        val vectors: FloatArray,
        /** `inner[h * dim + d]`. */
        val inner: FloatArray,
        val innerBias: FloatArray,
        /** `outer[c * hidden + h]`. */
        val outer: FloatArray,
    )

    /** Open addressing over [features]: a slot holds a feature's index, or -1. */
    private val slots: IntArray
    private val mask: Int

    init {
        require(bias.size == CLASSES && weights.size == features.size * CLASSES)
        net?.let {
            require(it.vectors.size == features.size * it.dim && it.inner.size == it.hidden * it.dim)
            require(it.innerBias.size == it.hidden && it.outer.size == CLASSES * it.hidden)
        }
        var size = 16
        while (size < features.size * 2) size = size shl 1
        mask = size - 1
        slots = IntArray(size) { -1 }
        for (i in features.indices) {
            var at = slot(features[i])
            while (slots[at] >= 0) at = (at + 1) and mask
            slots[at] = i
        }
    }

    private fun slot(feature: Int): Int = ((feature * -0x61c88647) ushr 7) and mask

    /** Where [feature]'s weights are, or -1 when the model has none for it. */
    private fun indexOf(feature: Int): Int {
        var at = slot(feature)
        while (true) {
            val i = slots[at]
            if (i < 0) return -1
            if (features[i] == feature) return i
            at = (at + 1) and mask
        }
    }

    val size: Int get() = features.size

    /** Whether the model has a weight for [feature]. */
    fun knows(feature: Int): Boolean = indexOf(feature) >= 0

    fun guess(body: String, sender: String?): PurposeGuess = guess(PurposeFeatures.of(body, sender))

    fun guess(found: IntArray): PurposeGuess {
        val logits = bias.copyOf()
        var known = 0
        val x = scale(found.size)
        val net = net
        val dim = net?.dim ?: 0
        val sum = FloatArray(dim)
        for (f in found) {
            val i = indexOf(f)
            if (i < 0) continue
            known++
            val base = i * CLASSES
            for (c in 0 until CLASSES) logits[c] += x * weights[base + c]
            if (net != null) {
                val v = i * dim
                for (d in 0 until dim) sum[d] += net.vectors[v + d]
            }
        }
        if (net != null) {
            for (d in 0 until dim) sum[d] *= x
            for (h in 0 until net.hidden) {
                var a = net.innerBias[h]
                val row = h * dim
                for (d in 0 until dim) a += net.inner[row + d] * sum[d]
                if (a <= 0f) continue
                for (c in 0 until CLASSES) logits[c] += net.outer[c * net.hidden + h] * a
            }
        }
        return PurposeGuess(softmax(logits), known, found.size)
    }

    /** Writes the model in the format [read] takes. */
    fun write(out: OutputStream) {
        val data = DataOutputStream(out.buffered())
        data.writeInt(MAGIC)
        data.writeInt(VERSION)
        data.writeInt(CLASSES)
        data.writeInt(features.size)
        data.writeInt(net?.dim ?: 0)
        data.writeInt(net?.hidden ?: 0)
        bias.forEach(data::writeFloat)
        features.forEach(data::writeInt)
        writeBytes(data, weights, CLASSES)
        if (net != null) {
            writeBytes(data, net.vectors, net.dim)
            net.inner.forEach(data::writeFloat)
            net.innerBias.forEach(data::writeFloat)
            net.outer.forEach(data::writeFloat)
        }
        data.flush()
    }

    /** The model as it reads back from its file: with eight-bit weights. */
    fun stored(): PurposeModel {
        val bytes = java.io.ByteArrayOutputStream()
        write(bytes)
        return read(bytes.toByteArray().inputStream())
    }

    companion object {
        val CLASSES = MessagePurpose.entries.size
        private const val MAGIC = 0x45504D32 // "EPM2"
        private const val VERSION = 2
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
            val data = DataInputStream(input.buffered(1 shl 16))
            require(data.readInt() == MAGIC) { "Not a purpose model" }
            require(data.readInt() == VERSION) { "Unknown purpose model version" }
            require(data.readInt() == CLASSES) { "The model knows other purposes" }
            val n = data.readInt()
            val dim = data.readInt()
            val hidden = data.readInt()
            require(n in 0..MAX_FEATURES && dim in 0..MAX_WIDTH && hidden in 0..MAX_WIDTH) { "Not a purpose model" }
            val bias = FloatArray(CLASSES) { data.readFloat() }
            val features = readInts(data, n)
            val weights = readBytes(data, n, CLASSES)
            val net = if (dim == 0) {
                null
            } else {
                Net(
                    dim,
                    hidden,
                    vectors = readBytes(data, n, dim),
                    inner = FloatArray(hidden * dim) { data.readFloat() },
                    innerBias = FloatArray(hidden) { data.readFloat() },
                    outer = FloatArray(CLASSES * hidden) { data.readFloat() },
                )
            }
            return PurposeModel(features, weights, bias, net)
        }

        private const val MAX_FEATURES = 4_000_000
        private const val MAX_WIDTH = 1_024

        /** A table of [width] columns as bytes: one scale per column (so each uses all eight bits), then the rows. */
        private fun writeBytes(data: DataOutputStream, table: FloatArray, width: Int) {
            val rows = table.size / width
            val scales = FloatArray(width) { c ->
                var max = 0f
                for (i in 0 until rows) max = maxOf(max, abs(table[i * width + c]))
                if (max == 0f) 1f else max / 127f
            }
            scales.forEach(data::writeFloat)
            val bytes = ByteArray(table.size)
            for (i in 0 until rows) {
                for (c in 0 until width) bytes[i * width + c] = (table[i * width + c] / scales[c]).roundToInt().coerceIn(-127, 127).toByte()
            }
            data.write(bytes)
        }

        private fun readBytes(data: DataInputStream, rows: Int, width: Int): FloatArray {
            val scales = FloatArray(width) { data.readFloat() }
            val bytes = ByteArray(rows * width)
            data.readFully(bytes)
            val table = FloatArray(bytes.size)
            var at = 0
            for (i in 0 until rows) {
                for (c in 0 until width) {
                    table[at] = bytes[at] * scales[c]
                    at++
                }
            }
            return table
        }

        private fun readInts(data: DataInputStream, n: Int): IntArray {
            val bytes = ByteArray(n * 4)
            data.readFully(bytes)
            val ints = java.nio.ByteBuffer.wrap(bytes).asIntBuffer()
            return IntArray(n) { ints.get(it) }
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
