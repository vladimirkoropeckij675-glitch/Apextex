package com.example.engine

/**
 * Represents a directory entry inside a UnityFS AssetBundle (e.g., CAB-xxxx SerializedFile or CAB-xxxx.resS).
 */
data class UnityFsEntry(
  val path: String,
  val flags: Int,
  val data: ByteArray,
)

/**
 * Pure Kotlin UnityFS AssetBundle parser (supporting uncompressed & LZ4/LZ4HC blocks)
 * and repacker (re-wraps patched entries cleanly as an uncompressed UnityFS bundle).
 */
class UnityFsBundle(
  val formatVersion: Int,
  val playerVersion: String,
  val engineVersion: String,
  val entries: List<UnityFsEntry>,
) {

  /**
   * Rebuilds a valid UnityFS bundle containing the modified entries (stored uncompressed with flags=0
   * so Unity Android loads it natively with zero re-compression overhead).
   */
  fun rebuildWithUpdatedEntries(updatedEntries: Map<String, ByteArray>): ByteArray {
    val finalEntries =
      entries.map { entry ->
        val updated = updatedEntries[entry.path]
        if (updated != null) entry.copy(data = updated) else entry
      }

    // Concatenate entry data payloads
    val totalDataSize = finalEntries.sumOf { it.data.size.toLong() }

    // Build BlocksInfo (1 single uncompressed block + directory list)
    val blocksInfoWriter = BinaryWriter(bigEndian = true)
    blocksInfoWriter.writeBytes(ByteArray(16)) // uncompressedDataHash (16 zero bytes)
    blocksInfoWriter.writeInt(1) // 1 storage block
    blocksInfoWriter.writeInt(totalDataSize.toInt()) // uncompressedSize
    blocksInfoWriter.writeInt(totalDataSize.toInt()) // compressedSize
    blocksInfoWriter.writeShort(0) // block flags = uncompressed

    blocksInfoWriter.writeInt(finalEntries.size) // directory node count
    var offset = 0L
    for (e in finalEntries) {
      blocksInfoWriter.writeLong(offset)
      blocksInfoWriter.writeLong(e.data.size.toLong())
      blocksInfoWriter.writeInt(e.flags)
      blocksInfoWriter.writeNullTerminatedString(e.path)
      offset += e.data.size.toLong()
    }
    val blocksInfoBytes = blocksInfoWriter.toByteArray()

    // Compute exact header size to fill totalBundleSize accurately
    val headerPreview = BinaryWriter(bigEndian = true)
    writeHeader(
      writer = headerPreview,
      totalSize = 0L,
      blocksInfoSize = blocksInfoBytes.size,
      flags = 0x40, // BlocksAndDirectoryInfoCombined, uncompressed, blocksInfo at start
    )
    val headerSize = headerPreview.size
    val totalBundleSize = headerSize.toLong() + blocksInfoBytes.size.toLong() + totalDataSize

    val out = BinaryWriter(bigEndian = true)
    writeHeader(
      writer = out,
      totalSize = totalBundleSize,
      blocksInfoSize = blocksInfoBytes.size,
      flags = 0x40,
    )
    out.writeBytes(blocksInfoBytes)
    for (e in finalEntries) {
      out.writeBytes(e.data)
    }
    return out.toByteArray()
  }

  private fun writeHeader(writer: BinaryWriter, totalSize: Long, blocksInfoSize: Int, flags: Int) {
    writer.writeNullTerminatedString("UnityFS")
    writer.writeInt(formatVersion.coerceAtMost(6))
    writer.writeNullTerminatedString(playerVersion)
    writer.writeNullTerminatedString(engineVersion)
    writer.writeLong(totalSize)
    writer.writeInt(blocksInfoSize)
    writer.writeInt(blocksInfoSize)
    writer.writeInt(flags)
  }

  companion object {
    private const val COMPRESSION_MASK = 0x3F
    private const val BLOCK_INFO_AT_END = 0x80
    private const val BLOCK_INFO_NEED_PADDING_AT_START = 0x200

    fun isUnityFs(bytes: ByteArray): Boolean {
      if (bytes.size < 32) return false
      return bytes[0] == 'U'.code.toByte() &&
        bytes[1] == 'n'.code.toByte() &&
        bytes[2] == 'i'.code.toByte() &&
        bytes[3] == 't'.code.toByte() &&
        bytes[4] == 'y'.code.toByte() &&
        bytes[5] == 'F'.code.toByte() &&
        bytes[6] == 'S'.code.toByte() &&
        bytes[7] == 0.toByte()
    }

    fun parseOrNull(bytes: ByteArray): UnityFsBundle? {
      if (!isUnityFs(bytes)) return null
      return try {
        parseInternal(bytes)
      } catch (_: Throwable) {
        null
      }
    }

    private fun parseInternal(bytes: ByteArray): UnityFsBundle? {
      val r = BinaryReader(bytes, 0, bigEndian = true)
      val signature = r.readNullTerminatedString(16)
      if (signature != "UnityFS") return null
      val formatVersion = r.readInt()
      val playerVersion = r.readNullTerminatedString(32)
      val engineVersion = r.readNullTerminatedString(32)
      val totalSize = r.readLong()
      val compressedBlocksInfoSize = r.readInt()
      val uncompressedBlocksInfoSize = r.readInt()
      val flags = r.readInt()

      if (compressedBlocksInfoSize <= 0 || uncompressedBlocksInfoSize <= 0) return null
      if (uncompressedBlocksInfoSize > 32 * 1024 * 1024) return null

      if (formatVersion >= 7) {
        r.align(16)
      }

      val compressionType = flags and COMPRESSION_MASK
      val blocksInfoAtEnd = (flags and BLOCK_INFO_AT_END) != 0

      val blocksInfoRaw =
        if (blocksInfoAtEnd) {
          val endPos = totalSize.toInt().coerceAtMost(bytes.size)
          val startPos = endPos - compressedBlocksInfoSize
          if (startPos < r.position) return null
          bytes.copyOfRange(startPos, endPos)
        } else {
          r.readBytes(compressedBlocksInfoSize)
        }

      if ((flags and BLOCK_INFO_NEED_PADDING_AT_START) != 0) {
        r.align(16)
      }

      val blocksInfoBytes =
        decompressBlock(blocksInfoRaw, uncompressedBlocksInfoSize, compressionType) ?: return null

      val bi = BinaryReader(blocksInfoBytes, 0, bigEndian = true)
      bi.skip(16) // uncompressedDataHash
      val blockCount = bi.readInt()
      if (blockCount <= 0 || blockCount > 100_000) return null

      val blockUncompressedSizes = IntArray(blockCount)
      val blockCompressedSizes = IntArray(blockCount)
      val blockFlags = IntArray(blockCount)
      var totalUncompressedData = 0L

      for (i in 0 until blockCount) {
        blockUncompressedSizes[i] = bi.readInt()
        blockCompressedSizes[i] = bi.readInt()
        blockFlags[i] = bi.readUShort()
        totalUncompressedData += blockUncompressedSizes[i].toLong()
      }

      // Guard against excessive memory allocation on very large bundles
      if (totalUncompressedData <= 0L || totalUncompressedData > 180L * 1024L * 1024L) return null

      val dirCount = bi.readInt()
      if (dirCount <= 0 || dirCount > 10_000) return null

      data class DirNode(val offset: Long, val size: Long, val flags: Int, val path: String)
      val nodes = ArrayList<DirNode>(dirCount)
      for (i in 0 until dirCount) {
        val off = bi.readLong()
        val sz = bi.readLong()
        val fl = bi.readInt()
        val path = bi.readNullTerminatedString(512)
        nodes.add(DirNode(off, sz, fl, path))
      }

      // Decompress all storage blocks into a contiguous buffer
      val dataStream = ByteArray(totalUncompressedData.toInt())
      var dstOffset = 0
      for (i in 0 until blockCount) {
        val compSize = blockCompressedSizes[i]
        val uncompSize = blockUncompressedSizes[i]
        val compType = blockFlags[i] and COMPRESSION_MASK
        val compBytes = r.readBytes(compSize)
        val uncompBytes = decompressBlock(compBytes, uncompSize, compType) ?: return null
        System.arraycopy(uncompBytes, 0, dataStream, dstOffset, uncompSize)
        dstOffset += uncompSize
      }

      val entries =
        nodes.mapNotNull { n ->
          if (n.offset < 0 || n.size < 0 || n.offset + n.size > dataStream.size) {
            null
          } else {
            UnityFsEntry(
              path = n.path,
              flags = n.flags,
              data = dataStream.copyOfRange(n.offset.toInt(), (n.offset + n.size).toInt()),
            )
          }
        }

      return UnityFsBundle(
        formatVersion = formatVersion,
        playerVersion = playerVersion,
        engineVersion = engineVersion,
        entries = entries,
      )
    }

    private fun decompressBlock(src: ByteArray, uncompressedSize: Int, compressionType: Int): ByteArray? {
      return when (compressionType) {
        0 -> if (src.size >= uncompressedSize) src.copyOf(uncompressedSize) else null
        2, 3 -> decompressLz4Block(src, uncompressedSize)
        else -> null // LZMA (type 1) is rare in modern Android Unity builds
      }
    }

    /**
     * Pure Kotlin LZ4 raw block decompressor (used by UnityFS flags 2 & 3).
     */
    fun decompressLz4Block(src: ByteArray, uncompressedSize: Int): ByteArray? {
      val dst = ByteArray(uncompressedSize)
      var sIdx = 0
      var dIdx = 0
      while (sIdx < src.size && dIdx < uncompressedSize) {
        val token = src[sIdx++].toInt() and 0xFF
        var literalLen = (token ushr 4) and 0x0F
        if (literalLen == 15) {
          var b: Int
          do {
            if (sIdx >= src.size) return null
            b = src[sIdx++].toInt() and 0xFF
            literalLen += b
          } while (b == 255)
        }
        if (sIdx + literalLen > src.size || dIdx + literalLen > uncompressedSize) return null
        System.arraycopy(src, sIdx, dst, dIdx, literalLen)
        sIdx += literalLen
        dIdx += literalLen
        if (dIdx >= uncompressedSize || sIdx >= src.size) break

        if (sIdx + 2 > src.size) return null
        val matchOffset = (src[sIdx].toInt() and 0xFF) or ((src[sIdx + 1].toInt() and 0xFF) shl 8)
        sIdx += 2
        if (matchOffset <= 0 || matchOffset > dIdx) return null

        var matchLen = (token and 0x0F) + 4
        if ((token and 0x0F) == 15) {
          var b: Int
          do {
            if (sIdx >= src.size) return null
            b = src[sIdx++].toInt() and 0xFF
            matchLen += b
          } while (b == 255)
        }
        if (dIdx + matchLen > uncompressedSize) return null
        var matchPos = dIdx - matchOffset
        for (k in 0 until matchLen) {
          dst[dIdx++] = dst[matchPos++]
        }
      }
      return if (dIdx == uncompressedSize) dst else null
    }
  }
}
