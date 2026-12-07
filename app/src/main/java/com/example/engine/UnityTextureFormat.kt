package com.example.engine

/**
 * Standard Unity Engine TextureFormat IDs used across Unity 5.x through Unity 6.
 */
enum class UnityTextureFormat(val id: Int, val label: String) {
  ALPHA8(1, "Alpha8"),
  ARGB4444(2, "ARGB4444"),
  RGB24(3, "RGB24"),
  RGBA32(4, "RGBA32"),
  ARGB32(5, "ARGB32"),
  RGB565(7, "RGB565"),
  R16(9, "R16"),
  DXT1(10, "DXT1"),
  DXT5(12, "DXT5"),
  RGBA4444(13, "RGBA4444"),
  BGRA32(14, "BGRA32"),
  RHalf(15, "RHalf"),
  RGHalf(16, "RGHalf"),
  RGBAHalf(17, "RGBAHalf"),
  RFloat(18, "RFloat"),
  RGFloat(19, "RGFloat"),
  RGBAFloat(20, "RGBAFloat"),
  DXT1Crunched(28, "DXT1 Crunched"),
  DXT5Crunched(29, "DXT5 Crunched"),
  PVRTC_RGB2(30, "PVRTC RGB2"),
  PVRTC_RGBA2(31, "PVRTC RGBA2"),
  PVRTC_RGB4(32, "PVRTC RGB4"),
  PVRTC_RGBA4(33, "PVRTC RGBA4"),
  ETC_RGB4(34, "ETC1 RGB4"),
  EAC_R(41, "EAC R"),
  EAC_R_SIGNED(42, "EAC R Signed"),
  EAC_RG(43, "EAC RG"),
  EAC_RG_SIGNED(44, "EAC RG Signed"),
  ETC2_RGB(45, "ETC2 RGB"),
  ETC2_RGBA1(46, "ETC2 RGBA1"),
  ETC2_RGBA8(47, "ETC2 RGBA8"),
  ASTC_RGB_4x4(48, "ASTC 4x4"),
  ASTC_RGB_5x5(49, "ASTC 5x5"),
  ASTC_RGB_6x6(50, "ASTC 6x6"),
  ASTC_RGB_8x8(51, "ASTC 8x8"),
  ASTC_RGB_10x10(52, "ASTC 10x10"),
  ASTC_RGB_12x12(53, "ASTC 12x12"),
  ASTC_RGBA_4x4(54, "ASTC RGBA 4x4"),
  ASTC_RGBA_5x5(55, "ASTC RGBA 5x5"),
  ASTC_RGBA_6x6(56, "ASTC RGBA 6x6"),
  ASTC_RGBA_8x8(57, "ASTC RGBA 8x8"),
  ASTC_RGBA_10x10(58, "ASTC RGBA 10x10"),
  ASTC_RGBA_12x12(59, "ASTC RGBA 12x12"),
  ETC_RGB4_3DS(60, "ETC RGB4 3DS"),
  ETC_RGBA8_3DS(61, "ETC RGBA8 3DS"),
  RG16(62, "RG16"),
  R8(63, "R8"),
  ETC_RGB4Crunched(64, "ETC1 Crunched"),
  ETC2_RGBA8Crunched(65, "ETC2 Crunched"),
  ASTC_HDR_4x4(66, "ASTC HDR 4x4"),
  ASTC_HDR_5x5(67, "ASTC HDR 5x5"),
  ASTC_HDR_6x6(68, "ASTC HDR 6x6"),
  ASTC_HDR_8x8(69, "ASTC HDR 8x8"),
  ASTC_HDR_10x10(70, "ASTC HDR 10x10"),
  ASTC_HDR_12x12(71, "ASTC HDR 12x12"),
  UNKNOWN(-1, "Unknown");

  fun isAstc(): Boolean =
    this in
      setOf(
        ASTC_RGB_4x4,
        ASTC_RGB_5x5,
        ASTC_RGB_6x6,
        ASTC_RGB_8x8,
        ASTC_RGB_10x10,
        ASTC_RGB_12x12,
        ASTC_RGBA_4x4,
        ASTC_RGBA_5x5,
        ASTC_RGBA_6x6,
        ASTC_RGBA_8x8,
        ASTC_RGBA_10x10,
        ASTC_RGBA_12x12,
        ASTC_HDR_4x4,
        ASTC_HDR_5x5,
        ASTC_HDR_6x6,
        ASTC_HDR_8x8,
        ASTC_HDR_10x10,
        ASTC_HDR_12x12,
      )

  fun astcBlockSize(): Int =
    when (this) {
      ASTC_RGB_4x4, ASTC_RGBA_4x4, ASTC_HDR_4x4 -> 4
      ASTC_RGB_5x5, ASTC_RGBA_5x5, ASTC_HDR_5x5 -> 5
      ASTC_RGB_6x6, ASTC_RGBA_6x6, ASTC_HDR_6x6 -> 6
      ASTC_RGB_8x8, ASTC_RGBA_8x8, ASTC_HDR_8x8 -> 8
      ASTC_RGB_10x10, ASTC_RGBA_10x10, ASTC_HDR_10x10 -> 10
      ASTC_RGB_12x12, ASTC_RGBA_12x12, ASTC_HDR_12x12 -> 12
      else -> 0
    }

  companion object {
    private val byId = entries.associateBy { it.id }

    fun fromId(id: Int): UnityTextureFormat = byId[id] ?: UNKNOWN

    fun isKnownValid(id: Int): Boolean = byId.containsKey(id)
  }
}
