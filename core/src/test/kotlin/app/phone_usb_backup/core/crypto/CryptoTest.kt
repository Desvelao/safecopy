package app.phone_usb_backup.core.crypto

import app.phone_usb_backup.core.RandomSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private fun hex(s: String): ByteArray = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

/** A repeatable "random" source for tests. */
class SeqRandom(seed: Int = 1) : RandomSource {
    private val r = java.util.Random(seed.toLong())
    override fun bytes(n: Int): ByteArray = ByteArray(n).also(r::nextBytes)
}

class CryptoTest {
    @Test
    fun chaCha20Poly1305MatchesRfc8439() {
        // RFC 8439 section 2.8.2.
        val plain = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.".toByteArray()
        val key = hex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val nonce = hex("070000004041424344454647")
        val aad = hex("50515253c0c1c2c3c4c5c6c7")
        val sealed = ChaChaPoly.seal(key, nonce, plain, aad)
        assertEquals("d31a8d34648e60db7b86afbc53ef7ec2", sealed.copyOf(16).hex())
        assertEquals("1ae10b594f09e26a7e902ecbd0600691", sealed.copyOfRange(sealed.size - 16, sealed.size).hex())
        assertContentEquals(plain, ChaChaPoly.open(key, nonce, sealed, aad))
        sealed[3] = (sealed[3].toInt() xor 1).toByte()
        assertFailsWith<java.security.GeneralSecurityException> { ChaChaPoly.open(key, nonce, sealed, aad) }
    }

    @Test
    fun poly1305MatchesRfc8439() {
        // RFC 8439 section 2.5.2.
        val mac = Poly1305(hex("85d6be7857556d337f4452fe42d506a80103808afb0db2fd4abff6af4149f51b"))
        val msg = "Cryptographic Forum Research Group".toByteArray()
        mac.update(msg, 0, msg.size)
        assertEquals("a8061dc1305136c6c22b8baf0c0127a9", mac.finish().hex())
    }

    @Test
    fun x25519MatchesRfc7748() {
        // RFC 7748 section 6.1.
        val alice = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bob = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", X25519.publicKey(alice).hex())
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", X25519.publicKey(bob).hex())
        val shared = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"
        assertEquals(shared, X25519.scalarMult(alice, X25519.publicKey(bob)).hex())
        assertEquals(shared, X25519.scalarMult(bob, X25519.publicKey(alice)).hex())
    }

    @Test
    fun scryptMatchesRfc7914() {
        assertEquals(
            "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b3731622eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640",
            Scrypt.derive("password".toByteArray(), "NaCl".toByteArray(), 10, 8, 16, 64).hex(),
        )
    }

    @Test
    fun hkdfMatchesRfc5869() {
        // RFC 5869 test case 1.
        val okm = Hkdf.derive(hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"), hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", okm.hex())
    }

    @Test
    fun bech32KeysRoundTrip() {
        // A wrong checksum or mixed case is refused.
        val enc = Bech32.encode("age", ByteArray(32) { it.toByte() })
        assertNull(Bech32.decode(enc.dropLast(1) + (if (enc.last() == 'q') 'p' else 'q')))
        assertContentEquals(ByteArray(32) { it.toByte() }, Bech32.decode(enc)!!.second)
        assertNull(Bech32.decode(enc.substring(0, 5) + enc.substring(5).uppercase()))
        val id = AgeIdentity.generate(SeqRandom())
        val text = id.toString()
        assertEquals(true, text.startsWith("AGE-SECRET-KEY-1"))
        assertEquals(id.recipient.toString(), AgeIdentity.parse(text)!!.recipient.toString())
        assertEquals(true, id.recipient.toString().startsWith("age1"))
        assertEquals(id.recipient.toString(), AgeRecipient.parse(id.recipient.toString()).toString())
        assertNull(AgeRecipient.parse(id.recipient.toString().dropLast(1) + "q"))
    }

    private fun roundTrip(size: Int) {
        val random = SeqRandom(size)
        val id = AgeIdentity.generate(random)
        val plain = ByteArray(size).also { java.util.Random(7).nextBytes(it) }
        val out = ByteArrayOutputStream()
        Age.encrypt(out, id.recipient, random).use { it.write(plain) }
        val file = out.toByteArray()
        assertContentEquals(plain, Age.decrypt(ByteArrayInputStream(file), id).readBytes(), "size $size")
        // Another key cannot open it.
        assertFailsWith<AgeException> { Age.decrypt(ByteArrayInputStream(file), AgeIdentity.generate(SeqRandom(99))).readBytes() }
        // Cutting off the end is noticed.
        if (size > 0) assertFailsWith<AgeException> { Age.decrypt(ByteArrayInputStream(file.copyOf(file.size - 1)), id).readBytes() }
    }

    @Test
    fun ageRoundTripsAroundChunkBoundaries() {
        listOf(0, 1, Age.CHUNK - 1, Age.CHUNK, Age.CHUNK + 1, 3 * Age.CHUNK).forEach(::roundTrip)
    }

    @Test
    fun aDroppedWholeChunkIsNoticed() {
        val random = SeqRandom(3)
        val id = AgeIdentity.generate(random)
        val out = ByteArrayOutputStream()
        Age.encrypt(out, id.recipient, random).use { it.write(ByteArray(2 * Age.CHUNK + 10)) }
        val file = out.toByteArray()
        val chunk = Age.CHUNK + 16
        val cut = file.copyOf(file.size - (file.size - (file.size - 10 - 16)) - chunk) // drop the middle full chunk's worth
        assertFailsWith<AgeException> { Age.decrypt(ByteArrayInputStream(cut), id).readBytes() }
    }

    @Test
    fun passwordFilesOpenOnlyWithThePassword() {
        val random = SeqRandom(5)
        val id = AgeIdentity.generate(random)
        val file = Age.encryptWithPassword(id.identityFile("2026-12-02").toByteArray(), "correct horse", random, work = 10)
        val back = String(Age.decryptWithPassword(file, "correct horse"))
        assertEquals(id.toString(), AgeIdentity.parse(back).toString())
        assertFailsWith<AgeException> { Age.decryptWithPassword(file, "wrong horse") }
        assertEquals(true, String(file, Charsets.ISO_8859_1).startsWith("age-encryption.org/v1\n-> scrypt "))
    }
}
