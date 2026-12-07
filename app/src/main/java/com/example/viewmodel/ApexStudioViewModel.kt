package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ThemePreferencesRepository
import com.example.engine.UnityApkEngine
import com.example.model.ExtractedTexture
import com.example.model.LoadedPackageInfo
import com.example.model.OperationProgress
import com.example.model.TextureFilter
import com.example.ui.theme.DEFAULT_APEX_RED_ARGB
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StatusBanner(
  val message: String,
  val isError: Boolean = false,
)

data class ApexStudioUiState(
  val accentColorArgb: Int = DEFAULT_APEX_RED_ARGB,
  val packageInfo: LoadedPackageInfo? = null,
  val textures: List<ExtractedTexture> = emptyList(),
  val searchQuery: String = "",
  val activeFilter: TextureFilter = TextureFilter.ALL,
  val selectedTextureId: String? = null,
  val matchOriginalDimensions: Boolean = true,
  val progress: OperationProgress? = null,
  val statusBanner: StatusBanner? = null,
  val showThemeStudio: Boolean = false,
) {
  val isBusy: Boolean
    get() = progress != null

  val modifiedCount: Int
    get() = textures.count { it.isModified }

  val unityCount: Int
    get() = textures.count { it.isUnityTexture }

  val apkImageCount: Int
    get() = textures.count { !it.isUnityTexture }

  val skyEnvCount: Int
    get() = textures.count { it.isSkyOrEnvironment }

  val selectedTexture: ExtractedTexture?
    get() = selectedTextureId?.let { id -> textures.firstOrNull { it.id == id } }

  val filteredTextures: List<ExtractedTexture>
    get() {
      val q = searchQuery.trim().lowercase()
      return textures.filter { tex ->
        val matchesFilter =
          when (activeFilter) {
            TextureFilter.ALL -> true
            TextureFilter.MODIFIED -> tex.isModified
            TextureFilter.UNITY -> tex.isUnityTexture
            TextureFilter.APK_IMAGES -> !tex.isUnityTexture
            TextureFilter.SKY_ENV -> tex.isSkyOrEnvironment
          }
        val matchesQuery =
          q.isEmpty() ||
            tex.name.lowercase().contains(q) ||
            tex.containerZipPath.lowercase().contains(q) ||
            tex.originalFormatLabel.lowercase().contains(q)
        matchesFilter && matchesQuery
      }
    }
}

class ApexStudioViewModel(application: Application) : AndroidViewModel(application) {

  private val themeRepo = ThemePreferencesRepository(application)
  private val engine = UnityApkEngine()

  private val _uiState = MutableStateFlow(ApexStudioUiState())
  val uiState: StateFlow<ApexStudioUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      themeRepo.accentColorArgb.collect { argb ->
        _uiState.update { it.copy(accentColorArgb = argb) }
      }
    }
  }

  fun loadGamePackage(uri: Uri) {
    if (_uiState.value.isBusy) return
    val context = getApplication<Application>()
    val displayName = resolveDisplayName(uri)
    viewModelScope.launch {
      _uiState.update { it.copy(statusBanner = null, selectedTextureId = null) }
      try {
        val result =
          engine.scanGamePackage(
            context = context,
            sourceUri = uri,
            displayName = displayName,
            onProgress = { p -> _uiState.update { it.copy(progress = p) } },
          )
        _uiState.update {
          it.copy(
            packageInfo = result.packageInfo,
            textures = result.textures,
            activeFilter = TextureFilter.ALL,
            searchQuery = "",
            progress = null,
            statusBanner =
              if (result.textures.isEmpty()) {
                StatusBanner(
                  message =
                    "Scanned ${result.packageInfo.totalFilesScanned} file(s), but no decodable Unity textures were found in $displayName.",
                  isError = true,
                )
              } else {
                StatusBanner(
                  message =
                    "Extracted ${result.textures.size} PNG textures from ${result.packageInfo.displayName}.",
                  isError = false,
                )
              },
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            progress = null,
            statusBanner =
              StatusBanner(
                message = "Failed to scan package: ${t.message ?: "Unsupported or unreadable file"}",
                isError = true,
              ),
          )
        }
      }
    }
  }

  fun replaceSelectedTexture(imageUri: Uri) {
    val state = _uiState.value
    val target = state.selectedTexture ?: return
    val context = getApplication<Application>()
    viewModelScope.launch {
      try {
        val updated =
          engine.prepareReplacement(
            context = context,
            texture = target,
            imageUri = imageUri,
            matchOriginalDimensions = state.matchOriginalDimensions,
          )
        _uiState.update { current ->
          current.copy(
            textures = current.textures.map { if (it.id == updated.id) updated else it },
            statusBanner =
              StatusBanner(
                message = "Replaced \"${updated.name}\" (${updated.activeWidth}×${updated.activeHeight}). Ready to build APK.",
                isError = false,
              ),
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            statusBanner =
              StatusBanner(
                message = "Could not load replacement image: ${t.message ?: "Invalid image"}",
                isError = true,
              )
          )
        }
      }
    }
  }

  fun revertSelectedTexture() {
    val target = _uiState.value.selectedTexture ?: return
    target.replacementPngFile?.delete()
    val reverted =
      target.copy(
        replacementPngFile = null,
        replacementWidth = null,
        replacementHeight = null,
      )
    _uiState.update { current ->
      current.copy(
        textures = current.textures.map { if (it.id == reverted.id) reverted else it },
        statusBanner = StatusBanner(message = "Reverted \"${reverted.name}\" to original texture."),
      )
    }
  }

  fun exportAllTextures(treeUri: Uri) {
    val state = _uiState.value
    if (state.isBusy || state.textures.isEmpty()) return
    val pkgName = state.packageInfo?.displayName ?: "UnityGame"
    val context = getApplication<Application>()

    viewModelScope.launch {
      _uiState.update { it.copy(statusBanner = null) }
      try {
        val count =
          engine.exportAllTexturesToFolder(
            context = context,
            treeUri = treeUri,
            packageName = pkgName,
            textures = state.textures,
            onProgress = { p -> _uiState.update { it.copy(progress = p) } },
          )
        _uiState.update {
          it.copy(
            progress = null,
            statusBanner = StatusBanner(message = "Exported $count PNG textures to selected folder."),
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            progress = null,
            statusBanner =
              StatusBanner(
                message = "Export failed: ${t.message ?: "Unable to write folder"}",
                isError = true,
              ),
          )
        }
      }
    }
  }

  fun exportSingleTexture(targetUri: Uri) {
    val target = _uiState.value.selectedTexture ?: return
    val context = getApplication<Application>()
    viewModelScope.launch {
      try {
        engine.exportSingleTexture(context, targetUri, target)
        _uiState.update {
          it.copy(statusBanner = StatusBanner(message = "Saved ${target.name}.png"))
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            statusBanner =
              StatusBanner(
                message = "Failed to save PNG: ${t.message ?: "Write error"}",
                isError = true,
              )
          )
        }
      }
    }
  }

  fun buildAndSaveApk(outputUri: Uri) {
    val state = _uiState.value
    val pkg = state.packageInfo ?: return
    if (state.isBusy) return
    val context = getApplication<Application>()

    viewModelScope.launch {
      _uiState.update { it.copy(statusBanner = null) }
      try {
        val modCount =
          engine.rebuildAndSavePackage(
            context = context,
            packageInfo = pkg,
            textures = state.textures,
            outputUri = outputUri,
            onProgress = { p -> _uiState.update { it.copy(progress = p) } },
          )
        val outKind = if (pkg.isApkArchive) "Signed APK" else "Patched Unity asset"
        _uiState.update {
          it.copy(
            progress = null,
            statusBanner =
              StatusBanner(
                message = "$outKind saved successfully with $modCount modified texture(s).",
                isError = false,
              ),
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            progress = null,
            statusBanner =
              StatusBanner(
                message = "Build failed: ${t.message ?: "Unexpected error during APK rebuild"}",
                isError = true,
              ),
          )
        }
      }
    }
  }

  fun suggestedOutputFileName(): String {
    val pkg = _uiState.value.packageInfo ?: return "ApexMods_Modded.apk"
    val base = pkg.displayName.substringBeforeLast('.')
    return if (pkg.isApkArchive) {
      "${base}_ApexMods.apk"
    } else {
      val ext = pkg.displayName.substringAfterLast('.', "assets")
      "${base}_ApexMods.$ext"
    }
  }

  fun updateSearchQuery(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
  }

  fun selectFilter(filter: TextureFilter) {
    _uiState.update { it.copy(activeFilter = filter) }
  }

  fun openInspector(textureId: String) {
    _uiState.update { it.copy(selectedTextureId = textureId) }
  }

  fun closeInspector() {
    _uiState.update { it.copy(selectedTextureId = null) }
  }

  fun toggleMatchOriginalDimensions(enabled: Boolean) {
    _uiState.update { it.copy(matchOriginalDimensions = enabled) }
  }

  fun openThemeStudio() {
    _uiState.update { it.copy(showThemeStudio = true) }
  }

  fun closeThemeStudio() {
    _uiState.update { it.copy(showThemeStudio = false) }
  }

  fun setAccentColor(argb: Int) {
    _uiState.update { it.copy(accentColorArgb = argb) }
    viewModelScope.launch { themeRepo.setAccentColor(argb) }
  }

  fun resetAccentColor() {
    setAccentColor(DEFAULT_APEX_RED_ARGB)
  }

  fun dismissStatusBanner() {
    _uiState.update { it.copy(statusBanner = null) }
  }

  private fun resolveDisplayName(uri: Uri): String {
    val context = getApplication<Application>()
    return try {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      }
    } catch (_: Throwable) {
      null
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "unity_game.apk"
  }
}
