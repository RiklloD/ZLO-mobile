package com.zlo.mobile.core.ui.kit

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A small picture of an image the person attached, read at about [pixels] across. */
@Composable
fun Thumbnail(uri: String, description: String?, modifier: Modifier = Modifier, pixels: Int = 192) {
    val resolver = LocalContext.current.contentResolver
    val picture by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { read(resolver, Uri.parse(uri), pixels) }.getOrNull() }
    }
    Box(modifier.background(ZloTheme.colors.surfaceElevated), propagateMinConstraints = true) {
        picture?.let { Image(it, description, contentScale = ContentScale.Crop) }
    }
}

private fun read(resolver: ContentResolver, uri: Uri, pixels: Int): ImageBitmap? {
    val facts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, facts) }
    var skip = 1
    while (minOf(facts.outWidth, facts.outHeight) / (skip * 2) >= pixels) skip *= 2
    val asked = BitmapFactory.Options().apply { inSampleSize = skip }
    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, asked) }?.asImageBitmap()
}
