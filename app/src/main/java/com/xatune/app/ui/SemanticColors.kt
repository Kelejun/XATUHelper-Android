package com.xatune.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * Cross-platform semantic colors aligned with DESIGN.md.
 * Use [rememberHarmonizedSemantic] when pairing with Material You dynamic colors.
 */
object CampusSemanticColors {
    fun course(dark: Boolean): Color = if (dark) Color(0xFF5B9BFF) else Color(0xFF2563EB)
    fun exam(dark: Boolean): Color = if (dark) Color(0xFF7B86FF) else Color(0xFF5B65DC)
    fun grade(dark: Boolean): Color = if (dark) Color(0xFFF5B82E) else Color(0xFFB47409)
    fun holiday(dark: Boolean): Color = if (dark) Color(0xFF00D4E6) else Color(0xFF008996)
    fun electricity(dark: Boolean): Color = if (dark) Color(0xFFFFA028) else Color(0xFFD97706)
    fun deadline(dark: Boolean): Color = if (dark) Color(0xFFFB923C) else Color(0xFFEA580C)
    fun overdue(dark: Boolean): Color = if (dark) Color(0xFFF87171) else Color(0xFFDC2626)

    // Schedule & status semantics
    fun onlineStudy(dark: Boolean): Color = if (dark) Color(0xFF2DD4BF) else Color(0xFF0D9488)
    fun success(dark: Boolean): Color = if (dark) Color(0xFF4ADE80) else Color(0xFF16A34A)
    fun warning(dark: Boolean): Color = if (dark) Color(0xFFFFA028) else Color(0xFFD97706)
    fun awaitingReview(dark: Boolean): Color = if (dark) Color(0xFF818CF8) else Color(0xFF4F46E5)
    fun remoteCourse(dark: Boolean): Color = if (dark) Color(0xFFCBBBF0) else Color(0xFF8470B8)
    fun supportHeart(dark: Boolean): Color = if (dark) Color(0xFFF472B6) else Color(0xFFE91E63)

    // Campus service entry semantics
    fun plan(dark: Boolean): Color = if (dark) Color(0xFF4ADE80) else Color(0xFF16A34A)
    fun library(dark: Boolean): Color = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    fun freeClassroom(dark: Boolean): Color = if (dark) Color(0xFF2DD4BF) else Color(0xFF0D9488)
    fun notices(dark: Boolean): Color = if (dark) Color(0xFF818CF8) else Color(0xFF4F46E5)
    fun xgyj(dark: Boolean): Color = if (dark) Color(0xFFC084FC) else Color(0xFF9333EA)
    fun netfee(dark: Boolean): Color = if (dark) Color(0xFF22D3EE) else Color(0xFF0891B2)
    fun checkin(dark: Boolean): Color = if (dark) Color(0xFFF472B6) else Color(0xFFDB2777)
    fun leave(dark: Boolean): Color = if (dark) Color(0xFFD69E6C) else Color(0xFF9A5B25)
}

/**
 * Returns a high-contrast foreground color (dark ink on light/pastel fills, white on dark fills).
 */
internal fun Color.contrastOnColor(): Color =
    if (luminance() > 0.42f) Color(0xFF101318) else Color.White

/**
 * Slightly shifts a semantic color toward [primary] so static semantic hues
 * feel cohesive alongside Android wallpaper-derived dynamic color schemes.
 */
internal fun Color.harmonizeWith(primary: Color, ratio: Float = 0.14f): Color =
    lerp(this, primary, ratio.coerceIn(0f, 1f))

@Composable
internal fun rememberHarmonizedSemantic(semantic: Color, ratio: Float = 0.12f): Color {
    val primary = MaterialTheme.colorScheme.primary
    return remember(semantic, primary, ratio) { semantic.harmonizeWith(primary, ratio) }
}

/**
 * Flat Material 3 tonal container color with an optional subtle semantic tint.
 * Avoids drop shadows and heavy gradients to keep the surface clean and native.
 */
@Composable
internal fun tonalCardContainerColor(
    tint: Color? = null,
    lightAlpha: Float = 0.06f,
    darkAlpha: Float = 0.09f
): Color {
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    if (tint == null) return base
    val alpha = if (isSystemInDarkTheme()) darkAlpha else lightAlpha
    return tint.copy(alpha = alpha).compositeOver(base)
}
