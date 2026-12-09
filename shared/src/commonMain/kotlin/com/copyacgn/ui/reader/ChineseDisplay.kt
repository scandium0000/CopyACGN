package com.copyacgn.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember

/** Application-wide display preference; source/provider data is never mutated. */
val LocalGlobalTraditionalToSimplified = compositionLocalOf { false }

@Composable
fun displaySourceText(text: String, preserveUtf16Length: Boolean = false): String {
    val enabled = LocalGlobalTraditionalToSimplified.current
    return remember(text, enabled, preserveUtf16Length) {
        ChineseConverter.toSimplified(
            input = text,
            enabled = enabled,
            preserveUtf16Length = preserveUtf16Length,
        )
    }
}
