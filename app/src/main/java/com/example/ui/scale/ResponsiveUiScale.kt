package com.example.ui.scale

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Benutzerwaehlbarer Skalierungs-Modus fuer alle 3 Module
 * (KoolTV MeGa6, IPTV-Suite, Android TV Light).
 *
 * Smartphones bleiben bei [AUTO] / [NORMAL] strikt auf 1.0x (unveraendert).
 */
enum class UiScaleMode(
    val storageKey: String,
    val labelDe: String,
    val descriptionDe: String
) {
    AUTO(
        storageKey = "auto",
        labelDe = "Auto",
        descriptionDe = "Automatische Anpassung an Bildschirmgroesse (Handy bleibt unveraendert, 4K/TV groesser)."
    ),
    NORMAL(
        storageKey = "normal",
        labelDe = "Normal",
        descriptionDe = "Standard-Schriftgroessen und kompakte Leisten (1,0×)."
    ),
    LARGE(
        storageKey = "large",
        labelDe = "Gross",
        descriptionDe = "Deutlich groessere Schrift, breitere Seitenleiste und groessere EPG-Blöcke."
    ),
    EXTRA_LARGE(
        storageKey = "extra_large",
        labelDe = "Extra Gross",
        descriptionDe = "Maximale Lesbarkeit fuer 4K-Fernseher und groesseren Sitzabstand."
    );

    companion object {
        fun fromStorageKey(key: String?): UiScaleMode {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: AUTO
        }
    }
}

/**
 * Groessenklasse des aktuellen Fensters in dp.
 */
enum class DisplaySizeTier {
    PHONE_COMPACT,
    TABLET_MEDIUM,
    DESKTOP_LARGE,
    TV_4K_XLARGE
}

/**
 * Konkrete, JVM-testbare Layout- und Typografie-Vorgaben fuer einen Viewport.
 */
data class ResponsiveUiSpec(
    val tier: DisplaySizeTier,
    val mode: UiScaleMode,
    val fontScaleMultiplier: Float,
    val railWidthDp: Float,
    val railIconSizeDp: Float,
    val railLabelSp: Float,
    val railTileMinHeightDp: Float,
    val railItemVerticalPaddingDp: Float,
    val maxContentWidthDp: Float?,
    val detailSheetMaxWidthDp: Float,
    val useTwoColumnDetail: Boolean,
    val epgMinBlockWidthDp: Float,
    val epgMaxBlockWidthDp: Float,
    val epgWidthPerMinuteDp: Float,
    val epgDescriptionMaxLines: Int,
    val epgShowNextUpHint: Boolean,
    val detailBodySp: Float,
    val detailBodyLineHeightSp: Float,
    val detailTitleSp: Float,
    val detailDescriptionMaxLines: Int
) {
    val isPhoneLayout: Boolean
        get() = tier == DisplaySizeTier.PHONE_COMPACT

    val isLargeScreen: Boolean
        get() = tier == DisplaySizeTier.DESKTOP_LARGE || tier == DisplaySizeTier.TV_4K_XLARGE
}

/**
 * Berechnet ein ausgewogenes, abgesichertes [ResponsiveUiSpec] fuer Smartphones, Tablets,
 * Desktop-Displays und 4K-Android-TV-Bildschirme.
 */
fun computeResponsiveUiSpec(
    widthDp: Float,
    heightDp: Float,
    isTvDevice: Boolean,
    mode: UiScaleMode = UiScaleMode.AUTO
): ResponsiveUiSpec {
    val tier = when {
        widthDp < 600f && !isTvDevice -> DisplaySizeTier.PHONE_COMPACT
        widthDp < 900f && !isTvDevice -> DisplaySizeTier.TABLET_MEDIUM
        widthDp >= 1200f || (isTvDevice && widthDp >= 960f && heightDp >= 640f) -> DisplaySizeTier.TV_4K_XLARGE
        else -> DisplaySizeTier.DESKTOP_LARGE
    }

    val autoFontMultiplier = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 1.0f
        DisplaySizeTier.TABLET_MEDIUM -> 1.08f
        DisplaySizeTier.DESKTOP_LARGE -> 1.16f
        DisplaySizeTier.TV_4K_XLARGE -> 1.24f
    }

    val effectiveFontScale = when (mode) {
        UiScaleMode.AUTO -> autoFontMultiplier
        UiScaleMode.NORMAL -> 1.0f
        UiScaleMode.LARGE -> when (tier) {
            DisplaySizeTier.PHONE_COMPACT -> 1.08f
            DisplaySizeTier.TABLET_MEDIUM -> 1.16f
            DisplaySizeTier.DESKTOP_LARGE -> 1.24f
            DisplaySizeTier.TV_4K_XLARGE -> 1.30f
        }
        UiScaleMode.EXTRA_LARGE -> when (tier) {
            DisplaySizeTier.PHONE_COMPACT -> 1.14f
            DisplaySizeTier.TABLET_MEDIUM -> 1.24f
            DisplaySizeTier.DESKTOP_LARGE -> 1.32f
            DisplaySizeTier.TV_4K_XLARGE -> 1.38f
        }
    }.coerceIn(1.0f, 1.40f)

    // Keep all 7 main NavigationRail tabs visible without scrolling on the available height.
    val availablePerRailItem = ((heightDp - 96f).coerceAtLeast(320f)) / 7f
    val targetRailHeight = when {
        tier == DisplaySizeTier.PHONE_COMPACT -> 52f
        tier == DisplaySizeTier.TABLET_MEDIUM -> 62f * effectiveFontScale.coerceAtMost(1.22f)
        tier == DisplaySizeTier.DESKTOP_LARGE -> 64f * effectiveFontScale.coerceAtMost(1.24f)
        else -> 72f * effectiveFontScale.coerceAtMost(1.25f)
    }.coerceIn(48f, availablePerRailItem.coerceAtLeast(48f))

    val isTightVerticalRail = availablePerRailItem < 62f

    val railWidthDp = when {
        tier == DisplaySizeTier.PHONE_COMPACT -> 76f
        mode == UiScaleMode.EXTRA_LARGE -> 124f
        mode == UiScaleMode.LARGE -> 114f
        tier == DisplaySizeTier.TV_4K_XLARGE -> 116f
        tier == DisplaySizeTier.DESKTOP_LARGE -> 104f
        else -> 92f
    }

    val railIconSizeDp = when {
        isTightVerticalRail -> 22f
        tier == DisplaySizeTier.TV_4K_XLARGE -> 28f * (effectiveFontScale / 1.24f).coerceIn(0.92f, 1.12f)
        tier == DisplaySizeTier.DESKTOP_LARGE -> 26f
        else -> 24f
    }.coerceIn(22f, 32f)

    val railLabelSp = when {
        isTightVerticalRail -> 11.5f
        tier == DisplaySizeTier.TV_4K_XLARGE -> 13.5f * (effectiveFontScale / 1.24f).coerceIn(0.92f, 1.12f)
        tier == DisplaySizeTier.DESKTOP_LARGE -> 12.5f
        else -> 12f
    }.coerceIn(11f, 15.5f)

    val maxContentWidthDp: Float? = when {
        isTvDevice -> null
        tier == DisplaySizeTier.TV_4K_XLARGE -> null
        tier == DisplaySizeTier.DESKTOP_LARGE -> 1360f
        else -> null
    }

    val detailSheetMaxWidthDp = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 680f
        DisplaySizeTier.TABLET_MEDIUM -> 820f
        DisplaySizeTier.DESKTOP_LARGE -> 980f
        DisplaySizeTier.TV_4K_XLARGE -> 1140f
    }

    val useTwoColumnDetail = widthDp >= 840f

    val epgMinWidthDp = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 196f
        DisplaySizeTier.TABLET_MEDIUM -> 250f
        DisplaySizeTier.DESKTOP_LARGE -> 290f
        DisplaySizeTier.TV_4K_XLARGE -> 340f
    } * (if (mode == UiScaleMode.EXTRA_LARGE) 1.12f else if (mode == UiScaleMode.LARGE) 1.06f else 1.0f)

    val epgMaxWidthDp = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 300f
        DisplaySizeTier.TABLET_MEDIUM -> 400f
        DisplaySizeTier.DESKTOP_LARGE -> 480f
        DisplaySizeTier.TV_4K_XLARGE -> 560f
    } * (if (mode == UiScaleMode.EXTRA_LARGE) 1.12f else if (mode == UiScaleMode.LARGE) 1.06f else 1.0f)

    val epgWidthPerMin = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 2.8f
        DisplaySizeTier.TABLET_MEDIUM -> 3.6f
        DisplaySizeTier.DESKTOP_LARGE -> 4.3f
        DisplaySizeTier.TV_4K_XLARGE -> 5.0f
    }

    val detailBodySp = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 14.5f * effectiveFontScale
        DisplaySizeTier.TABLET_MEDIUM -> 16f * (effectiveFontScale / 1.08f).coerceIn(0.95f, 1.22f)
        DisplaySizeTier.DESKTOP_LARGE -> 17.5f * (effectiveFontScale / 1.16f).coerceIn(0.95f, 1.22f)
        DisplaySizeTier.TV_4K_XLARGE -> 19.5f * (effectiveFontScale / 1.24f).coerceIn(0.95f, 1.22f)
    }.coerceIn(14f, 24f)

    val detailTitleSp = when (tier) {
        DisplaySizeTier.PHONE_COMPACT -> 22f * effectiveFontScale
        DisplaySizeTier.TABLET_MEDIUM -> 25f
        DisplaySizeTier.DESKTOP_LARGE -> 28f
        DisplaySizeTier.TV_4K_XLARGE -> 32f
    }.coerceIn(21f, 36f)

    return ResponsiveUiSpec(
        tier = tier,
        mode = mode,
        fontScaleMultiplier = effectiveFontScale,
        railWidthDp = railWidthDp,
        railIconSizeDp = railIconSizeDp,
        railLabelSp = railLabelSp,
        railTileMinHeightDp = targetRailHeight,
        railItemVerticalPaddingDp = if (isTightVerticalRail) 3f else 6f,
        maxContentWidthDp = maxContentWidthDp,
        detailSheetMaxWidthDp = detailSheetMaxWidthDp,
        useTwoColumnDetail = useTwoColumnDetail,
        epgMinBlockWidthDp = epgMinWidthDp,
        epgMaxBlockWidthDp = epgMaxWidthDp,
        epgWidthPerMinuteDp = epgWidthPerMin,
        epgDescriptionMaxLines = if (tier == DisplaySizeTier.PHONE_COMPACT) 2 else 3,
        epgShowNextUpHint = true,
        detailBodySp = detailBodySp,
        detailBodyLineHeightSp = (detailBodySp * 1.42f),
        detailTitleSp = detailTitleSp,
        detailDescriptionMaxLines = if (tier == DisplaySizeTier.PHONE_COMPACT) 8 else 12
    )
}

/**
 * Prozessweiter, persistenter Konfigurations-Store fuer den Skalierungs-Modus.
 */
object UiScaleSettings {
    private const val PREFS_NAME = "ui_scale_prefs"
    private const val KEY_SCALE_MODE = "ui_scale_mode"

    @Volatile
    private var initialized: Boolean = false

    private val _scaleMode = MutableStateFlow(UiScaleMode.AUTO)
    val scaleMode: StateFlow<UiScaleMode> = _scaleMode.asStateFlow()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _scaleMode.value = UiScaleMode.fromStorageKey(prefs.getString(KEY_SCALE_MODE, null))
        initialized = true
    }

    @Synchronized
    fun setScaleMode(context: Context, mode: UiScaleMode) {
        ensureInitialized(context)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SCALE_MODE, mode.storageKey)
            .apply()
        _scaleMode.value = mode
    }

    internal fun resetForTesting(mode: UiScaleMode = UiScaleMode.AUTO) {
        initialized = true
        _scaleMode.value = mode
    }
}
