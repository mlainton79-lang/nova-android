package com.mlainton.nova.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import com.mlainton.nova.R

/**
 * Compose theme wrapper that owns the app's dark colour scheme for every
 * Compose entrypoint. Values are pulled from `res/values/colors.xml` via
 * `colorResource` so `colors.xml` remains the single source of truth for
 * the `nova_*` token palette.
 */
@Composable
fun NovaTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        background = colorResource(R.color.nova_bg),
        surface = colorResource(R.color.nova_surface),
        surfaceVariant = colorResource(R.color.nova_raised),
        primary = colorResource(R.color.nova_accent),
        onPrimary = colorResource(R.color.nova_bg),
        onBackground = colorResource(R.color.nova_text),
        onSurface = colorResource(R.color.nova_text),
        onSurfaceVariant = colorResource(R.color.nova_muted),
        outline = colorResource(R.color.nova_line),
        error = colorResource(R.color.nova_bad),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
