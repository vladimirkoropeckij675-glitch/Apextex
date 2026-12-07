package com.example.engine

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Endian-aware binary reader with Unity 4-byte alignment helpers and bounds safety.
 */
class BinaryReader(
  private val data: ByteArray,
  var position: Int = 0,
  var bigEndian: Boolean = false,
) {
  val size: Int
    get() = data.size

  val remaining: Int
    get() = (data.size - position).coerceAtLeast(0)

  fun hasRemaining(count: Int): Boolean = position >= 0 && position + count <= data.size

  fun align(boundary: Int = 4) {
    val rem = position % boundary
    if (rem != 0) {
      position = (position + (boundary - rem)).coerceAtMost(data.size)
    }
  }

  fun skip(count: Int) {
    position = (position + count).coerceIn(0, data.size)
  }

  fun readByte(): Byte {
    require(hasRemaining(1)) { "EOF reading byte at $position/${data.size}" }
    return data[position++]
  }

  fun readUByte(): Int = readByte().toInt() and 0xFF

  fun readBoolean(): Boolean = readUByte() != 0

  fun readShort(): Short {
    require(hasRemaining(2)) { "EOF reading short at $position/${data.size}" }
    val b0 = data[position++].toInt() and 0xFF
    val b1 = data[position++].toInt() and 0xFF
    return if (bigEndian) ((b0 shl 8) or b1).toShort() else ((b1 shl 8) or b0).toShort()
  }

  fun readUShort(): Int = readShort().toInt() and 0xFFFF

  fun readInt(): Int {
    require(hasRemaining(4)) { "EOF reading int at $position/${data.size}" }
    val b0 = data[position++].toInt() and 0xFF
    val b1 = data[position++].toInt() and 0xFF
    val b2 = data[position++].toInt() and 0xFF
    val b3 = data[position++].toInt() and 0xFF
    return if (bigEndian) {
      (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    } else {
      (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
    }
  }

  fun readUInt(): Long = readInt().toLong() and 0xFFFFFFFFL

  fun readLong(): Long {
    require(hasRemaining(8)) { "EOF reading long at $position/${data.size}" }
    val i0 = readInt().toLong() and 0xFFFFFFFFL
    val i1 = readInt().toLong() and 0xFFFFFFFFL
    return if (bigEndian) {
      (i0 shl 32) or i1
    } else {
      (i1 shl 32) or i0
    }
  }

  fun readFloat(): Float = Float.fromBits(readInt())

  fun readBytes(length: Int): ByteArray {
    require(length >= 0 && hasRemaining(length)) {
      "EOF reading $length bytes at $position/${data.size}"
    }
    val out = data.copyOfRange(position, position + length)
    position += length
    return out
  }

  fun readNullTerminatedString(maxLen: Int = 512): String {
    val start = position
    var end = start
    while (end < data.size && end - start < maxLen && data[end] != 0.toByte()) {
      end++
    }
    val str = String(data, start, end - start, StandardCharsets.UTF_8)
    position = if (end < data.size && data[end] == 0.toByte()) end + 1 else end
    return str
  }

  fun readAlignedString(maxLen: Int = 4096): String {
    val len = readInt()
    require(len in 0..maxLen && hasRemaining(len)) {
      "Invalid aligned string length $len at $position/${data.size}"
    }
    val str = if (len > 0) String(data, position, len, StandardCharsets.UTF_8) else ""
    position += len
    align(4)
    return str
  }

  fun slice(offset: Int, length: Int): ByteArray {
    require(offset >= 0 && length >= 0 && offset + length <= data.size) {
      "Invalid slice [$offset..${offset + length}] for size ${data.size}"
    }
    return data.copyOfRange(offset, offset + length)
  }
}

/**
 * Endian-aware binary writer for serializing patched Unity SerializedFiles and UnityFS bundles.
 */
class BinaryWriter(var bigEndian: Boolean = false) {
  private val out = ByteArrayOutputStream()

  val size: Int
    get() = out.size()

  fun align(boundary: Int = 4) {
    val rem = out.size() % boundary
    if (rem != 0) {
      repeat(boundary - rem) { out.write(0) }
    }
  }

  fun writeByte(value: Int) {
    out.write(value and 0xFF)
  }

  fun writeBoolean(value: Boolean) {
    out.write(if (value) 1 else 0)
  }

  fun writeShort(value: Int) {
    if (bigEndian) {
      out.write((value ushr 8) and 0xFF)
      out.write(value and 0xFF)
    } else {
      out.write(value and 0xFF)
      out.write((value ushr 8) and 0xFF)
    }
  }

  fun writeInt(value: Int) {
    if (bigEndian) {
      out.write((value ushr 24) and 0xFF)
      out.write((value ushr 16) and 0xFF)
      out.write((value ushr 8) and 0xFF)
      out.write(value and 0xFF)
    } else {
      out.write(value and 0xFF)
      out.write((value ushr 8) and 0xFF)
      out.write((value ushr 16) and 0xFF)
      out.write((value ushr 24) and 0xFF)
    }
  }

  fun writeLong(value: Long) {
    if (bigEndian) {
      writeInt((value ushr 32).toInt())
      writeInt(value.toInt())
    } else {
      writeInt(value.toInt())
      writeInt((value ushr 32).toInt())
    }
  }

  fun writeBytes(bytes: ByteArray) {
    out.write(bytes)
  }

  fun writeNullTerminatedString(text: String) {
    out.write(text.toByteArray(StandardCharsets.UTF_8))
    out.write(0)
  }

  fun writeAlignedString(text: String) {
    val bytes = text.toByteArray(StandardCharsets.UTF_8)
    writeInt(bytes.size)
    out.write(bytes)
    align(4)
  }

  fun toByteArray(): ByteArray = out.toByteArray()
}
