package app.phone_usb_backup.core.crypto

import app.phone_usb_backup.core.RandomSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.security.GeneralSecurityException
import java.util.Base64

/** Thrown when an age file cannot be opened: wrong key or password, or the file was changed or cut short. */
open class AgeException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** An age X25519 public key: files are encrypted to it. Its text form is `age1…`. */
class AgeRecipient(val key: ByteArray) {
    override fun toString(): String = Bech32.encode("age", key)

    companion object {
        fun parse(text: String): AgeRecipient? {
            val (hrp, data) = Bech32.decode(text.trim()) ?: return null
            return if (hrp == "age" && data.size == 32) AgeRecipient(data) else null
        }
    }
}

/**
 * An age X25519 secret key: it opens the files encrypted to its [recipient]. Its text form `AGE-SECRET-KEY-1…` is the
 * recovery key: with it, `age -d -i key.txt` opens a backup on any computer.
 */
class AgeIdentity(private val secret: ByteArray) {
    val recipient: AgeRecipient by lazy { AgeRecipient(X25519.publicKey(secret)) }

    override fun toString(): String = Bech32.encode("age-secret-key-", secret).uppercase()

    /** An age identity file, as `age-keygen` writes it: the form `age -i` reads. */
    fun identityFile(created: String): String =
        "# created: $created\n# public key: $recipient\n$this\n"

    internal fun unwrap(stanza: Stanza): ByteArray? {
        if (stanza.type != "X25519" || stanza.args.size != 1) return null
        val share = Age.b64decode(stanza.args[0]) ?: return null
        if (share.size != 32 || stanza.body.size != 32) return null
        val shared = X25519.scalarMult(secret, share)
        if (shared.all { it == 0.toByte() }) return null
        val wrap = Hkdf.derive(shared, share + recipient.key, Age.X25519_INFO)
        return try {
            ChaChaPoly.open(wrap, ByteArray(12), stanza.body)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    companion object {
        fun generate(random: RandomSource): AgeIdentity = AgeIdentity(random.bytes(32))

        /** Reads an `AGE-SECRET-KEY-1…` key, alone or in an identity file (comment lines are skipped). */
        fun parse(text: String): AgeIdentity? {
            val line = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("AGE-SECRET-KEY-1") } ?: return null
            val (hrp, data) = Bech32.decode(line) ?: return null
            return if (hrp == "age-secret-key-" && data.size == 32) AgeIdentity(data) else null
        }
    }
}

internal class Stanza(val type: String, val args: List<String>, val body: ByteArray)

/**
 * The age file format, v1 (https://age-encryption.org/v1): a text header that wraps a random file key for each
 * recipient, then the payload in 64 KiB chunks of ChaCha20-Poly1305. Files written here open with the `age` and
 * `rage` tools, and theirs open here.
 */
object Age {
    private const val VERSION = "age-encryption.org/v1"
    internal val X25519_INFO = "age-encryption.org/v1/X25519".toByteArray()
    private val SCRYPT_LABEL = "age-encryption.org/v1/scrypt".toByteArray()
    const val CHUNK = 64 * 1024

    /** More than the header of a file for one X25519 recipient (about 170 bytes) can take. */
    private const val HEADER_MAX = 512L

    /** At most how many bytes encrypting a file of [plainSize] adds: the header, the 16-byte nonce and a tag per chunk. */
    fun overhead(plainSize: Long): Long {
        val chunks = maxOf(1L, (plainSize + CHUNK - 1) / CHUNK)
        return HEADER_MAX + 16 + chunks * ChaChaPoly.TAG
    }

    /** The scrypt work factor for password-locked key files: 2^16 (64 MB of memory, about a second on a phone). */
    const val PASSWORD_WORK = 16
    private const val MAX_WORK = 20

    private val b64e = Base64.getEncoder().withoutPadding()
    private val b64d = Base64.getDecoder()

    internal fun b64(b: ByteArray): String = b64e.encodeToString(b)
    internal fun b64decode(s: String): ByteArray? =
        if (s.endsWith("=") || s.contains('\n')) null else runCatching { b64d.decode(s) }.getOrNull()

    /** A stream that encrypts what is written to it to [recipient], into [out]. Closing it closes [out]. */
    fun encrypt(out: OutputStream, recipient: AgeRecipient, random: RandomSource): OutputStream {
        val fileKey = random.bytes(16)
        val ephemeral = random.bytes(32)
        val share = X25519.publicKey(ephemeral)
        val shared = X25519.scalarMult(ephemeral, recipient.key)
        val wrap = Hkdf.derive(shared, share + recipient.key, X25519_INFO)
        val body = ChaChaPoly.seal(wrap, ByteArray(12), fileKey)
        return start(out, fileKey, Stanza("X25519", listOf(b64(share)), body), random)
    }

    /** [plain] encrypted with [password] (age's scrypt recipient): the form of the key file on the drive. */
    fun encryptWithPassword(plain: ByteArray, password: String, random: RandomSource, work: Int = PASSWORD_WORK): ByteArray {
        val fileKey = random.bytes(16)
        val salt = random.bytes(16)
        val key = Scrypt.derive(password.toByteArray(Charsets.UTF_8), SCRYPT_LABEL + salt, work, 8, 1, 32)
        val body = ChaChaPoly.seal(key, ByteArray(12), fileKey)
        val buf = ByteArrayOutputStream()
        start(buf, fileKey, Stanza("scrypt", listOf(b64(salt), work.toString()), body), random).use { it.write(plain) }
        return buf.toByteArray()
    }

    /** The plain bytes of a file made by [encryptWithPassword]; throws [AgeException] for a wrong password. */
    fun decryptWithPassword(file: ByteArray, password: String): ByteArray {
        val input = PushbackInputStream(ByteArrayInputStream(file), 1)
        val (stanzas, headerBytes, mac) = readHeader(input)
        val s = stanzas.singleOrNull()?.takeIf { it.type == "scrypt" && it.args.size == 2 } ?: throw AgeException("not a password file")
        val salt = b64decode(s.args[0])?.takeIf { it.size == 16 } ?: throw AgeException("bad salt")
        val work = s.args[1].toIntOrNull()?.takeIf { it in 1..MAX_WORK && s.args[1] == it.toString() } ?: throw AgeException("bad work factor")
        val key = Scrypt.derive(password.toByteArray(Charsets.UTF_8), SCRYPT_LABEL + salt, work, 8, 1, 32)
        val fileKey = try {
            ChaChaPoly.open(key, ByteArray(12), s.body)
        } catch (e: GeneralSecurityException) {
            throw AgeException("wrong password", e)
        }
        return payload(input, fileKey, headerBytes, mac).readBytes()
    }

    /** A stream of the plain bytes of the age file [input], opened with [identity]. Errors surface as [AgeException]. */
    fun decrypt(input: InputStream, identity: AgeIdentity): InputStream = decrypt(input, listOf(identity))

    /** Opens a file encrypted to any of [identities] (the current key and keys used before it). */
    fun decrypt(input: InputStream, identities: List<AgeIdentity>): InputStream {
        val pin = PushbackInputStream(input, 1)
        val (stanzas, headerBytes, mac) = readHeader(pin)
        if (stanzas.any { it.type == "scrypt" }) throw AgeException("this file needs a password")
        val fileKey = identities.firstNotNullOfOrNull { id -> stanzas.firstNotNullOfOrNull { id.unwrap(it) } }
            ?: throw AgeException("this key does not open the file")
        return payload(pin, fileKey, headerBytes, mac)
    }

    /** Writes the header for [stanza] and returns the payload stream. */
    private fun start(out: OutputStream, fileKey: ByteArray, stanza: Stanza, random: RandomSource): OutputStream {
        val header = StringBuilder("$VERSION\n")
        header.append("-> ").append(stanza.type)
        stanza.args.forEach { header.append(' ').append(it) }
        header.append('\n')
        val body = b64(stanza.body)
        // Body lines of 64 columns; the last line is always shorter (empty when the body fills its lines).
        var i = 0
        while (body.length - i >= 64) {
            header.append(body, i, i + 64).append('\n')
            i += 64
        }
        header.append(body, i, body.length).append('\n')
        header.append("---")
        val headerBytes = header.toString().toByteArray(Charsets.US_ASCII)
        val mac = Hkdf.hmac(Hkdf.derive(fileKey, ByteArray(0), "header".toByteArray()), headerBytes)
        out.write(headerBytes)
        out.write(" ${b64(mac)}\n".toByteArray(Charsets.US_ASCII))
        val nonce = random.bytes(16)
        out.write(nonce)
        return EncryptingStream(out, Hkdf.derive(fileKey, nonce, "payload".toByteArray()))
    }

    private data class Header(val stanzas: List<Stanza>, val bytes: ByteArray, val mac: ByteArray)

    private fun readLine(input: InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) throw AgeException("the header is cut short")
            if (c == '\n'.code) return sb.toString()
            if (c !in 0x20..0x7e || sb.length > 4096) throw AgeException("not an age file")
            sb.append(c.toChar())
        }
    }

    private fun readHeader(input: InputStream): Header {
        val raw = StringBuilder()
        val first = readLine(input)
        if (first != VERSION) throw AgeException("not an age file")
        raw.append(first).append('\n')
        val stanzas = ArrayList<Stanza>()
        var line = readLine(input)
        while (line.startsWith("-> ")) {
            raw.append(line).append('\n')
            val parts = line.substring(3).split(' ')
            if (parts.any { it.isEmpty() }) throw AgeException("bad stanza")
            val body = StringBuilder()
            while (true) {
                val b = readLine(input)
                raw.append(b).append('\n')
                if (b.length > 64) throw AgeException("bad stanza body")
                body.append(b)
                if (b.length < 64) break
            }
            stanzas += Stanza(parts[0], parts.drop(1), b64decode(body.toString()) ?: throw AgeException("bad stanza body"))
            line = readLine(input)
        }
        if (!line.startsWith("--- ")) throw AgeException("bad header")
        raw.append("---")
        val mac = b64decode(line.substring(4))?.takeIf { it.size == 32 } ?: throw AgeException("bad header MAC")
        if (stanzas.isEmpty()) throw AgeException("no recipients")
        return Header(stanzas, raw.toString().toByteArray(Charsets.US_ASCII), mac)
    }

    private fun payload(input: PushbackInputStream, fileKey: ByteArray, headerBytes: ByteArray, mac: ByteArray): InputStream {
        val expected = Hkdf.hmac(Hkdf.derive(fileKey, ByteArray(0), "header".toByteArray()), headerBytes)
        if (!java.security.MessageDigest.isEqual(expected, mac)) throw AgeException("the header was changed")
        val nonce = ByteArray(16)
        if (readFully(input, nonce, 0, 16) != 16) throw AgeException("the file is cut short")
        return DecryptingStream(input, Hkdf.derive(fileKey, nonce, "payload".toByteArray()))
    }

    internal fun readFully(input: InputStream, b: ByteArray, off: Int, len: Int): Int {
        var n = 0
        while (n < len) {
            val r = input.read(b, off + n, len - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    /** The STREAM nonce: an 11-byte big-endian chunk counter and a last-chunk flag. */
    internal fun chunkNonce(counter: Long, last: Boolean): ByteArray {
        val n = ByteArray(12)
        for (i in 0 until 8) n[10 - i] = (counter ushr (8 * i)).toByte()
        n[11] = if (last) 1 else 0
        return n
    }
}

/** Encrypts in 64 KiB chunks; a full chunk is held until more data shows it is not the last. */
private class EncryptingStream(private val out: OutputStream, private val key: ByteArray) : OutputStream() {
    private val buf = ByteArray(Age.CHUNK)
    private var used = 0
    private var counter = 0L
    private var closed = false

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var i = off
        val end = off + len
        while (i < end) {
            if (used == buf.size) emit(false)
            val n = minOf(buf.size - used, end - i)
            System.arraycopy(b, i, buf, used, n)
            used += n
            i += n
        }
    }

    private fun emit(last: Boolean) {
        out.write(ChaChaPoly.seal(key, Age.chunkNonce(counter++, last), buf, len = used))
        used = 0
    }

    override fun flush() = out.flush()

    override fun close() {
        if (closed) return
        closed = true
        out.use { emit(true) }
    }
}

/** Decrypts chunk by chunk; a changed, swapped or cut-off chunk throws [AgeException]. */
private class DecryptingStream(private val input: PushbackInputStream, private val key: ByteArray) : InputStream() {
    private val sealed = ByteArray(Age.CHUNK + ChaChaPoly.TAG)
    private var plain = ByteArray(0)
    private var pos = 0
    private var counter = 0L
    private var done = false

    private fun next(): Boolean {
        if (done) return false
        val n = Age.readFully(input, sealed, 0, sealed.size)
        val last = if (n < sealed.size) true else input.read().let { c -> if (c < 0) true else { input.unread(c); false } }
        if (n < ChaChaPoly.TAG) throw AgeException("the file is cut short")
        plain = try {
            ChaChaPoly.open(key, Age.chunkNonce(counter, last), sealed, len = n)
        } catch (e: GeneralSecurityException) {
            throw AgeException("the file was changed or cut short", e)
        }
        // Only an empty file has an empty chunk, and only a last chunk may be short.
        if (plain.isEmpty() && counter > 0) throw AgeException("bad last chunk")
        counter++
        pos = 0
        done = last
        return true
    }

    override fun read(): Int {
        while (pos >= plain.size) if (!next()) return -1
        return plain[pos++].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= plain.size) if (!next()) return -1
        val n = minOf(len, plain.size - pos)
        System.arraycopy(plain, pos, b, off, n)
        pos += n
        return n
    }

    override fun close() = input.close()
}
