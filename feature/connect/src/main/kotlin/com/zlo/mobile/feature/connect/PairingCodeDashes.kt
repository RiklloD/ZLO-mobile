package com.zlo.mobile.feature.connect

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/** Shows `7KQ2M9XD4TRA` as `7KQ2-M9XD-4TRA` without putting the dashes in the field's text. */
internal object PairingCodeDashes : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val shown = raw.chunked(4).joinToString("-")
        val mapping = object : OffsetMapping {
            // A dash sits after every full group of four that has more text behind it.
            override fun originalToTransformed(offset: Int): Int =
                offset + ((offset - 1).coerceAtLeast(0) / 4).coerceAtMost((raw.length - 1).coerceAtLeast(0) / 4)

            override fun transformedToOriginal(offset: Int): Int =
                (offset - offset / 5).coerceIn(0, raw.length)
        }
        return TransformedText(AnnotatedString(shown), mapping)
    }
}
