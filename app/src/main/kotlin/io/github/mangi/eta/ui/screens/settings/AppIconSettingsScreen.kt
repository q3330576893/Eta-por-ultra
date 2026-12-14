package io.github.mangi.eta.ui.screens.settings

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.icon.AppIconCatalog
import io.github.mangi.eta.ui.icon.AppIconManager
import io.github.mangi.eta.ui.icon.AppIconPreset
import io.github.mangi.eta.ui.icon.CustomShortcutHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用图标设置：8 套内置自适应图标（切换 launcher alias）＋ 自定义照片桌面快捷方式。
 *
 * 移植自 eta-flat v4.4.0 的 AppIconSettingsScreen，视觉层全部换成本地 EtaDesign token
 * （圆角/间距/Brand 色）与 MiuixScaffoldPage + EtaPreferenceGroup，不引入上游主题函数。
 */
@Composable
internal fun AppIconSettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appearance = LocalAppearanceSettings.current
    val scope = rememberCoroutineScope()

    // 组合期取本地化文案：ActivityResult 回调里再用 LocalContext 查资源会拿到过期值，
    // 也会触发 Compose lint 的 LocalContextGetResourceValueCall。
    val loadFailedText = stringResource(R.string.app_icon_custom_load_failed)
    val switchedText = stringResource(R.string.app_icon_switched_toast)
    val switchFailedText = stringResource(R.string.app_icon_switch_failed_toast)
    val pinSentText = stringResource(R.string.app_icon_custom_pin_sent)
    val pinUnsupportedText = stringResource(R.string.app_icon_custom_pin_unsupported)
    val defaultShortcutName = stringResource(R.string.app_name)

    var activeIconId by remember(appearance.appIconId) {
        mutableStateOf(AppIconManager.currentActiveId(context, appearance.appIconId))
    }
    var customBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var shortcutName by remember(defaultShortcutName) { mutableStateOf(defaultShortcutName) }

    val handleSelectedUri: (android.net.Uri?) -> Unit = { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    CustomShortcutHelper.loadSquareShortcutBitmap(context, uri)
                }
                if (bmp != null) {
                    customBitmap = bmp
                } else {
                    Toast.makeText(context, loadFailedText, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> handleSelectedUri(uri) }

    val fallbackPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> handleSelectedUri(uri) }

    val launchPhotoPicker: () -> Unit = {
        runCatching {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure {
            fallbackPicker.launch(arrayOf("image/*"))
        }
    }

    MiuixScaffoldPage(
        title = stringResource(R.string.app_icon_settings_title),
        onBack = onBack,
    ) {
        item(key = "app_icon_presets_title") {
            EtaPreferenceGroupTitle(text = stringResource(R.string.app_icon_presets_section))
        }
        item(key = "app_icon_presets") {
            EtaPreferenceGroup(
                modifier = Modifier
                    .padding(horizontal = EtaDesign.Space.LG)
                    .padding(bottom = EtaDesign.Space.LG),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(EtaDesign.Space.LG),
                    verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
                ) {
                    AppIconCatalog.presets.chunked(4).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
                        ) {
                            rowPresets.forEach { preset ->
                                AppIconGridTile(
                                    preset = preset,
                                    selected = preset.id == activeIconId,
                                    onClick = {
                                        if (preset.id != activeIconId) {
                                            val ok = AppIconManager.applyIcon(context, preset.id)
                                            if (ok) {
                                                activeIconId = preset.id
                                                scope.launch {
                                                    AppearanceSettingsRepository.update { current ->
                                                        current.copy(appIconId = preset.id)
                                                    }
                                                }
                                                Toast.makeText(
                                                    context,
                                                    switchedText,
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    switchFailedText,
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(4 - rowPresets.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.app_icon_presets_hint),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }

        item(key = "app_icon_custom_title") {
            EtaPreferenceGroupTitle(text = stringResource(R.string.app_icon_custom_section))
        }
        item(key = "app_icon_custom_shortcut") {
            EtaPreferenceGroup(
                modifier = Modifier
                    .padding(horizontal = EtaDesign.Space.LG)
                    .padding(bottom = EtaDesign.Space.LG),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(EtaDesign.Space.LG),
                    verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
                    ) {
                        val previewShape = RoundedCornerShape(EtaDesign.Radius.MD)
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(previewShape)
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                .border(
                                    width = 0.8.dp,
                                    color = EtaDesign.Brand.Indigo.copy(alpha = 0.35f),
                                    shape = previewShape,
                                )
                                .clickable { launchPhotoPicker() },
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = customBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.matchParentSize(),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(EtaDesign.Size.Icon),
                                    tint = MiuixTheme.colorScheme.primary,
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.app_icon_custom_pick_title),
                                style = MiuixTheme.textStyles.body1.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(EtaDesign.Space.XS))
                            Text(
                                text = stringResource(R.string.app_icon_custom_pick_summary),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
                    ) {
                        TextButton(
                            text = stringResource(R.string.app_icon_pick_from_gallery),
                            onClick = { launchPhotoPicker() },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.app_icon_pick_fallback),
                            onClick = { fallbackPicker.launch(arrayOf("image/*")) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    TextField(
                        value = shortcutName,
                        onValueChange = { value -> shortcutName = value.take(24) },
                        label = stringResource(R.string.app_icon_custom_name_hint),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    TextButton(
                        text = stringResource(R.string.app_icon_custom_pin_action),
                        colors = if (customBitmap != null) {
                            ButtonDefaults.textButtonColorsPrimary()
                        } else {
                            ButtonDefaults.textButtonColors()
                        },
                        onClick = {
                            val bmp = customBitmap ?: return@TextButton
                            val ok = CustomShortcutHelper.pinCustomShortcut(
                                context = context,
                                label = shortcutName,
                                iconBitmap = bmp,
                            )
                            Toast.makeText(
                                context,
                                if (ok) pinSentText else pinUnsupportedText,
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppIconGridTile(
    preset: AppIconPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var previewBitmap by remember(preset.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(preset.id) {
        previewBitmap = withContext(Dispatchers.IO) {
            AppIconCatalog.renderPreviewBitmap(context, preset)
        }
    }
    val primary = MiuixTheme.colorScheme.primary
    val tileShape = RoundedCornerShape(EtaDesign.Radius.MD)
    val iconShape = RoundedCornerShape(EtaDesign.Radius.SM)

    Column(
        modifier = modifier
            .clip(tileShape)
            .clickable(onClick = onClick)
            .padding(vertical = EtaDesign.Space.XS),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.XS + 2.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .padding(horizontal = EtaDesign.Space.XS)
                .clip(iconShape)
                .border(
                    width = if (selected) 2.dp else 0.7.dp,
                    color = if (selected) {
                        primary
                    } else {
                        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    },
                    shape = iconShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = stringResource(preset.labelRes),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(EtaDesign.Space.XS)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = Color.White,
                    )
                }
            }
        }
        Text(
            text = stringResource(preset.labelRes),
            style = MiuixTheme.textStyles.body2.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
