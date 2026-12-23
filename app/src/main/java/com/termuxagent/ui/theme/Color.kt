package com.termuxagent.ui.theme

import androidx.compose.ui.graphics.Color

// ──────────────────────────────────────────────────────────────────────────────
// E-ink monochrome palette.
// Pure black + pure white + grays only. Color is reserved exclusively for
// status semantics (success green, error red, warning amber) and even there
// it's used sparingly — on icons, never on large surfaces.
// ──────────────────────────────────────────────────────────────────────────────

// Dark theme — "Ink" (pure black, OLED-friendly)
val InkBlack       = Color(0xFF000000)
val InkSurface     = Color(0xFF0A0A0A)
val InkSurfaceHi   = Color(0xFF161616)
val InkSurfaceMax  = Color(0xFF202020)
val InkBorder      = Color(0xFF2E2E2E)
val InkBorderSoft  = Color(0xFF1F1F1F)
val InkOnBg        = Color(0xFFFFFFFF)
val InkOnSurface   = Color(0xFFF2F2F2)
val InkOnSurfaceV  = Color(0xFFA8A8A8)   // brighter — was 0x88, too dim
val InkOnSurfaceD  = Color(0xFF707070)
val InkPrimary     = Color(0xFFFFFFFF)
val InkOnPrimary   = Color(0xFF000000)
val InkSecondary   = Color(0xFFCCCCCC)
val InkTertiary    = Color(0xFF888888)

// Status colors — monochrome by default, red reserved strictly for errors
val StatusSuccess  = Color(0xFFFFFFFF)
val StatusError    = Color(0xFFEF4444)
val StatusWarn     = Color(0xFFA8A8A8)
val StatusInfo     = Color(0xFFD4D4D8)
