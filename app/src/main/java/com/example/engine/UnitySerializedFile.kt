package com.example.engine

/**
 * Represents a parsed Unity Texture2D asset located inside a Unity SerializedFile (.assets / level* / CAB-*).
 */
data class ParsedUnityTexture2D(
  val pathId: Long,
  val name: String,
  val width: Int,
  val height: Int,
  val completeImageSize: Int,
  val textureFormat: UnityTextureFormat,
  val mipCount: Int,
  val imageData: ByteArray,
  val streamOffset: Long,
  val streamSize: Int,
  val streamPath: String,
  /** Byte offsets inside the original Texture2D object buffer so we can patch & rebuild accurately. */
  val layout: Texture2DBinaryLayout,
)

data class Texture2DBinaryLayout(
  val prefixBeforeWidth: ByteArray,
  val hasMipsStripped: Boolean,
  val hasMipCountInt: Boolean,
  val middleAfterMipBeforeImageData: ByteArray,
  val streamOffsetIs64Bit: Boolean,
)

data class UnityObjectEntry(
  val pathId: Long,
  val byteStart: Long,
  val byteSize: Int,
  val typeIndex: Int,
  val classId: Int,
  val rawBytes: ByteArray,
)

/**
 * Pure Kotlin Unity SerializedFile (.assets / level* / CAB-*) parser and binary patcher/rebuilder.
 * Supports Unity format versions 9 through 22+ (Unity 5.x through Unity 6).
 */
class UnitySerializedFile private constructor(
  val formatVersion: Int,
  val bigEndian: Boolean,
  val unityVersion: String,
  val rawFileBytes: ByteArray,
  val dataOffset: Long,
  val objects: List<UnityObjectEntry>,
  val textures: List<ParsedUnityTexture2D>,
  private val headerMetaBytes: ByteArray,
  private val objectTableOffsetInMeta: Int,
  private val postObjectTableMetaBytes: ByteArray,
) {

  /**
   * Rebuilds the complete SerializedFile binary with specified Texture2D replacements applied.
   * Each replacement maps `pathId -> Triple(newWidth, newHeight, unityBottomUpRgba32Bytes)`.
   * All untouched Unity objects (Meshes, Shaders, AudioClips, Prefabs, etc.) are preserved byte-for-byte.
   */
  fun rebuildWithReplacements(
    replacements: Map<Long, Triple<Int, Int, ByteArray>>,
  ): ByteArray {
    if (replacements.isEmpty()) return rawFileBytes

    val texturesByPathId = textures.associateBy { it.pathId }

    // 1. Build new object payloads & compute aligned offsets relative to dataOffset
    val patchedObjects = ArrayList<Pair<UnityObjectEntry, ByteArray>>(objects.size)
    val newRelativeOffsets = LongArray(objects.size)
    var cursor = 0L

    for ((idx, obj) in objects.withIndex()) {
      val replacement = replacements[obj.pathId]
      val payload =
        if (replacement != null && obj.classId == CLASS_ID_TEXTURE2D) {
          val parsed = texturesByPathId[obj.pathId]
          if (parsed != null) {
            buildPatchedTexture2DBytes(
              layout = parsed.layout,
              bigEndian = bigEndian,
              newWidth = replacement.first,
              newHeight = replacement.second,
              rgbaBytes = replacement.third,
            )
          } else {
            obj.rawBytes
          }
        } else {
          obj.rawBytes
        }

      // Unity aligns objects inside data section to 8-byte boundaries
      val pad = ((8 - (cursor % 8)) % 8)
      cursor += pad
      newRelativeOffsets[idx] = cursor
      cursor += payload.size.toLong()
      patchedObjects.add(obj to payload)
    }

    // 2. Rebuild metadata section with updated object table (new byteStart & byteSize)
    val metaWriter = BinaryWriter(bigEndian = bigEndian)
    metaWriter.writeBytes(headerMetaBytes.copyOfRange(0, objectTableOffsetInMeta))
    metaWriter.writeInt(patchedObjects.size)

    for ((idx, pair) in patchedObjects.withIndex()) {
      val obj = pair.first
      val payload = pair.second
      if (formatVersion >= 14) {
        metaWriter.align(4)
        metaWriter.writeLong(obj.pathId)
      } else {
        metaWriter.writeInt(obj.pathId.toInt())
      }
      if (formatVersion >= 22) {
        metaWriter.writeLong(newRelativeOffsets[idx])
      } else {
        metaWriter.writeInt(newRelativeOffsets[idx].toInt())
      }
      metaWriter.writeInt(payload.size)
      metaWriter.writeInt(obj.typeIndex)
      if (formatVersion < 16) {
        metaWriter.writeShort(obj.classId)
      }
      if (formatVersion in 11..16) {
        metaWriter.writeShort(0) // isDestroyed
      }
      if (formatVersion in 15..16) {
        metaWriter.writeByte(0) // stripped
      }
    }
    metaWriter.writeBytes(postObjectTableMetaBytes)
    val newMetaBytes = metaWriter.toByteArray()

    // 3. Compute new header + dataOffset (aligned to 16 bytes, minimum 4096 if original was >= 4096)
    val headerSize = if (formatVersion >= 22) 48 else 20
    val rawDataStart = headerSize + newMetaBytes.size
    val alignedDataOffset = ((rawDataStart + 15) / 16) * 16
    val finalDataOffset = maxOf(alignedDataOffset.toLong(), if (dataOffset <= 65536) dataOffset else alignedDataOffset.toLong())
    val totalFileSize = finalDataOffset + cursor

    // 4. Write complete SerializedFile
    val out = BinaryWriter(bigEndian = true) // Header is always big-endian!
    if (formatVersion >= 22) {
      out.writeInt(0)
      out.writeInt(0)
      out.writeInt(formatVersion)
      out.writeInt(0)
      out.writeByte(if (bigEndian) 1 else 0)
      out.writeByte(0)
      out.writeByte(0)
      out.writeByte(0)
      out.writeInt(newMetaBytes.size)
      out.writeLong(totalFileSize)
      out.writeLong(finalDataOffset)
      out.writeLong(0L)
    } else {
      out.writeInt(newMetaBytes.size)
      out.writeInt(totalFileSize.toInt())
      out.writeInt(formatVersion)
      out.writeInt(finalDataOffset.toInt())
      out.writeByte(if (bigEndian) 1 else 0)
      out.writeByte(0)
      out.writeByte(0)
      out.writeByte(0)
    }

    out.writeBytes(newMetaBytes)
    val padToData = (finalDataOffset - out.size.toLong()).toInt()
    if (padToData > 0) {
      out.writeBytes(ByteArray(padToData))
    }

    // Write objects at exact relative offsets
    var writtenData = 0L
    for ((idx, pair) in patchedObjects.withIndex()) {
      val target = newRelativeOffsets[idx]
      val gap = (target - writtenData).toInt()
      if (gap > 0) {
        out.writeBytes(ByteArray(gap))
        writtenData += gap
      }
      out.writeBytes(pair.second)
      writtenData += pair.second.size
    }

    return out.toByteArray()
  }

  private fun buildPatchedTexture2DBytes(
    layout: Texture2DBinaryLayout,
    bigEndian: Boolean,
    newWidth: Int,
    newHeight: Int,
    rgbaBytes: ByteArray,
  ): ByteArray {
    val w = BinaryWriter(bigEndian = bigEndian)
    w.writeBytes(layout.prefixBeforeWidth)
    w.writeInt(newWidth)
    w.writeInt(newHeight)
    w.writeInt(rgbaBytes.size) // m_CompleteImageSize
    if (layout.hasMipsStripped) {
      w.writeInt(0) // m_MipsStripped = 0
    }
    w.writeInt(UnityTextureFormat.RGBA32.id) // m_TextureFormat = RGBA32 (4)
    if (layout.hasMipCountInt) {
      w.writeInt(1) // m_MipCount = 1 (single base level)
    } else {
      w.writeBoolean(false) // m_MipMap = false
    }
    w.writeBytes(layout.middleAfterMipBeforeImageData)
    // Inline RGBA32 image data
    w.writeInt(rgbaBytes.size)
    w.writeBytes(rgbaBytes)
    w.align(4)
    // Clear m_StreamData so Unity reads the embedded RGBA32 buffer directly
    if (layout.streamOffsetIs64Bit) {
      w.writeLong(0L)
    } else {
      w.writeInt(0)
    }
    w.writeInt(0) // size = 0
    w.writeAlignedString("") // path = ""
    return w.toByteArray()
  }

  companion object {
    const val CLASS_ID_TEXTURE2D = 28

    /**
     * Attempts to parse a Unity SerializedFile from raw bytes. Returns null if not a valid SerializedFile.
     */
    fun parseOrNull(bytes: ByteArray): UnitySerializedFile? {
      if (bytes.size < 64) return null
      return try {
        parseInternal(bytes)
      } catch (_: Throwable) {
        null
      }
    }

    private fun parseInternal(bytes: ByteArray): UnitySerializedFile? {
      val header = BinaryReader(bytes, 0, bigEndian = true)
      val metaSizeSmall = header.readUInt()
      val fileSizeSmall = header.readUInt()
      val version = header.readInt()
      val dataOffsetSmall = header.readUInt()

      if (version !in 9..30) return null

      val bigEndian: Boolean
      val metaSize: Long
      val fileSize: Long
      val dataOffset: Long

      if (version >= 22) {
        bigEndian = header.readBoolean()
        header.skip(3)
        metaSize = header.readUInt()
        fileSize = header.readLong()
        dataOffset = header.readLong()
        header.skip(8) // unknown
      } else {
        bigEndian = header.readBoolean()
        header.skip(3)
        metaSize = metaSizeSmall
        fileSize = fileSizeSmall
        dataOffset = dataOffsetSmall
      }

      if (fileSize <= 0 || fileSize > bytes.size.toLong() + 1024L * 1024L) return null
      if (dataOffset < header.position || dataOffset > bytes.size) return null
      if (metaSize <= 0 || header.position + metaSize > bytes.size) return null

      val metaStart = header.position
      val reader = BinaryReader(bytes, metaStart, bigEndian = bigEndian)

      val unityVersion = reader.readNullTerminatedString(64)
      if (!looksLikeUnityVersion(unityVersion)) return null
      val versionParts = parseUnityVersionParts(unityVersion)

      reader.readInt() // targetPlatform
      val enableTypeTree = if (version >= 13) reader.readBoolean() else true

      // Read SerializedTypes
      val typeCount = reader.readInt()
      if (typeCount < 0 || typeCount > 50_000) return null
      val typeClassIds = IntArray(typeCount)

      for (i in 0 until typeCount) {
        val classId = reader.readInt()
        typeClassIds[i] = classId
        if (version >= 16) {
          reader.readBoolean() // isStrippedType
        }
        if (version >= 17) {
          reader.readShort() // scriptTypeIndex
        }
        if (version >= 13) {
          val hasScriptId =
            (version < 16 && classId < 0) ||
              (version >= 16 && classId == 114)
          if (hasScriptId) {
            reader.skip(16) // scriptID
          }
          reader.skip(16) // oldTypeHash
        }
        if (enableTypeTree) {
          if (version >= 12 || version == 10) {
            skipTypeTreeBlob(reader, version)
          } else {
            return null // Very old pre-Unity 5 recursive TypeTree
          }
          if (version >= 21) {
            val depCount = reader.readInt()
            if (depCount < 0 || depCount > 100_000) return null
            reader.skip(depCount * 4)
          }
        }
      }

      val objectTableOffsetInMeta = reader.position - metaStart
      val objectCount = reader.readInt()
      if (objectCount < 0 || objectCount > 500_000) return null

      val objects = ArrayList<UnityObjectEntry>(objectCount)
      for (i in 0 until objectCount) {
        val pathId =
          if (version >= 14) {
            reader.align(4)
            reader.readLong()
          } else {
            reader.readInt().toLong()
          }
        val relStart = if (version >= 22) reader.readLong() else reader.readUInt()
        val byteSize = reader.readInt()
        val typeIndex = reader.readInt()
        val classId =
          if (version < 16) {
            reader.readShort().toInt()
          } else {
            typeClassIds.getOrElse(typeIndex) { -1 }
          }
        if (version in 11..16) reader.readShort() // isDestroyed
        if (version in 15..16) reader.readByte() // stripped

        val absStart = dataOffset + relStart
        if (absStart < 0 || byteSize < 0 || absStart + byteSize > bytes.size) continue
        val objBytes = bytes.copyOfRange(absStart.toInt(), (absStart + byteSize).toInt())
        objects.add(
          UnityObjectEntry(
            pathId = pathId,
            byteStart = relStart,
            byteSize = byteSize,
            typeIndex = typeIndex,
            classId = classId,
            rawBytes = objBytes,
          )
        )
      }

      val postObjectOffset = reader.position
      val metaEnd = (metaStart + metaSize.toInt()).coerceAtMost(bytes.size)
      val headerMetaBytes = bytes.copyOfRange(metaStart, metaEnd)
      val postObjectMetaBytes =
        if (postObjectOffset <= metaEnd) {
          bytes.copyOfRange(postObjectOffset, metaEnd)
        } else {
          ByteArray(0)
        }

      // Parse all Texture2D objects (ClassID == 28)
      val textures = ArrayList<ParsedUnityTexture2D>()
      for (obj in objects) {
        if (obj.classId == CLASS_ID_TEXTURE2D) {
          val parsed = parseTexture2D(obj.pathId, obj.rawBytes, bigEndian, versionParts)
          if (parsed != null) {
            textures.add(parsed)
          }
        }
      }

      return UnitySerializedFile(
        formatVersion = version,
        bigEndian = bigEndian,
        unityVersion = unityVersion,
        rawFileBytes = bytes,
        dataOffset = dataOffset,
        objects = objects,
        textures = textures,
        headerMetaBytes = headerMetaBytes,
        objectTableOffsetInMeta = objectTableOffsetInMeta,
        postObjectTableMetaBytes = postObjectMetaBytes,
      )
    }

    private fun skipTypeTreeBlob(reader: BinaryReader, version: Int) {
      val nodeCount = reader.readInt()
      val stringBufSize = reader.readInt()
      if (nodeCount < 0 || nodeCount > 100_000 || stringBufSize < 0 || stringBufSize > 10_000_000) {
        throw IllegalArgumentException("Invalid TypeTree blob")
      }
      val nodeSize = if (version >= 19) 32 else 24
      reader.skip(nodeCount * nodeSize)
      reader.skip(stringBufSize)
    }

    private fun looksLikeUnityVersion(v: String): Boolean {
      if (v.isEmpty() || v == "0.0.0") return true
      val first = v.firstOrNull() ?: return false
      return first.isDigit() && v.contains('.')
    }

    private fun parseUnityVersionParts(v: String): Triple<Int, Int, Int> {
      val parts = v.split('.', 'f', 'p', 'a', 'b')
      val major = parts.getOrNull(0)?.toIntOrNull() ?: 2020
      val minor = parts.getOrNull(1)?.toIntOrNull() ?: 3
      val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
      return Triple(major, minor, patch)
    }

    /**
     * Parses Unity Texture2D binary layout across Unity 5.x -> Unity 6 versions.
     */
    private fun parseTexture2D(
      pathId: Long,
      objBytes: ByteArray,
      bigEndian: Boolean,
      ver: Triple<Int, Int, Int>,
    ): ParsedUnityTexture2D? {
      if (objBytes.size < 40) return null
      val major = ver.first
      val minor = ver.second

      val hasFallbackFormat = major > 2017 || (major == 2017 && minor >= 3)
      val hasAlphaOptional = major > 2020 || (major == 2020 && minor >= 2)
      val hasMipsStripped = major >= 2020
      val hasMipCountInt = major > 5 || (major == 5 && minor >= 2)
      val hasPlatformBlob = major > 2020 || (major == 2020 && minor >= 2)
      val streamOffset64 = major >= 2020

      // Try version-predicted layout first, then safe fallback combos if stripped version string
      val candidates =
        listOf(
          LayoutSpec(hasFallbackFormat, hasAlphaOptional, hasMipsStripped, hasMipCountInt, hasPlatformBlob, streamOffset64),
          LayoutSpec(true, true, true, true, true, true),
          LayoutSpec(true, false, true, true, false, true),
          LayoutSpec(true, false, false, true, false, false),
          LayoutSpec(false, false, false, true, false, false),
        ).distinct()

      for (spec in candidates) {
        val attempt = tryParseTexture2DWithSpec(pathId, objBytes, bigEndian, ver, spec)
        if (attempt != null) return attempt
      }
      return null
    }

    private data class LayoutSpec(
      val hasFallbackFormat: Boolean,
      val hasAlphaOptional: Boolean,
      val hasMipsStripped: Boolean,
      val hasMipCountInt: Boolean,
      val hasPlatformBlob: Boolean,
      val streamOffset64: Boolean,
    )

    private fun tryParseTexture2DWithSpec(
      pathId: Long,
      objBytes: ByteArray,
      bigEndian: Boolean,
      ver: Triple<Int, Int, Int>,
      spec: LayoutSpec,
    ): ParsedUnityTexture2D? {
      return try {
        val r = BinaryReader(objBytes, 0, bigEndian)
        val name = r.readAlignedString(512)
        if (spec.hasFallbackFormat) {
          r.readInt() // m_ForcedFallbackFormat
          r.readBoolean() // m_DownscaleFallback
          if (spec.hasAlphaOptional) {
            r.readBoolean() // m_IsAlphaChannelOptional
          }
          r.align(4)
        }

        val widthOffset = r.position
        val width = r.readInt()
        val height = r.readInt()
        val completeImageSize = r.readInt()
        if (width !in 1..8192 || height !in 1..8192 || completeImageSize < 0) return null

        if (spec.hasMipsStripped) {
          val mipsStripped = r.readInt()
          if (mipsStripped !in 0..20) return null
        }

        val formatId = r.readInt()
        if (!UnityTextureFormat.isKnownValid(formatId)) return null
        val format = UnityTextureFormat.fromId(formatId)

        val mipCount =
          if (spec.hasMipCountInt) {
            val mc = r.readInt()
            if (mc !in 0..20) return null
            mc
          } else {
            if (r.readBoolean()) 2 else 1
          }

        val middleStart = r.position

        // m_IsReadable, m_IsPreProcessed, m_IgnoreMasterTextureLimit, m_StreamingMipmaps
        r.readBoolean() // m_IsReadable
        val major = ver.first
        val minor = ver.second
        if (major >= 2020) r.readBoolean() // m_IsPreProcessed
        if (major > 2019 || (major == 2019 && minor >= 3)) {
          // m_IgnoreMasterTextureLimit (Unity 2019.3+) or m_IgnoreMipmapLimit (2022.2+)
          if (major > 2022 || (major == 2022 && minor >= 2)) {
            r.align(4)
            r.readAlignedString(256) // m_MipmapLimitGroupName
            r.readBoolean() // m_IgnoreMipmapLimit
          } else {
            r.readBoolean()
          }
        }
        val hasStreamingMips = major > 2018 || (major == 2018 && minor >= 2)
        if (hasStreamingMips) {
          r.readBoolean() // m_StreamingMipmaps
        }
        r.align(4)
        if (hasStreamingMips) {
          r.readInt() // m_StreamingMipmapsPriority
        }

        val imageCount = r.readInt()
        val textureDimension = r.readInt()
        if (imageCount !in 1..6 || textureDimension !in 1..6) return null

        // GLTextureSettings: filterMode, aniso, mipBias, wrapU, wrapV, wrapW
        r.readInt() // m_FilterMode
        r.readInt() // m_Aniso
        r.readFloat() // m_MipBias
        r.readInt() // m_WrapU
        if (major >= 2017) {
          r.readInt() // m_WrapV
          r.readInt() // m_WrapW
        }

        r.readInt() // m_LightmapFormat
        r.readInt() // m_ColorSpace

        if (spec.hasPlatformBlob) {
          val blobLen = r.readInt()
          if (blobLen < 0 || blobLen > 65536 || !r.hasRemaining(blobLen)) return null
          r.skip(blobLen)
          r.align(4)
        }

        val middleEnd = r.position

        // image data vector
        val dataSize = r.readInt()
        if (dataSize < 0 || !r.hasRemaining(dataSize)) return null
        val imageData = r.readBytes(dataSize)
        r.align(4)

        // m_StreamData (if remaining bytes exist)
        var streamOffset = 0L
        var streamSize = 0
        var streamPath = ""
        if (r.remaining >= 12) {
          streamOffset = if (spec.streamOffset64) r.readLong() else r.readUInt()
          streamSize = r.readInt()
          streamPath = r.readAlignedString(512)
          if (streamSize < 0) return null
        }

        // Must have either inline image data or valid streaming data
        if (imageData.isEmpty() && (streamSize <= 0 || streamPath.isEmpty())) {
          return null
        }

        ParsedUnityTexture2D(
          pathId = pathId,
          name = name.ifBlank { "Texture_$pathId" },
          width = width,
          height = height,
          completeImageSize = completeImageSize,
          textureFormat = format,
          mipCount = mipCount.coerceAtLeast(1),
          imageData = imageData,
          streamOffset = streamOffset,
          streamSize = streamSize,
          streamPath = streamPath,
          layout =
            Texture2DBinaryLayout(
              prefixBeforeWidth = objBytes.copyOfRange(0, widthOffset),
              hasMipsStripped = spec.hasMipsStripped,
              hasMipCountInt = spec.hasMipCountInt,
              middleAfterMipBeforeImageData = objBytes.copyOfRange(middleStart, middleEnd),
              streamOffsetIs64Bit = spec.streamOffset64,
            ),
        )
      } catch (_: Throwable) {
        null
      }
    }
  }
}
