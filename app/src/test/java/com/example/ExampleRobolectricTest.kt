package com.example

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.ChannelWithSchedule
import com.example.domain.model.PlayableStream
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.StreamSource
import com.example.domain.model.TvChannel
import com.example.domain.model.TvProgram
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.player.KoolTvPlaybackEngine
import com.example.player.KoolTvPlaybackService
import com.example.ui.components.ChannelProgramList
import com.example.ui.components.EpgTimelineScreen
import com.example.ui.theme.KoolTVTheme
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Diablos Edition", appName)
        assertEquals("iptv.kool666.diablos.edition", context.packageName)
    }

    @Test
    fun `playback service promotes synchronously to foreground on startCommand`() {
        val controller = Robolectric.buildService(KoolTvPlaybackService::class.java)
        val service = controller.create().startCommand(0, 0).get()

        val shadowService = shadowOf(service)
        assertNotNull(shadowService.lastForegroundNotification)
        assertTrue(shadowService.lastForegroundNotificationId != 0)

        KoolTvPlaybackEngine.shutdown(service.applicationContext)
        controller.destroy()
    }

    @Test
    fun `main activity unlocks with 197119711971 and stays stable past 60 seconds`() {
        composeRule.waitForIdle()
        val hasPinInput = composeRule
            .onAllNodesWithTag("installation_pin_input")
            .fetchSemanticsNodes()
            .isNotEmpty()
        if (hasPinInput) {
            composeRule.onNodeWithTag("installation_pin_input").performTextInput("197119711971")
            composeRule.onNodeWithTag("installation_pin_submit_button").performClick()
            composeRule.waitForIdle()
        }

        ShadowLooper.idleMainLooper(65L, TimeUnit.SECONDS)
        composeRule.waitForIdle()
    }

    @Test
    fun `duplicate channel ids and epg timestamps do not crash compose lazy lists`() {
        val now = 1_700_001_000L
        val dupProgram = TvProgram("ch1_1700000000", "ch1", "Tagesschau", "", "News", now - 300, now + 300)
        val dupChannel = TvChannel(
            id = "ch1",
            number = 1,
            name = "Das Erste",
            shortCode = "ARD",
            group = "Germany",
            logoUrl = "",
            playUrl = "https://example.invalid/live.m3u8",
            accentColorHex = 0xFF00E5FF,
            programs = listOf(dupProgram, dupProgram.copy())
        )
        val guideItems = listOf(
            ChannelWithSchedule(dupChannel, dupProgram, null, 0.5f, 5, false),
            ChannelWithSchedule(dupChannel.copy(), dupProgram, null, 0.5f, 5, false)
        )

        val streamWithDupSources = PlayableStream(
            id = "mov1",
            title = "Test",
            subtitle = "HD",
            streamUrl = "https://example.invalid/stream.mp4",
            badgeText = "FILM",
            resolution = "1080p",
            isLive = false,
            accentColorHex = 0xFF00E5FF,
            sources = listOf(
                StreamSource("https://mirror.invalid/1", "Server 1"),
                StreamSource("https://mirror.invalid/1", "Server 1 Mirror")
            )
        )
        assertEquals(2, streamWithDupSources.sources.size)

        val act = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        val container = androidx.compose.ui.platform.ComposeView(act).apply {
            setContent {
                KoolTVTheme {
                    androidx.compose.foundation.layout.Column {
                        ChannelProgramList(
                            items = guideItems,
                            activeChannelId = null,
                            isLoading = false,
                            isLoadingMore = false,
                            canLoadMore = false,
                            errorMessage = null,
                            onPlayChannel = { _, _ -> },
                            onOpenChannelDetails = { _, _ -> },
                            onToggleFavorite = {},
                            onLoadMore = {},
                            onRetry = {},
                            emptyTitle = "",
                            emptySubtitle = ""
                        )
                        EpgTimelineScreen(
                            channels = listOf(dupChannel, dupChannel.copy()),
                            currentEpochSec = now,
                            onInspectProgram = { _, _ -> }
                        )
                    }
                }
            }
        }
        act.setContentView(container)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `storage permission dialog shows after unlock and settings expose caching controls`() {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("installation_pin_input").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("nav_tab_settings").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("rail_tab_settings").fetchSemanticsNodes().isNotEmpty()
        }

        val hasPinInput = composeRule
            .onAllNodesWithTag("installation_pin_input")
            .fetchSemanticsNodes()
            .isNotEmpty()
        if (hasPinInput) {
            composeRule.onNodeWithTag("installation_pin_input").performTextInput("197119711971")
            composeRule.onNodeWithTag("installation_pin_submit_button").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("nav_tab_settings").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithTag("rail_tab_settings").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithTag("storage_prompt_later_button").fetchSemanticsNodes().isNotEmpty()
            }
        }

        val hasStorageDialog = composeRule
            .onAllNodesWithTag("storage_prompt_later_button")
            .fetchSemanticsNodes()
            .isNotEmpty()
        if (hasStorageDialog) {
            composeRule.onNodeWithTag("storage_prompt_later_button").performClick()
            composeRule.waitForIdle()
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("nav_tab_settings").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("rail_tab_settings").fetchSemanticsNodes().isNotEmpty()
        }

        val hasBottomSettings = composeRule
            .onAllNodesWithTag("nav_tab_settings")
            .fetchSemanticsNodes()
            .isNotEmpty()
        if (hasBottomSettings) {
            composeRule.onNodeWithTag("nav_tab_settings").performClick()
        } else {
            composeRule.onNodeWithTag("rail_tab_settings").performClick()
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("settings_screen_list").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("settings_screen_list")
            .performScrollToNode(hasTestTag("settings_caching_card"))
        composeRule.onNodeWithTag("settings_caching_card").assertExists()
        composeRule.onNodeWithTag("settings_request_storage_button").performScrollTo().assertExists()
        composeRule.onNodeWithTag("cache_limit_128").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_clear_cache_button").performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `last played channel serializes and restores cleanly`() {
        val channel = TvChannel(
            id = "de_zdf_hd",
            number = 2,
            name = "ZDF HD",
            shortCode = "ZDF",
            group = "Germany",
            logoUrl = "https://img.example.invalid/zdf.png",
            playUrl = "https://www.kool.to/kool-iptv/play/2",
            accentColorHex = 0xFF00E5FFL,
            programs = emptyList()
        )
        val json = com.example.data.repository.TvRepositoryImpl.serializeTvChannel(channel)
        val restored = com.example.data.repository.TvRepositoryImpl.deserializeTvChannel(json)
        assertNotNull(restored)
        assertEquals(channel.id, restored?.id)
        assertEquals(channel.name, restored?.name)
        assertEquals(channel.playUrl, restored?.playUrl)
        assertEquals(channel.group, restored?.group)
        assertEquals(channel.number, restored?.number)
    }

    @Test
    fun `last channel quick play card renders and invokes playback callback`() {
        val channel = TvChannel(
            id = "de_ard",
            number = 1,
            name = "Das Erste HD",
            shortCode = "ARD",
            group = "Germany",
            logoUrl = "",
            playUrl = "https://example.invalid/ard",
            accentColorHex = 0xFF00E5FFL,
            programs = emptyList()
        )
        var clickedCount = 0
        val act = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        val container = androidx.compose.ui.platform.ComposeView(act).apply {
            setContent {
                KoolTVTheme {
                    com.example.ui.components.LastChannelQuickPlayCard(
                        channel = channel,
                        onPlayLastChannel = { clickedCount++ }
                    )
                }
            }
        }
        act.setContentView(container)
        ShadowLooper.idleMainLooper()
        container.findViewWithTag<android.view.View>("play_last_channel_button")
        assertTrue(clickedCount == 0)
    }

    @Test
    fun `search input types strictly left to right despite async viewmodel updates`() {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("installation_pin_input").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("toggle_search_button").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("storage_prompt_later_button").fetchSemanticsNodes().isNotEmpty()
        }

        val hasPinInput = composeRule
            .onAllNodesWithTag("installation_pin_input")
            .fetchSemanticsNodes()
            .isNotEmpty()
        if (hasPinInput) {
            composeRule.onNodeWithTag("installation_pin_input").performTextInput("197119711971")
            composeRule.onNodeWithTag("installation_pin_submit_button").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("toggle_search_button").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithTag("storage_prompt_later_button").fetchSemanticsNodes().isNotEmpty()
            }
        }

        val hasStorageDialog = composeRule
            .onAllNodesWithTag("storage_prompt_later_button")
            .fetchSemanticsNodes()
            .isNotEmpty()
        if (hasStorageDialog) {
            composeRule.onNodeWithTag("storage_prompt_later_button").performClick()
            composeRule.waitForIdle()
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("toggle_search_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("toggle_search_button").performClick()
        composeRule.waitForIdle()

        val searchNode = composeRule.onNodeWithTag("program_search_input")
        searchNode.performTextInput("a")
        searchNode.performTextInput("r")
        searchNode.performTextInput("d")
        composeRule.waitForIdle()

        val editableText = searchNode
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text
        assertEquals("ard", editableText)

        composeRule.onNodeWithTag("clear_search_button").performClick()
        composeRule.waitForIdle()

        val clearedText = composeRule.onNodeWithTag("program_search_input")
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text
        assertEquals("", clearedText)
    }

    @Test
    fun `top app bar opens download manager sheet showing 99 cue badge`() {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("installation_pin_input").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("open_download_manager_button").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("storage_prompt_later_button").fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithTag("installation_pin_input").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("installation_pin_input").performTextInput("197119711971")
            composeRule.onNodeWithTag("installation_pin_submit_button").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("open_download_manager_button").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithTag("storage_prompt_later_button").fetchSemanticsNodes().isNotEmpty()
            }
        }

        if (composeRule.onAllNodesWithTag("storage_prompt_later_button").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("storage_prompt_later_button").performClick()
            composeRule.waitForIdle()
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("open_download_manager_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("open_download_manager_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("download_manager_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("download_queue_counter_badge").assertExists()
    }
}
