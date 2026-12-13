// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.ui.reader

import androidx.compose.runtime.staticCompositionLocalOf

/** Host-provided system-bar controller. Non-Android hosts safely keep their native UI unchanged. */
val LocalReaderImmersiveSystemUi = staticCompositionLocalOf<(Boolean) -> Unit> { {} }
