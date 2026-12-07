package com.example.ui

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.LoadedPackageInfo
import com.example.model.TextureFilter
import com.example.ui.components.ApexProgressCard
import com.example.ui.components.ApexStatusBanner
import com.example.ui.components.EmptyStudioHero
import com.example.ui.components.TextureGridCard
import com.example.ui.components.TextureInspectorSheet
import com.example.ui.components.ThemeStudioSheet
import com.example.ui.theme.ObsidianVoid
import com.example.viewmodel.ApexStudioUiState
import com.example.viewmodel.ApexStudioViewModel

@Composable
fun ApexStudioScreen(
  viewModel: ApexStudioViewModel,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  // 1. Load Unity Game (.apk / .assets / .unity3d / .bundle / .obb) via zero-permission SAF
  val loadGameLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.loadGamePackage(uri)
    }

  // 2. Pick Replacement Texture from Photos (zero-permission Android Photo Picker)
  val pickPhotoLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) viewModel.replaceSelectedTexture(uri)
    }

  // 3. Pick Replacement Texture from Files/Downloads (zero-permission SAF)
  val pickImageFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.replaceSelectedTexture(uri)
    }

  // 4. Pick Device Folder to Batch-Export All Extracted PNG Textures
  val exportFolderLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
      if (treeUri != null) viewModel.exportAllTextures(treeUri)
    }

  // 5. Save Rebuilt Signed APK to Device
  val saveApkLauncher =
    rememberLauncherForActivityResult(
      ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
      if (uri != null) viewModel.buildAndSaveApk(uri)
    }

  // 6. Save Standalone Patched Unity Asset File to Device
  val saveStandaloneAssetLauncher =
    rememberLauncherForActivityResult(
      ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
      if (uri != null) viewModel.buildAndSaveApk(uri)
    }

  // 7. Save Single PNG Texture
  val saveSinglePngLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
      if (uri != null) viewModel.exportSingleTexture(uri)
    }

  val onTriggerLoadGame: () -> Unit = {
    loadGameLauncher.launch(arrayOf("*/*"))
  }

  val onTriggerBuildApk: () -> Unit = {
    val fileName = viewModel.suggestedOutputFileName()
    if (uiState.packageInfo?.isApkArchive == false) {
      saveStandaloneAssetLauncher.launch(fileName)
    } else {
      saveApkLauncher.launch(fileName)
    }
  }

  val accent = MaterialTheme.colorScheme.primary

  Scaffold(
    modifier =
      modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(accent.copy(alpha = 0.09f), ObsidianVoid, ObsidianVoid)
          )
        ),
    containerColor = Color.Transparent,
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      ApexTopBar(
        hasLoadedPackage = uiState.packageInfo != null,
        isBusy = uiState.isBusy,
        onLoadGameClick = onTriggerLoadGame,
        onThemeStudioClick = viewModel::openThemeStudio,
      )
    },
    bottomBar = {
      if (uiState.packageInfo != null && uiState.textures.isNotEmpty()) {
        StudioActionFooter(
          modifiedCount = uiState.modifiedCount,
          isApkArchive = uiState.packageInfo?.isApkArchive == true,
          isBusy = uiState.isBusy,
          onExportAllClick = { exportFolderLauncher.launch(null) },
          onBuildApkClick = onTriggerBuildApk,
        )
      }
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(innerPadding)
    ) {
      // Live Progress Bar Panel (Scanning, Exporting PNGs, Building APK)
      AnimatedVisibility(
        visible = uiState.progress != null,
        enter = fadeIn(),
        exit = fadeOut(),
      ) {
        uiState.progress?.let { progress ->
          ApexProgressCard(
            progress = progress,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
          )
        }
      }

      // Status Feedback Banner
      AnimatedVisibility(
        visible = uiState.statusBanner != null,
        enter = fadeIn(),
        exit = fadeOut(),
      ) {
        uiState.statusBanner?.let { banner ->
          ApexStatusBanner(
            banner = banner,
            onDismiss = viewModel::dismissStatusBanner,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
          )
        }
      }

      val pkg = uiState.packageInfo
      if (pkg == null) {
        EmptyStudioHero(
          onLoadGameClick = onTriggerLoadGame,
          modifier = Modifier.weight(1f),
        )
      } else {
        LoadedWorkspaceContent(
          packageInfo = pkg,
          uiState = uiState,
          onSearchChange = viewModel::updateSearchQuery,
          onFilterSelect = viewModel::selectFilter,
          onTextureClick = { tex -> viewModel.openInspector(tex.id) },
          modifier = Modifier.weight(1f),
        )
      }
    }
  }

  // Texture Inspector & Replacement Modal Sheet
  uiState.selectedTexture?.let { selected ->
    TextureInspectorSheet(
      texture = selected,
      matchOriginalDimensions = uiState.matchOriginalDimensions,
      onToggleMatchDimensions = viewModel::toggleMatchOriginalDimensions,
      onPickFromPhotos = {
        pickPhotoLauncher.launch(
          PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
      },
      onPickFromFiles = { pickImageFileLauncher.launch(arrayOf("image/*")) },
      onRevertOriginal = viewModel::revertSelectedTexture,
      onSaveSinglePng = {
        val cleanName = selected.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        saveSinglePngLauncher.launch("$cleanName.png")
      },
      onDismiss = viewModel::closeInspector,
    )
  }

  // Custom Theme & Accent Color Studio Sheet
  if (uiState.showThemeStudio) {
    ThemeStudioSheet(
      currentAccentArgb = uiState.accentColorArgb,
      onAccentSelected = viewModel::setAccentColor,
      onResetDefault = viewModel::resetAccentColor,
      onDismiss = viewModel::closeThemeStudio,
    )
  }
}

@Composable
private fun ApexTopBar(
  hasLoadedPackage: Boolean,
  isBusy: Boolean,
  onLoadGameClick: () -> Unit,
  onThemeStudioClick: () -> Unit,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Image(
        painter = painterResource(id = R.drawable.ic_apex_logo_1796635342069),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Crop,
        modifier =
          Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(11.dp))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(11.dp)),
      )
      Spacer(Modifier.width(12.dp))
      Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
          )
          Spacer(Modifier.width(8.dp))
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
          ) {
            Text(
              text = stringResource(R.string.brand_author),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
          }
        }
        Text(
          text = stringResource(R.string.brand_tagline),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      if (hasLoadedPackage) {
        IconButton(
          onClick = onLoadGameClick,
          enabled = !isBusy,
          modifier = Modifier.testTag("top_load_game_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.FileUpload,
            contentDescription = stringResource(R.string.action_load_another),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
      IconButton(
        onClick = onThemeStudioClick,
        modifier = Modifier.testTag("open_theme_studio_button"),
      ) {
        Box(
          modifier =
            Modifier
              .size(34.dp)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.surfaceContainerHigh)
              .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = stringResource(R.string.action_theme_settings),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun LoadedWorkspaceContent(
  packageInfo: LoadedPackageInfo,
  uiState: ApexStudioUiState,
  onSearchChange: (String) -> Unit,
  onFilterSelect: (TextureFilter) -> Unit,
  onTextureClick: (com.example.model.ExtractedTexture) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val formattedSize = Formatter.formatShortFileSize(context, packageInfo.fileSizeBytes)

  Column(modifier = modifier.fillMaxSize()) {
    // Loaded Package Telemetry Strip
    Surface(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
      shape = MaterialTheme.shapes.medium,
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = packageInfo.displayName,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(Modifier.height(2.dp))
          Text(
            text =
              "${uiState.textures.size} PNG textures  •  ${uiState.modifiedCount} modified  •  $formattedSize",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = "${packageInfo.unityContainersFound} UNITY",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
      }
    }

    // Search Input
    OutlinedTextField(
      value = uiState.searchQuery,
      onValueChange = onSearchChange,
      placeholder = {
        Text(
          text = stringResource(R.string.search_placeholder),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      },
      leadingIcon = {
        Icon(
          imageVector = Icons.Rounded.Search,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      },
      trailingIcon = {
        if (uiState.searchQuery.isNotEmpty()) {
          IconButton(
            onClick = { onSearchChange("") },
            modifier = Modifier.testTag("clear_search_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = stringResource(R.string.action_clear_search),
            )
          }
        }
      },
      singleLine = true,
      shape = MaterialTheme.shapes.medium,
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 8.dp)
          .testTag("texture_search_input"),
      colors =
        OutlinedTextFieldDefaults.colors(
          focusedBorderColor = MaterialTheme.colorScheme.primary,
          unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
          focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    )

    // Filter Chips Row
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 16.dp, vertical = 2.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val chipDefs =
        listOf(
          Triple(TextureFilter.ALL, stringResource(R.string.filter_all), uiState.textures.size),
          Triple(TextureFilter.MODIFIED, stringResource(R.string.filter_modified), uiState.modifiedCount),
          Triple(TextureFilter.SKY_ENV, stringResource(R.string.filter_sky_env), uiState.skyEnvCount),
          Triple(TextureFilter.UNITY, stringResource(R.string.filter_unity), uiState.unityCount),
          Triple(TextureFilter.APK_IMAGES, stringResource(R.string.filter_apk), uiState.apkImageCount),
        )
      chipDefs.forEach { (filter, label, count) ->
        val selected = uiState.activeFilter == filter
        FilterChip(
          selected = selected,
          onClick = { onFilterSelect(filter) },
          label = {
            Text(
              text = "$label ($count)",
              style = MaterialTheme.typography.labelMedium,
            )
          },
          modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}"),
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = MaterialTheme.colorScheme.primary,
              selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
              containerColor = MaterialTheme.colorScheme.surfaceContainer,
              labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
          border =
            FilterChipDefaults.filterChipBorder(
              enabled = true,
              selected = selected,
              borderColor = MaterialTheme.colorScheme.outlineVariant,
              selectedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
      }
    }

    Spacer(Modifier.height(6.dp))

    // Responsive Texture Grid
    val items = uiState.filteredTextures
    if (items.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Icon(
            imageVector = Icons.Rounded.SearchOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(44.dp),
          )
          Spacer(Modifier.height(10.dp))
          Text(
            text = stringResource(R.string.no_filter_matches),
            style = MaterialTheme.typography.titleMedium,
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = stringResource(R.string.no_filter_matches_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns =
          when {
            maxWidth >= 840.dp -> 4
            maxWidth >= 560.dp -> 3
            else -> 2
          }
        LazyVerticalGrid(
          columns = GridCells.Fixed(columns),
          modifier = Modifier.fillMaxSize().testTag("texture_grid"),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 18.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          items(items = items, key = { it.id }) { texture ->
            TextureGridCard(
              texture = texture,
              onClick = { onTextureClick(texture) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StudioActionFooter(
  modifiedCount: Int,
  isApkArchive: Boolean,
  isBusy: Boolean,
  onExportAllClick: () -> Unit,
  onBuildApkClick: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    tonalElevation = 8.dp,
  ) {
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      OutlinedButton(
        onClick = onExportAllClick,
        enabled = !isBusy,
        modifier =
          Modifier
            .weight(1f)
            .height(50.dp)
            .testTag("export_all_pngs_button"),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Icon(
          imageVector = Icons.Rounded.FolderCopy,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.action_export_all),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Button(
        onClick = onBuildApkClick,
        enabled = !isBusy,
        modifier =
          Modifier
            .weight(1f)
            .height(50.dp)
            .testTag("build_apk_button"),
        shape = MaterialTheme.shapes.medium,
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
      ) {
        Icon(
          imageVector = Icons.Rounded.Build,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        val baseLabel = if (isApkArchive) stringResource(R.string.action_build_apk) else "Build Asset"
        val buttonLabel = if (modifiedCount > 0) "$baseLabel ($modifiedCount)" else baseLabel
        Text(
          text = buttonLabel,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
