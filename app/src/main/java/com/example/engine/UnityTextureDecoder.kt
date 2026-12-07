package com.example.engine

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Pure Kotlin + Android GLES3 decoder for Unity Texture2D payloads into standard ARGB_8888 pixels
 * and encoder back to Unity's bottom-up RGBA32 format for lossless in-APK replacement.
 */
object UnityTextureDecoder {

  /**
   * Decodes raw Unity Texture2D bytes into top-down ARGB_8888 pixel ints (ready for Bitmap.createBitmap).
   * Unity stores Texture2D rows bottom-to-top, so output is flipped vertically.
   */
  fun decodeToArgb(
    raw: ByteArray,
    width: Int,
    height: Int,
    format: UnityTextureFormat,
  ): IntArray? {
    if (width <= 0 || height <= 0 || width > 8192 || height > 8192 || raw.isEmpty()) return null
    val bottomUp =
      when (format) {
        UnityTextureFormat.RGBA32 -> decodeRgba32(raw, width, height)
        UnityTextureFormat.ARGB32 -> decodeArgb32(raw, width, height)
        UnityTextureFormat.BGRA32 -> decodeBgra32(raw, width, height)
        UnityTextureFormat.RGB24 -> decodeRgb24(raw, width, height)
        UnityTextureFormat.RGB565 -> decodeRgb565(raw, width, height)
        UnityTextureFormat.RGBA4444 -> decodeRgba4444(raw, width, height)
        UnityTextureFormat.ARGB4444 -> decodeArgb4444(raw, width, height)
        UnityTextureFormat.ALPHA8 -> decodeAlpha8(raw, width, height)
        UnityTextureFormat.R8 -> decodeR8(raw, width, height)
        UnityTextureFormat.RG16 -> decodeRg16(raw, width, height)
        UnityTextureFormat.R16 -> decodeR16(raw, width, height)
        UnityTextureFormat.DXT1 -> decodeDxt1(raw, width, height)
        UnityTextureFormat.DXT5 -> decodeDxt5(raw, width, height)
        UnityTextureFormat.ETC_RGB4 -> decodeEtc(raw, width, height, mode = EtcMode.ETC1)
        UnityTextureFormat.ETC2_RGB -> decodeEtc(raw, width, height, mode = EtcMode.ETC2_RGB)
        UnityTextureFormat.ETC2_RGBA1 -> decodeEtc(raw, width, height, mode = EtcMode.ETC2_RGBA1)
        UnityTextureFormat.ETC2_RGBA8 -> decodeEtc(raw, width, height, mode = EtcMode.ETC2_RGBA8)
        else -> {
          if (format.isAstc()) {
            decodeAstcViaGlesOrFallback(raw, width, height, format)
          } else {
            null
          }
        }
      } ?: return null

    return flipVertical(bottomUp, width, height)
  }

  fun decodeToBitmap(
    raw: ByteArray,
    width: Int,
    height: Int,
    format: UnityTextureFormat,
  ): Bitmap? {
    val pixels = decodeToArgb(raw, width, height, format) ?: return null
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap
  }

  /**
   * Encodes top-down ARGB_8888 pixel array into bottom-up RGBA32 bytes for Unity Texture2D injection.
   */
  fun encodeArgbToUnityRgba32(pixels: IntArray, width: Int, height: Int): ByteArray {
    val out = ByteArray(width * height * 4)
    var dst = 0
    for (y in height - 1 downTo 0) {
      val rowOffset = y * width
      for (x in 0 until width) {
        val c = pixels[rowOffset + x]
        out[dst++] = ((c ushr 16) and 0xFF).toByte() // R
        out[dst++] = ((c ushr 8) and 0xFF).toByte() // G
        out[dst++] = (c and 0xFF).toByte() // B
        out[dst++] = ((c ushr 24) and 0xFF).toByte() // A
      }
    }
    return out
  }

  fun encodeBitmapToUnityRgba32(bitmap: Bitmap): ByteArray {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return encodeArgbToUnityRgba32(pixels, w, h)
  }

  private fun flipVertical(pixels: IntArray, width: Int, height: Int): IntArray {
    val out = IntArray(width * height)
    for (y in 0 until height) {
      System.arraycopy(pixels, (height - 1 - y) * width, out, y * width, width)
    }
    return out
  }

  private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
    ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

  private fun clampByte(v: Int): Int = v.coerceIn(0, 255)

  // --- Uncompressed formats ---

  private fun decodeRgba32(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 4) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val r = raw[src++].toInt() and 0xFF
      val g = raw[src++].toInt() and 0xFF
      val b = raw[src++].toInt() and 0xFF
      val a = raw[src++].toInt() and 0xFF
      out[i] = argb(a, r, g, b)
    }
    return out
  }

  private fun decodeArgb32(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 4) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val a = raw[src++].toInt() and 0xFF
      val r = raw[src++].toInt() and 0xFF
      val g = raw[src++].toInt() and 0xFF
      val b = raw[src++].toInt() and 0xFF
      out[i] = argb(a, r, g, b)
    }
    return out
  }

  private fun decodeBgra32(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 4) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val b = raw[src++].toInt() and 0xFF
      val g = raw[src++].toInt() and 0xFF
      val r = raw[src++].toInt() and 0xFF
      val a = raw[src++].toInt() and 0xFF
      out[i] = argb(a, r, g, b)
    }
    return out
  }

  private fun decodeRgb24(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 3) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val r = raw[src++].toInt() and 0xFF
      val g = raw[src++].toInt() and 0xFF
      val b = raw[src++].toInt() and 0xFF
      out[i] = argb(255, r, g, b)
    }
    return out
  }

  private fun decodeRgb565(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 2) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val lo = raw[src++].toInt() and 0xFF
      val hi = raw[src++].toInt() and 0xFF
      val v = (hi shl 8) or lo
      val r5 = (v ushr 11) and 0x1F
      val g6 = (v ushr 5) and 0x3F
      val b5 = v and 0x1F
      val r = (r5 shl 3) or (r5 ushr 2)
      val g = (g6 shl 2) or (g6 ushr 4)
      val b = (b5 shl 3) or (b5 ushr 2)
      out[i] = argb(255, r, g, b)
    }
    return out
  }

  private fun decodeRgba4444(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 2) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val lo = raw[src++].toInt() and 0xFF
      val hi = raw[src++].toInt() and 0xFF
      val v = (hi shl 8) or lo
      val r = ((v ushr 12) and 0xF) * 17
      val g = ((v ushr 8) and 0xF) * 17
      val b = ((v ushr 4) and 0xF) * 17
      val a = (v and 0xF) * 17
      out[i] = argb(a, r, g, b)
    }
    return out
  }

  private fun decodeArgb4444(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 2) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val lo = raw[src++].toInt() and 0xFF
      val hi = raw[src++].toInt() and 0xFF
      val v = (hi shl 8) or lo
      val a = ((v ushr 12) and 0xF) * 17
      val r = ((v ushr 8) and 0xF) * 17
      val g = ((v ushr 4) and 0xF) * 17
      val b = (v and 0xF) * 17
      out[i] = argb(a, r, g, b)
    }
    return out
  }

  private fun decodeAlpha8(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count) return null
    val out = IntArray(count)
    for (i in 0 until count) {
      val a = raw[i].toInt() and 0xFF
      out[i] = argb(a, 255, 255, 255)
    }
    return out
  }

  private fun decodeR8(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count) return null
    val out = IntArray(count)
    for (i in 0 until count) {
      val r = raw[i].toInt() and 0xFF
      out[i] = argb(255, r, r, r)
    }
    return out
  }

  private fun decodeRg16(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 2) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      val r = raw[src++].toInt() and 0xFF
      val g = raw[src++].toInt() and 0xFF
      out[i] = argb(255, r, g, 0)
    }
    return out
  }

  private fun decodeR16(raw: ByteArray, w: Int, h: Int): IntArray? {
    val count = w * h
    if (raw.size < count * 2) return null
    val out = IntArray(count)
    var src = 0
    for (i in 0 until count) {
      src++ // low byte
      val hi = raw[src++].toInt() and 0xFF
      out[i] = argb(255, hi, hi, hi)
    }
    return out
  }

  // --- S3TC / DXT1 & DXT5 ---

  private fun decodeDxt1(raw: ByteArray, w: Int, h: Int): IntArray? {
    val blocksX = (w + 3) / 4
    val blocksY = (h + 3) / 4
    if (raw.size < blocksX * blocksY * 8) return null
    val out = IntArray(w * h)
    val palette = IntArray(4)
    var src = 0
    for (by in 0 until blocksY) {
      for (bx in 0 until blocksX) {
        val c0 = (raw[src].toInt() and 0xFF) or ((raw[src + 1].toInt() and 0xFF) shl 8)
        val c1 = (raw[src + 2].toInt() and 0xFF) or ((raw[src + 3].toInt() and 0xFF) shl 8)
        val bits =
          (raw[src + 4].toInt() and 0xFF) or
            ((raw[src + 5].toInt() and 0xFF) shl 8) or
            ((raw[src + 6].toInt() and 0xFF) shl 16) or
            ((raw[src + 7].toInt() and 0xFF) shl 24)
        src += 8

        val r0 = ((c0 ushr 11) and 0x1F) * 255 / 31
        val g0 = ((c0 ushr 5) and 0x3F) * 255 / 63
        val b0 = (c0 and 0x1F) * 255 / 31
        val r1 = ((c1 ushr 11) and 0x1F) * 255 / 31
        val g1 = ((c1 ushr 5) and 0x3F) * 255 / 63
        val b1 = (c1 and 0x1F) * 255 / 31

        palette[0] = argb(255, r0, g0, b0)
        palette[1] = argb(255, r1, g1, b1)
        if (c0 > c1) {
          palette[2] = argb(255, (2 * r0 + r1) / 3, (2 * g0 + g1) / 3, (2 * b0 + b1) / 3)
          palette[3] = argb(255, (r0 + 2 * r1) / 3, (g0 + 2 * g1) / 3, (b0 + 2 * b1) / 3)
        } else {
          palette[2] = argb(255, (r0 + r1) / 2, (g0 + g1) / 2, (b0 + b1) / 2)
          palette[3] = argb(0, 0, 0, 0)
        }

        for (py in 0 until 4) {
          val y = by * 4 + py
          if (y >= h) continue
          for (px in 0 until 4) {
            val x = bx * 4 + px
            if (x >= w) continue
            val idx = (bits ushr ((py * 4 + px) * 2)) and 0x3
            out[y * w + x] = palette[idx]
          }
        }
      }
    }
    return out
  }

  private fun decodeDxt5(raw: ByteArray, w: Int, h: Int): IntArray? {
    val blocksX = (w + 3) / 4
    val blocksY = (h + 3) / 4
    if (raw.size < blocksX * blocksY * 16) return null
    val out = IntArray(w * h)
    val alphas = IntArray(8)
    val paletteR = IntArray(4)
    val paletteG = IntArray(4)
    val paletteB = IntArray(4)
    var src = 0
    for (by in 0 until blocksY) {
      for (bx in 0 until blocksX) {
        val a0 = raw[src].toInt() and 0xFF
        val a1 = raw[src + 1].toInt() and 0xFF
        var alphaBits = 0L
        for (k in 0 until 6) {
          alphaBits = alphaBits or ((raw[src + 2 + k].toLong() and 0xFFL) shl (k * 8))
        }
        alphas[0] = a0
        alphas[1] = a1
        if (a0 > a1) {
          for (i in 1..6) alphas[i + 1] = ((7 - i) * a0 + i * a1) / 7
        } else {
          for (i in 1..4) alphas[i + 1] = ((5 - i) * a0 + i * a1) / 5
          alphas[6] = 0
          alphas[7] = 255
        }

        val cOff = src + 8
        val c0 = (raw[cOff].toInt() and 0xFF) or ((raw[cOff + 1].toInt() and 0xFF) shl 8)
        val c1 = (raw[cOff + 2].toInt() and 0xFF) or ((raw[cOff + 3].toInt() and 0xFF) shl 8)
        val bits =
          (raw[cOff + 4].toInt() and 0xFF) or
            ((raw[cOff + 5].toInt() and 0xFF) shl 8) or
            ((raw[cOff + 6].toInt() and 0xFF) shl 16) or
            ((raw[cOff + 7].toInt() and 0xFF) shl 24)
        src += 16

        paletteR[0] = ((c0 ushr 11) and 0x1F) * 255 / 31
        paletteG[0] = ((c0 ushr 5) and 0x3F) * 255 / 63
        paletteB[0] = (c0 and 0x1F) * 255 / 31
        paletteR[1] = ((c1 ushr 11) and 0x1F) * 255 / 31
        paletteG[1] = ((c1 ushr 5) and 0x3F) * 255 / 63
        paletteB[1] = (c1 and 0x1F) * 255 / 31
        paletteR[2] = (2 * paletteR[0] + paletteR[1]) / 3
        paletteG[2] = (2 * paletteG[0] + paletteG[1]) / 3
        paletteB[2] = (2 * paletteB[0] + paletteB[1]) / 3
        paletteR[3] = (paletteR[0] + 2 * paletteR[1]) / 3
        paletteG[3] = (paletteG[0] + 2 * paletteG[1]) / 3
        paletteB[3] = (paletteB[0] + 2 * paletteB[1]) / 3

        for (py in 0 until 4) {
          val y = by * 4 + py
          if (y >= h) continue
          for (px in 0 until 4) {
            val x = bx * 4 + px
            if (x >= w) continue
            val pIdx = py * 4 + px
            val cIdx = (bits ushr (pIdx * 2)) and 0x3
            val aIdx = ((alphaBits ushr (pIdx * 3)) and 0x7L).toInt()
            out[y * w + x] = argb(alphas[aIdx], paletteR[cIdx], paletteG[cIdx], paletteB[cIdx])
          }
        }
      }
    }
    return out
  }

  // --- ETC1 / ETC2_RGB / ETC2_RGBA1 / ETC2_RGBA8 ---

  private enum class EtcMode {
    ETC1,
    ETC2_RGB,
    ETC2_RGBA1,
    ETC2_RGBA8,
  }

  private val ETC_MODIFIER_TABLE =
    arrayOf(
      intArrayOf(2, 8, -2, -8),
      intArrayOf(5, 17, -5, -17),
      intArrayOf(9, 29, -9, -29),
      intArrayOf(13, 42, -13, -42),
      intArrayOf(18, 60, -18, -60),
      intArrayOf(24, 80, -24, -80),
      intArrayOf(33, 106, -33, -106),
      intArrayOf(47, 183, -47, -183),
    )

  private val ETC2_DISTANCE_TABLE = intArrayOf(3, 6, 11, 16, 23, 32, 41, 64)

  private val EAC_ALPHA_MODIFIERS =
    arrayOf(
      intArrayOf(-3, -6, -9, -15, 2, 5, 8, 14),
      intArrayOf(-3, -7, -10, -13, 2, 6, 9, 12),
      intArrayOf(-2, -5, -8, -13, 1, 4, 7, 12),
      intArrayOf(-2, -4, -6, -13, 1, 3, 5, 12),
      intArrayOf(-3, -6, -8, -12, 2, 5, 7, 11),
      intArrayOf(-3, -7, -9, -11, 2, 6, 8, 10),
      intArrayOf(-4, -7, -8, -11, 3, 6, 7, 10),
      intArrayOf(-3, -5, -8, -11, 2, 4, 7, 10),
      intArrayOf(-2, -6, -8, -10, 1, 5, 7, 9),
      intArrayOf(-2, -5, -8, -10, 1, 4, 7, 9),
      intArrayOf(-2, -4, -8, -10, 1, 3, 7, 9),
      intArrayOf(-2, -5, -7, -10, 1, 4, 6, 9),
      intArrayOf(-3, -4, -7, -10, 2, 3, 6, 9),
      intArrayOf(-1, -2, -3, -10, 0, 1, 2, 9),
      intArrayOf(-4, -6, -8, -9, 3, 5, 7, 8),
      intArrayOf(-3, -5, -7, -9, 2, 4, 6, 8),
    )

  private fun decodeEtc(raw: ByteArray, w: Int, h: Int, mode: EtcMode): IntArray? {
    val blocksX = (w + 3) / 4
    val blocksY = (h + 3) / 4
    val bytesPerBlock = if (mode == EtcMode.ETC2_RGBA8) 16 else 8
    if (raw.size < blocksX * blocksY * bytesPerBlock) return null
    val out = IntArray(w * h)
    val blockPixels = IntArray(16)
    val blockAlphas = IntArray(16)
    var src = 0

    for (by in 0 until blocksY) {
      for (bx in 0 until blocksX) {
        if (mode == EtcMode.ETC2_RGBA8) {
          decodeEacAlphaBlock(raw, src, blockAlphas)
          decodeEtcColorBlock(raw, src + 8, blockPixels, allowEtc2 = true, punchthrough = false)
          for (i in 0 until 16) {
            blockPixels[i] = (blockPixels[i] and 0x00FFFFFF) or ((blockAlphas[i] and 0xFF) shl 24)
          }
          src += 16
        } else {
          decodeEtcColorBlock(
            raw,
            src,
            blockPixels,
            allowEtc2 = mode != EtcMode.ETC1,
            punchthrough = mode == EtcMode.ETC2_RGBA1,
          )
          src += 8
        }

        for (py in 0 until 4) {
          val y = by * 4 + py
          if (y >= h) continue
          for (px in 0 until 4) {
            val x = bx * 4 + px
            if (x >= w) continue
            // ETC blocks are column-major: index = px * 4 + py
            out[y * w + x] = blockPixels[px * 4 + py]
          }
        }
      }
    }
    return out
  }

  private fun decodeEacAlphaBlock(raw: ByteArray, offset: Int, outAlpha: IntArray) {
    val base = raw[offset].toInt() and 0xFF
    val mulAndTable = raw[offset + 1].toInt() and 0xFF
    val multiplier = (mulAndTable ushr 4) and 0xF
    val table = EAC_ALPHA_MODIFIERS[mulAndTable and 0xF]
    var bits = 0L
    for (i in 2 until 8) {
      bits = (bits shl 8) or (raw[offset + i].toLong() and 0xFFL)
    }
    for (i in 0 until 16) {
      val idx = ((bits ushr ((15 - i) * 3)) and 0x7L).toInt()
      outAlpha[i] = clampByte(base + table[idx] * multiplier)
    }
  }

  private fun signExtend3(v: Int): Int = if ((v and 0x4) != 0) v - 8 else v

  private fun extend4to8(v: Int): Int = (v shl 4) or v

  private fun extend5to8(v: Int): Int = (v shl 3) or (v ushr 2)

  private fun extend6to8(v: Int): Int = (v shl 2) or (v ushr 4)

  private fun extend7to8(v: Int): Int = (v shl 1) or (v ushr 6)

  private fun decodeEtcColorBlock(
    raw: ByteArray,
    offset: Int,
    out: IntArray,
    allowEtc2: Boolean,
    punchthrough: Boolean,
  ) {
    val b0 = raw[offset].toInt() and 0xFF
    val b1 = raw[offset + 1].toInt() and 0xFF
    val b2 = raw[offset + 2].toInt() and 0xFF
    val b3 = raw[offset + 3].toInt() and 0xFF
    val hi = (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    val lo =
      ((raw[offset + 4].toInt() and 0xFF) shl 24) or
        ((raw[offset + 5].toInt() and 0xFF) shl 16) or
        ((raw[offset + 6].toInt() and 0xFF) shl 8) or
        (raw[offset + 7].toInt() and 0xFF)

    val diffBit = (b3 and 0x02) != 0
    val flipBit = (b3 and 0x01) != 0

    if (allowEtc2 && (diffBit || punchthrough)) {
      val r5 = (b0 ushr 3) and 0x1F
      val dr = signExtend3(b0 and 0x7)
      val g5 = (b1 ushr 3) and 0x1F
      val dg = signExtend3(b1 and 0x7)
      val b5 = (b2 ushr 3) and 0x1F
      val db = signExtend3(b2 and 0x7)

      val rOverflow = (r5 + dr) !in 0..31
      val gOverflow = (g5 + dg) !in 0..31
      val bOverflow = (b5 + db) !in 0..31

      if (rOverflow) {
        decodeEtc2TMode(hi, lo, out, punchthrough && !diffBit)
        return
      } else if (gOverflow) {
        decodeEtc2HMode(hi, lo, out, punchthrough && !diffBit)
        return
      } else if (bOverflow) {
        decodeEtc2PlanarMode(hi, lo, out)
        return
      }
    }

    val r0: Int
    val g0: Int
    val b0c: Int
    val r1: Int
    val g1: Int
    val b1c: Int

    if (diffBit || punchthrough) {
      val br = (b0 ushr 3) and 0x1F
      val bg = (b1 ushr 3) and 0x1F
      val bb = (b2 ushr 3) and 0x1F
      val dr = signExtend3(b0 and 0x7)
      val dg = signExtend3(b1 and 0x7)
      val db = signExtend3(b2 and 0x7)
      r0 = extend5to8(br)
      g0 = extend5to8(bg)
      b0c = extend5to8(bb)
      r1 = extend5to8((br + dr).coerceIn(0, 31))
      g1 = extend5to8((bg + dg).coerceIn(0, 31))
      b1c = extend5to8((bb + db).coerceIn(0, 31))
    } else {
      r0 = extend4to8((b0 ushr 4) and 0xF)
      r1 = extend4to8(b0 and 0xF)
      g0 = extend4to8((b1 ushr 4) and 0xF)
      g1 = extend4to8(b1 and 0xF)
      b0c = extend4to8((b2 ushr 4) and 0xF)
      b1c = extend4to8(b2 and 0xF)
    }

    val table0 = ETC_MODIFIER_TABLE[(b3 ushr 5) and 0x7]
    val table1 = ETC_MODIFIER_TABLE[(b3 ushr 2) and 0x7]
    val opaqueMode = !punchthrough || diffBit

    for (px in 0 until 4) {
      for (py in 0 until 4) {
        val idx = px * 4 + py
        val lsb = (lo ushr idx) and 1
        val msb = (lo ushr (idx + 16)) and 1
        val modIndex = (msb shl 1) or lsb
        val inSecond = if (flipBit) py >= 2 else px >= 2
        val br = if (inSecond) r1 else r0
        val bg = if (inSecond) g1 else g0
        val bb = if (inSecond) b1c else b0c
        val tbl = if (inSecond) table1 else table0

        if (!opaqueMode && modIndex == 2) {
          out[idx] = 0
        } else {
          val delta =
            if (!opaqueMode && modIndex == 0) 0
            else if (!opaqueMode && modIndex == 1) tbl[1]
            else if (!opaqueMode && modIndex == 3) tbl[3]
            else tbl[modIndex]
          out[idx] = argb(255, clampByte(br + delta), clampByte(bg + delta), clampByte(bb + delta))
        }
      }
    }
  }

  private fun decodeEtc2TMode(hi: Int, lo: Int, out: IntArray, punchthrough: Boolean) {
    val r1 = extend4to8((((hi ushr 27) and 0x3) shl 2) or ((hi ushr 24) and 0x3))
    val g1 = extend4to8((hi ushr 20) and 0xF)
    val b1 = extend4to8((hi ushr 16) and 0xF)
    val r2 = extend4to8((hi ushr 12) and 0xF)
    val g2 = extend4to8((hi ushr 8) and 0xF)
    val b2 = extend4to8((hi ushr 4) and 0xF)
    val distIdx = (((hi ushr 2) and 0x3) shl 1) or (hi and 0x1)
    val d = ETC2_DISTANCE_TABLE[distIdx]

    val c =
      intArrayOf(
        argb(255, r1, g1, b1),
        argb(255, clampByte(r2 + d), clampByte(g2 + d), clampByte(b2 + d)),
        if (punchthrough) 0 else argb(255, r2, g2, b2),
        argb(255, clampByte(r2 - d), clampByte(g2 - d), clampByte(b2 - d)),
      )
    for (i in 0 until 16) {
      val pix = (((lo ushr (i + 16)) and 1) shl 1) or ((lo ushr i) and 1)
      out[i] = c[pix]
    }
  }

  private fun decodeEtc2HMode(hi: Int, lo: Int, out: IntArray, punchthrough: Boolean) {
    val r1 = extend4to8((hi ushr 27) and 0xF)
    val g1 = extend4to8((((hi ushr 24) and 0x7) shl 1) or ((hi ushr 20) and 0x1))
    val b1 = extend4to8((((hi ushr 19) and 0x1) shl 3) or ((hi ushr 15) and 0x7))
    val r2 = extend4to8((hi ushr 11) and 0xF)
    val g2 = extend4to8((hi ushr 7) and 0xF)
    val b2 = extend4to8((hi ushr 3) and 0xF)
    val col1Val = (r1 shl 16) or (g1 shl 8) or b1
    val col2Val = (r2 shl 16) or (g2 shl 8) or b2
    val distIdx = (((hi ushr 2) and 0x1) shl 2) or ((hi and 0x1) shl 1) or (if (col1Val >= col2Val) 1 else 0)
    val d = ETC2_DISTANCE_TABLE[distIdx]

    val c =
      intArrayOf(
        argb(255, clampByte(r1 + d), clampByte(g1 + d), clampByte(b1 + d)),
        argb(255, clampByte(r1 - d), clampByte(g1 - d), clampByte(b1 - d)),
        if (punchthrough) 0 else argb(255, clampByte(r2 + d), clampByte(g2 + d), clampByte(b2 + d)),
        argb(255, clampByte(r2 - d), clampByte(g2 - d), clampByte(b2 - d)),
      )
    for (i in 0 until 16) {
      val pix = (((lo ushr (i + 16)) and 1) shl 1) or ((lo ushr i) and 1)
      out[i] = c[pix]
    }
  }

  private fun decodeEtc2PlanarMode(hi: Int, lo: Int, out: IntArray) {
    val rO = extend6to8((hi ushr 25) and 0x3F)
    val gO = extend7to8((((hi ushr 24) and 0x1) shl 6) or ((hi ushr 17) and 0x3F))
    val bO =
      extend6to8(
        (((hi ushr 16) and 0x1) shl 5) or
          (((hi ushr 11) and 0x3) shl 3) or
          ((hi ushr 7) and 0x7)
      )
    val rH = extend6to8((((hi ushr 2) and 0x1F) shl 1) or (hi and 0x1))
    val gH = extend7to8((lo ushr 25) and 0x7F)
    val bH = extend6to8((lo ushr 19) and 0x3F)
    val rV = extend6to8((lo ushr 13) and 0x3F)
    val gV = extend7to8((lo ushr 6) and 0x7F)
    val bV = extend6to8(lo and 0x3F)

    for (x in 0 until 4) {
      for (y in 0 until 4) {
        val r = clampByte((x * (rH - rO) + y * (rV - rO) + 4 * rO + 2) shr 2)
        val g = clampByte((x * (gH - gO) + y * (gV - gO) + 4 * gO + 2) shr 2)
        val b = clampByte((x * (bH - bO) + y * (bV - bO) + 4 * bO + 2) shr 2)
        out[x * 4 + y] = argb(255, r, g, b)
      }
    }
  }

  // --- Hardware ASTC Decoder via Offscreen EGL/GLES3 (for modern Android devices) ---

  private const val GL_COMPRESSED_RGBA_ASTC_4x4_KHR = 0x93B0
  private const val GL_COMPRESSED_RGBA_ASTC_5x5_KHR = 0x93B2
  private const val GL_COMPRESSED_RGBA_ASTC_6x6_KHR = 0x93B4
  private const val GL_COMPRESSED_RGBA_ASTC_8x8_KHR = 0x93B7
  private const val GL_COMPRESSED_RGBA_ASTC_10x10_KHR = 0x93BB
  private const val GL_COMPRESSED_RGBA_ASTC_12x12_KHR = 0x93BD

  private val glesLock = Any()

  private fun decodeAstcViaGlesOrFallback(
    raw: ByteArray,
    width: Int,
    height: Int,
    format: UnityTextureFormat,
  ): IntArray? {
    val glFormat =
      when (format.astcBlockSize()) {
        4 -> GL_COMPRESSED_RGBA_ASTC_4x4_KHR
        5 -> GL_COMPRESSED_RGBA_ASTC_5x5_KHR
        6 -> GL_COMPRESSED_RGBA_ASTC_6x6_KHR
        8 -> GL_COMPRESSED_RGBA_ASTC_8x8_KHR
        10 -> GL_COMPRESSED_RGBA_ASTC_10x10_KHR
        12 -> GL_COMPRESSED_RGBA_ASTC_12x12_KHR
        else -> return null
      }
    val blockDim = format.astcBlockSize()
    val expectedSize = ((width + blockDim - 1) / blockDim) * ((height + blockDim - 1) / blockDim) * 16
    if (raw.size < expectedSize) return null

    // Try hardware GLES3 ASTC decoding first
    val hardwareDecoded =
      synchronized(glesLock) {
        try {
          decodeCompressedTextureOnGpu(raw, expectedSize, width, height, glFormat)
        } catch (_: Throwable) {
          null
        }
      }
    if (hardwareDecoded != null) return hardwareDecoded

    // Software fallback for void-extent / average block preview if GPU ASTC is unavailable
    return decodeAstcFallbackPreview(raw, width, height, blockDim)
  }

  private fun decodeCompressedTextureOnGpu(
    raw: ByteArray,
    byteLen: Int,
    width: Int,
    height: Int,
    glFormat: Int,
  ): IntArray? {
    val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (display == EGL14.EGL_NO_DISPLAY) return null
    val version = IntArray(2)
    if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null

    val configAttribs =
      intArrayOf(
        EGL14.EGL_SURFACE_TYPE,
        EGL14.EGL_PBUFFER_BIT,
        EGL14.EGL_RENDERABLE_TYPE,
        EGL14.EGL_OPENGL_ES2_BIT,
        EGL14.EGL_RED_SIZE,
        8,
        EGL14.EGL_GREEN_SIZE,
        8,
        EGL14.EGL_BLUE_SIZE,
        8,
        EGL14.EGL_ALPHA_SIZE,
        8,
        EGL14.EGL_NONE,
      )
    val configs = arrayOfNulls<EGLConfig>(1)
    val numConfigs = IntArray(1)
    if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
      numConfigs[0] == 0
    ) {
      EGL14.eglTerminate(display)
      return null
    }
    val config = configs[0] ?: return null
    val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
    val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
    if (context == EGL14.EGL_NO_CONTEXT) {
      EGL14.eglTerminate(display)
      return null
    }
    val surfAttribs =
      intArrayOf(
        EGL14.EGL_WIDTH,
        width.coerceAtMost(2048),
        EGL14.EGL_HEIGHT,
        height.coerceAtMost(2048),
        EGL14.EGL_NONE,
      )
    val surface = EGL14.eglCreatePbufferSurface(display, config, surfAttribs, 0)
    if (surface == EGL14.EGL_NO_SURFACE) {
      EGL14.eglDestroyContext(display, context)
      EGL14.eglTerminate(display)
      return null
    }

    try {
      if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
      val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
      if (!extensions.contains("texture_compression_astc_ldr", ignoreCase = true)) {
        return null
      }

      val texIds = IntArray(1)
      GLES20.glGenTextures(1, texIds, 0)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

      val compressedBuf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
      compressedBuf.put(raw, 0, byteLen)
      compressedBuf.position(0)
      GLES20.glCompressedTexImage2D(
        GLES20.GL_TEXTURE_2D,
        0,
        glFormat,
        width,
        height,
        0,
        byteLen,
        compressedBuf,
      )
      if (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
        GLES20.glDeleteTextures(1, texIds, 0)
        return null
      }

      val fboIds = IntArray(1)
      val outTexIds = IntArray(1)
      GLES20.glGenFramebuffers(1, fboIds, 0)
      GLES20.glGenTextures(1, outTexIds, 0)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, outTexIds[0])
      GLES20.glTexImage2D(
        GLES20.GL_TEXTURE_2D,
        0,
        GLES20.GL_RGBA,
        width,
        height,
        0,
        GLES20.GL_RGBA,
        GLES20.GL_UNSIGNED_BYTE,
        null,
      )
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboIds[0])
      GLES20.glFramebufferTexture2D(
        GLES20.GL_FRAMEBUFFER,
        GLES20.GL_COLOR_ATTACHMENT0,
        GLES20.GL_TEXTURE_2D,
        outTexIds[0],
        0,
      )

      val vsSrc =
        """
        attribute vec2 aPos;
        attribute vec2 aUv;
        varying vec2 vUv;
        void main() {
          vUv = aUv;
          gl_Position = vec4(aPos, 0.0, 1.0);
        }
        """.trimIndent()
      val fsSrc =
        """
        precision mediump float;
        uniform sampler2D uTex;
        varying vec2 vUv;
        void main() {
          gl_FragColor = texture2D(uTex, vUv);
        }
        """.trimIndent()

      val prog = compileProgram(vsSrc, fsSrc) ?: return null
      GLES20.glUseProgram(prog)
      GLES20.glViewport(0, 0, width, height)

      val quad =
        floatArrayOf(
          -1f, -1f, 0f, 0f,
          1f, -1f, 1f, 0f,
          -1f, 1f, 0f, 1f,
          1f, 1f, 1f, 1f,
        )
      val fb: FloatBuffer =
        ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
      fb.put(quad).position(0)

      val posLoc = GLES20.glGetAttribLocation(prog, "aPos")
      val uvLoc = GLES20.glGetAttribLocation(prog, "aUv")
      val texLoc = GLES20.glGetUniformLocation(prog, "uTex")

      GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
      GLES20.glUniform1i(texLoc, 0)

      fb.position(0)
      GLES20.glEnableVertexAttribArray(posLoc)
      GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, fb)
      fb.position(2)
      GLES20.glEnableVertexAttribArray(uvLoc)
      GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 16, fb)

      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

      val rgbaBuf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
      GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgbaBuf)
      rgbaBuf.position(0)
      val bytes = ByteArray(width * height * 4)
      rgbaBuf.get(bytes)

      GLES20.glDeleteProgram(prog)
      GLES20.glDeleteFramebuffers(1, fboIds, 0)
      GLES20.glDeleteTextures(1, outTexIds, 0)
      GLES20.glDeleteTextures(1, texIds, 0)
      GLES30.glFlush()

      return decodeRgba32(bytes, width, height)
    } finally {
      EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
      EGL14.eglDestroySurface(display, surface)
      EGL14.eglDestroyContext(display, context)
      EGL14.eglTerminate(display)
    }
  }

  private fun compileProgram(vsSrc: String, fsSrc: String): Int? {
    val vs = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER)
    GLES20.glShaderSource(vs, vsSrc)
    GLES20.glCompileShader(vs)
    val fs = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER)
    GLES20.glShaderSource(fs, fsSrc)
    GLES20.glCompileShader(fs)
    val prog = GLES20.glCreateProgram()
    GLES20.glAttachShader(prog, vs)
    GLES20.glAttachShader(prog, fs)
    GLES20.glLinkProgram(prog)
    val status = IntArray(1)
    GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
    GLES20.glDeleteShader(vs)
    GLES20.glDeleteShader(fs)
    if (status[0] == 0) {
      GLES20.glDeleteProgram(prog)
      return null
    }
    return prog
  }

  /**
   * Minimal software fallback for ASTC blocks (handles void-extent constant color blocks accurately
   * and produces a clean tonal block preview on non-ASTC devices/emulators).
   */
  private fun decodeAstcFallbackPreview(
    raw: ByteArray,
    width: Int,
    height: Int,
    blockDim: Int,
  ): IntArray {
    val bxCount = (width + blockDim - 1) / blockDim
    val byCount = (height + blockDim - 1) / blockDim
    val out = IntArray(width * height)
    var src = 0
    for (by in 0 until byCount) {
      for (bx in 0 until bxCount) {
        val blockColor =
          if (src + 16 <= raw.size) {
            val b0 = raw[src].toInt() and 0xFF
            val b1 = raw[src + 1].toInt() and 0xFF
            val isVoidExtent = (b0 == 0xFC) && ((b1 and 0x01) == 0x01)
            if (isVoidExtent) {
              // Void-extent block stores 16-bit RGBA at bytes 8..15
              val r = raw[src + 9].toInt() and 0xFF
              val g = raw[src + 11].toInt() and 0xFF
              val b = raw[src + 13].toInt() and 0xFF
              val a = raw[src + 15].toInt() and 0xFF
              argb(a, r, g, b)
            } else {
              val r = raw[src + 4].toInt() and 0xFF
              val g = raw[src + 5].toInt() and 0xFF
              val b = raw[src + 6].toInt() and 0xFF
              argb(255, r, g, b)
            }
          } else {
            argb(255, 40, 40, 46)
          }
        src += 16
        for (py in 0 until blockDim) {
          val y = by * blockDim + py
          if (y >= height) continue
          for (px in 0 until blockDim) {
            val x = bx * blockDim + px
            if (x >= width) continue
            out[y * width + x] = blockColor
          }
        }
      }
    }
    return out
  }
}
