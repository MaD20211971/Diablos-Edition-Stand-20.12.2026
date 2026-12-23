package com.example

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.ChannelWithSchedule
import com.example.domain.model.KoolScanReport
import com.example.domain.model.NavigationTab
import com.example.domain.model.PlayerEngine
import com.example.domain.model.RecentlyWatchedItem
import com.example.domain.model.TvChannel
import com.example.domain.model.VodMovie
import com.example.domain.network.AlwaysOnlineNetworkReachabilityMonitor
import com.example.player.KoolTvPlaybackEngine
import com.example.presentation.KoolTvEffect
import com.example.presentation.KoolTvUiState
import com.example.ui.components.ChannelProgramList
import com.example.ui.components.MovieDetailBottomSheet
import com.example.ui.components.ProgramDetailBottomSheet
import com.example.ui.components.RecentlyWatchedSection
import com.example.ui.components.SettingsScreen
import com.example.ui.components.VodMoviesCatalogScreen
import com.example.ui.theme.KoolTVTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveGuiRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        KoolTvPlaybackEngine.networkReachabilityMonitor = AlwaysOnlineNetworkReachabilityMonitor
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        KoolTvPlaybackEngine.shutdown(context)
        KoolTvPlaybackEngine.networkReachabilityMonitor = null
    }

    private fun sampleChannels(): List<ChannelWithSchedule> = listOf(
        ChannelWithSchedule(
            channel = TvChannel(
                id = "de_1",
                number = 1,
                name = "Das Erste HD",
                shortCode = "ARD",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://cdn.example.com/1.m3u8",
                accentColorHex = 0xFF00E5FF,
                programs = emptyList()
            ),
            currentProgram = null,
            nextProgram = null,
            liveProgress = 0.25f,
            remainingLiveMinutes = 30,
            isFavorite = true
        ),
        ChannelWithSchedule(
            channel = TvChannel(
                id = "de_2",
                number = 2,
                name = "ZDF HD",
                shortCode = "ZDF",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://cdn.example.com/2.m3u8",
                accentColorHex = 0xFFFFB300,
                programs = emptyList()
            ),
            currentProgram = null,
            nextProgram = null,
            liveProgress = 0.5f,
            remainingLiveMinutes = 15,
            isFavorite = false
        ),
        ChannelWithSchedule(
            channel = TvChannel(
                id = "de_3",
                number = 3,
                name = "RTL HD",
                shortCode = "RTL",
                group = "Germany",
                logoUrl = "",
                playUrl = "https://cdn.example.com/3.m3u8",
                accentColorHex = 0xFFFF5252,
                programs = emptyList()
            ),
            currentProgram = null,
            nextProgram = null,
            liveProgress = 0.7f,
            remainingLiveMinutes = 10,
            isFavorite = false
        )
    )

    private fun sampleMovies(): List<VodMovie> = listOf(
        VodMovie(
            id = "mov_1",
            ids = emptyMap(),
            title = "Der Schattenläufer",
            originalTitle = "Shadow Runner",
            releaseDate = "2025-02-01",
            releaseYear = 2025,
            runtimeMinutes = 118,
            rating = "8.1",
            genres = listOf("Thriller", "Action"),
            description = "Ein spannender Thriller über einen Kurier in Berlin.",
            posterUrl = "",
            backdropUrl = "",
            director = "Max Muster",
            cast = "Anna Beispiel",
            accentColorHex = 0xFF00E5FF,
            isFavorite = true
        ),
        VodMovie(
            id = "mov_2",
            ids = emptyMap(),
            title = "Nordlicht",
            originalTitle = "Northern Light",
            releaseDate = "2024-11-10",
            releaseYear = 2024,
            runtimeMinutes = 98,
            rating = "7.6",
            genres = listOf("Drama"),
            description = "Ein ruhiges Drama im hohen Norden.",
            posterUrl = "",
            backdropUrl = "",
            director = "Erika Muster",
            cast = "Tom Test",
            accentColorHex = 0xFFFFB300,
            isFavorite = false
        )
    )

    @Test
    @Config(sdk = [36], qualifiers = "w390dp-h844dp-port-mdpi")
    fun `compact phone layout shows bottom bar and clean single-row movie actions without overlap`() {
        val movies = sampleMovies()
        val uiState = KoolTvUiState(
            selectedTab = NavigationTab.MOVIES,
            isInstallationPinUnlocked = true,
            isLoadingLive = false,
            isLoadingMovies = false,
            isLoadingSeries = false,
            movies = movies,
            backgroundPlaybackEnabled = false,
            storagePermissionPromptSeen = true
        )
        val effects = MutableSharedFlow<KoolTvEffect>()

        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    KoolTvRootScreen(
                        uiState = uiState,
                        effects = effects,
                        onIntent = {},
                        isTvDevice = false
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bottom_navigation_bar", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("navigation_rail", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("vod_movies_list", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("movie_card_mov_1", useUnmergedTree = true).assertIsDisplayed()

        val nexusBounds = composeRule.onNodeWithTag("play_movie_nexus_mov_1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val vlcBounds = composeRule.onNodeWithTag("play_movie_vlc_mov_1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val dlBounds = composeRule.onNodeWithTag("download_movie_mov_1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected Nexus button right (${nexusBounds.right}) <= VLC button left (${vlcBounds.left})",
            nexusBounds.right <= vlcBounds.left + 1f
        )
        assertTrue(
            "Expected VLC button right (${vlcBounds.right}) <= Download button left (${dlBounds.left})",
            vlcBounds.right <= dlBounds.left + 1f
        )
        assertTrue(
            "Expected Nexus and VLC buttons aligned on same action row",
            kotlin.math.abs(nexusBounds.top - vlcBounds.top) < 12f
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1280dp-h720dp-land-mdpi")
    fun `wide android tv layout shows multi-column live channel grid with scrollable header`() {
        val channels = sampleChannels()
        val recent = listOf(
            RecentlyWatchedItem.LiveChannelEntry(
                channel = channels.first().channel,
                watchedAtEpochMs = 1_700_000_000_000L
            )
        )

        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    ChannelProgramList(
                        items = channels,
                        activeChannelId = "de_1",
                        isLoading = false,
                        isLoadingMore = false,
                        canLoadMore = false,
                        errorMessage = null,
                        onPlayChannel = { _, _ -> },
                        onOpenChannelDetails = { _, _ -> },
                        onToggleFavorite = {},
                        onLoadMore = {},
                        onRetry = {},
                        emptyTitle = "Keine Sender",
                        emptySubtitle = "Keine Sender gefunden",
                        headerContent = {
                            RecentlyWatchedSection(
                                items = recent,
                                activeStreamId = null,
                                onSelectItem = {}
                            )
                        }
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("recently_watched_section", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("channel_program_list", useUnmergedTree = true).assertIsDisplayed()

        val card1Bounds = composeRule.onNodeWithTag("channel_card_de_1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val card2Bounds = composeRule.onNodeWithTag("channel_card_de_2", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val card3Bounds = composeRule.onNodeWithTag("channel_card_de_3", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected channel 1 and 2 side-by-side in widescreen TV grid (card1.right=${card1Bounds.right}, card2.left=${card2Bounds.left})",
            card1Bounds.right <= card2Bounds.left + 2f
        )
        assertTrue(
            "Expected channel 2 and 3 side-by-side in 3-col TV grid (card2.right=${card2Bounds.right}, card3.left=${card3Bounds.left})",
            card2Bounds.right <= card3Bounds.left + 2f
        )
        assertTrue(
            "Expected channels 1..3 on same grid row on 1280dp screen",
            kotlin.math.abs(card1Bounds.top - card2Bounds.top) < 8f &&
                kotlin.math.abs(card2Bounds.top - card3Bounds.top) < 8f
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1280dp-h720dp-land-mdpi")
    fun `wide android tv layout arranges vod movies in multi-column grid`() {
        val movies = sampleMovies()
        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    VodMoviesCatalogScreen(
                        movies = movies,
                        isLoading = false,
                        isLoadingMore = false,
                        canLoadMore = false,
                        errorMessage = null,
                        onOpenMovieDetails = {},
                        onPlayMovie = { _, _ -> },
                        onDownloadMovie = {},
                        onToggleFavoriteMovie = {},
                        onLoadMore = {},
                        onRetry = {}
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        val mov1Bounds = composeRule.onNodeWithTag("movie_card_mov_1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val mov2Bounds = composeRule.onNodeWithTag("movie_card_mov_2", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected movie cards side-by-side on 1280dp TV screen (mov1.right=${mov1Bounds.right}, mov2.left=${mov2Bounds.left})",
            mov1Bounds.right <= mov2Bounds.left + 2f
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1280dp-h720dp-land-mdpi")
    fun `settings screen shows paired cards and multi-column country grid on android tv`() {
        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        selectedLiveGroup = "Germany",
                        availableLiveGroups = listOf("Germany", "Austria", "Switzerland", "United Kingdom"),
                        customLiveGroups = emptySet(),
                        preferredEngine = PlayerEngine.NEXUS_PLAYER,
                        backgroundPlaybackEnabled = true,
                        cacheSizeLimitMb = 256,
                        scanReport = KoolScanReport(),
                        onSelectLiveGroup = {},
                        onAddCustomCountry = {},
                        onRemoveCustomCountry = {},
                        onSelectPlayerEngine = {},
                        onSetBackgroundPlayback = {},
                        onTriggerPortalSync = {}
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_screen_list", useUnmergedTree = true)
            .performScrollToNode(hasTestTag("settings_country_item_all"))
        composeRule.onNodeWithTag("settings_country_item_all", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_country_item_Germany", useUnmergedTree = true).assertIsDisplayed()

        val allBounds = composeRule.onNodeWithTag("settings_country_item_all", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val deBounds = composeRule.onNodeWithTag("settings_country_item_Germany", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected country pills side-by-side on wide TV screen (all.right=${allBounds.right}, de.left=${deBounds.left})",
            allBounds.right <= deBounds.left + 2f
        )
    }

    private fun assertSingleLineText(label: String) {
        val node = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult]
        action.action?.invoke(results)
        assertTrue("Expected text layout result for '$label'", results.isNotEmpty())
        val layout = results.first()
        val maxWidthPx = layout.layoutInput.constraints.maxWidth.toFloat()
        val diag = "lines=${layout.lineCount}, ellipsized=${layout.isLineEllipsized(0)}, " +
            "overflowH=${layout.didOverflowHeight}, size=${layout.size}, " +
            "maxIntrinsicW=${layout.multiParagraph.maxIntrinsicWidth}, lineRight=${layout.getLineRight(0)}, " +
            "fontSize=${layout.layoutInput.style.fontSize}, constraints=${layout.layoutInput.constraints}"
        assertEquals("Expected '$label' to fit on 1 line ($diag)", 1, layout.lineCount)
        assertTrue("Expected '$label' not to be ellipsized ($diag)", !layout.isLineEllipsized(0))
        assertTrue("Expected '$label' not to overflow vertically ($diag)", !layout.didOverflowHeight)
        assertTrue(
            "Expected '$label' lineRight <= maxWidth ($diag)",
            layout.getLineRight(0) <= maxWidthPx
        )
        assertTrue(
            "Expected '$label' intrinsic width <= maxWidth ($diag)",
            layout.multiParagraph.maxIntrinsicWidth <= maxWidthPx
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h780dp-port-mdpi")
    fun `program detail playback dialog displays NexusPlayer and VLC Player on one line on narrow smartphone`() {
        val channel = sampleChannels().first().channel
        composeRule.setContent {
            KoolTVTheme {
                ProgramDetailBottomSheet(
                    channel = channel,
                    selectedProgram = null,
                    currentEpochSec = 1_700_000_000L,
                    onSelectProgramInChannel = {},
                    onPlayChannel = { _, _ -> },
                    onDismiss = {}
                )
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet_tune_channel_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("sheet_vlc_channel_button", useUnmergedTree = true).assertIsDisplayed()
        assertSingleLineText("NexusPlayer")
        assertSingleLineText("VLC Player")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h780dp-port-mdpi")
    fun `movie detail playback dialog displays NexusPlayer and VLC Player on one line on narrow smartphone`() {
        val movie = sampleMovies().first()
        composeRule.setContent {
            KoolTVTheme {
                MovieDetailBottomSheet(
                    movie = movie,
                    sources = emptyList(),
                    isLoadingDetails = false,
                    onPlayMovie = { _, _, _ -> },
                    onToggleFavorite = {},
                    onDismiss = {}
                )
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("movie_sheet_play_nexus", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("movie_sheet_play_vlc", useUnmergedTree = true).assertIsDisplayed()
        assertSingleLineText("NexusPlayer")
        assertSingleLineText("VLC Player")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h780dp-port-mdpi")
    fun `settings player selector displays NexusPlayer and VLC Player on one line on narrow smartphone`() {
        composeRule.setContent {
            KoolTVTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        selectedLiveGroup = "Germany",
                        availableLiveGroups = listOf("Germany"),
                        customLiveGroups = emptySet(),
                        preferredEngine = PlayerEngine.NEXUS_PLAYER,
                        backgroundPlaybackEnabled = true,
                        cacheSizeLimitMb = 256,
                        scanReport = KoolScanReport(),
                        onSelectLiveGroup = {},
                        onAddCustomCountry = {},
                        onRemoveCustomCountry = {},
                        onSelectPlayerEngine = {},
                        onSetBackgroundPlayback = {},
                        onTriggerPortalSync = {}
                    )
                }
            }
        }

        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_player_nexus_player", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_player_vlc_player", useUnmergedTree = true).assertIsDisplayed()
        assertSingleLineText("NexusPlayer")
        assertSingleLineText("VLC Player")
    }
}
