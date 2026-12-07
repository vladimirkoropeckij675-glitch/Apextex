package com.example.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests validating ApexTex's Unity binary parser, Texture2D replacement & SerializedFile
 * rebuilder, UnityFS LZ4 decompressor/repacker, pixel format decoders, and APK JAR signer.
 */
class UnityEngineUnitTest {

  @Test
  fun rgba32RoundTripPreservesPixelsWithVerticalFlip() {
    // 2x2 image top-down: [Red, Green] on row 0, [Blue, White] on row 1
    val red = 0xFFFF0000.toInt()
    val green = 0xFF00FF00.toInt()
    val blue = 0xFF0000FF.toInt()
    val white = 0xFFFFFFFF.toInt()
    val topDown = intArrayOf(red, green, blue, white)

    val unityRaw = UnityTextureDecoder.encodeArgbToUnityRgba32(topDown, 2, 2)
    // Unity bottom row (row 1 = Blue, White) should come first in unityRaw
    assertEquals(0, unityRaw[0].toInt() and 0xFF) // Blue.R
    assertEquals(0, unityRaw[1].toInt() and 0xFF) // Blue.G
    assertEquals(255, unityRaw[2].toInt() and 0xFF) // Blue.B
    assertEquals(255, unityRaw[3].toInt() and 0xFF) // Blue.A

    val decoded = UnityTextureDecoder.decodeToArgb(unityRaw, 2, 2, UnityTextureFormat.RGBA32)
    assertNotNull(decoded)
    assertArrayEquals(topDown, decoded)
  }

  @Test
  fun dxt1AndEtc1DecodersProduceValidPixelArrays() {
    // 4x4 DXT1 block: c0 = pure red (0xF800), c1 = pure blue (0x001F), all pixels index 0
    val dxt1Block = byteArrayOf(0x00, 0xF8.toByte(), 0x1F, 0x00, 0, 0, 0, 0)
    val dxtPixels = UnityTextureDecoder.decodeToArgb(dxt1Block, 4, 4, UnityTextureFormat.DXT1)
    assertNotNull(dxtPixels)
    assertEquals(16, dxtPixels!!.size)
    assertEquals(0xFFFF0000.toInt(), dxtPixels[0])

    // 4x4 ETC1 individual mode block (all pixels base color)
    val etc1Block = byteArrayOf(0xF0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
    val etcPixels = UnityTextureDecoder.decodeToArgb(etc1Block, 4, 4, UnityTextureFormat.ETC_RGB4)
    assertNotNull(etcPixels)
    assertEquals(16, etcPixels!!.size)
  }

  @Test
  fun unitySerializedFileParseReplaceAndReparseRoundTrip() {
    // Construct a real Unity v21 SerializedFile (2021.3.15f1) with 1 Texture2D ("Sky_Daylight")
    // and 1 untouched dummy object (ClassID 1 = GameObject)
    val origPixels =
      intArrayOf(
        0xFF102030.toInt(),
        0xFF405060.toInt(),
        0xFF708090.toInt(),
        0xFFA0B0C0.toInt(),
      )
    val origUnityRgba = UnityTextureDecoder.encodeArgbToUnityRgba32(origPixels, 2, 2)
    val texObjBytes = buildSampleUnity2021Texture2D("Sky_Daylight", 2, 2, origUnityRgba)
    val dummyObjBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)

    val assetBytes = buildSampleSerializedFileV21(texObjBytes, dummyObjBytes)

    val parsed = UnitySerializedFile.parseOrNull(assetBytes)
    assertNotNull("SerializedFile must parse", parsed)
    assertEquals(2, parsed!!.objects.size)
    assertEquals(1, parsed.textures.size)

    val skyTex = parsed.textures[0]
    assertEquals("Sky_Daylight", skyTex.name)
    assertEquals(2, skyTex.width)
    assertEquals(2, skyTex.height)
    assertEquals(UnityTextureFormat.RGBA32, skyTex.textureFormat)
    assertArrayEquals(
      origPixels,
      UnityTextureDecoder.decodeToArgb(skyTex.imageData, 2, 2, skyTex.textureFormat),
    )

    // Replace with a brand-new 4x2 crimson texture!
    val newPixels = IntArray(8) { 0xFFE5192B.toInt() }
    val newUnityRgba = UnityTextureDecoder.encodeArgbToUnityRgba32(newPixels, 4, 2)
    val patchedBytes =
      parsed.rebuildWithReplacements(mapOf(skyTex.pathId to Triple(4, 2, newUnityRgba)))

    // Re-parse the patched SerializedFile and verify both the replaced texture AND untouched object!
    val reparsed = UnitySerializedFile.parseOrNull(patchedBytes)
    assertNotNull("Patched SerializedFile must re-parse cleanly", reparsed)
    assertEquals(2, reparsed!!.objects.size)
    assertEquals(1, reparsed.textures.size)

    val patchedTex = reparsed.textures[0]
    assertEquals("Sky_Daylight", patchedTex.name)
    assertEquals(4, patchedTex.width)
    assertEquals(2, patchedTex.height)
    assertEquals(UnityTextureFormat.RGBA32, patchedTex.textureFormat)
    assertArrayEquals(
      newPixels,
      UnityTextureDecoder.decodeToArgb(patchedTex.imageData, 4, 2, patchedTex.textureFormat),
    )

    val untouchedObj = reparsed.objects.first { it.classId == 1 }
    assertArrayEquals(dummyObjBytes, untouchedObj.rawBytes)
  }

  @Test
  fun unityFsLz4DecompressorAndBundleRepackWork() {
    // Raw LZ4 block encoding "ABCDABCD" -> 4 literals "ABCD" (token 0x40), offset=4 (0x04,0x00), matchLen=4
    val lz4Compressed = byteArrayOf(0x40, 'A'.code.toByte(), 'B'.code.toByte(), 'C'.code.toByte(), 'D'.code.toByte(), 0x04, 0x00)
    val decompressed = UnityFsBundle.decompressLz4Block(lz4Compressed, 8)
    assertNotNull(decompressed)
    assertEquals("ABCDABCD", String(decompressed!!))

    // Bundle round-trip repack
    val bundle =
      UnityFsBundle(
        formatVersion = 6,
        playerVersion = "5.x.x",
        engineVersion = "2021.3.15f1",
        entries = listOf(UnityFsEntry("CAB-test123", 4, byteArrayOf(10, 20, 30, 40))),
      )
    val packed = bundle.rebuildWithUpdatedEntries(mapOf("CAB-test123" to byteArrayOf(99, 88, 77)))
    val reparsed = UnityFsBundle.parseOrNull(packed)
    assertNotNull(reparsed)
    assertEquals(1, reparsed!!.entries.size)
    assertArrayEquals(byteArrayOf(99, 88, 77), reparsed.entries[0].data)
  }

  @Test
  fun apkJarSignerProducesManifestSfAndPkcs7Rsa() {
    val digests =
      mapOf(
        "AndroidManifest.xml" to ApkJarSigner.sha256Base64("manifest".toByteArray()),
        "assets/bin/Data/sharedassets0.assets" to ApkJarSigner.sha256Base64("assets".toByteArray()),
      )
    val sig = ApkJarSigner.signEntries(digests)
    val manifestStr = String(sig.manifestMf)
    val sfStr = String(sig.signatureSf)
    assertTrue(manifestStr.contains("ApexTex Studio by ApexMods"))
    assertTrue(manifestStr.contains("assets/bin/Data/sharedassets0.assets"))
    assertTrue(sfStr.contains("SHA-256-Digest-Manifest:"))
    assertTrue(sig.signatureBlockRsa.size > 200)
    assertEquals(0x30.toByte(), sig.signatureBlockRsa[0]) // ASN.1 DER SEQUENCE tag
  }

  private fun buildSampleUnity2021Texture2D(
    name: String,
    width: Int,
    height: Int,
    rgbaBytes: ByteArray,
  ): ByteArray {
    val w = BinaryWriter(bigEndian = false)
    w.writeAlignedString(name)
    w.writeInt(0) // m_ForcedFallbackFormat
    w.writeBoolean(false) // m_DownscaleFallback
    w.writeBoolean(false) // m_IsAlphaChannelOptional
    w.align(4)
    w.writeInt(width)
    w.writeInt(height)
    w.writeInt(rgbaBytes.size) // m_CompleteImageSize
    w.writeInt(0) // m_MipsStripped
    w.writeInt(UnityTextureFormat.RGBA32.id)
    w.writeInt(1) // m_MipCount
    w.writeBoolean(true) // m_IsReadable
    w.writeBoolean(false) // m_IsPreProcessed
    w.writeBoolean(false) // m_IgnoreMasterTextureLimit
    w.writeBoolean(false) // m_StreamingMipmaps
    w.align(4)
    w.writeInt(0) // m_StreamingMipmapsPriority
    w.writeInt(1) // m_ImageCount
    w.writeInt(2) // m_TextureDimension (2D)
    w.writeInt(1) // filterMode
    w.writeInt(1) // aniso
    w.writeInt(0) // mipBias float bits
    w.writeInt(0) // wrapU
    w.writeInt(0) // wrapV
    w.writeInt(0) // wrapW
    w.writeInt(0) // m_LightmapFormat
    w.writeInt(1) // m_ColorSpace
    w.writeInt(0) // m_PlatformBlob len = 0
    w.writeInt(rgbaBytes.size) // image data len
    w.writeBytes(rgbaBytes)
    w.align(4)
    w.writeLong(0L) // m_StreamData.offset
    w.writeInt(0) // m_StreamData.size
    w.writeAlignedString("") // m_StreamData.path
    return w.toByteArray()
  }

  private fun buildSampleSerializedFileV21(
    textureObj: ByteArray,
    dummyObj: ByteArray,
  ): ByteArray {
    val meta = BinaryWriter(bigEndian = false)
    meta.writeNullTerminatedString("2021.3.15f1")
    meta.writeInt(13) // Android targetPlatform
    meta.writeBoolean(false) // enableTypeTree = false (stripped like release APKs!)

    // 2 types: index 0 -> ClassID 28 (Texture2D), index 1 -> ClassID 1 (GameObject)
    meta.writeInt(2)
    meta.writeInt(28)
    meta.writeBoolean(false) // isStrippedType
    meta.writeShort(-1) // scriptTypeIndex
    meta.writeBytes(ByteArray(16)) // oldTypeHash

    meta.writeInt(1)
    meta.writeBoolean(false)
    meta.writeShort(-1)
    meta.writeBytes(ByteArray(16))

    // 2 objects
    val dummyOffset = ((textureObj.size + 7) / 8) * 8
    meta.writeInt(2)
    // Obj 0: Texture2D
    meta.align(4)
    meta.writeLong(1001L)
    meta.writeInt(0)
    meta.writeInt(textureObj.size)
    meta.writeInt(0)
    // Obj 1: GameObject
    meta.align(4)
    meta.writeLong(2002L)
    meta.writeInt(dummyOffset)
    meta.writeInt(dummyObj.size)
    meta.writeInt(1)

    // Trailing empty scriptTypes, externals, refTypes, userInformation
    meta.writeInt(0)
    meta.writeInt(0)
    meta.writeInt(0)
    meta.writeNullTerminatedString("")

    val metaBytes = meta.toByteArray()
    val dataOffset = ((20 + metaBytes.size + 15) / 16) * 16
    val totalSize = dataOffset + dummyOffset + dummyObj.size

    val file = BinaryWriter(bigEndian = true)
    file.writeInt(metaBytes.size)
    file.writeInt(totalSize)
    file.writeInt(21) // version 21
    file.writeInt(dataOffset)
    file.writeByte(0) // little endian
    file.writeByte(0)
    file.writeByte(0)
    file.writeByte(0)
    file.writeBytes(metaBytes)
    val pad1 = dataOffset - file.size
    if (pad1 > 0) file.writeBytes(ByteArray(pad1))
    file.writeBytes(textureObj)
    val pad2 = dummyOffset - textureObj.size
    if (pad2 > 0) file.writeBytes(ByteArray(pad2))
    file.writeBytes(dummyObj)
    return file.toByteArray()
  }
}
