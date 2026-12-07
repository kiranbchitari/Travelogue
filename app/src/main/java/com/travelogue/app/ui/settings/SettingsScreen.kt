package com.travelogue.app.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.BuildConfig
import com.travelogue.app.core.designsystem.components.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.travelogue.app.core.designsystem.theme.AppTheme
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.travelTypography
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.ThemeMode
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.storage.StorageUsage
import com.travelogue.app.core.util.CommonCurrencies
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.backup.BackupHealth
import com.travelogue.app.data.backup.BackupStatus
import com.travelogue.app.data.backup.SamplePhotos
import com.travelogue.app.core.util.Intents
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.travelogue.app.ui.account.AccountSettingsCard
import com.travelogue.app.ui.backup.destinationName
import com.travelogue.app.ui.backup.healthLook
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.common.tabContentPadding
import com.travelogue.app.ui.navigation.Nav

@Composable
fun SettingsScreen(nav: Nav) {
    val vm = appViewModel { SettingsViewModel(this) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val hasDemo by vm.hasDemo.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val backup by vm.backup.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    var confirmDemoRemove by remember { mutableStateOf(false) }
    var showPhotoCredits by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.message.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = tabContentPadding(),
        verticalArrangement = Arrangement.spacedBy(Space.xxl),
    ) {
        item { LargeHeader("Your journal", "Settings") }

        item {
            Column(Modifier.padding(horizontal = Space.gutter)) {
                Overline("Account & sync", Modifier.padding(start = 4.dp, bottom = Space.sm))
                AccountSettingsCard(onOpenProfile = nav::profile)
            }
        }

        item {
            SettingsGroup("Shared trips") {
                ToggleRow(
                    Icons.Rounded.Wifi, "Download photos on Wi-Fi only",
                    "Photos from shared trips wait for Wi-Fi, so they don't use mobile data.",
                    settings.wifiOnlyPhotos, vm::setWifiOnlyPhotos,
                )
                PhotoSpaceLine(usage)
                Spacer(Modifier.height(Space.sm))
                Hairline()
                NotifyChangesRow(settings.notifyTripChanges, vm::setNotifyTripChanges)
            }
        }

        item {
            Column {
                Overline("Theme", Modifier.padding(start = Space.gutter + 4.dp, bottom = Space.sm))
                ThemePicker(settings.theme, dark = Travel.colors.isDark, onSelect = vm::setAppTheme)
                Text(
                    "${settings.theme.title} is on. Your choice is saved on this phone.",
                    style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                    modifier = Modifier.padding(start = Space.gutter + 4.dp, end = Space.gutter, top = Space.sm),
                )
            }
        }

        item {
            SettingsGroup("Appearance") {
                Text("Brightness", style = Travel.type.body, color = Travel.colors.inkSoft, modifier = Modifier.padding(bottom = Space.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark").forEach { (m, l) ->
                        ChoicePill(
                            l, settings.themeMode == m, { vm.setTheme(m) },
                            icon = when (m) { ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto; ThemeMode.LIGHT -> Icons.Rounded.LightMode; ThemeMode.DARK -> Icons.Rounded.DarkMode },
                        )
                    }
                }
            }
        }

        item {
            SettingsGroup("Preferences") {
                DropdownField(
                    label = "Default currency",
                    options = if (settings.defaultCurrency in CommonCurrencies) CommonCurrencies else listOf(settings.defaultCurrency) + CommonCurrencies,
                    selected = settings.defaultCurrency,
                    optionLabel = { "$it  ·  ${Fmt.currencySymbol(it)}" },
                    onSelect = vm::setCurrency,
                )
                Spacer(Modifier.height(Space.sm))
                NavRow(Icons.Rounded.Group, "Travellers", "People you travel with", nav::travellers)
                NavRow(Icons.Rounded.Category, "Expense categories", "Default and custom categories", nav::categories)
                NavRow(Icons.Rounded.CurrencyExchange, "Exchange rates", "Bring every trip into ${settings.defaultCurrency}", nav::exchangeRates)
            }
        }

        item {
            SettingsGroup("Storage") {
                StorageCard(usage, counts.first, counts.second)
            }
        }

        item {
            SettingsGroup("Backup & restore") {
                BackupStatusRow(backup, nav::backup)
            }
        }

        item {
            SettingsGroup("Sample data") {
                if (hasDemo) {
                    ActionRow(Icons.Rounded.DeleteSweep, "Remove sample trips", "Deletes only the demo trips", Travel.colors.gold) { confirmDemoRemove = true }
                } else {
                    ActionRow(Icons.Rounded.AutoAwesome, "Load sample trips", "Explore the app with three demo trips", Travel.colors.gold, vm::loadDemo)
                }
                // The photos ship inside the app, so their credits are shown whether or not the trips are loaded.
                NavRow(Icons.Rounded.PhotoLibrary, "Sample photo credits", "Who took the sample trips' photos", { showPhotoCredits = true })
            }
        }

        item {
            SettingsGroup("Danger zone") {
                ActionRow(Icons.Rounded.DeleteForever, "Delete everything", "Every trip, photo and setting, here and in your account", Travel.colors.danger) { confirmClear = true }
            }
        }

        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Travelogue", style = Travel.type.title, color = Travel.colors.ink)
                Text("Version ${BuildConfig.VERSION_NAME}", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                Spacer(Modifier.height(Space.sm))
                Text("Works offline · Synced to your account · No tracking", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
            }
        }
    }

    busy?.let {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            containerColor = Travel.colors.cardHigh,
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Travel.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(Space.lg))
                    Text(it, style = Travel.type.body, color = Travel.colors.ink)
                }
            },
            confirmButton = {},
        )
    }
    if (confirmDemoRemove) {
        ConfirmDialog("Remove sample trips?", "The three demo trips and their photos will be deleted. Your own trips are not affected.", "Remove", vm::removeDemo, { confirmDemoRemove = false })
    }
    if (confirmClear) ClearDataDialog(onConfirm = vm::clearAll, onDismiss = { confirmClear = false })
    if (showPhotoCredits) PhotoCreditsDialog { showPhotoCredits = false }
}

/** The sample trips' photos come from Wikimedia Commons; their licences ask for the author and licence to be named. */
@Composable
private fun PhotoCreditsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Travel.colors.cardHigh,
        shape = Shapes.lg,
        title = { Text("Sample photo credits", style = Travel.type.title, color = Travel.colors.ink) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Photos from Wikimedia Commons, resized for the app. Tap one to see the original and its licence.",
                    style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                )
                Spacer(Modifier.height(Space.sm))
                SamplePhotos.credits.forEach { c ->
                    Column(Modifier.fillMaxWidth().clip(Shapes.md).clickable { Intents.openUrl(context, c.source) }.padding(vertical = 8.dp)) {
                        Text(c.subject, style = Travel.type.titleSmall, color = Travel.colors.ink)
                        Text("${c.author} · ${c.license}", style = Travel.type.bodySmall, color = Travel.colors.inkSoft)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Travel.colors.accent) } },
    )
}

/** One preview card per theme, each drawn in that theme's own colours, shapes and scenery. */
@Composable
private fun ThemePicker(selected: AppTheme, dark: Boolean, onSelect: (AppTheme) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        items(AppTheme.entries, key = { it.name }) { theme -> ThemeCard(theme, dark, theme == selected) { onSelect(theme) } }
    }
}

@Composable
private fun ThemeCard(theme: AppTheme, dark: Boolean, selected: Boolean, onClick: () -> Unit) {
    val c = theme.colors(dark)
    val shape = theme.shapes.lg
    val edge by animateColorAsState(if (selected) c.accent else c.line, label = "themeEdge")
    Column(
        Modifier
            .width(158.dp)
            .pressable(onClick)
            .semantics { this.selected = selected; role = Role.RadioButton }
            .clip(shape)
            .background(c.card)
            .border(if (selected) 2.dp else 1.dp, edge, shape),
    ) {
        Box(Modifier.fillMaxWidth().height(104.dp)) {
            SceneArt(Modifier.matchParentSize(), theme = theme, dark = dark)
            if (selected) {
                Box(Modifier.align(Alignment.TopEnd).padding(Space.sm).size(26.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, "Selected", tint = c.onAccent, modifier = Modifier.size(16.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal = Space.md, vertical = Space.md)) {
            Text(theme.title.voice(), style = travelTypography(theme.flavour).titleSmall.copy(fontFamily = travelTypography(theme.flavour).title.fontFamily, fontSize = 17.sp), color = c.ink, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(theme.tagline, style = Travel.type.bodySmall, color = c.inkSoft, minLines = 2, maxLines = 2)
            Spacer(Modifier.height(Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(c.accent, c.gold, c.secondary, c.bar).forEach { Box(Modifier.size(14.dp).clip(CircleShape).background(it)) }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = Space.gutter)) {
        Overline(title, Modifier.padding(start = 4.dp, bottom = Space.sm))
        SurfaceCard(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun NavRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, Travel.colors.accent, size = 38.dp, iconSize = 19.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = Travel.type.titleSmall, color = Travel.colors.ink)
            Text(subtitle, style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Travel.colors.inkFaint)
    }
}

/** A setting with a switch, in the same shape as [NavRow]. [onRowClick] replaces toggling when set. */
@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitleColor: Color = Travel.colors.inkFaint,
    onRowClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).clickable { onRowClick?.invoke() ?: onCheckedChange(!checked) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, Travel.colors.accent, size = 38.dp, iconSize = 19.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = Travel.type.titleSmall, color = Travel.colors.ink)
            Text(subtitle, style = Travel.type.bodySmall, color = subtitleColor)
        }
        Spacer(Modifier.width(Space.sm))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Travel.colors.accent,
                checkedThumbColor = Travel.colors.onAccent,
                uncheckedTrackColor = Travel.colors.line,
                uncheckedBorderColor = Color.Transparent,
                uncheckedThumbColor = Travel.colors.inkFaint,
            ),
        )
    }
}

/** How much room the photos take on this phone (worked out off the main thread by the view model). */
@Composable
private fun PhotoSpaceLine(usage: StorageUsage?) {
    Row(Modifier.padding(start = 38.dp + Space.md), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.PhotoLibrary, null, tint = Travel.colors.inkFaint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            usage?.let { "Photos use ${Fmt.bytes(it.imageBytes)} on this phone" } ?: "Checking photo space…",
            style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
        )
    }
}

/**
 * The trip-changes notification switch. Turning it on asks for the notification permission on
 * Android 13+. If notifications are blocked, the subtitle says so and tapping opens Android settings.
 */
@Composable
private fun NotifyChangesRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    // Re-check on return, e.g. from Android's settings.
    LifecycleResumeEffect(Unit) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun toggle(v: Boolean) {
        onChange(v)
        if (v && needsPermission) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val blocked = on && !allowed
    ToggleRow(
        Icons.Rounded.NotificationsActive,
        "Notify me about shared trips",
        if (blocked) "Notifications are turned off for Travelogue, so none will show. Tap to allow them."
        else "Hear about invitations, and when someone adds plans, expenses or photos to a trip you share.",
        on, ::toggle,
        subtitleColor = if (blocked) Travel.colors.danger else Travel.colors.inkFaint,
        onRowClick = if (blocked) {
            {
                val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                runCatching { context.startActivity(intent) }
            }
        } else null,
    )
}

/** Whether the data is safe right now, at a glance; opens the backup screen. */
@Composable
private fun BackupStatusRow(backup: Pair<BackupStatus, Long>?, onClick: () -> Unit) {
    val status = backup?.first
    val look = status?.let { healthLook(it.health) }
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(look?.icon ?: Icons.Rounded.Cloud, look?.tint ?: Travel.colors.inkFaint, size = 44.dp, iconSize = 22.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(look?.headline ?: "Backup & restore", style = Travel.type.titleSmall, color = Travel.colors.ink)
            val latest = status?.latest
            Text(
                when {
                    latest != null -> "Last backup ${Fmt.ago(latest.at, backup.second)} · ${destinationName(latest)}"
                    status?.health == BackupHealth.NEVER -> "No backup yet · Google Drive or a ZIP file"
                    else -> "Back up to Google Drive or a ZIP file"
                },
                style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Travel.colors.inkFaint)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, subtitle: String, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, tint, size = 38.dp, iconSize = 19.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = Travel.type.titleSmall, color = if (tint == Travel.colors.danger) tint else Travel.colors.ink)
            Text(subtitle, style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
    }
}

@Composable
private fun StorageCard(usage: StorageUsage?, trips: Int, photos: Int) {
    if (usage == null) { LoadingState(); return }
    val c = Travel.colors
    Text(Fmt.bytes(usage.totalBytes), style = Travel.type.number, color = c.ink)
    Text("used by $trips trips and $photos photos", style = Travel.type.bodySmall, color = c.inkFaint)
    Spacer(Modifier.height(Space.lg))
    val total = usage.totalBytes.coerceAtLeast(1).toFloat()
    val segments = listOf(
        Triple("Photos", usage.imageBytes, c.accent),
        Triple("Documents", usage.documentBytes, c.secondary),
        Triple("Database", usage.databaseBytes, c.gold),
    )
    Row(Modifier.fillMaxWidth().height(10.dp).clip(Shapes.pill).background(c.line)) {
        segments.forEach { (_, bytes, color) ->
            val w = bytes / total
            if (w > 0.002f) Box(Modifier.weight(w).fillMaxHeight().background(color))
        }
    }
    Spacer(Modifier.height(Space.md))
    segments.forEach { (label, bytes, color) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(10.dp))
            Text(label, style = Travel.type.body, color = c.inkSoft, modifier = Modifier.weight(1f))
            Text(Fmt.bytes(bytes), style = Travel.type.label, color = c.ink)
        }
    }
    Spacer(Modifier.height(Space.sm))
    Hairline()
    Spacer(Modifier.height(Space.sm))
    val low = usage.freeBytes < 500L * 1024 * 1024
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (low) Icons.Rounded.Warning else Icons.Rounded.PhoneAndroid, null, tint = if (low) c.danger else c.inkFaint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "${Fmt.bytes(usage.freeBytes)} free on this device" + if (low) " — storage is running low" else "",
            style = Travel.type.bodySmall, color = if (low) c.danger else c.inkFaint,
        )
    }
}

/** Two-step protection for the one irreversible action in the app: the user must type DELETE. */
@Composable
private fun ClearDataDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Travel.colors.cardHigh,
        shape = Shapes.lg,
        icon = { IconBadge(Icons.Rounded.DeleteForever, Travel.colors.danger, size = 52.dp, iconSize = 26.dp) },
        title = { Text("Delete everything?", style = Travel.type.title, color = Travel.colors.ink) },
        text = {
            Column {
                Text(
                    "Every trip, expense, diary entry, photo and document will be permanently deleted from this phone and from your account. Trips you shared are deleted for the people on them too. Trips others shared with you stay theirs; you just leave them. This cannot be undone. Consider exporting a backup first.",
                    style = Travel.type.body, color = Travel.colors.inkSoft,
                )
                Spacer(Modifier.height(Space.lg))
                FormField("Type DELETE to confirm", text, { text = it }, placeholder = "DELETE", capitalization = KeyboardCapitalization.Characters)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }, enabled = text.trim() == "DELETE") {
                Text("Delete everything", color = if (text.trim() == "DELETE") Travel.colors.danger else Travel.colors.inkFaint, style = Travel.type.label)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Travel.colors.inkSoft) } },
    )
}
