package org.fluidmessages

import android.content.SharedPreferences
import android.widget.LinearLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.function.BiConsumer
import org.json.JSONObject

/** Adds or edits a file server for backups: type, address, port, sign-in, and folder. */
object FileServerForm {
    @JvmStatic
    fun mount(root: LinearLayout, prefs: SharedPreferences, existing: JSONObject?, submit: BiConsumer<JSONObject, Boolean>) {
        val view = ComposeView(root.context)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent { AppTheme(Appearance.read(prefs)) { Form(existing, submit) } }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
    }
}

/**
 * Starting points for the file-server form: they fill the type, port, and folder, and show where to find the address.
 * Nextcloud and ownCloud take a plain address and username and get their WebDAV path added ([address]).
 */
object FileServerPresets {
    data class Preset(val id: String, val label: String, val kind: String, val port: Int, val hostHint: String,
                      val folder: String, val note: String)

    val all = listOf(
        Preset("nextcloud", "Nextcloud", FileServers.WEBDAV, 443, "cloud.example.com", "FluidMessages",
            "Enter your Nextcloud address and username; the WebDAV path (/remote.php/dav/files/username) is added for you. " +
                "Use an app password from Settings → Security."),
        Preset("owncloud", "ownCloud", FileServers.WEBDAV, 443, "cloud.example.com", "FluidMessages",
            "Enter your ownCloud address; /remote.php/webdav is added for you. Use an app password if you sign in with two steps."),
        Preset("synology", "Synology", FileServers.WEBDAV, 5006, "nas.example.com", "home/FluidMessages",
            "Install WebDAV Server from Package Center and turn on HTTPS (port 5006). The folder starts with a shared folder, " +
                "like home. Or choose SFTP on port 22 after turning it on in Control Panel → File Services."),
        Preset("hetzner", "Hetzner Storage Box", FileServers.SFTP, 23, "u123456.your-storagebox.de", "FluidMessages",
            "Turn on SSH support for the Storage Box. Its SFTP port is 23. The username is the box's (like u123456); " +
                "leave the address blank to use u123456.your-storagebox.de."),
        Preset("sftp", "Any SFTP", FileServers.SFTP, 22, "files.example.com", "FluidMessages",
            "Any SSH server: a Linux machine, a NAS, or a hosting account."),
        Preset("ftps", "Any FTPS", FileServers.FTPS, 21, "files.example.com", "FluidMessages",
            "FTP with explicit TLS on port 21. Implicit FTPS on port 990 isn't supported."),
    )

    @JvmStatic fun find(id: String?): Preset? = all.firstOrNull { it.id == id }

    /** The address to save: a preset's WebDAV path added to a bare host, or the Storage Box host from its username. */
    @JvmStatic fun address(preset: String?, host: String, user: String): String {
        val trimmed = host.trim().removeSuffix("/")
        val bare = trimmed.removePrefix("https://").let { !it.contains('/') }
        return when {
            preset == "nextcloud" && trimmed.isNotEmpty() && bare && user.isNotBlank() ->
                "$trimmed/remote.php/dav/files/" + java.net.URLEncoder.encode(user.trim(), "UTF-8").replace("+", "%20")
            preset == "owncloud" && trimmed.isNotEmpty() && bare -> "$trimmed/remote.php/webdav"
            preset == "hetzner" && trimmed.isEmpty() && user.trim().matches(Regex("u[0-9]{3,10}(-sub[0-9]{1,3})?")) ->
                user.trim().substringBefore("-sub") + ".your-storagebox.de"
            else -> trimmed
        }
    }
}

private val kinds = listOf(
    FileServers.SFTP to "Secure file transfer over SSH. Most Linux servers, NAS boxes, and hosting accounts have it.",
    FileServers.WEBDAV to "Nextcloud, ownCloud, Synology, QNAP, and other WebDAV servers, over HTTPS.",
    FileServers.FTPS to "FTP with encryption (explicit TLS).",
    FileServers.FTP_PLAIN to "Plain FTP isn't encrypted: your password and backup travel as-is. Use it only on your home network with an encrypted backup.",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Form(existing: JSONObject?, submit: BiConsumer<JSONObject, Boolean>) {
    val scheme = MaterialTheme.colorScheme
    var kind by remember { mutableStateOf(existing?.optString("kind") ?: FileServers.SFTP) }
    var name by remember { mutableStateOf(existing?.optString("name") ?: "") }
    var host by remember { mutableStateOf(existing?.optString("host") ?: "") }
    var port by remember { mutableStateOf((existing?.optInt("port") ?: FileServers.defaultPort(kind)).toString()) }
    var user by remember { mutableStateOf(existing?.optString("username") ?: "") }
    var password by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(existing?.optString("folder", "FluidMessages") ?: "FluidMessages") }
    var error by remember { mutableStateOf("") }
    var preset by remember { mutableStateOf(existing?.optString("preset")?.takeIf { FileServerPresets.find(it) != null }) }
    val chosen = FileServerPresets.find(preset)

    fun build(): JSONObject? {
        val number = port.toIntOrNull()
        val address = FileServerPresets.address(preset, host, user)
        error = when {
            address.isEmpty() -> "Enter the server address"
            address.contains(' ') -> "The address can't contain spaces"
            kind != FileServers.WEBDAV && address.contains("/") -> "Enter just the address, like files.example.com. Put folders below."
            number == null || number !in 1..65535 -> "Enter a port from 1 to 65535"
            user.isBlank() -> "Enter the username"
            existing == null && password.isEmpty() -> "Enter the password"
            else -> ""
        }
        if (error.isNotEmpty()) return null
        return JSONObject().put("id", existing?.optString("id") ?: "").put("kind", kind)
            .put("name", name.trim().ifEmpty { address.removePrefix("https://").substringBefore('/') })
            .put("host", address).put("port", number).put("username", user.trim()).put("password", password)
            .put("folder", folder.trim().trim('/')).put("preset", preset ?: "")
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Backups go straight from this phone to your server. Nothing passes through anyone else.", color = scheme.onSurfaceVariant)
            Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(18.dp)).padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Start from", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FileServerPresets.all.forEach { option ->
                        FilterChip(selected = preset == option.id, onClick = {
                            if (preset == option.id) { preset = null; return@FilterChip }
                            preset = option.id
                            kind = option.kind
                            port = option.port.toString()
                            if (folder.isBlank() || folder == "FluidMessages" || FileServerPresets.all.any { it.folder == folder }) folder = option.folder
                        }, label = { Text(option.label) })
                    }
                }
                Text(chosen?.note ?: "Pick your provider to fill in the type, port, and folder, or set them yourself below.",
                    color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(18.dp)).padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Type of server", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    kinds.forEach { (value, _) ->
                        FilterChip(selected = kind == value, onClick = {
                            // Keep a custom port; swap a default one for the new type's default.
                            if (port.toIntOrNull() == FileServers.defaultPort(kind)) port = FileServers.defaultPort(value).toString()
                            if (chosen != null && chosen.kind != value) preset = null
                            kind = value
                        }, label = { Text(FileServers.label(value)) })
                    }
                }
                Text(kinds.first { it.first == kind }.second,
                    color = if (kind == FileServers.FTP_PLAIN) scheme.error else scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(host, { host = it.trim() }, Modifier.weight(1f), singleLine = true,
                    label = { Text("Server address") },
                    placeholder = { Text(chosen?.hostHint ?: if (kind == FileServers.WEBDAV) "cloud.example.com/remote.php/dav/files/me" else "files.example.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(96.dp), singleLine = true,
                    label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Username") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            SecretField(password, { password = it }, if (existing != null) "Password · leave blank to keep" else "Password", copy = false)
            OutlinedTextField(folder, { folder = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Folder on the server") },
                supportingText = { Text("Created if it doesn't exist. Leave blank for the top folder.") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name (optional)") },
                placeholder = { Text("Home NAS") })
            if (error.isNotEmpty()) Text(error, color = scheme.error)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { build()?.let { submit.accept(it, true) } }, modifier = Modifier.weight(1f)) { Text("Test connection") }
            AppButton(onClick = { build()?.let { submit.accept(it, false) } }, modifier = Modifier.weight(1f)) { Text("Save") }
        }
    }
}
