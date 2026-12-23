package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Diablos Edition – High-Contrast Red, Yellow & Black Design System (WCAG AA/AAA)
val CharcoalBg = Color(0xFF050505)          // Pitch Black Background
val CharcoalSurface = Color(0xFF0E0E0E)     // Jet Black Surface
val CharcoalCard = Color(0xFF161616)        // Matte Carbon Card
val CharcoalElevated = Color(0xFF222222)    // Elevated Obsidian Surface
val CharcoalBorder = Color(0xFF3E3832)      // Crisp High-Visibility Dark Graphite Border

val CinemaCrimson = Color(0xFFD41122)       // Bold Signal Red (5.4:1 with White text)
val CinemaCrimsonBright = Color(0xFFFF3B30) // Flame Red for icons/highlights on Black (5.5:1)
val CinemaCrimsonSoft = Color(0xFFFF6B57)   // High-Readability Ember Red on Black (6.6:1)
val CinemaCrimsonContainer = Color(0xFF3B080D)
val CinemaCrimsonOnContainer = Color(0xFFFFE5E5)

val ChampagneGold = Color(0xFFFFD000)       // Vivid Signal Yellow (14.3:1 with Black, 12.8:1 on Card)
val ChampagneGoldContainer = Color(0xFF332900)
val ChampagneGoldOnContainer = Color(0xFFFFF4B8)

val RoseCoral = Color(0xFFE62E2E)           // Pure Bold Red Tertiary
val LivePulseRed = Color(0xFFFF2D20)        // High-Visibility Live / REC Red
val EmeraldOnline = Color(0xFF2EE58D)       // Crisp Online Status Indicator

val TextIvory = Color(0xFFFFFFFF)           // Pure White Primary Text (20.3:1 AAA)
val TextWarmGray = Color(0xFFE2E2E2)        // Bright Silver-White Secondary Text (15.2:1 AAA)
val TextMutedGray = Color(0xFFB5B0A8)       // High-Contrast Metadata Text (8.5:1 AAA)

// Semantic aliases preserved for seamless compatibility across existing references
val ObsidianBg = CharcoalBg
val ObsidianSurface = CharcoalSurface
val ObsidianCard = CharcoalCard
val ObsidianElevated = CharcoalElevated
val ObsidianBorder = CharcoalBorder

val ElectricCyan = ChampagneGold
val ElectricCyanDim = CinemaCrimson
val NeonBlue = CinemaCrimsonBright
val BroadcastAmber = ChampagneGold
val LiveCrimson = LivePulseRed
val EmeraldSignal = EmeraldOnline

val TextPrimaryDark = TextIvory
val TextSecondaryDark = TextWarmGray
val TextMutedDark = TextMutedGray
