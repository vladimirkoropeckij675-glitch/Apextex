package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BuildCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.ExtractedTexture
import com.example.model.OperationProgress
import com.example.model.OperationType
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalError
import com.example.ui.theme.SignalSuccess
import com.example.viewmodel.StatusBanner
import kotlin.math.roundToInt

/**
 * Dark transparency checkerboard canvas drawn behind extracted PNG textures.
 */
@Composable
fun CheckerboardBackdrop(
  modifier: Modifier = Modifier,
  cellSize: Dp = 10.dp,
) {
  Canvas(modifier = modifier) {
    val px = cellSize.toPx().coerceAtLeast(4f)
    val dark = Color(0xFF131318)
    val light = Color(0xFF1E1E26)
    val cols = (size.width / px).toInt() + 1
    val rows = (size.height / px).toInt() + 1
    for (r in 0 until rows) {
      for (c in 0 until cols) {
        drawRect(
          color = if ((r + c) % 2 == 0) dark else light,
          topLeft = Offset(c * px, r * px),
          size = Size(px, px),
        )
      }
    }
  }
}

/**
 * Live progress bar panel displayed during Unity APK scanning, PNG folder export, and APK building.
 */
@Composable
fun ApexProgressCard(
  progress: OperationProgress,
  modifier: Modifier = Modifier,
) {
  val animatedFraction by animateFloatAsState(
    targetValue = progress.fraction.coerceIn(0f, 1f),
    animationSpec = spring(stiffness = 260f),
    label = "progress_fraction",
  )
  val percent = (animatedFraction * 100f).roundToInt()
  val icon =
    when (progress.type) {
      OperationType.SCANNING -> Icons.Rounded.Radar
      OperationType.EXPORTING_PNGS -> Icons.Rounded.FolderZip
      OperationType.BUILDING_APK -> Icons.Rounded.BuildCircle
    }

  Surface(
    modifier = modifier.fillMaxWidth().testTag("progress_bar_panel"),
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
    tonalElevation = 6.dp,
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier =
              Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
          }
          Spacer(Modifier.width(12.dp))
          Column {
            Text(
              text = progress.phaseLabel,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = progress.currentItem,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = "$percent%",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "${progress.completed}/${progress.total}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(Modifier.height(12.dp))

      LinearProgressIndicator(
        progress = { animatedFraction },
        modifier =
          Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .testTag("operation_progress_bar"),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        strokeCap = StrokeCap.Round,
      )
    }
  }
}

/**
 * Dismissible status feedback banner for completed scans, exports, replacements, or errors.
 */
@Composable
fun ApexStatusBanner(
  banner: StatusBanner,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val accent = if (banner.isError) SignalError else SignalSuccess
  Surface(
    modifier = modifier.fillMaxWidth().testTag("status_banner"),
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
  ) {
    Row(
      modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier.size(8.dp).clip(CircleShape).background(accent)
      )
      Spacer(Modifier.width(10.dp))
      Text(
        text = banner.message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.weight(1f),
      )
      IconButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("dismiss_status_banner"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = stringResource(R.string.action_dismiss),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

/**
 * High-contrast grid card representing a single extracted PNG texture from a Unity APK.
 */
@Composable
fun TextureGridCard(
  texture: ExtractedTexture,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val borderColor =
    if (texture.isModified) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.outlineVariant
    }

  Card(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(MaterialTheme.shapes.medium)
        .clickable(onClick = onClick)
        .testTag("texture_card_${texture.id}"),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(if (texture.isModified) 1.5.dp else 1.dp, borderColor),
  ) {
    Column {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .aspectRatio(1.12f)
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
      ) {
        CheckerboardBackdrop(modifier = Modifier.fillMaxSize(), cellSize = 8.dp)

        AsyncImage(
          model =
            ImageRequest.Builder(LocalContext.current)
              .data(texture.activeFile)
              .crossfade(true)
              .build(),
          contentDescription = texture.name,
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize().padding(6.dp),
        )

        // Resolution badge (top-right)
        Surface(
          modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
          shape = RoundedCornerShape(6.dp),
          color = ObsidianVoid.copy(alpha = 0.82f),
          border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
        ) {
          Text(
            text = "${texture.activeWidth}×${texture.activeHeight}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
          )
        }

        // MODIFIED indicator pill (bottom-left)
        if (texture.isModified) {
          Surface(
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.primary,
          ) {
            Text(
              text = stringResource(R.string.inspector_modified_badge),
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onPrimary,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
          }
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp)
      ) {
        Text(
          text = texture.name,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = texture.originalFormatLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Spacer(Modifier.width(6.dp))
          Text(
            text = if (texture.isUnityTexture) "UNITY" else "APK",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

/**
 * Dramatic first-launch hero workspace when no Unity APK has been loaded yet.
 */
@Composable
fun EmptyStudioHero(
  onLoadGameClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val accent = MaterialTheme.colorScheme.primary
  Column(
    modifier =
      modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // Hero Artwork Card
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = MaterialTheme.shapes.extraLarge,
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
      Column {
        Box(
          modifier = Modifier.fillMaxWidth().height(196.dp)
        ) {
          Image(
            painter = painterResource(id = R.drawable.img_empty_studio_1796635351178),
            contentDescription = stringResource(R.string.brand_tagline),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
          // Subtle color-tinted scrim blending into the obsidian card surface
          Box(
            modifier =
              Modifier
                .fillMaxSize()
                .background(
                  Brush.verticalGradient(
                    colors =
                      listOf(
                        accent.copy(alpha = 0.14f),
                        ObsidianVoid.copy(alpha = 0.45f),
                        MaterialTheme.colorScheme.surfaceContainer,
                      )
                  )
                )
          )
          Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(14.dp),
            shape = RoundedCornerShape(8.dp),
            color = ObsidianVoid.copy(alpha = 0.80f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(accent))
              Spacer(Modifier.width(7.dp))
              Text(
                text = "APEXMODS ENGINE",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
          Text(
            text = stringResource(R.string.empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = stringResource(R.string.empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(20.dp))

          Button(
            onClick = onLoadGameClick,
            modifier =
              Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("load_unity_game_button"),
            shape = MaterialTheme.shapes.medium,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
          ) {
            Icon(
              imageVector = Icons.Rounded.FileUpload,
              contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = stringResource(R.string.action_load_apk),
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }
    }

    Spacer(Modifier.height(16.dp))

    // 3 Pipeline Capability Cards
    PipelineFeatureTile(
      icon = Icons.Rounded.Layers,
      title = stringResource(R.string.empty_feature_scan),
      description = stringResource(R.string.empty_feature_scan_desc),
    )
    Spacer(Modifier.height(10.dp))
    PipelineFeatureTile(
      icon = Icons.Rounded.AutoFixHigh,
      title = stringResource(R.string.empty_feature_replace),
      description = stringResource(R.string.empty_feature_replace_desc),
    )
    Spacer(Modifier.height(10.dp))
    PipelineFeatureTile(
      icon = Icons.Rounded.BuildCircle,
      title = stringResource(R.string.empty_feature_rebuild),
      description = stringResource(R.string.empty_feature_rebuild_desc),
    )

    Spacer(Modifier.height(24.dp))
  }
}

@Composable
private fun PipelineFeatureTile(
  icon: ImageVector,
  title: String,
  description: String,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(ObsidianSurfaceHigh)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(21.dp),
        )
      }
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
