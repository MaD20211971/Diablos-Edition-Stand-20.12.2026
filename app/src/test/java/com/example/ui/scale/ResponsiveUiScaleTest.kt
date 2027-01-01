package com.example.ui.scale

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveUiScaleTest {

    @Test
    fun fromStorageKey_handlesValidAndUnknownValues() {
        assertEquals(UiScaleMode.AUTO, UiScaleMode.fromStorageKey("auto"))
        assertEquals(UiScaleMode.LARGE, UiScaleMode.fromStorageKey("LARGE"))
        assertEquals(UiScaleMode.EXTRA_LARGE, UiScaleMode.fromStorageKey("extra_large"))
        assertEquals(UiScaleMode.AUTO, UiScaleMode.fromStorageKey("unknown"))
        assertEquals(UiScaleMode.AUTO, UiScaleMode.fromStorageKey(null))
    }

    @Test
    fun phoneAutoMode_keepsExactBaselineScaleAndNoTwoColumnDetail() {
        val spec = computeResponsiveUiSpec(
            widthDp = 412f,
            heightDp = 915f,
            isTvDevice = false,
            mode = UiScaleMode.AUTO
        )
        assertEquals(DisplaySizeTier.PHONE_COMPACT, spec.tier)
        assertEquals(1.0f, spec.fontScaleMultiplier, 0.001f)
        assertFalse(spec.useTwoColumnDetail)
        assertTrue(spec.isPhoneLayout)
    }

    @Test
    fun fourKTvAutoMode_scalesUpRailEpgAndDetailWithUnlimitedContentWidth() {
        val spec = computeResponsiveUiSpec(
            widthDp = 1280f,
            heightDp = 720f,
            isTvDevice = true,
            mode = UiScaleMode.AUTO
        )
        assertEquals(DisplaySizeTier.TV_4K_XLARGE, spec.tier)
        assertTrue(spec.fontScaleMultiplier >= 1.2f)
        assertTrue(spec.railWidthDp >= 110f)
        assertTrue(spec.railIconSizeDp >= 26f)
        assertTrue(spec.railLabelSp >= 12.5f)
        assertNull(spec.maxContentWidthDp)
        assertTrue(spec.useTwoColumnDetail)
        assertTrue(spec.epgMinBlockWidthDp >= 320f)
        assertTrue(spec.detailBodySp >= 18f)
    }

    @Test
    fun railHeight_fitsAllSevenTabsWithoutScrollingOn1080pTv() {
        val spec = computeResponsiveUiSpec(
            widthDp = 960f,
            heightDp = 540f,
            isTvDevice = true,
            mode = UiScaleMode.EXTRA_LARGE
        )
        // 7 items must fit inside 540dp minus top/bottom margins
        assertTrue(spec.railTileMinHeightDp * 7f <= 540f)
        assertTrue(spec.railTileMinHeightDp >= 48f)
    }

    @Test
    fun manualNormalAndExtraLargeModes_overrideAutoAppropriately() {
        val normal = computeResponsiveUiSpec(1280f, 720f, isTvDevice = true, mode = UiScaleMode.NORMAL)
        val extra = computeResponsiveUiSpec(1280f, 720f, isTvDevice = true, mode = UiScaleMode.EXTRA_LARGE)
        assertEquals(1.0f, normal.fontScaleMultiplier, 0.001f)
        assertTrue(extra.fontScaleMultiplier > normal.fontScaleMultiplier)
        assertTrue(extra.epgMaxBlockWidthDp > normal.epgMaxBlockWidthDp)
    }
}
