package fi.esamatti.notification2ynab.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

private const val ICON_SIZE_PX = 96
private val IconShape = RoundedCornerShape(10.dp)

/**
 * Process-wide cache of rasterized launcher icons keyed by package name, so list rows (History,
 * Rules) do not hit [PackageManager] again while scrolling. Missing packages are not cached, so an
 * app installed later gets its icon on the next lookup.
 */
private val packageIconCache = LruCache<String, ImageBitmap>(64)

private fun loadPackageIcon(context: Context, packageName: String): ImageBitmap? {
    packageIconCache.get(packageName)?.let { return it }
    return try {
        context.packageManager.getApplicationIcon(packageName)
            .toBitmap(width = ICON_SIZE_PX, height = ICON_SIZE_PX)
            .asImageBitmap()
            .also { packageIconCache.put(packageName, it) }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: Exception) {
        null
    }
}

/**
 * Rounded app icon for an already-loaded [icon] drawable, falling back to a generic Android glyph
 * when the drawable is missing or cannot be rasterized.
 */
@Composable
fun AppIcon(
    icon: Drawable?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(icon) {
        try {
            icon?.toBitmap(width = ICON_SIZE_PX, height = ICON_SIZE_PX)?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
    AppIconImage(bitmap = bitmap, contentDescription = contentDescription, modifier = modifier)
}

/**
 * Rounded app icon looked up by [packageName] via [PackageManager] (relies on the
 * `QUERY_ALL_PACKAGES` permission). Uninstalled packages show a generic Android glyph.
 */
@Composable
fun AppIcon(
    packageName: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap = remember(packageName) { loadPackageIcon(context, packageName) }
    AppIconImage(bitmap = bitmap, contentDescription = contentDescription, modifier = modifier)
}

@Composable
private fun AppIconImage(
    bitmap: ImageBitmap?,
    contentDescription: String?,
    modifier: Modifier,
) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = modifier.clip(IconShape),
        )
    } else {
        Box(
            modifier = modifier
                .clip(IconShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Android,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
        }
    }
}
