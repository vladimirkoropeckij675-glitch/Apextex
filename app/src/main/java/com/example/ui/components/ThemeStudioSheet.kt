package com.example.ui.components

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.APEX_ACCENT_PRESETS
import com.example.ui.theme.ObsidianVoid
import java.util.Locale

/**
 * Interactive Theme & Accent Studio allowing users to switch from the default ApexMods Crimson Red
 * to curated presets or ANY custom color via live HSV sliders and Hex input.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeStudioSheet(
  currentAccentArgb: Int,
  onAccentSelected: (Int) -> Unit,
  onResetDefault: () -> Unit,
  onDismiss: () -> Unit,
) {
  BackHandler(onBack = onDismiss)
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  val initialHsv = remember {
    FloatArray(3).also { AndroidColor.colorToHSV(currentAccentArgb, it) }
  }
  var hue by remember { mutableFloatStateOf(initialHsv[0]) }
  var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
  var brightness by remember { mutableFloatStateOf(initialHsv[2].coerceAtLeast(0.25f)) }
  var hexText by remember { mutableStateOf(formatHex(currentAccentArgb)) }

  LaunchedEffect(currentAccentArgb) {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(currentAccentArgb, hsv)
    hue = hsv[0]
    saturation = hsv[1]
    brightness = hsv[2].coerceAtLeast(0.25f)
    hexText = formatHex(currentAccentArgb)
  }

  fun pushHsv(h: Float, s: Float, v: Float) {
    val argb = AndroidColor.HSVToColor(floatArrayOf(h, s, v))
    hexText = formatHex(argb)
    onAccentSelected(argb)
  }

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
          .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier =
              Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.Palette,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(Modifier.width(12.dp))
          Column {
            Text(
              text = stringResource(R.string.theme_studio_title),
              style = MaterialTheme.typography.titleLarge,
            )
            Text(
              text = stringResource(R.string.theme_studio_subtitle),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("close_theme_studio_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.action_close),
          )
        }
      }

      Spacer(Modifier.height(18.dp))

      // Curated Presets Grid (2 rows of 4)
      Text(
        text = stringResource(R.string.theme_presets_label),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(10.dp))

      val rows = APEX_ACCENT_PRESETS.chunked(4)
      rows.forEach { rowPresets ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          rowPresets.forEach { preset ->
            val isSelected = preset.argb == currentAccentArgb
            val swatchColor = Color(preset.argb)
            val checkTint = if (swatchColor.luminance() > 0.46f) ObsidianVoid else Color.White
            Column(
              modifier =
                Modifier
                  .weight(1f)
                  .clip(MaterialTheme.shapes.medium)
                  .clickable { onAccentSelected(preset.argb) }
                  .padding(vertical = 6.dp)
                  .testTag("preset_${preset.name.lowercase().replace(' ', '_')}"),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Box(
                modifier =
                  Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                      width = if (isSelected) 3.dp else 1.dp,
                      color = if (isSelected) Color.White else Color.White.copy(alpha = 0.2f),
                      shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
              ) {
                if (isSelected) {
                  Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = preset.name,
                    tint = checkTint,
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
              Spacer(Modifier.height(6.dp))
              Text(
                text = preset.name.substringBefore(' '),
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (isSelected) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
              )
            }
          }
        }
        Spacer(Modifier.height(6.dp))
      }

      Spacer(Modifier.height(14.dp))

      // Custom Color Mixer Card
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(modifier = Modifier.padding(16.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = stringResource(R.string.theme_custom_label),
              style = MaterialTheme.typography.titleMedium,
            )
            Box(
              modifier =
                Modifier
                  .size(width = 56.dp, height = 28.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(Color(currentAccentArgb))
                  .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            )
          }

          Spacer(Modifier.height(12.dp))

          // Hue Spectrum Preview Strip + Slider
          Text(
            text = "${stringResource(R.string.theme_hue_label)}  ${hue.toInt()}°",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(6.dp))
          Box(
            modifier =
              Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(
                  Brush.horizontalGradient(
                    listOf(
                      Color.Red,
                      Color.Yellow,
                      Color.Green,
                      Color.Cyan,
                      Color.Blue,
                      Color.Magenta,
                      Color.Red,
                    )
                  )
                )
          )
          Slider(
            value = hue,
            onValueChange = {
              hue = it
              pushHsv(hue, saturation, brightness)
            },
            valueRange = 0f..360f,
            modifier = Modifier.testTag("hue_slider"),
            colors =
              SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
              ),
          )

          // Saturation Slider
          Text(
            text = "${stringResource(R.string.theme_saturation_label)}  ${(saturation * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Slider(
            value = saturation,
            onValueChange = {
              saturation = it
              pushHsv(hue, saturation, brightness)
            },
            valueRange = 0.15f..1f,
            modifier = Modifier.testTag("saturation_slider"),
            colors =
              SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
              ),
          )

          // Brightness Slider
          Text(
            text = "${stringResource(R.string.theme_brightness_label)}  ${(brightness * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Slider(
            value = brightness,
            onValueChange = {
              brightness = it
              pushHsv(hue, saturation, brightness)
            },
            valueRange = 0.35f..1f,
            modifier = Modifier.testTag("brightness_slider"),
            colors =
              SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
              ),
          )

          Spacer(Modifier.height(8.dp))

          // Hex Input + Reset Button
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedTextField(
              value = hexText,
              onValueChange = { raw ->
                val cleaned = raw.uppercase(Locale.US).take(7)
                hexText = cleaned
                parseHexOrNull(cleaned)?.let { parsed -> onAccentSelected(parsed) }
              },
              label = { Text(stringResource(R.string.theme_hex_label)) },
              singleLine = true,
              textStyle = MaterialTheme.typography.labelMedium,
              modifier = Modifier.weight(1f).testTag("hex_color_input"),
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = MaterialTheme.colorScheme.primary,
                  focusedLabelColor = MaterialTheme.colorScheme.primary,
                ),
            )

            OutlinedButton(
              onClick = onResetDefault,
              modifier = Modifier.height(54.dp).testTag("reset_apex_red_button"),
              shape = MaterialTheme.shapes.medium,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
            ) {
              Icon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "Apex Red",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }

      Spacer(Modifier.height(16.dp))

      // Author Credit Banner (ApexMods)
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Text(
            text = stringResource(R.string.theme_about_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = stringResource(R.string.theme_about_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(Modifier.height(16.dp))
    }
  }
}

private fun formatHex(argb: Int): String =
  String.format(Locale.US, "#%06X", argb and 0xFFFFFF)

private fun parseHexOrNull(input: String): Int? {
  val hex = input.removePrefix("#")
  if (hex.length != 6) return null
  return try {
    (0xFF000000L or hex.toLong(16)).toInt()
  } catch (_: NumberFormatException) {
    null
  }
}
