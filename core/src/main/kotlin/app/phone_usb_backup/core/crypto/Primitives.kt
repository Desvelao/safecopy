package app.phone_usb_backup.core.crypto

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** X25519 key agreement (RFC 7748), after TweetNaCl: 16 limbs of 16 bits in longs. */
object X25519 {
    private val BASE = ByteArray(32).also { it[0] = 9 }
    private val A24 = longArrayOf(0xDB41, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)

    /** The public key for the 32-byte [secret]. */
    fun publicKey(secret: ByteArray): ByteArray = scalarMult(secret, BASE)

    /** The shared secret of [secret] and the other side's [public] key. */
    fun scalarMult(secret: ByteArray, public: ByteArray): ByteArray {
        val z = secret.copyOf(32)
        z[31] = ((z[31].toInt() and 127) or 64).toByte()
        z[0] = (z[0].toInt() and 248).toByte()
        val x = unpack(public)
        val a = LongArray(16); val b = x.copyOf(); val c = LongArray(16); val d = LongArray(16)
        val e = LongArray(16); val f = LongArray(16)
        a[0] = 1; d[0] = 1
        for (i in 254 downTo 0) {
            val r = ((z[i ushr 3].toInt() and 0xff) ushr (i and 7)) and 1
            sel(a, b, r); sel(c, d, r)
            add(e, a, c); sub(a, a, c); add(c, b, d); sub(b, b, d); mul(d, e, e); mul(f, a, a)
            mul(a, c, a); mul(c, b, e); add(e, a, c); sub(a, a, c); mul(b, a, a); sub(c, d, f)
            mul(a, c, A24); add(a, a, d); mul(c, c, a); mul(a, d, f); mul(d, b, x); mul(b, e, e)
            sel(a, b, r); sel(c, d, r)
        }
        inv(c, c)
        mul(a, a, c)
        return pack(a)
    }

    private fun carry(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            if (i < 15) o[i + 1] += c - 1 else o[0] += 38 * (c - 1)
            o[i] -= c shl 16
        }
    }

    private fun sel(p: LongArray, q: LongArray, b: Int) {
        val c = (b - 1).toLong().inv()
        for (i in 0 until 16) {
            val t = c and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun pack(n: LongArray): ByteArray {
        val t = n.copyOf()
        val m = LongArray(16)
        carry(t); carry(t); carry(t)
        repeat(2) {
            m[0] = t[0] - 0xffed
            for (i in 1 until 15) {
                m[i] = t[i] - 0xffff - ((m[i - 1] shr 16) and 1)
                m[i - 1] = m[i - 1] and 0xffff
            }
            m[15] = t[15] - 0x7fff - ((m[14] shr 16) and 1)
            val b = ((m[15] shr 16) and 1).toInt()
            m[14] = m[14] and 0xffff
            sel(t, m, 1 - b)
        }
        val o = ByteArray(32)
        for (i in 0 until 16) {
            o[2 * i] = (t[i] and 0xff).toByte()
            o[2 * i + 1] = (t[i] shr 8).toByte()
        }
        return o
    }

    private fun unpack(n: ByteArray): LongArray {
        val o = LongArray(16)
        for (i in 0 until 16) o[i] = (n[2 * i].toLong() and 0xff) + ((n[2 * i + 1].toLong() and 0xff) shl 8)
        o[15] = o[15] and 0x7fff
        return o
    }

    private fun add(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] + b[i]
    }

    private fun sub(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] - b[i]
    }

    private fun mul(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until 16) for (j in 0 until 16) t[i + j] += a[i] * b[j]
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        for (i in 0 until 16) o[i] = t[i]
        carry(o); carry(o)
    }

    private fun inv(o: LongArray, i: LongArray) {
        val c = i.copyOf()
        for (a in 253 downTo 0) {
            mul(c, c, c)
            if (a != 2 && a != 4) mul(c, c, i)
        }
        c.copyInto(o)
    }
}

/** HMAC-SHA256 and HKDF-SHA256 (RFC 5869), on the JDK's HMAC. */
object Hkdf {
    fun hmac(key: ByteArray, vararg data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // An empty key means 32 zero bytes (RFC 5869: "a string of HashLen zeros"); the JDK refuses empty keys.
        mac.init(SecretKeySpec(if (key.isEmpty()) ByteArray(32) else key, "HmacSHA256"))
        data.forEach { mac.update(it) }
        return mac.doFinal()
    }

    /** HKDF-SHA256 of [ikm] with [salt] and [info], [length] bytes (at most 255 * 32). */
    fun derive(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prk = hmac(salt, ikm)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var done = 0
        var i = 1
        while (done < length) {
            t = hmac(prk, t, info, byteArrayOf(i.toByte()))
            val n = minOf(t.size, length - done)
            t.copyInto(out, done, 0, n)
            done += n
            i++
        }
        return out
    }
}

/** The scrypt key derivation function (RFC 7914). */
object Scrypt {
    fun derive(password: ByteArray, salt: ByteArray, logN: Int, r: Int, p: Int, length: Int): ByteArray {
        require(logN in 1..30 && r > 0 && p > 0)
        val n = 1 shl logN
        val b = pbkdf2(password, salt, p * 128 * r)
        val xy = IntArray(64 * r)
        val v = IntArray(32 * r * n)
        for (i in 0 until p) roMix(b, i * 128 * r, r, n, v, xy)
        return pbkdf2(password, b, length)
    }

    /** PBKDF2-HMAC-SHA256 with one iteration, as scrypt uses it. */
    private fun pbkdf2(password: ByteArray, salt: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var done = 0
        var i = 1
        while (done < length) {
            val block = Hkdf.hmac(password, salt, byteArrayOf((i ushr 24).toByte(), (i ushr 16).toByte(), (i ushr 8).toByte(), i.toByte()))
            val n = minOf(32, length - done)
            block.copyInto(out, done, 0, n)
            done += n
            i++
        }
        return out
    }

    private fun roMix(b: ByteArray, off: Int, r: Int, n: Int, v: IntArray, xy: IntArray) {
        val words = 32 * r
        val x = IntArray(words)
        for (k in 0 until words) {
            val j = off + 4 * k
            x[k] = (b[j].toInt() and 0xff) or ((b[j + 1].toInt() and 0xff) shl 8) or ((b[j + 2].toInt() and 0xff) shl 16) or ((b[j + 3].toInt() and 0xff) shl 24)
        }
        for (i in 0 until n) {
            x.copyInto(v, i * words)
            blockMix(x, r, xy)
        }
        for (i in 0 until n) {
            val j = x[(2 * r - 1) * 16] and (n - 1)
            for (k in 0 until words) x[k] = x[k] xor v[j * words + k]
            blockMix(x, r, xy)
        }
        for (k in 0 until words) {
            val j = off + 4 * k
            b[j] = x[k].toByte(); b[j + 1] = (x[k] ushr 8).toByte(); b[j + 2] = (x[k] ushr 16).toByte(); b[j + 3] = (x[k] ushr 24).toByte()
        }
    }

    /** BlockMix with Salsa20/8: [b] holds 2r blocks of 16 words; [y] is scratch of the same size. */
    private fun blockMix(b: IntArray, r: Int, y: IntArray) {
        val t = b.copyOfRange((2 * r - 1) * 16, 2 * r * 16)
        for (i in 0 until 2 * r) {
            for (k in 0 until 16) t[k] = t[k] xor b[i * 16 + k]
            salsa8(t)
            // Even blocks go to the first half, odd blocks to the second.
            val dest = (i / 2 + (i % 2) * r) * 16
            t.copyInto(y, dest)
        }
        y.copyInto(b, 0, 0, 32 * r)
    }

    private fun salsa8(b: IntArray) {
        val x = b.copyOf()
        repeat(4) {
            x[4] = x[4] xor Integer.rotateLeft(x[0] + x[12], 7); x[8] = x[8] xor Integer.rotateLeft(x[4] + x[0], 9)
            x[12] = x[12] xor Integer.rotateLeft(x[8] + x[4], 13); x[0] = x[0] xor Integer.rotateLeft(x[12] + x[8], 18)
            x[9] = x[9] xor Integer.rotateLeft(x[5] + x[1], 7); x[13] = x[13] xor Integer.rotateLeft(x[9] + x[5], 9)
            x[1] = x[1] xor Integer.rotateLeft(x[13] + x[9], 13); x[5] = x[5] xor Integer.rotateLeft(x[1] + x[13], 18)
            x[14] = x[14] xor Integer.rotateLeft(x[10] + x[6], 7); x[2] = x[2] xor Integer.rotateLeft(x[14] + x[10], 9)
            x[6] = x[6] xor Integer.rotateLeft(x[2] + x[14], 13); x[10] = x[10] xor Integer.rotateLeft(x[6] + x[2], 18)
            x[3] = x[3] xor Integer.rotateLeft(x[15] + x[11], 7); x[7] = x[7] xor Integer.rotateLeft(x[3] + x[15], 9)
            x[11] = x[11] xor Integer.rotateLeft(x[7] + x[3], 13); x[15] = x[15] xor Integer.rotateLeft(x[11] + x[7], 18)
            x[1] = x[1] xor Integer.rotateLeft(x[0] + x[3], 7); x[2] = x[2] xor Integer.rotateLeft(x[1] + x[0], 9)
            x[3] = x[3] xor Integer.rotateLeft(x[2] + x[1], 13); x[0] = x[0] xor Integer.rotateLeft(x[3] + x[2], 18)
            x[6] = x[6] xor Integer.rotateLeft(x[5] + x[4], 7); x[7] = x[7] xor Integer.rotateLeft(x[6] + x[5], 9)
            x[4] = x[4] xor Integer.rotateLeft(x[7] + x[6], 13); x[5] = x[5] xor Integer.rotateLeft(x[4] + x[7], 18)
            x[11] = x[11] xor Integer.rotateLeft(x[10] + x[9], 7); x[8] = x[8] xor Integer.rotateLeft(x[11] + x[10], 9)
            x[9] = x[9] xor Integer.rotateLeft(x[8] + x[11], 13); x[10] = x[10] xor Integer.rotateLeft(x[9] + x[8], 18)
            x[12] = x[12] xor Integer.rotateLeft(x[15] + x[14], 7); x[13] = x[13] xor Integer.rotateLeft(x[12] + x[15], 9)
            x[14] = x[14] xor Integer.rotateLeft(x[13] + x[12], 13); x[15] = x[15] xor Integer.rotateLeft(x[14] + x[13], 18)
        }
        for (i in 0 until 16) b[i] += x[i]
    }
}

/** Bech32 (BIP 173), the text form of age keys: `age1…` and `AGE-SECRET-KEY-1…`. */
object Bech32 {
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    private fun polymod(values: IntArray): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) if ((top ushr i) and 1 == 1) chk = chk xor gen[i]
        }
        return chk
    }

    private fun hrpExpand(hrp: String): IntArray =
        (hrp.map { it.code ushr 5 } + 0 + hrp.map { it.code and 31 }).toIntArray()

    private fun convert(data: ByteArray, from: Int, to: Int, pad: Boolean): IntArray? {
        var acc = 0
        var bits = 0
        val out = ArrayList<Int>()
        val max = (1 shl to) - 1
        for (b in data) {
            val v = b.toInt() and ((1 shl from) - 1)
            acc = (acc shl from) or v
            bits += from
            while (bits >= to) {
                bits -= to
                out += (acc ushr bits) and max
            }
        }
        if (pad) {
            if (bits > 0) out += (acc shl (to - bits)) and max
        } else if (bits >= from || ((acc shl (to - bits)) and max) != 0) {
            return null
        }
        return out.toIntArray()
    }

    /** Lower-case Bech32 of [data] with the human-readable part [hrp]. */
    fun encode(hrp: String, data: ByteArray): String {
        val h = hrp.lowercase()
        val values = convert(data, 8, 5, true)!!
        val check = polymod(hrpExpand(h) + values + IntArray(6)) xor 1
        val sb = StringBuilder(h).append('1')
        values.forEach { sb.append(CHARSET[it]) }
        for (i in 0 until 6) sb.append(CHARSET[(check ushr (5 * (5 - i))) and 31])
        return sb.toString()
    }

    /** The human-readable part (lower case) and the data of [text], or null when it is not valid Bech32. */
    fun decode(text: String): Pair<String, ByteArray>? {
        if (text.lowercase() != text && text.uppercase() != text) return null
        val s = text.lowercase()
        val sep = s.lastIndexOf('1')
        if (sep < 1 || sep + 7 > s.length) return null
        val hrp = s.substring(0, sep)
        val values = s.substring(sep + 1).map { CHARSET.indexOf(it).takeIf { i -> i >= 0 } ?: return null }.toIntArray()
        if (polymod(hrpExpand(hrp) + values) != 1) return null
        val data = values.copyOf(values.size - 6).map { it.toByte() }.toByteArray()
        val bytes = convert(data, 5, 8, false) ?: return null
        return hrp to bytes.map { it.toByte() }.toByteArray()
    }
}
