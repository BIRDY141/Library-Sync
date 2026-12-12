package com.example.librarysync.data

/**
 * The smallest protobuf reader and writer needed for Ubisoft's demux socket, so the app does not
 * need a protobuf runtime for one service. Only the fields the achievement service uses.
 */
internal class ProtoWriter(initial: Int = 128) {
    private var buffer = ByteArray(initial)
    private var size = 0

    private fun ensure(extra: Int) {
        if (size + extra <= buffer.size) return
        var next = buffer.size * 2
        while (next < size + extra) next *= 2
        buffer = buffer.copyOf(next)
    }

    fun varint(value: Long): ProtoWriter {
        ensure(10)
        var v = value
        while (true) {
            val b = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) {
                buffer[size++] = b.toByte()
                return this
            }
            buffer[size++] = (b or 0x80).toByte()
        }
    }

    fun tag(field: Int, wireType: Int): ProtoWriter = varint(((field shl 3) or wireType).toLong())

    fun uint(field: Int, value: Long): ProtoWriter = tag(field, 0).varint(value)

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        tag(field, 2).varint(value.size.toLong())
        ensure(value.size)
        value.copyInto(buffer, size)
        size += value.size
        return this
    }

    fun string(field: Int, value: String): ProtoWriter = bytes(field, value.encodeToByteArray())

    fun message(field: Int, body: ProtoWriter): ProtoWriter = bytes(field, body.toByteArray())

    fun toByteArray(): ByteArray = buffer.copyOf(size)
}

internal class ProtoReader(private val bytes: ByteArray, private var index: Int = 0) {
    val atEnd: Boolean get() = index >= bytes.size

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (index < bytes.size) {
            val b = bytes[index++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        return result
    }

    fun readTag(): Pair<Int, Int> {
        val tag = varint()
        return Pair((tag ushr 3).toInt(), (tag and 0x7).toInt())
    }

    fun skip(wireType: Int) {
        when (wireType) {
            0 -> varint()
            1 -> index += 8
            2 -> index += varint().toInt()
            5 -> index += 4
            else -> index = bytes.size
        }
    }

    fun bytes(): ByteArray {
        val length = varint().toInt()
        if (length <= 0 || index + length > bytes.size) {
            index = bytes.size
            return ByteArray(0)
        }
        val out = bytes.copyOfRange(index, index + length)
        index += length
        return out
    }

    fun string(): String = bytes().decodeToString()

    /** Every (field, wireType, payload) in order, as raw bytes for message fields. */
    fun fields(): List<ProtoField> {
        val out = mutableListOf<ProtoField>()
        while (!atEnd) {
            val (field, wire) = readTag()
            val payload: Any = when (wire) {
                0 -> varint()
                1 -> { val v = bytes.copyOfRange(index, minOf(index + 8, bytes.size)); index += 8; v }
                2 -> bytes()
                5 -> { val v = bytes.copyOfRange(index, minOf(index + 4, bytes.size)); index += 4; v }
                else -> { index = bytes.size; ByteArray(0) }
            }
            out.add(ProtoField(field, wire, payload))
        }
        return out
    }
}

internal data class ProtoField(val field: Int, val wireType: Int, val payload: Any)

/** 4-byte big-endian length prefix, as the demux socket frames every message. */
internal fun frame(bytes: ByteArray): ByteArray {
    val out = ByteArray(bytes.size + 4)
    out[0] = ((bytes.size ushr 24) and 0xFF).toByte()
    out[1] = ((bytes.size ushr 16) and 0xFF).toByte()
    out[2] = ((bytes.size ushr 8) and 0xFF).toByte()
    out[3] = (bytes.size and 0xFF).toByte()
    bytes.copyInto(out, 4)
    return out
}

internal fun readLength(bytes: ByteArray, offset: Int = 0): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)

/**
 * Asks Ubisoft's achievement service how many achievements an account has unlocked, per product.
 *
 * Returns product id to unlocked count. An empty result means the socket refused or answered with
 * nothing; callers keep the rest of the Ubisoft card working in that case.
 */
/**
 * What the achievement read managed to do. [steps] is for the diagnostics line: which stage was
 * reached, never a ticket or a token.
 */
data class UbisoftAchievementRead(
    val counts: Map<String, Int> = emptyMap(),
    val steps: String = "",
)

expect suspend fun fetchUbisoftUnlockedAchievements(
    ticket: String,
    userId: String,
    productIds: List<String>,
): UbisoftAchievementRead
