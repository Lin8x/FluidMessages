package org.fluidmessages

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.LinearLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.function.Consumer
import java.util.function.IntConsumer

/**
 * Settings → Privacy → App icon and name: FluidMessages can show in your app list as an everyday app
 * (Messages, Calendar, Calculator…), in three styles so it fits in on any phone: plain (a white tile, like Google's
 * apps), solid (a colored tile, like Samsung's), and vivid (a gradient tile, like Xiaomi, OPPO, OnePlus and vivo). The
 * icons are original (scripts/make-disguise-icons, which keeps this table and AndroidManifest.xml's aliases in step).
 * FluidMessages' own Keyhole icon comes in light (the default) and dark; the dark one is chosen here, not by dark mode.
 * Any other name and picture is a home screen shortcut, since Android fixes app list names at install.
 */
object Disguises {
    const val PREF = "disguise"
    /** The app's own icon and name. */
    const val ORIGINAL = ""
    /** The app's own name with the dark Keyhole icon: chosen here, never switched on by dark mode. */
    const val DARK = "dark"

    /** The same apps and styles, in the same order, as scripts/make-disguise-icons. */
    val APPS = listOf("messages" to "Messages", "chat" to "Chat", "phone" to "Phone", "calendar" to "Calendar",
        "calculator" to "Calculator", "notes" to "Notes", "clock" to "Clock", "weather" to "Weather", "files" to "Files",
        "gallery" to "Gallery", "settings" to "Settings")
    val STYLES = listOf("plain" to "Plain", "solid" to "Solid", "vivid" to "Vivid")

    private fun alias(id: String) = "org.fluidmessages." + if (id == ORIGINAL) "Launcher" else if (id == DARK) "LauncherDark" else {
        val (app, style) = id.split('_')
        "disguise." + app.replaceFirstChar { it.uppercase() } + style.replaceFirstChar { it.uppercase() }
    }

    @JvmStatic
    fun current(prefs: SharedPreferences): String = prefs.getString(PREF, ORIGINAL).orEmpty()

    /** Whether FluidMessages shows as itself (either Keyhole icon) rather than as another app. */
    @JvmStatic
    fun isOwn(id: String) = id == ORIGINAL || id == DARK

    /** The big icon on Settings → About: the Keyhole you chose. */
    @JvmStatic
    fun art(prefs: SharedPreferences) = if (current(prefs) == DARK) R.drawable.fluid_icon_art_dark else R.drawable.fluid_icon_art

    @JvmStatic
    fun label(id: String): String = if (id == ORIGINAL || id == DARK) "FluidMessages" else APPS.firstOrNull { it.first == id.substringBefore('_') }?.second ?: "FluidMessages"

    /** The icon resource for a disguise ("messages_solid"), or the app's own. */
    @JvmStatic
    fun icon(context: Context, id: String): Int = if (id == ORIGINAL) R.mipmap.ic_launcher
        else if (id == DARK) R.mipmap.ic_launcher_dark
        else context.resources.getIdentifier("disguise_$id", "mipmap", context.packageName).takeIf { it != 0 } ?: R.mipmap.ic_launcher

    /** Shows FluidMessages in the app list as [id]: that launcher entry on, every other one off. */
    @JvmStatic
    fun apply(context: Context, prefs: SharedPreferences, id: String) {
        val ids = listOf(ORIGINAL, DARK) + APPS.flatMap { (app, _) -> STYLES.map { (style, _) -> app + "_" + style } }
        val chosen = if (id in ids) id else ORIGINAL
        val manager = context.packageManager
        // The chosen one first, so there's never a moment with no icon at all.
        for (each in listOf(chosen) + ids.filter { it != chosen }) {
            manager.setComponentEnabledSetting(ComponentName(context, alias(each)),
                if (each == chosen) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
        prefs.edit().putString(PREF, chosen).apply()
    }

    /** A launcher icon as a picture, adaptive icons included, for the picker. */
    @JvmStatic
    fun picture(context: Context, resource: Int, size: Int): Bitmap {
        val drawable = context.getDrawable(resource)!!
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    @JvmStatic
    fun mount(root: LinearLayout, prefs: SharedPreferences, recolor: IntConsumer, choose: Consumer<String>, custom: Runnable) {
        val view = ComposeView(root.context)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            val appearance = remember { Appearance.read(prefs) }
            SideEffect { recolor.accept(appearance.canvas) }
            AppTheme(appearance) { Page(current(prefs), choose, custom) }
        }
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    @Composable
    private fun Page(chosen: String, choose: Consumer<String>, custom: Runnable) {
        val scheme = MaterialTheme.colorScheme
        var style by remember { mutableStateOf(chosen.substringAfter('_', "solid").ifEmpty { "solid" }) }
        val own = listOf(ORIGINAL to "FluidMessages", DARK to "FluidMessages, dark")
        LazyVerticalGrid(GridCells.Adaptive(92.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("FluidMessages' own icon, light or dark. It stays the one you pick, whether your phone is in light or dark mode.",
                        color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                }
            }
            items(own, key = { it.first.ifEmpty { "own" } }) { (id, label) -> Choice(id, label, chosen == id) { choose.accept(id) } }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Or show FluidMessages in your app list as an everyday app. Only the icon and name change: it opens "
                        + "FluidMessages as usual. Pick the style that matches your phone's other icons.",
                        color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        STYLES.forEachIndexed { index, (id, label) ->
                            SegmentedButton(style == id, { style = id }, SegmentedButtonDefaults.itemShape(index, STYLES.size)) { Text(label) }
                        }
                    }
                }
            }
            items(APPS, key = { it.first }) { (app, label) ->
                val id = app + "_" + style
                Choice(id, label, chosen == id) { choose.accept(id) }
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = custom::run, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Any name and picture…")
                    }
                    Text("Your phone may take a few seconds to show the new icon, and an icon you'd placed on the home screen "
                        + "may need adding again. Any name and picture adds a home screen shortcut, since Android fixes the "
                        + "names in your app list. Android still shows FluidMessages in notification headers and in Settings → "
                        + "Apps; no app can change those. To keep notifications discreet too, turn off \"Show names and message text in notifications\" in "
                        + "Settings → Sounds and notifications.", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    @Composable
    private fun Choice(id: String, label: String, selected: Boolean, pick: () -> Unit) {
        val context = LocalContext.current
        val scheme = MaterialTheme.colorScheme
        val picture = remember(id) { picture(context, icon(context, id), 144).asImageBitmap() }
        Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.RadioButton, onClick = pick)
            .then(if (selected) Modifier.background(scheme.primaryContainer) else Modifier)
            .padding(vertical = 8.dp).semantics { contentDescription = label + if (selected) ", chosen" else "" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(picture, null, Modifier.size(58.dp).then(if (selected) Modifier.border(2.dp, scheme.primary, RoundedCornerShape(18.dp)) else Modifier))
            Text(label, color = scheme.onSurface, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
