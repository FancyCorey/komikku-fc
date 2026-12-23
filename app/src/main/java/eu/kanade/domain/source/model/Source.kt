package eu.kanade.domain.source.model

import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import tachiyomi.domain.source.model.Source
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Collections
import java.util.WeakHashMap

// KMK: rows and badges read this on every composition; rasterize each icon drawable once.
private val iconBitmaps = Collections.synchronizedMap(WeakHashMap<Drawable, ImageBitmap>())

val Source.icon: ImageBitmap?
    get() {
        val drawable = Injekt.get<ExtensionManager>().getAppIconForSource(id) ?: return null
        return iconBitmaps.getOrPut(drawable) { drawable.toBitmap().asImageBitmap() }
    }

// AM (BROWSE) -->
// Add an extra property to Source for it to get access to ExtensionManager
val Source.installedExtension: Extension.Installed?
    get() {
        return Injekt.get<ExtensionManager>().installedExtensionForSource(id) // KMK: indexed by source ID.
    }
// <-- AM (BROWSE)
