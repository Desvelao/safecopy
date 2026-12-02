package app.phone_usb_backup.core.crypto

import java.security.GeneralSecurityException

/**
 * ChaCha20-Poly1305 (RFC 8439), the cipher of the age format. Written here rather than taken from the platform:
 * Android only has it from API 28, and this app runs on Android 8.
 */
object ChaChaPoly {
    const val KEY = 32
    const val NONCE = 12
    const val TAG = 16

    /** [plain] encrypted under [key] and [nonce], followed by the 16-byte tag. */
    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray = EMPTY, off: Int = 0, len: Int = plain.size): ByteArray {
        val out = ByteArray(len + TAG)
        ChaCha20.xor(key, nonce, 1, plain, off, len, out, 0)
        tag(key, nonce, aad, out, 0, len).copyInto(out, len)
        return out
    }

    /** The plain bytes of [sealed] (ciphertext + tag); throws when it was changed or the key is wrong. */
    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray = EMPTY, off: Int = 0, len: Int = sealed.size): ByteArray {
        if (len < TAG) throw GeneralSecurityException("too short")
        val n = len - TAG
        val expected = tag(key, nonce, aad, sealed, off, n)
        var diff = 0
        for (i in 0 until TAG) diff = diff or (expected[i].toInt() xor sealed[off + n + i].toInt())
        if (diff != 0) throw GeneralSecurityException("bad tag")
        val out = ByteArray(n)
        ChaCha20.xor(key, nonce, 1, sealed, off, n, out, 0)
        return out
    }

    private fun tag(key: ByteArray, nonce: ByteArray, aad: ByteArray, ct: ByteArray, off: Int, len: Int): ByteArray {
        val block = ByteArray(64)
        ChaCha20.block(key, 0, nonce, block)
        val mac = Poly1305(block.copyOf(32))
        mac.update(aad, 0, aad.size)
        mac.pad()
        mac.update(ct, off, len)
        mac.pad()
        val lens = ByteArray(16)
        putLong(lens, 0, aad.size.toLong())
        putLong(lens, 8, len.toLong())
        mac.update(lens, 0, 16)
        return mac.finish()
    }

    private fun putLong(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) b[off + i] = (v ushr (8 * i)).toByte()
    }

    private val EMPTY = ByteArray(0)
}

/** The ChaCha20 stream cipher (RFC 8439 section 2.4): 32-byte key, 12-byte nonce, 32-bit block counter. */
internal object ChaCha20 {
    private fun le32(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8) or ((b[i + 2].toInt() and 0xff) shl 16) or ((b[i + 3].toInt() and 0xff) shl 24)

    /** One 64-byte keystream block. */
    fun block(key: ByteArray, counter: Int, nonce: ByteArray, out: ByteArray) {
        val s = IntArray(16)
        s[0] = 0x61707865; s[1] = 0x3320646e; s[2] = 0x79622d32; s[3] = 0x6b206574
        for (i in 0 until 8) s[4 + i] = le32(key, 4 * i)
        s[12] = counter
        for (i in 0 until 3) s[13 + i] = le32(nonce, 4 * i)
        val x = s.copyOf()
        repeat(10) {
            quarter(x, 0, 4, 8, 12); quarter(x, 1, 5, 9, 13); quarter(x, 2, 6, 10, 14); quarter(x, 3, 7, 11, 15)
            quarter(x, 0, 5, 10, 15); quarter(x, 1, 6, 11, 12); quarter(x, 2, 7, 8, 13); quarter(x, 3, 4, 9, 14)
        }
        for (i in 0 until 16) {
            val v = x[i] + s[i]
            out[4 * i] = v.toByte(); out[4 * i + 1] = (v ushr 8).toByte(); out[4 * i + 2] = (v ushr 16).toByte(); out[4 * i + 3] = (v ushr 24).toByte()
        }
    }

    private fun quarter(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 16)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 12)
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 8)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 7)
    }

    /** XORs [len] bytes of [input] with the keystream that starts at block [counter]. */
    fun xor(key: ByteArray, nonce: ByteArray, counter: Int, input: ByteArray, inOff: Int, len: Int, out: ByteArray, outOff: Int) {
        val ks = ByteArray(64)
        var done = 0
        var ctr = counter
        while (done < len) {
            block(key, ctr++, nonce, ks)
            val n = minOf(64, len - done)
            for (i in 0 until n) out[outOff + done + i] = (input[inOff + done + i].toInt() xor ks[i].toInt()).toByte()
            done += n
        }
    }
}

/** The Poly1305 one-time authenticator (RFC 8439 section 2.5), with 26-bit limbs ("donna"). */
internal class Poly1305(key: ByteArray) {
    private val r0: Long; private val r1: Long; private val r2: Long; private val r3: Long; private val r4: Long
    private val s1: Long; private val s2: Long; private val s3: Long; private val s4: Long
    private val pad = LongArray(4)
    private var h0 = 0L; private var h1 = 0L; private var h2 = 0L; private var h3 = 0L; private var h4 = 0L
    private val buf = ByteArray(16)
    private var used = 0

    init {
        r0 = u32(key, 0) and 0x3ffffff
        r1 = (u32(key, 3) ushr 2) and 0x3ffff03
        r2 = (u32(key, 6) ushr 4) and 0x3ffc0ff
        r3 = (u32(key, 9) ushr 6) and 0x3f03fff
        r4 = (u32(key, 12) ushr 8) and 0x00fffff
        s1 = r1 * 5; s2 = r2 * 5; s3 = r3 * 5; s4 = r4 * 5
        for (i in 0 until 4) pad[i] = u32(key, 16 + 4 * i)
    }

    private fun u32(b: ByteArray, i: Int): Long =
        (b[i].toLong() and 0xff) or ((b[i + 1].toLong() and 0xff) shl 8) or ((b[i + 2].toLong() and 0xff) shl 16) or ((b[i + 3].toLong() and 0xff) shl 24)

    private fun block(m: ByteArray, off: Int, hibit: Long) {
        h0 += u32(m, off) and 0x3ffffff
        h1 += (u32(m, off + 3) ushr 2) and 0x3ffffff
        h2 += (u32(m, off + 6) ushr 4) and 0x3ffffff
        h3 += (u32(m, off + 9) ushr 6) and 0x3ffffff
        h4 += (u32(m, off + 12) ushr 8) or hibit
        val d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1
        var d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2
        var d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3
        var d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4
        var d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0
        var c = d0 ushr 26; h0 = d0 and MASK
        d1 += c; c = d1 ushr 26; h1 = d1 and MASK
        d2 += c; c = d2 ushr 26; h2 = d2 and MASK
        d3 += c; c = d3 ushr 26; h3 = d3 and MASK
        d4 += c; c = d4 ushr 26; h4 = d4 and MASK
        h0 += c * 5; c = h0 ushr 26; h0 = h0 and MASK
        h1 += c
    }

    fun update(m: ByteArray, off: Int, len: Int) {
        var i = off
        val end = off + len
        if (used > 0) {
            while (used < 16 && i < end) buf[used++] = m[i++]
            if (used < 16) return
            block(buf, 0, HIBIT)
            used = 0
        }
        while (end - i >= 16) {
            block(m, i, HIBIT)
            i += 16
        }
        while (i < end) buf[used++] = m[i++]
    }

    /** Zero padding up to a 16-byte boundary (the AEAD construction pads AAD and ciphertext). */
    fun pad() {
        if (used == 0) return
        update(ByteArray(16 - used), 0, 16 - used)
    }

    fun finish(): ByteArray {
        if (used > 0) {
            buf[used] = 1
            for (i in used + 1 until 16) buf[i] = 0
            block(buf, 0, 0)
        }
        var c = h1 ushr 26; h1 = h1 and MASK
        h2 += c; c = h2 ushr 26; h2 = h2 and MASK
        h3 += c; c = h3 ushr 26; h3 = h3 and MASK
        h4 += c; c = h4 ushr 26; h4 = h4 and MASK
        h0 += c * 5; c = h0 ushr 26; h0 = h0 and MASK
        h1 += c
        // h - p: use it when it is not negative.
        var g0 = h0 + 5; c = g0 ushr 26; g0 = g0 and MASK
        var g1 = h1 + c; c = g1 ushr 26; g1 = g1 and MASK
        var g2 = h2 + c; c = g2 ushr 26; g2 = g2 and MASK
        var g3 = h3 + c; c = g3 ushr 26; g3 = g3 and MASK
        val g4 = h4 + c - (1L shl 26)
        if (g4 >= 0) {
            h0 = g0; h1 = g1; h2 = g2; h3 = g3; h4 = g4
        }
        val w0 = (h0 or (h1 shl 26)) and 0xffffffffL
        val w1 = ((h1 ushr 6) or (h2 shl 20)) and 0xffffffffL
        val w2 = ((h2 ushr 12) or (h3 shl 14)) and 0xffffffffL
        val w3 = ((h3 ushr 18) or (h4 shl 8)) and 0xffffffffL
        val out = ByteArray(16)
        var f = w0 + pad[0]
        put(out, 0, f)
        f = w1 + pad[1] + (f ushr 32); put(out, 4, f)
        f = w2 + pad[2] + (f ushr 32); put(out, 8, f)
        f = w3 + pad[3] + (f ushr 32); put(out, 12, f)
        return out
    }

    private fun put(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 4) b[off + i] = (v ushr (8 * i)).toByte()
    }

    private companion object {
        const val MASK = 0x3ffffffL
        const val HIBIT = 1L shl 24
    }
}
