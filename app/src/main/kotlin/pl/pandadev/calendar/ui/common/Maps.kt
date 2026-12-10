package pl.pandadev.calendar.ui.common

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** The `geo:` search for [location] that map apps open (SEC-PLT-10). Pure, so it is unit-tested on the computer. */
fun mapSearchUri(location: String): String = "geo:0,0?q=" + URLEncoder.encode(location.trim(), StandardCharsets.UTF_8)

/**
 * Opens [location] in a map app the user picks from Android's chooser, every time, even when a
 * default is set. Only the location goes along (SEC-PLT-10). With no map app installed, the
 * chooser says so itself.
 */
fun openInMaps(context: Context, location: String, chooserTitle: String) {
    val view = Intent(Intent.ACTION_VIEW, mapSearchUri(location).toUri())
    context.startActivity(Intent.createChooser(view, chooserTitle))
}
