package com.example.engine

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Generates standard APK v1 (JAR) signature entries (`META-INF/MANIFEST.MF`, `META-INF/APEXMODS.SF`,
 * and DER-encoded PKCS#7 SignedData `META-INF/APEXMODS.RSA`) using pure JCA without external libraries.
 */
object ApkJarSigner {

  private val cachedKeyPair: KeyPair by lazy {
    val gen = KeyPairGenerator.getInstance("RSA")
    gen.initialize(2048)
    gen.generateKeyPair()
  }

  private val cachedSelfSignedCertDer: ByteArray by lazy {
    buildSelfSignedX509Cert(cachedKeyPair)
  }

  data class SignatureEntries(
    val manifestMf: ByteArray,
    val signatureSf: ByteArray,
    val signatureBlockRsa: ByteArray,
  )

  /**
   * Computes SHA-256 Base64 digest for an APK entry.
   */
  fun sha256Base64(data: ByteArray): String {
    val md = MessageDigest.getInstance("SHA-256")
    return encodeBase64(md.digest(data))
  }

  /**
   * Builds MANIFEST.MF, APEXMODS.SF, and PKCS#7 APEXMODS.RSA from a map of `entryPath -> sha256Base64`.
   */
  fun signEntries(entryDigests: Map<String, String>): SignatureEntries {
    // 1. Build META-INF/MANIFEST.MF
    val manifestBuilder = StringBuilder()
    manifestBuilder.append("Manifest-Version: 1.0\r\n")
    manifestBuilder.append("Created-By: ApexTex Studio by ApexMods\r\n\r\n")

    val sectionDigests = LinkedHashMap<String, String>()
    for ((name, digest) in entryDigests) {
      val section = "Name: $name\r\nSHA-256-Digest: $digest\r\n\r\n"
      manifestBuilder.append(section)
      sectionDigests[name] = sha256Base64(section.toByteArray(StandardCharsets.UTF_8))
    }
    val manifestBytes = manifestBuilder.toString().toByteArray(StandardCharsets.UTF_8)
    val manifestWholeDigest = sha256Base64(manifestBytes)

    // 2. Build META-INF/APEXMODS.SF
    val sfBuilder = StringBuilder()
    sfBuilder.append("Signature-Version: 1.0\r\n")
    sfBuilder.append("Created-By: ApexTex Studio by ApexMods\r\n")
    sfBuilder.append("SHA-256-Digest-Manifest: $manifestWholeDigest\r\n\r\n")
    for ((name, secDigest) in sectionDigests) {
      sfBuilder.append("Name: $name\r\n")
      sfBuilder.append("SHA-256-Digest: $secDigest\r\n\r\n")
    }
    val sfBytes = sfBuilder.toString().toByteArray(StandardCharsets.UTF_8)

    // 3. Sign APEXMODS.SF using SHA256withRSA and wrap in PKCS#7 SignedData DER block
    val signer = Signature.getInstance("SHA256withRSA")
    signer.initSign(cachedKeyPair.private)
    signer.update(sfBytes)
    val rawSignature = signer.sign()

    val pkcs7Der = buildPkcs7SignedData(cachedSelfSignedCertDer, rawSignature)

    return SignatureEntries(
      manifestMf = manifestBytes,
      signatureSf = sfBytes,
      signatureBlockRsa = pkcs7Der,
    )
  }

  private fun encodeBase64(bytes: ByteArray): String =
    try {
      Base64.getEncoder().encodeToString(bytes)
    } catch (_: Throwable) {
      android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }

  // --- Minimal ASN.1 DER encoder for X.509 v3 Certificate & PKCS#7 SignedData ---

  private val OID_SHA256_WITH_RSA = intArrayOf(1, 2, 840, 113549, 1, 1, 11)
  private val OID_RSA_ENCRYPTION = intArrayOf(1, 2, 840, 113549, 1, 1, 1)
  private val OID_SHA256 = intArrayOf(2, 16, 840, 1, 101, 3, 4, 2, 1)
  private val OID_PKCS7_SIGNED_DATA = intArrayOf(1, 2, 840, 113549, 1, 7, 2)
  private val OID_PKCS7_DATA = intArrayOf(1, 2, 840, 113549, 1, 7, 1)
  private val OID_COMMON_NAME = intArrayOf(2, 5, 4, 3)

  private val CERT_SERIAL = BigInteger.valueOf(0x41504558L) // "APEX"

  private fun buildSelfSignedX509Cert(keyPair: KeyPair): ByteArray {
    val subject = buildDnCommonName("ApexMods")
    val algId = derSequence(derOid(OID_SHA256_WITH_RSA), derNull())
    val validity = derSequence(derUtcTime(Date(System.currentTimeMillis() - 86_400_000L)), derUtcTime(Date(System.currentTimeMillis() + 315_360_000_000L)))
    val spki = keyPair.public.encoded // Already a valid DER SubjectPublicKeyInfo

    val tbsCert =
      derSequence(
        derContextExplicit(0, derInteger(BigInteger.valueOf(2))), // v3
        derInteger(CERT_SERIAL),
        algId,
        subject,
        validity,
        subject,
        spki,
      )

    val sig = Signature.getInstance("SHA256withRSA")
    sig.initSign(keyPair.private)
    sig.update(tbsCert)
    val signatureBytes = sig.sign()

    return derSequence(tbsCert, algId, derBitString(signatureBytes))
  }

  private fun buildPkcs7SignedData(certDer: ByteArray, signatureBytes: ByteArray): ByteArray {
    val sha256AlgId = derSequence(derOid(OID_SHA256), derNull())
    val rsaAlgId = derSequence(derOid(OID_RSA_ENCRYPTION), derNull())

    val digestAlgorithms = derSet(sha256AlgId)
    val contentInfo = derSequence(derOid(OID_PKCS7_DATA))
    val certificates = derContextImplicit(0, certDer)

    val issuerAndSerial = derSequence(buildDnCommonName("ApexMods"), derInteger(CERT_SERIAL))
    val signerInfo =
      derSequence(
        derInteger(BigInteger.ONE), // version 1
        issuerAndSerial,
        sha256AlgId,
        rsaAlgId,
        derOctetString(signatureBytes),
      )
    val signerInfos = derSet(signerInfo)

    val signedData =
      derSequence(
        derInteger(BigInteger.ONE), // version 1
        digestAlgorithms,
        contentInfo,
        certificates,
        signerInfos,
      )

    return derSequence(derOid(OID_PKCS7_SIGNED_DATA), derContextExplicit(0, signedData))
  }

  private fun buildDnCommonName(cn: String): ByteArray {
    val atv = derSequence(derOid(OID_COMMON_NAME), derUtf8String(cn))
    return derSequence(derSet(atv))
  }

  private fun derTag(tag: Int, content: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(tag)
    val len = content.size
    if (len < 128) {
      out.write(len)
    } else {
      val lenBytes = ByteArrayOutputStream()
      var rem = len
      while (rem > 0) {
        lenBytes.write(rem and 0xFF)
        rem = rem ushr 8
      }
      val lb = lenBytes.toByteArray().reversedArray()
      out.write(0x80 or lb.size)
      out.write(lb)
    }
    out.write(content)
    return out.toByteArray()
  }

  private fun concat(vararg parts: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    for (p in parts) out.write(p)
    return out.toByteArray()
  }

  private fun derSequence(vararg items: ByteArray): ByteArray = derTag(0x30, concat(*items))

  private fun derSet(vararg items: ByteArray): ByteArray = derTag(0x31, concat(*items))

  private fun derContextExplicit(tagNum: Int, item: ByteArray): ByteArray =
    derTag(0xA0 or tagNum, item)

  private fun derContextImplicit(tagNum: Int, rawContent: ByteArray): ByteArray =
    derTag(0xA0 or tagNum, rawContent)

  private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

  private fun derOctetString(bytes: ByteArray): ByteArray = derTag(0x04, bytes)

  private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

  private fun derUtf8String(s: String): ByteArray = derTag(0x0C, s.toByteArray(StandardCharsets.UTF_8))

  private fun derBitString(bytes: ByteArray): ByteArray {
    val out = ByteArray(bytes.size + 1)
    out[0] = 0
    System.arraycopy(bytes, 0, out, 1, bytes.size)
    return derTag(0x03, out)
  }

  private fun derUtcTime(date: Date): ByteArray {
    val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
    fmt.timeZone = TimeZone.getTimeZone("UTC")
    return derTag(0x17, fmt.format(date).toByteArray(StandardCharsets.US_ASCII))
  }

  private fun derOid(oid: IntArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(oid[0] * 40 + oid[1])
    for (i in 2 until oid.size) {
      var v = oid[i]
      val stack = IntArray(8)
      var count = 0
      stack[count++] = v and 0x7F
      v = v ushr 7
      while (v > 0) {
        stack[count++] = (v and 0x7F) or 0x80
        v = v ushr 7
      }
      for (k in count - 1 downTo 0) out.write(stack[k])
    }
    return derTag(0x06, out.toByteArray())
  }
}
