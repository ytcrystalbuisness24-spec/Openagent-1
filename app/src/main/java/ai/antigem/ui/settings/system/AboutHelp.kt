package ai.antigem.ui.settings

import ai.antigem.i18n.L
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.connections.ConnectionColumn
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ai.antigem.ui.settings.home.SettingsHomeIcons
import ai.antigem.ui.settings.home.homeAccents
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ai.antigem.BuildConfig
import ai.antigem.R
import ai.antigem.data.remote.BridgeInfo
import ai.antigem.ui.settings.home.DirectoryLinks
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource

@Composable
internal fun AboutHelp(support: Boolean, open: (SettingsSection) -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // Developer options: the version tapped 7 times (a toast counts down from the 3rd tap)
    var versionTaps by remember { mutableStateOf(0) }
    var lastVersionTap by remember { mutableStateOf(0L) }
    val tapToast = remember { arrayOfNulls<android.widget.Toast>(1) }
    fun toast(text: String) {
        tapToast[0]?.cancel()
        tapToast[0] = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).also { it.show() }
    }
    fun onVersionTap() {
        val options = ai.antigem.data.debug.DeveloperOptions
        if (options.isOn(context)) {
            toast(L.settings.developer.alreadyOn)
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        // a pause of a few seconds starts the count again
        versionTaps = if (now - lastVersionTap > 3000) 1 else versionTaps + 1
        lastVersionTap = now
        val left = options.TAPS_TO_UNLOCK - versionTaps
        when {
            left <= 0 -> {
                versionTaps = 0
                coroutineScope.launch {
                    val inspectorBack = options.unlock(context)
                    toast(if (inspectorBack) "${L.settings.developer.unlocked}\n${L.settings.developer.inspectorBack}" else L.settings.developer.unlocked)
                }
            }
            versionTaps >= 3 -> toast(L.settings.developer.tapsLeft(left))
        }
    }
    // the easter egg: the icon tapped 5 times (it spins, gems rain, a message)
    var iconTaps by remember { mutableStateOf(0) }
    var lastIconTap by remember { mutableStateOf(0L) }
    var eggOn by remember { mutableStateOf(false) }
    // after the egg: the Gem Vault game, full screen
    var vaultOpen by rememberSaveable { mutableStateOf(false) }
    val iconSpin = remember { androidx.compose.animation.core.Animatable(0f) }

    Box(Modifier.fillMaxSize()) {
        ConnectionColumn {
            SettingsCardRow {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val appName = stringResource(R.string.app_name)
                    ai.antigem.ui.components.AppIconImage(
                        contentDescription = appName,
                        modifier = Modifier
                            .size(52.dp)
                            .graphicsLayer { rotationZ = iconSpin.value }
                            .clip(RoundedCornerShape(16.dp))
                            // plain taps, not a button: the easter egg stays hidden (also from TalkBack)
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    iconTaps = if (now - lastIconTap > 1500) 1 else iconTaps + 1
                                    lastIconTap = now
                                    if (iconTaps >= 5 && !eggOn && !vaultOpen) {
                                        iconTaps = 0
                                        eggOn = true
                                        if (!animationsOff(context)) coroutineScope.launch {
                                            iconSpin.snapTo(0f)
                                            iconSpin.animateTo(720f, androidx.compose.animation.core.tween(1100))
                                            iconSpin.snapTo(0f)
                                        }
                                    }
                                }
                            }
                    )
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(appName, style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = ::onVersionTap) {
                            Text("${ai.antigem.data.local.OpenagentFreeCliCatalog.DISPLAY_VERSION} (${BuildConfig.VERSION_CODE})")
                        }
                    }
                }
            }
            DirectoryLinks(
                SettingsSection.UPDATES to Icons.Outlined.SystemUpdateAlt,
                SettingsSection.CHANGELOG to Icons.Outlined.History,
                SettingsSection.TROUBLESHOOT to Icons.Outlined.HealthAndSafety,
                open = open
            )
            val links = buildList {
                add(SettingsSection.ABOUT to Icons.Outlined.Info)
                if (support) add(SettingsSection.DONATE to Icons.Outlined.FavoriteBorder)
            }
            DirectoryLinks(*links.toTypedArray(), open = open)
        }
        if (LocalSettingsPresented.current) {
            if (eggOn) GemRainEasterEgg(onDone = { eggOn = false; vaultOpen = true })
            if (vaultOpen) GemVaultGame(onClose = { vaultOpen = false })
        }
    }
}

@Composable
internal fun AppInformation() {
    val context = LocalContext.current
    val bridge by BridgeInfo.version.collectAsState()
    var showGplDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    val details = L.settings.dialog
    val colors = homeAccents()
    fun link(title: String, url: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
        SettingsRowItem(icon, colors[0], title) {
            if (url.startsWith("mailto:", ignoreCase = true)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse(url))) }
                    .onFailure { Toast.makeText(context, details.pageUnavailable, Toast.LENGTH_SHORT).show() }
            } else {
                ai.antigem.data.local.OpenagentFreeCliCatalog.openUrlInAppBrowser(context, url)
            }
        }
    ConnectionColumn {
        ConnectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ai.antigem.ui.components.AppIconImage(null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                    Text("${ai.antigem.data.local.OpenagentFreeCliCatalog.DISPLAY_VERSION} (${BuildConfig.VERSION_CODE}) · ${ai.antigem.data.local.OpenagentFreeCliCatalog.COMPANY_NAME}",
                        fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "All AI services are accessed directly via users' own official third-party accounts & quotas (BYOK / OAuth), with zero shared keys or proxies. Usage depends on your API key or provider account quota. Antigravity & Claude Code stay native; Codex, OpenCode & DeepSeek Harness support on-device Keystore failover routing.",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .2f), thickness = .5.dp)
            Text(details.buildPackageInformation, Modifier.searchableSetting(SettingsSection.ABOUT,
                L.settings.dialog.buildPackageInformation, keywords = "version application id architecture variant"),
                fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            SettingsDetailRow(details.applicationId, BuildConfig.APPLICATION_ID,
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.dialog.applicationId))
            SettingsDetailRow(details.buildType, BuildConfig.BUILD_TYPE.uppercase(),
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.dialog.buildType))
            val variant = when {
                BuildConfig.TARGET_ABI == "x86_64" -> "x86_64"
                BuildConfig.HAS_CHROOT -> "${details.variantChroot} · ${BuildConfig.TARGET_ABI}"
                else -> "${details.variantNormal} · ${BuildConfig.TARGET_ABI}"
            }
            SettingsDetailRow(details.variant, variant,
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.dialog.variant))
            val version = bridge
            val mismatch = version != null && BridgeInfo.compareBridgeToApp(version) != 0
            SettingsDetailRow(
                L.settings.serversSettings.ideBridge,
                when {
                    version == null -> details.notConnected
                    mismatch -> details.vBvAppIsVVersion(version, BuildConfig.VERSION_NAME)
                    else -> "v$version"
                },
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.serversSettings.ideBridge, keywords = "version compatibility"),
                valueColor = when {
                    version == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    mismatch -> colors[2]
                    else -> colors[1]
                }
            )
        }
        ConnectionCard {
            Row(Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.eta.system),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(SettingsHomeIcons.Device, null, Modifier.size(24.dp), tint = colors[0])
                Text(L.settings.eta.system, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            }
            val device = if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) Build.MODEL
                else "${Build.MANUFACTURER} ${Build.MODEL}"
            SettingsDetailRow(L.settings.troubleshoot.device, device,
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.troubleshoot.device, keywords = "model manufacturer phone"))
            SettingsDetailRow(details.android, "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.dialog.android, keywords = "os sdk api"))
            SettingsDetailRow(details.nativeArchitecture, Build.SUPPORTED_ABIS.firstOrNull() ?: BuildConfig.TARGET_ABI,
                Modifier.searchableSetting(SettingsSection.ABOUT, L.settings.dialog.nativeArchitecture, keywords = "cpu abi"))
        }
        ConnectionCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Outlined.Gavel, null, Modifier.size(22.dp), tint = colors[0])
                Text(
                    "Openagent · Open Source Licenses",
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "Openagent is free, open-source software by Hypron Technologies (GNU GPL-3.0), bundling MIT and Apache-2.0 licensed open-source libraries. Compatible third-party AI workspace & BYOK client.",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors[0].copy(alpha = 0.14f)
            ) {
                Text(
                    "GPL-3.0 · Apache-2.0 · MIT",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors[0],
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        ai.antigem.data.local.OpenagentFreeCliCatalog.openUrlInAppBrowser(
                            context,
                            ai.antigem.data.local.OpenagentFreeCliCatalog.REPO_URL
                        )
                    }
                ) {
                    Text("Source Code (GitHub)", fontSize = 11.5.sp)
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showGplDialog = true }
                ) {
                    Text("Open Source Licenses", fontSize = 11.5.sp)
                }
            }
        }
        SearchableSetting(SettingsSection.ABOUT, L.settings.dialog.resourcesRepository, keywords = "website privacy terms support email github community links help") {
            Column {
                SettingsGroupLabel(details.resourcesRepository)
                SettingsRowGroup(listOf(
                    link("Official Website", ai.antigem.data.local.OpenagentFreeCliCatalog.WEBSITE_URL, Icons.Outlined.Language),
                    link("Commands Reference", ai.antigem.data.local.OpenagentFreeCliCatalog.COMMANDS_URL, Icons.Outlined.Code),
                    link("Privacy Policy", ai.antigem.data.local.OpenagentFreeCliCatalog.PRIVACY_URL, Icons.Outlined.PrivacyTip),
                    link("Terms of Service", ai.antigem.data.local.OpenagentFreeCliCatalog.TERMS_URL, Icons.Outlined.Description),
                    SettingsRowItem(Icons.Outlined.Flag, colors[0], "Report Offensive / Unsafe AI Output") { showReportDialog = true },
                    link("Support (${ai.antigem.data.local.OpenagentFreeCliCatalog.SUPPORT_EMAIL})", "mailto:${ai.antigem.data.local.OpenagentFreeCliCatalog.SUPPORT_EMAIL}", Icons.Outlined.Email),
                    link("Open Source Repository (GPL-3.0)", ai.antigem.data.local.OpenagentFreeCliCatalog.REPO_URL, Icons.Outlined.Code),
                    link("Full GPL-3.0 License Text", "${ai.antigem.data.local.OpenagentFreeCliCatalog.REPO_URL}/blob/main/LICENSE", Icons.Outlined.Gavel),
                    link(details.releaseChangelogs, "${ai.antigem.data.local.OpenagentFreeCliCatalog.REPO_URL}/releases", Icons.Outlined.History)
                ))
            }
        }
    }

    if (showReportDialog) {
        ai.antigem.ui.components.OpenagentAiSafetyDialog(onDismiss = { showReportDialog = false })
    }

    if (showGplDialog) {
        AlertDialog(
            onDismissRequest = { showGplDialog = false },
            title = { Text("Open Source Licenses", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Openagent — Hypron Technologies (GNU GPL-3.0, Apache-2.0, MIT)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        """
                        1. GNU GENERAL PUBLIC LICENSE Version 3 (GPL-3.0)
                        - Openagent Android Workspace, Termux Environment & Termux:X11 Integration
                        This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

                        2. Apache License 2.0 (Apache-2.0)
                        - Kotlin & Kotlinx Coroutines / Serialization
                        - AndroidX Core, Compose, Credential Manager, WorkManager & Material 3
                        - OkHttp, Coil Image Loader, Firebase Android SDK, Sora Editor
                        Licensed under the Apache License, Version 2.0. You may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0.

                        3. MIT License (MIT)
                        - Jsoup, Diff-Utils, OpenCode CLI / Bubblewrap adapters
                        Permission is hereby granted, free of charge, to use, copy, modify, and distribute subject to standard MIT copyright notices.

                        4. Third-Party Compatibility Notice
                        Openagent is an independent AI developer workspace and BYOK client. Third-party service accounts and API keys belong to their respective owners and providers.

                        Complete license texts & source code:
                        https://github.com/ytcrystalbuisness24-spec/Openagent-1
                        """.trimIndent(),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showGplDialog = false
                    ai.antigem.data.local.OpenagentFreeCliCatalog.openUrlInAppBrowser(
                        context,
                        "${ai.antigem.data.local.OpenagentFreeCliCatalog.REPO_URL}/blob/main/LICENSE"
                    )
                }) { Text("Open Full Text") }
            },
            dismissButton = {
                TextButton(onClick = { showGplDialog = false }) { Text(L.common.close) }
            }
        )
    }
}
