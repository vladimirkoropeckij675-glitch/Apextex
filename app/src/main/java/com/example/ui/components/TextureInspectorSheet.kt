package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.ExtractedTexture
import com.example.ui.theme.ObsidianVoid
import kotlin.math.roundToInt

/**
 * Modal inspector sheet for viewing a Unity texture in high resolution, comparing Before/After splits,
 * replacing the texture with a custom image, reverting changes, or exporting it as a standalone PNG.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextureInspectorSheet(
  texture: ExtractedTexture,
  matchOriginalDimensions: Boolean,
  onToggleMatchDimensions: (Boolean) -> Unit,
  onPickFromPhotos: () -> Unit,
  onPickFromFiles: () -> Unit,
  onRevertOriginal: () -> Unit,
  onSaveSinglePng: () -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(onBack = onDismiss)
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    dragHandle = null,
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
      // Header bar
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
              shape = RoundedCornerShape(6.dp),
              color =
                if (texture.isModified) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
              Text(
                text =
                  if (texture.isModified) stringResource(R.string.inspector_modified_badge)
                  else stringResource(R.string.inspector_original_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color =
                  if (texture.isModified) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
            Spacer(Modifier.width(8.dp))
            Text(
              text = "${texture.activeWidth}×${texture.activeHeight}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(Modifier.height(4.dp))
          Text(
            text = texture.name,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("close_inspector_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.action_close),
          )
        }
      }

      Spacer(Modifier.height(14.dp))

      // High-Resolution Preview / Interactive Before-After Split
      Surface(
        modifier = Modifier.fillMaxWidth().aspectRatio(1.25f),
        shape = MaterialTheme.shapes.large,
        border =
          BorderStroke(
            1.dp,
            if (texture.isModified) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.outline,
          ),
      ) {
        if (texture.isModified && texture.replacementPngFile != null) {
          BeforeAfterComparisonView(
            originalFile = texture.extractedPngFile,
            replacedFile = texture.replacementPngFile,
            contentDescription = texture.name,
          )
        } else {
          Box(modifier = Modifier.fillMaxSize()) {
            CheckerboardBackdrop(modifier = Modifier.fillMaxSize(), cellSize = 12.dp)
            AsyncImage(
              model =
                ImageRequest.Builder(LocalContext.current)
                  .data(texture.extractedPngFile)
                  .crossfade(true)
                  .build(),
              contentDescription = texture.name,
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize().padding(12.dp),
            )
          }
        }
      }

      Spacer(Modifier.height(16.dp))

      // Replace Texture Primary Actions
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onPickFromPhotos,
          modifier =
            Modifier
              .weight(1f)
              .height(50.dp)
              .testTag("replace_from_photos_button"),
          shape = MaterialTheme.shapes.medium,
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
          Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.action_pick_photo),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        OutlinedButton(
          onClick = onPickFromFiles,
          modifier =
            Modifier
              .weight(1f)
              .height(50.dp)
              .testTag("replace_from_files_button"),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
        ) {
          Icon(
            Icons.Rounded.FolderOpen,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.action_pick_file),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Spacer(Modifier.height(10.dp))

      // Secondary row: Save Single PNG + Revert Original
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onSaveSinglePng,
          modifier =
            Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("save_single_png_button"),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
          Icon(
            Icons.Rounded.Download,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.action_export_single),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }

        if (texture.isModified) {
          OutlinedButton(
            onClick = onRevertOriginal,
            modifier =
              Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("revert_texture_button"),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
          ) {
            Icon(
              Icons.Rounded.Restore,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.action_revert_texture),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      }

      Spacer(Modifier.height(14.dp))

      // Match Original Dimensions toggle
      Surface(
        modifier = Modifier.fillMaxWidth(),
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
              text = stringResource(R.string.inspector_match_dimensions),
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.inspector_match_dimensions_desc),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(Modifier.width(12.dp))
          Switch(
            checked = matchOriginalDimensions,
            onCheckedChange = onToggleMatchDimensions,
            modifier = Modifier.testTag("match_dimensions_switch"),
            colors =
              SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
              ),
          )
        }
      }

      Spacer(Modifier.height(14.dp))

      // Unity Asset Metadata Card
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          MetaRow(stringResource(R.string.inspector_meta_source), texture.sourceType.label)
          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
          )
          MetaRow(stringResource(R.string.inspector_meta_format), texture.originalFormatLabel)
          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
          )
          MetaRow(
            stringResource(R.string.inspector_meta_resolution),
            "${texture.width}×${texture.height}" +
              if (texture.isModified) " → ${texture.activeWidth}×${texture.activeHeight}" else "",
          )
          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
          )
          MetaRow(stringResource(R.string.inspector_meta_container), texture.containerZipPath)
          if (texture.pathId != null) {
            HorizontalDivider(
              modifier = Modifier.padding(vertical = 8.dp),
              color = MaterialTheme.colorScheme.outlineVariant,
            )
            MetaRow(stringResource(R.string.inspector_meta_path_id), texture.pathId.toString())
          }
        }
      }

      Spacer(Modifier.height(18.dp))
    }
  }
}

@Composable
private fun BeforeAfterComparisonView(
  originalFile: java.io.File,
  replacedFile: java.io.File,
  contentDescription: String,
) {
  var splitFraction by remember { mutableFloatStateOf(0.5f) }
  val density = LocalDensity.current

  BoxWithConstraints(
    modifier =
      Modifier
        .fillMaxSize()
        .pointerInput(Unit) {
          detectHorizontalDragGestures { change, _ ->
            change.consume()
            val widthPx = size.width.toFloat().coerceAtLeast(1f)
            splitFraction = (change.position.x / widthPx).coerceIn(0.05f, 0.95f)
          }
        }
  ) {
    val totalWidthPx = with(density) { maxWidth.toPx() }
    val splitPx = (totalWidthPx * splitFraction).roundToInt()

    CheckerboardBackdrop(modifier = Modifier.fillMaxSize(), cellSize = 12.dp)

    // Right side (Replaced texture full layer underneath)
    AsyncImage(
      model = ImageRequest.Builder(LocalContext.current).data(replacedFile).build(),
      contentDescription = "$contentDescription replaced",
      contentScale = ContentScale.Fit,
      modifier = Modifier.fillMaxSize().padding(12.dp),
    )

    // Left clipped layer (Original texture)
    Box(
      modifier =
        Modifier
          .fillMaxHeight()
          .width(with(density) { splitPx.toDp() })
          .clipToBounds()
    ) {
      Box(modifier = Modifier.width(this@BoxWithConstraints.maxWidth).fillMaxHeight()) {
        CheckerboardBackdrop(modifier = Modifier.fillMaxSize(), cellSize = 12.dp)
        AsyncImage(
          model = ImageRequest.Builder(LocalContext.current).data(originalFile).build(),
          contentDescription = "$contentDescription original",
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize().padding(12.dp),
        )
      }
    }

    // Divider line & draggable handle
    Box(
      modifier =
        Modifier
          .offset { IntOffset(splitPx - 1, 0) }
          .width(2.dp)
          .fillMaxHeight()
          .background(MaterialTheme.colorScheme.primary)
    )
    Surface(
      modifier =
        Modifier
          .align(Alignment.CenterStart)
          .offset { IntOffset(splitPx - with(density) { 18.dp.roundToPx() }, 0) }
          .size(36.dp),
      shape = CircleShape,
      color = MaterialTheme.colorScheme.primary,
      border = BorderStroke(2.dp, ObsidianVoid),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = Icons.Rounded.CompareArrows,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.size(18.dp),
        )
      }
    }

    // Corner labels
    Surface(
      modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
      shape = RoundedCornerShape(6.dp),
      color = ObsidianVoid.copy(alpha = 0.82f),
    ) {
      Text(
        text = stringResource(R.string.inspector_compare_original),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      )
    }

    Surface(
      modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
      shape = RoundedCornerShape(6.dp),
      color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
    ) {
      Text(
        text = stringResource(R.string.inspector_compare_replaced),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      )
    }
  }
}

@Composable
private fun MetaRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.width(12.dp))
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
