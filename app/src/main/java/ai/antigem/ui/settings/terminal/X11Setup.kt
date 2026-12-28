package ai.antigem.ui.settings.terminal

import ai.antigem.data.x11.X11DesktopManager as X11
import ai.antigem.data.x11.X11DesktopManager.Task
import ai.antigem.i18n.L
import ai.antigem.ui.settings.*
import ai.antigem.ui.settings.SettingsSection.*
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.home.DirectoryLinks
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchDependency
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ai.antigem.data.clipboard.SafeClipboard
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily

@Composable
internal fun DisplayApp(state: X11.State) {
    val idle = state.task == null
    ConnectionCard {
        SearchableSetting(SettingsSection.X11_DESKTOP, L.settings.x11Desktop.termuxX11App, keywords = "x server display built in") {
            Text(L.settings.x11Desktop.termuxX11App, style = MaterialTheme.typography.titleMedium)
        }
        Text(L.settings.shell.versionStatus(state.app?.versionName.orEmpty(), L.common.installed))
        Hint("Built directly into Openagent — runs at native speed with zero external APK downloads.")
        OutlinedButton(X11::installApp, enabled = idle) { Text("Verify Built-in X11") }
        TaskOutput(state, Task.APP)
    }
}

@Composable
internal fun DisplayCommand(state: X11.State) {
    ConnectionCard {
        SearchableSetting(SettingsSection.X11_DESKTOP, L.settings.terminal.command, keywords = "termux-x11 launcher command") {
            Text(L.settings.terminal.command, style = MaterialTheme.typography.titleMedium)
        }
        if (state.ready) Text(if (state.companionOk) L.common.installed else L.common.notInstalled)
        Hint("In-app termux-x11 launcher points directly to Openagent's built-in X11 compositor.")
        OutlinedButton(X11::installCompanion, enabled = state.ready && state.task == null) {
            Text(if (state.companionOk) L.common.reinstall else "Setup Built-in Command")
        }
        TaskOutput(state, Task.COMPANION)
    }
}

@Composable
internal fun ManualSetup(state: X11.State) {
    val desktop = state.desktop
    var expanded by rememberSaveable { mutableStateOf(false) }
    ConnectionCard {
        SearchableSetting(SettingsSection.X11_DESKTOP, L.settings.x11Desktop.setUpManually,
            hint = L.settings.x11Desktop.preferTheTerminalTheseAreThe, keywords = "commands terminal steps") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L.settings.x11Desktop.setUpManually, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ expanded = !expanded }, Modifier.semantics {
                    stateDescription = if (expanded) L.components.a11y.expanded else L.components.a11y.collapsed
                }) { Text(if (expanded) L.common.hide else L.common.show) }
            }
        }
        if (!expanded) {
            Hint(L.settings.x11Desktop.preferTheTerminalTheseAreThe)
            return@ConnectionCard
        }
        if (state.chroot) {
            Hint(L.settings.terminal.ubuntuApp(X11.FORK_RELEASES_PAGE))
            Hint(L.settings.terminal.ubuntuPackages)
            Command("apt-get update && apt-get install -y --no-install-recommends ${X11.ubuntuPackages(desktop)}")
            Hint(L.settings.terminal.ubuntuStart)
        } else {
            Hint(L.settings.x11Desktop.n1InstallAntigemTermuxX11Shareduid(X11.FORK_RELEASES_PAGE))
            Hint(L.settings.x11Desktop.n2EnableX11Repo)
            Command("pkg install x11-repo")
            Hint(L.settings.x11Desktop.n3InstallTheTermuxX11Command)
            Command("apt install ./antigem-termux-x11-*-all.deb")
            Hint(L.settings.x11Desktop.n4UpdateYourPackagesThenInstall)
            Command("pkg upgrade -y && pkg install dbus ${desktop.packages}")
            Hint(L.settings.x11Desktop.n5StartItThenOpenTermux)
            Command("termux-x11 :0 -xstartup \"${desktop.startCommand}\"")
            Hint(L.settings.x11Desktop.dontInstallTermuxX11NightlyFrom)
        }
    }
}

@Composable
private fun Command(value: String) {
    val context = LocalContext.current
    var failed by remember(value) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) { Text(value, fontFamily = FontFamily.Monospace) }
        IconButton({ failed = !SafeClipboard.copy(context, L.common.command, value) }) {
            Icon(Icons.Outlined.ContentCopy, L.common.copy)
        }
    }
    if (failed) Text(L.settings.terminal.copyFailed, color = MaterialTheme.colorScheme.error)
}
