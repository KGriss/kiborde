package dev.kiborde.engine.dict

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/** Little-endian writer of primitive arrays with a running CRC32. */
internal class BinaryOutput(private val out: OutputStream) {
    private val buf = ByteBuffer.allocate(CHUNK).order(ByteOrder.LITTLE_ENDIAN)
    private val crc = CRC32()
    var bytesWritten = 0L
        private set

    private fun ensure(n: Int) {
        if (buf.remaining() < n) flushBuffer()
    }

    private fun flushBuffer() {
        if (buf.position() == 0) return
        crc.update(buf.array(), 0, buf.position())
        out.write(buf.array(), 0, buf.position())
        bytesWritten += buf.position()
        buf.clear()
    }

    fun int(v: Int) { ensure(4); buf.putInt(v) }
    fun long(v: Long) { ensure(8); buf.putLong(v) }
    fun float(v: Float) { ensure(4); buf.putFloat(v) }

    fun string(s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        int(bytes.size)
        bytes(bytes)
    }

    fun bytes(a: ByteArray) {
        var off = 0
        while (off < a.size) {
            if (!buf.hasRemaining()) flushBuffer()
            val n = minOf(buf.remaining(), a.size - off)
            buf.put(a, off, n)
            off += n
        }
    }

    /** Int array, stored on 3 bytes per value when all values fit in [0, 2^24). */
    fun section(tag: Int, a: IntArray) {
        int(tag); int(a.size)
        val packed = a.all { it in 0 until (1 shl 24) }
        bytes(byteArrayOf(if (packed) 3 else 4))
        if (!packed) {
            for (v in a) int(v)
            return
        }
        for (v in a) {
            ensure(3)
            buf.put(v.toByte()); buf.put((v ushr 8).toByte()); buf.put((v ushr 16).toByte())
        }
    }

    fun section(tag: Int, a: ByteArray) {
        int(tag); int(a.size)
        bytes(a)
    }

    fun section(tag: Int, a: CharArray) {
        int(tag); int(a.size)
        for (v in a) { ensure(2); buf.putChar(v) }
    }

    fun section(tag: Int, a: FloatArray) {
        int(tag); int(a.size)
        for (v in a) float(v)
    }

    /** Flushes and appends the CRC32 of everything written so far. */
    fun finish() {
        flushBuffer()
        val value = crc.value.toInt()
        buf.putInt(value)
        out.write(buf.array(), 0, 4)
        bytesWritten += 4
        buf.clear()
        out.flush()
    }

    companion object {
        const val CHUNK = 1 shl 16
    }
}

/**
 * Little-endian reader of primitive arrays, converting bulk chunks (no per-element stream
 * call): a 20 MB dictionary loads in tens of milliseconds. Optionally verifies the trailing
 * CRC32 written by [BinaryOutput.finish].
 */
internal class BinaryInput(private val input: InputStream, private val verifyCrc: Boolean) {
    private val chunk = ByteArray(BinaryOutput.CHUNK)
    private val buf: ByteBuffer = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).also { it.limit(0) }
    private val crc = CRC32()

    /** Index in [chunk] of the first consumed byte not yet added to [crc]. */
    private var hashedUpTo = 0

    private fun hashConsumed() {
        if (verifyCrc && buf.position() > hashedUpTo) crc.update(chunk, hashedUpTo, buf.position() - hashedUpTo)
        hashedUpTo = buf.position()
    }

    /** Ensures at least [n] (<= CHUNK) bytes are buffered. */
    private fun fill(n: Int) {
        if (buf.remaining() >= n) return
        hashConsumed()
        val remaining = buf.remaining()
        System.arraycopy(chunk, buf.position(), chunk, 0, remaining)
        var len = remaining
        while (len < n) {
            val r = input.read(chunk, len, chunk.size - len)
            if (r < 0) throw EOFException("truncated dictionary")
            len += r
        }
        buf.position(0)
        buf.limit(len)
        hashedUpTo = 0
    }

    fun int(): Int { fill(4); return buf.getInt() }
    fun long(): Long { fill(8); return buf.getLong() }
    fun float(): Float { fill(4); return buf.getFloat() }

    fun string(): String {
        val n = int()
        if (n < 0 || n > 1 shl 20) throw IOException("bad string length $n")
        return String(bytes(n), Charsets.UTF_8)
    }

    fun bytes(n: Int): ByteArray {
        val out = ByteArray(n)
        var off = 0
        while (off < n) {
            if (!buf.hasRemaining()) fill(1)
            val k = minOf(buf.remaining(), n - off)
            buf.get(out, off, k)
            off += k
        }
        return out
    }

    private fun header(tag: Int, expectedSize: Int): Int {
        val t = int()
        if (t != tag) throw IOException("bad section tag ${Integer.toHexString(t)}, expected ${Integer.toHexString(tag)}")
        val n = int()
        if (n < 0 || (expectedSize >= 0 && n != expectedSize)) {
            throw IOException("bad section size $n for tag ${Integer.toHexString(tag)}")
        }
        return n
    }

    fun intSection(tag: Int, expectedSize: Int = -1): IntArray {
        val n = header(tag, expectedSize)
        val out = IntArray(n)
        fill(1)
        val width = buf.get().toInt()
        if (width == 3) {
            var off = 0
            while (off < n) {
                fill(3)
                val k = minOf(buf.remaining() / 3, n - off)
                var p = buf.position()
                for (i in 0 until k) {
                    out[off + i] = (chunk[p].toInt() and 0xFF) or ((chunk[p + 1].toInt() and 0xFF) shl 8) or
                        ((chunk[p + 2].toInt() and 0xFF) shl 16)
                    p += 3
                }
                buf.position(p)
                off += k
            }
            return out
        }
        if (width != 4) throw IOException("bad int width $width")
        var off = 0
        while (off < n) {
            fill(4)
            val k = minOf(buf.remaining() / 4, n - off)
            buf.asIntBuffer().get(out, off, k)
            buf.position(buf.position() + k * 4)
            off += k
        }
        return out
    }

    fun charSection(tag: Int, expectedSize: Int = -1): CharArray {
        val n = header(tag, expectedSize)
        val out = CharArray(n)
        var off = 0
        while (off < n) {
            fill(2)
            val k = minOf(buf.remaining() / 2, n - off)
            buf.asCharBuffer().get(out, off, k)
            buf.position(buf.position() + k * 2)
            off += k
        }
        return out
    }

    fun floatSection(tag: Int, expectedSize: Int = -1): FloatArray {
        val n = header(tag, expectedSize)
        val out = FloatArray(n)
        var off = 0
        while (off < n) {
            fill(4)
            val k = minOf(buf.remaining() / 4, n - off)
            buf.asFloatBuffer().get(out, off, k)
            buf.position(buf.position() + k * 4)
            off += k
        }
        return out
    }

    fun byteSection(tag: Int, expectedSize: Int = -1): ByteArray = bytes(header(tag, expectedSize))

    /** Reads the trailing CRC32 and checks it when verification is enabled. */
    fun finish() {
        fill(4)
        hashConsumed()
        val stored = buf.getInt().toLong() and 0xFFFFFFFFL
        if (verifyCrc && crc.value != stored) throw IOException("dictionary checksum mismatch")
    }
}
