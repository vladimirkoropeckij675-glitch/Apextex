package com.example.model

import java.io.File

enum class TextureSourceType(val label: String) {
  UNITY_SERIALIZED_ASSET("Unity .assets"),
  UNITY_FS_BUNDLE("UnityFS Bundle"),
  APK_DIRECT_IMAGE("APK Image"),
  STANDALONE_UNITY_FILE("Standalone Unity Asset"),
}

enum class TextureFilter(val labelResName: String) {
  ALL("All"),
  MODIFIED("Modified"),
  UNITY("Unity Assets"),
  APK_IMAGES("APK Images"),
  SKY_ENV("Sky & Env"),
}

data class ExtractedTexture(
  val id: String,
  val name: String,
  val sourceType: TextureSourceType,
  val containerZipPath: String,
  val innerBundlePath: String? = null,
  val pathId: Long? = null,
  val originalFormatLabel: String,
  val width: Int,
  val height: Int,
  val extractedPngFile: File,
  val replacementPngFile: File? = null,
  val replacementWidth: Int? = null,
  val replacementHeight: Int? = null,
  val isSplitAsset: Boolean = false,
  val splitPartPaths: List<String> = emptyList(),
) {
  val isModified: Boolean
    get() = replacementPngFile != null

  val activeFile: File
    get() = replacementPngFile ?: extractedPngFile

  val activeWidth: Int
    get() = replacementWidth ?: width

  val activeHeight: Int
    get() = replacementHeight ?: height

  val isUnityTexture: Boolean
    get() = sourceType != TextureSourceType.APK_DIRECT_IMAGE

  val isSkyOrEnvironment: Boolean
    get() {
      val lower = "$name $containerZipPath".lowercase()
      return SKY_ENV_KEYWORDS.any { lower.contains(it) }
    }

  companion object {
    private val SKY_ENV_KEYWORDS =
      listOf(
        "sky",
        "cloud",
        "cubemap",
        "env",
        "sun",
        "moon",
        "star",
        "horizon",
        "atmosphere",
        "terrain",
        "ground",
        "grass",
        "water",
        "fog",
        "mountain",
        "backdrop",
      )
  }
}

data class LoadedPackageInfo(
  val displayName: String,
  val sourceCacheFile: File,
  val isApkArchive: Boolean,
  val totalFilesScanned: Int,
  val unityContainersFound: Int,
  val fileSizeBytes: Long,
)

enum class OperationType {
  SCANNING,
  EXPORTING_PNGS,
  BUILDING_APK,
}

data class OperationProgress(
  val type: OperationType,
  val phaseLabel: String,
  val currentItem: String,
  val completed: Int,
  val total: Int,
  val fraction: Float,
)

data class ScanPackageResult(
  val packageInfo: LoadedPackageInfo,
  val textures: List<ExtractedTexture>,
)
