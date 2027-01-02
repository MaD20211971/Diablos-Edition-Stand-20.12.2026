# PROTOKOLL – Änderungsprotokoll & Gedächtnis-Anker

## Sektion 1 – GESCHÜTZTE MODULE (NICHT ÄNDERN)
Die folgenden Module, Logik-Schichten und Verträge sind produktiv stabil und dürfen bei reinen GUI-/Design-Aufgaben **nicht** funktional verändert oder entfernt werden:
- **Domain-Schicht (`app/src/main/java/com/example/domain/`)**: Sämtliche Datenmodelle (`TvModels.kt`, `DownloadModels.kt`, `MhubModels.kt`), Repository-Interfaces, Netzwerk-Monitor-Interface und UseCases (`TvUseCases.kt`, `DownloadUseCases.kt`).
- **Data-Schicht (`app/src/main/java/com/example/data/`)**: `TvRepositoryImpl`, `DownloadManagerRepositoryImpl`, `KoolToApiClient`, `MegakinoClient`, `VodStreamExtractorClient`, `VodHosterSupport`, `WebViewHosterSniffer`, `LocalStreamProxyServer`, `StreamValidator`, `MhubBrowserChallengeCoordinator`, `MhubJsBridgeSupport`, `MhubNetworkGuard`, `NexusMediaCacheManager`, `AndroidNetworkReachabilityMonitor`, sowie das Radio-Modul `data/radio/` (`RadioStationEntity`, `RadioStationDao`, `RadioBrowserDatabase`, `RadioBrowserApiClient`, `RadioBrowserRepository`, `RadioStreamRecorder`).
- **Presentation & Playback & Cast**: `KoolTvViewModel.kt`, `KoolTvPlaybackService.kt`, `LiveBufferConfig.kt`, `VideoDecoderSupport.kt`, `CpuVideoCanvasView.kt`, `ResilientAudioRenderersFactory.kt`, `VideoDecoderUiComponents.kt` (Hardware-getestet & freigegeben unter Android TV 13 x86), `CastModels.kt`, `CastSavedDeviceStore.kt`, `CastForegroundService.kt`, `CastDiscoveryClients.kt`, `CastLanMediaServer.kt`, `DlnaCompatibilityEngine.kt`, `CastProtocolControllers.kt`, `UniversalCastManager.kt`, `util/DateFormats.kt`.
- **WebView-/ExoPlayer-/Radio-Kernlogik innerhalb von UI-Dateien**: ExoPlayer-Initialisierung, Proxy-Handover, Live-Recovery, ICY-Metadata-Listener, Radio-Visualizer, VLC-Intent-Start (`ExternalPlayerLauncher`) in `NexusPlayerSurface.kt`, `RadioExplorer.kt` sowie WebView-/JS-Bridge-/Cookie-Handling in `MhubChallengeDialog.kt`.
- **Android-TV-Light-Modul (`app/src/main/java/com/example/tvlight/`)**: Vollständig isoliertes Modul (`TvLightActivity`, `domain/model/TvModels`, `domain/usecase/TvUseCases`, `data/epg/TvEpgProvider`, `data/recorder/TvStreamRecorder`, `data/repository/Tv3CatalogProvider`, `data/repository/TvLightRepository`, `service/TvMediaPlaybackService`, `ui/viewmodel/TvLightViewModel`, `ui/components/TvComponents`, `ui/components/TvExoPlayerView`, `ui/screens/TvEpgScreen`, `ui/screens/TvLightScreens`, `ui/theme/Color|Theme|Type`).
- **IPTV-Suite-Modul (`app/src/main/java/com/example/iptv/`)**: Vollständig isoliertes IPTV-Modul (`IptvActivity`, `app/di/AppContainer`, `data/local/*` (`iptv.db` v19 + FTS + Paging 3), `data/iptv/core/*`, `data/parser/*` (M3U/Xtream/MAC/EPG/Backup/Import/`PlaylistMetadataParser.kt`), `data/storage/*` (Local M3U & Recorder), `data/country/*` (DACH Master DB), `data/category/*`, `data/series/*`, `data/player/*`, `service/StreamPlaybackService`, `cast/*`, `ui/viewmodel/*`, `ui/navigation/AppNavigation`, `ui/components/*`, `ui/theme/Color|Theme|Type`) + `app/src/main/assets/dach_*.json`.
- **UI-Test-Verträge (`testTag`s & Layout-Invarianten)**: Alle bestehenden Compose-`testTag`s (`nav_tab_*`, `rail_tab_*`, `bottom_navigation_bar`, `navigation_rail`, `settings_screen_list`, `settings_caching_card`, `settings_player_*`, `settings_country_item_*`, `play_movie_nexus_*`, `play_movie_vlc_*`, `download_movie_*`, `sheet_tune_channel_button`, `movie_sheet_play_*`, `nexus_player_dock`, `download_manager_sheet`, `universal_cast_sheet`, `installation_pin_*`, `network_error_*`, `radio_*`, `nav_tab_tv_light`, `rail_tab_tv_light`, `nav_tab_iptv`, `rail_tab_iptv`, `nav_tab_extras`, `extras_folder_sheet`, `iptv_return_kooltv_button`, `tv_rail_return_kooltv`, `playlist_selector_photo_assistant_button`, `deselect_expired_button`, `toggle_hide_expired_button`, `playlist_sort_chip_*`, `edit_playlist_expiry_input`, `edit_playlist_status_input`, `edit_playlist_max_cons_input`, `topbar_connections_badge`, `iptv_sync_movies_button`, `iptv_sync_movies_empty_button`, `iptv_sync_series_button`, `iptv_sync_series_empty_button`, `settings_video_decoder_card`, `settings_decoder_mode_*`, `settings_reenable_hardware_button`, `settings_safe_cpu_canvas_button`, `settings_render_surface_*`, `settings_decoder_diagnostics`, `player_decoder_toggle_chip`, `iptv_decoder_toggle_chip`, `tvlight_decoder_toggle_chip`, `player_decoder_fallback_banner`, `iptv_decoder_fallback_banner`, `tvlight_decoder_fallback_banner`, `player_decoder_banner_action`, `player_decoder_banner_cpu_canvas_action`, `settings_live_buffer_card`, `settings_live_buffer_mode_*`, `player_live_buffer_cycle_chip`, `topbar_version_badge`, `settings_ui_scale_card`, `settings_ui_scale_*`, `epg_channel_remaining_*`, `epg_remaining_*`, `iptv_epg_remaining_*`) sowie einzeilige Darstellung von `NexusPlayer` und `VLC Player` auf 360dp-Smartphones.
- **Grundsatz-Regel Hauptbildschirm (Dauerhafte Nutzervorgabe):** Alle Hauptfunktionen und Navigationseinträge auf dem Hauptbildschirm müssen auf allen Formfaktoren (insbesondere Android TV und Smartphone) **sofort ohne Scrollen sichtbar** sein.
- **Grundsatz-Regel Scroll- & Browse-Position (Dauerhafte Nutzervorgabe):** Beim Starten und Beenden von Inhalten (Vollbild-Wechsel) sowie beim Wechseln zwischen Tabs/Bereichen bleiben die exakte Scroll-Position sowie geöffnete Unteransichten (z. B. Kategorien, Serien-/Staffelansicht, Ansichtsmodus) **grundsätzlich in allen Funktionen und Modulen** erhalten – niemals zurück zum Anfang springen.

## Sektion 2 – OFFENE PUNKTE / NÄCHSTE SCHRITTE
- Funktionstest der neuen **IPTV-Suite** (M3U/M3U8, Xtream Codes Konto, Stalker MAC-Portal, Lokale M3U-Ordner, Import-Assistent, Backup & Restore, DACH-Länder-Filter, EPG-Guide & 24h-Programmplan, Filme, Serien, Weiterschauen, Kinderschutz-PIN, IPTV-Player & Aufnahme-Timer, Rückkehr-Button zu KoolTV MeGa5) auf Smartphone & Android TV.
- Optionaler Nachtest der Robolectric-Suite (`gradle :app:testDebugUnitTest`), sobald Maven Central das temporäre Rate-Limit (`HTTP 429`) beim Abruf von `org.robolectric:android-all-instrumented:16-robolectric-13921718-i7` wieder freigibt.
- Committen und Pushen der IPTV-Suite-Integration sowie der Bugfix-/Performance-Härtung auf GitHub.

## Sektion 3 – CHRONOLOGISCHES LOG
### 2027-01-01 – Bugfix: Timeshift läuft beim Minimieren der App weiter (WakeLock, WifiLock, Foreground-Service & Pause/Resume-Routing)
- **Behobene Grundursachen:**
  1. **Fehlender Foreground-Service & Wake-/WifiLock (`KoolTvPlaybackService.kt`, `TimeshiftStreamProxy.kt`, `TvLightActivity.kt`):** Bei deaktivierter Hintergrundwiedergabe wurde der Playback-Service nicht gestartet; zudem hielt `KoolTvPlaybackService` (anders als `TvMediaPlaybackService`) keinen eigenen `PARTIAL_WAKE_LOCK`/`WifiLock`. ExoPlayer gibt seinen internen `WAKE_MODE_NETWORK`-Lock beim Pausieren/Minimieren frei → Android drosselte CPU & WLAN und stoppte die Timeshift-Aufnahme.
  2. **Direktes `player.pause()`/`play()` statt Timeshift-Routing (`KoolTvPlaybackService.kt`, `NexusPlayerSurface.kt`, `TvExoPlayerView.kt`):** Beim Minimieren wurde `exoPlayer.pause()`/`play()` direkt aufgerufen statt `TimeshiftManager.onPlayerPaused`/`onPlayerResumed`, wodurch Pause-Zeitstempel und Byte-Offsets beim Rückkehren verloren gingen.
  3. **`onTaskRemoved` & Watchdog-Konflikt (`KoolTvPlaybackService.kt`, `TvMediaPlaybackService.kt`):** Beide Services bleiben nun aktiv, solange Timeshift aufnimmt (`isActiveForOwner`), und der TV-Light-Watchdog/Listener entpausiert eine pausierte Timeshift-Sitzung nicht mehr ungefragt (`!isPausedByUser`).
  4. **Doppeltes Neu-Vorbereiten bei Rückkehr (`NexusPlayerSurface.kt`):** `isAlreadyReadySameStream` erkennt aktive Timeshift-Loopback-Sitzungen jetzt über `isActiveSessionForChannel(...)`, sodass beim Wiederöffnen kein unnötiges `validateAndPrepare` ausgelöst wird.
- **Geänderte Dateien:** `TimeshiftController.kt`, `TimeshiftStreamProxy.kt`, `KoolTvPlaybackService.kt`, `NexusPlayerSurface.kt`, `TvLightActivity.kt`, `TvExoPlayerView.kt`, `TvMediaPlaybackService.kt`.
- **Verifikation:** `./gradlew :app:testDebugUnitTest --tests "com.example.player.timeshift.TimeshiftRingBufferTest" --tests "com.example.player.LiveBufferConfigTest" --console=plain` (`BUILD SUCCESSFUL`). Hinweis: Kein Android Emulator / ADB in dieser Build-Umgebung vorhanden.

### 2027-01-01 – Bugfix: Schwarzer Bildschirm (kein Bild / kein Ton) bei aktivem Live-TV-Timeshift behoben
- **Behobene Grundursachen:**
  1. **Rückwärts-Reihenfolge bei HLS-Segmenten (`TimeshiftStreamProxy.kt`):** Nach Start mit den letzten 3 Segmenten wurden ab Poll #2 ältere Segmente aus dem Manifest hinter neuere angehängt → massiver Rücksprung in PTS/DTS fror den Decoder auf Schwarzbild ohne Ton ein. Behoben durch streng vorwärts laufendes `selectNextHlsSegmentIndices(...)` (mit `#EXT-X-DISCONTINUITY` bei vollem Playlist-Rollover) und korrekt gesetzter `initialMediaSequence`.
  2. **Fehlendes `#EXTM3U`-Body-Sniffing (`TimeshiftStreamProxy.kt`):** Tokenisierte IPTV-URLs ohne `.m3u8`-Endung (`text/plain` / `application/octet-stream`) wurden fälschlich als `video/mp2t` an den TS-Extractor übergeben. Neu: `isHlsManifestBytes(...)`-Sniffing (bis 8 KB, inkl. BOM-/Whitespace-Bereinigung).
  3. **Fehlender `User-Agent` & HTTP/2-Stalls (`TimeshiftStreamProxy.kt`, `KoolTvPlaybackService.kt`, `TvExoPlayerView.kt`):** Der Proxy sendete OkHttp-Standard-UA statt `MediaHubMX/2` (Haupt-App) bzw. Chrome-UA (TV Light) und nutzte HTTP/2. Jetzt wird der passende `defaultUserAgent` übergeben und strikt `Protocol.HTTP_1_1` genutzt.
  4. **Doppelte HTTP-Verbindung bei `max_conn = 1` (`TimeshiftStreamProxy.kt`):** Kontinuierliche `.ts`-Streams werden nach erfolgreichem Probe ohne Schließen/Neuaufbau direkt an `startChunkStreamWorker(...)` übergeben; initiale Bereitschwelle auf 32 KB gesenkt.
  5. **Asynchroner `stopAndClear`-Race (`TimeshiftController.kt`, `TimeshiftRingBufferStore.kt`, `TimeshiftStreamProxy.kt`):** Verzögerte Cleanup-Tasks konnten den Puffer einer bereits neu gestarteten Live-Sitzung löschen. Jetzt bekommt jede Sitzung ein eigenes Unterverzeichnis (`s_<gen>_<token>`) und `detachActiveSessionForCleanup()` räumt ausschließlich die abgelöste Sitzung auf.
  6. **Loopback-URLs, `SimpleCache`-Bypass & Header-Isolation (`TimeshiftStreamProxy.kt`, `LiveBufferConfig.kt`, `KoolTvPlaybackService.kt`):** Lokale Playlist-URIs nutzen nun absolute `http://127.0.0.1:<port>/ts/...`-URLs mit Dateiendung (`.ts`/`.m4s`/`.mp4`/`.key`), `Accept-Ranges: none` auf `/stream.ts`, `isPlaylistOrManifestUri(...)` schließt Loopback-URLs vom `SimpleCache` aus, `KoolTvPlaybackService` leitet keine Upstream-Header an `127.0.0.1` weiter und begrenzt `targetOffset` beim Start auf max. `8 s`.
  7. **`configRevision`-Rebuild-Race & Direkt-Fallback (`NexusPlayerSurface.kt`, `TvExoPlayerView.kt`, `TimeshiftController.kt`):** Erstkomposition nach Timeshift-Umschalten löst keinen doppelten Player-Rebuild mehr aus; `TvExoPlayerView` zeigt während `prepareLiveStream` den Ladeindikator und setzt `mimeType`. Bei einem ExoPlayer-Fehler auf einer `127.0.0.1`-Proxy-URL greift sofort `consumeDirectFallbackOnProxyError(...)` als einmaliger Direktstream-Fallback.
- **Geänderte Dateien:** `TimeshiftStreamProxy.kt`, `TimeshiftRingBufferStore.kt`, `TimeshiftController.kt`, `LiveBufferConfig.kt`, `KoolTvPlaybackService.kt`, `NexusPlayerSurface.kt`, `TvExoPlayerView.kt`, `TimeshiftRingBufferTest.kt`.
- **Verifikation:** `./gradlew :app:testDebugUnitTest --tests "com.example.player.timeshift.TimeshiftRingBufferTest" --tests "com.example.player.LiveBufferConfigTest" --console=plain` (`BUILD SUCCESSFUL`, inkl. neuer Regressionstests für `isLocalLoopbackUrl`, `isHlsManifestBytes` und `selectNextHlsSegmentIndices`). Hinweis: Kein Android Emulator / ADB in dieser Build-Umgebung vorhanden.

### 2027-01-01 – Echtes Live-TV-Timeshift (FIFO-Ringbuffer 5 GB / TV Light 1 GB) & erweiterter Puffer für schwaches Internet
- **Neue Dateien (`app/src/main/java/com/example/player/timeshift/` & Tests):**
  - `TimeshiftProfile.kt`: `TimeshiftOwner` (`MAIN_APP`, `TV_LIGHT`), `TimeshiftProfile` (`STANDARD`: 5 GB / 512 MB Reserve / 2 MB Chunks / 150s–360s RAM-Puffer / 192 MB Target; `ANDROID_TV_LIGHT`: 1 GB / 384 MB Reserve / 1 MB Chunks / 90s–210s RAM-Puffer / 96 MB Target), `TimeshiftPlaybackMode`, `TimeshiftStatus` (`LIVE`, `PAUSIERT -mm:ss`, `TIMESHIFT -mm:ss`, Buffer & Profil), `TimeshiftPrepareResult` (`Proxied` / `Fallback`) & persistenter Store `TimeshiftSettings` (`SharedPreferences("timeshift_prefs")`).
  - `TimeshiftRingBufferStore.kt`: Thread-sicherer, dateibasierter FIFO-Ringbuffer unter `cacheDir/timeshift/` für HLS-Segmente und kontinuierliche MPEG-TS/HTTP-Chunks, Reserve-Guard gegen vollen Speicher, Path-Traversal-Schutz (`sanitizeSegmentId` + Canonical-Check) sowie fehlertolerantes Löschen (`clearDirectory`, `deleteDirectoryContentsSafely`).
  - `TimeshiftStreamProxy.kt`: Loopback-Proxy (`127.0.0.1:0` mit Session-Token), Hintergrund-HLS-Poller (nimmt bei Pause weiter auf, wachsende DVR-Playlist, AES-128/`#EXT-X-MAP`-Proxy, `#EXT-X-MEDIA-SEQUENCE`-Fortschreibung bei FIFO-Löschung), kontinuierlicher Chunk-Writer mit exponentiellem Backoff-Reconnect & `?from=`/`Range`-Seek sowie sauberer Fallback bei DRM (`SAMPLE-AES`/Widevine/FairPlay), DASH, Radio, lokalen Dateien, HTTP 401/403, HTML oder Timeouts.
  - `TimeshiftController.kt` (`TimeshiftManager`): Zentrale, eigentümergetrennte Sitzungsverwaltung (`MAIN_APP` / `TV_LIGHT`), `buildLoadControl(...)` (RAM-klassen-abgesichert), `buildLoadErrorHandlingPolicy(...)`, `prepareLiveStream(...)`, `onPlayerPaused`/`onPlayerResumed`, `seekBy`, `jumpToLive`, `samplePlaybackState`, `clearOnAppStart`, `stopAndClear` & `clearOnAppExit`.
  - `TimeshiftUiComponents.kt`: Diablos-Red-Theme-Komponenten `TimeshiftStatusBadge`, `TimeshiftJumpToLiveChip`, `TimeshiftProfileQuickChip` und `TimeshiftSettingsCard` (Ein/Aus, Profil-Umschalter, Fortschrittsbalken, Speicheranzeige, „Ordner leeren“).
  - `app/src/test/java/com/example/player/timeshift/TimeshiftRingBufferTest.kt`: 8 neue JVM-Tests (Profil-Limits, HLS-/Chunk-FIFO, Offset-Clamping, Reserve-Guard, sicheres Löschen, Path-Traversal-Sanitizing, HUD-Formatierung, Proxy-Scheme-/DRM-Guards).
- **Verdrahtung in bestehenden Dateien (alle bisherigen `testTag`s & Logiken unverändert):**
  - `KoolTvApplication.kt`: `TimeshiftManager.clearOnAppStart(this)` in `onCreate()`.
  - `MainActivity.kt`: `TimeshiftManager.clearOnAppExit(applicationContext)` in `onDestroy()` (wenn `isFinishing`).
  - `player/KoolTvPlaybackService.kt`: `activeTimeshiftProfile`/`activeTimeshiftEnabled`, `TimeshiftManager.buildLoadControl`/`buildLoadErrorHandlingPolicy`, `prepareLiveStream` in `validateAndPrepare` (mit Fallback auf Original-URL), `stopAndClear` in `stopPlayback` & `clearOnAppExit` in `shutdown`.
  - `ui/components/NexusPlayerSurface.kt`: 1s-Telemetrie-Sampling, Rebuild bei `timeshiftConfigRevision`, Timeshift-aware Play/Pause (inkl. Medientasten), `TimeshiftStatusBadge`, `TimeshiftJumpToLiveChip`, `TimeshiftProfileQuickChip` & `-10s/+10s`-Live-Seek-Buttons.
  - `ui/components/SettingsView.kt`: `TimeshiftSettingsCard(owner = MAIN_APP)` direkt unter `section_live_buffer`.
  - `tvlight/service/TvMediaPlaybackService.kt`: `activeTimeshiftProfile`/`activeTimeshiftEnabled`, `TimeshiftManager.buildLoadControl`/`buildLoadErrorHandlingPolicy`, Timeouts aus Profil & `stopAndClear(..., TV_LIGHT)` bei Exit/Shutdown.
  - `tvlight/ui/components/TvExoPlayerView.kt`: `prepareLiveStream` mit automatischem `directUrl`-Fallback, 1s-Sampling, Pause/Resume-Routing, `-10s/+10s`- & `LIVE-PUNKT`-Routing, `TimeshiftStatusBadge`, `TimeshiftJumpToLiveChip` & `TimeshiftProfileQuickChip(TV_LIGHT)`.
  - `tvlight/ui/screens/TvLightScreens.kt`: `TimeshiftSettingsCard(owner = TV_LIGHT)` direkt unter `UiScaleSettingsCard`.
- **Neue `testTag`s:** `timeshift_status_badge`, `player_timeshift_status_badge`, `tvlight_timeshift_status_badge`, `player_timeshift_jump_live_chip`, `tvlight_timeshift_jump_live_chip`, `player_timeshift_profile_chip`, `tvlight_timeshift_profile_chip`, `player_timeshift_back_button`, `player_timeshift_forward_button`, `settings_timeshift_card`, `settings_timeshift_toggle`, `settings_timeshift_profile_*`, `settings_timeshift_clear_button`.
- **Verifikation:** `./gradlew :app:compileDebugKotlin` (`BUILD SUCCESSFUL`) & `./gradlew :app:testDebugUnitTest --tests "com.example.player.timeshift.TimeshiftRingBufferTest" --tests "com.example.player.LiveBufferConfigTest"` (`BUILD SUCCESSFUL`, 13/13 Tests grün). Hinweis: Kein Android Emulator / ADB in dieser Build-Umgebung vorhanden.

### 2027-01-01 – LiveTV-Senderlogos: Alle angefragten Marken, Compose-Badges & DACH-Vollabdeckung (103/105)
- **Neue & geänderte Dateien:**
  - `app/src/main/java/com/example/ui/components/ChannelBrandBadges.kt` (neu): `enum class ChannelBrand` (~65 Marken), `ChannelBrand.usesLightBackdrop()` sowie `BrandLogoBadge(...)` mit kontrastreichen, sofort sichtbaren Vektor-/Compose-Emblemen (`48×32 dp`) als Lade- und Offline-/404-Fallback für sämtliche angefragten Sender (inkl. Sky, Kabel 1 / Kabel 1 Doku, N24, Magenta/Telekom/DB Liga, NatGeo/GEO, Warner, Amazon/Germany Box, DF1/Classica, C+I, Sony AXN/Sony Channel, S.Sport/Fussball, Eagle TV, Cinedome, Sportdeutschland.TV u. v. m.).
  - `app/src/main/java/com/example/ui/components/ChannelLogoResolver.kt`:
    - Spezifitätsgeordnetes `resolveBrand(rawName)` für alle expliziten Nutzer-Zuordnungen (u. a. `KABEL_1_DOKU` vor `KABEL_EINS`, `KINOWELT` vor `WELT`, `NAT_GEO_WILD` vor `NAT_GEO`, `PRO7_FUN` vor `PRO7`, `ORF_2` vor `ORF`, `Classica`→`DF1`, `Germany Box`→`AMAZON`, `DB Liga`/`Telekom`→`MAGENTA`, `GEO`/`GEO TV`→`NAT_GEO`, `C+`→`CRIME_INVESTIGATION`, `Sony Channel`→`SONY_AXN`, `S.Sport`→`S_SPORT_FOOTBALL`, `Axixe`→`ANIXE`).
    - Explizite Marken-Overrides (`isExplicitOverrideBrand`) haben Vorrang vor ggf. fehlerhaften Server-`logoUrl`-Werten.
    - Erweiterte Normalisierung (`CH \d+`, Länderpräfixe, Klammern, Spiegel-Suffixe `.a`/`.b`/`.c`, Qualitätstags).
    - 26 fehlende AT/CH-Sender sowie `voxup` in `BUILTIN_OTHER_LOGOS` ergänzt (**103/105** gebündelte DACH-Sender in `dach_channels.json` abgedeckt; offen ohne feste PNG-URL nur noch `AT: Steiermark TV` und `AT: Tirol TV`, weiterhin per dynamischem `iptv-org`-Index abgefragt).
    - `LiveTvChannelLogo` zeigt `BrandLogoBadge` sofort als Fallback und nutzt einen hellen Kontrast-Hintergrund bei `usesLightBackdrop()`.
  - `app/src/test/java/com/example/ExampleUnitTest.kt`: Test `channel logo resolver maps all requested brands without collisions` für alle gewünschten Sender und Kollisionsregeln ergänzt.
- **Verifikation:** `./gradlew :app:compileDebugKotlin` (`BUILD SUCCESSFUL`) & `./gradlew :app:testDebugUnitTest --tests "com.example.ExampleUnitTest"` (`BUILD SUCCESSFUL`). Hinweis: Kein Android Emulator / ADB in der Build-Umgebung vorhanden; Live-UI-Prüfung auf dem Streaming-Emulator muss durch den Nutzer erfolgen.

### 2027-01-01 – LiveTV: Sender nach Stream-Qualität sortiert (`HD` → `FHD` → `HD+` → `4K` → Rest)
- **Geänderte Dateien:**
  - `app/src/main/java/com/example/domain/usecase/TvUseCases.kt`: Optionalen Parameter `sortByStreamQuality: Boolean = false` sowie stabile Sortierlogik `BuildProgramGuideUseCase.streamQualityRank(channelName)` (`0 = HD`, `1 = FHD / FULL HD`, `2 = HD+ / HD Plus`, `3 = 4K`, `4 = Rest inkl. HEVC/SD`) ergänzt.
  - `app/src/main/java/com/example/presentation/KoolTvViewModel.kt`: `sortByStreamQuality = true` ausschließlich beim Aufbau der LiveTV-Liste (`guideItems`) aktiviert; Favoritenliste und alle übrigen Funktionen blieben unverändert.
  - `app/src/test/java/com/example/ExampleUnitTest.kt`: Unit-Test für alle Qualitätsstufen, Kombinationen (`HD HEVC`, `HD_DE`, `HD Plus`, `FULL HD`, `UHD 4K`) und stabile Sortierreihenfolge ergänzt.
- **Verifikation:** `./gradlew :app:testDebugUnitTest --tests "com.example.ExampleUnitTest"` (`BUILD SUCCESSFUL`).

### 2027-01-01 – LiveTV-Kanalübersicht: Offizielle Senderlogos & einheitliches Sky-Symbol
- **Neue & geänderte Dateien:**
  - `app/src/main/java/com/example/ui/components/ChannelLogoResolver.kt` (neu):
    - **Sky-Regel:** Alle Sender mit `\bsky\b` (u. a. Sky Sport, Sky Bundesliga, Sky Cinema, Sky Atlantic, Sky One, Sky Krimi, Sky Documentaries, Sky Nature, Sky News, Sky Austria) erhalten einheitlich das offizielle Sky-Logo (`upload.wikimedia.org` PNG-Kandidaten mit Wikimedia-kompatiblem `User-Agent` und hellem Kontrasthintergrund) sowie ein scharfes Compose-`SkyBrandLogoBadge` als sofortigen/Offline-Fallback.
    - **Kuratierter PNG-Katalog:** Sofort verfügbare offizielle Senderlogos (`tv-logo/tv-logos`, `cytec/tvlogos`, Wikimedia Commons) für deutsche, österreichische, schweizerische und wichtige internationale Sender (inkl. Präfix-/Normalisierungs-Matching für `HD`/`FHD`/`UHD`/`4K`, Länderpräfixe und regionale Varianten).
    - **Dynamischer Online-Index (`iptv-org.github.io/api/channels.json` + `logos.json`):** Einmalig per Streaming-`JsonReader` über `SharedHttpClients.newSyncBuilder()` geladen, 7 Tage in `cacheDir/channel_logo_index_v1.json` gecacht, auf Coil-kompatible Rasterformate (`PNG`/`WEBP`/`JPG`) gefiltert.
    - **Compose-Komponente `LiveTvChannelLogo`:** Automatische Fallback-Kette (Server-`logoUrl` → `iptv-org` → kuratierter Katalog → Präfix-Fallback → farbiges `shortCode`-Badge) im `48×32 dp`-Logofeld.
  - `app/src/main/java/com/example/ui/components/ProgramGuideList.kt`: Nur den inline-`AsyncImage`/`shortCode`-Block in der linken Kachel durch `LiveTvChannelLogo` ersetzt; sonst keine Änderung an Layout, `testTag`s oder anderen Funktionen.
- **Verifikation:** `./gradlew :app:compileDebugKotlin` (`BUILD SUCCESSFUL`).

### 2027-01-01 – EPG-Detailfenster oben verankert & erweiterte Sendungsinfos vom EPG-Server angezeigt
- **Geänderte Dateien:**
  - `app/src/main/java/com/example/domain/model/TvModels.kt`: Optionale, abwärtskompatible Felder an `TvProgram` (`subtitle`, `episodeInfo`, `year`, `country`, `rating`, `directors`, `cast`, `imageUrl`, `extraDetails`) sowie Hilfsproperties `formattedSubtitleOrEpisode` und `hasMetaBadges` ergänzt.
  - `app/src/main/java/com/example/data/remote/KoolToApiClient.kt`: EPG-Parser um sicheres Auslesen von ausführlicheren Beschreibungs-Fallbacks (`longDescription`/`long_desc` vor `description`/`synopsis`/`plot`/`summary`/`overview`/`shortDescription`/`desc`), Untertitel, Staffel/Episode (`SxxExx`), Genre-Arrays, Jahr/Datum, Land, Bewertung/FSK, Regie/Besetzung (inkl. `credits`-Objekt), Vorschaubild-URL (`http`/`https`) sowie unbekannten informativen Server-Schlüsseln (`extraDetails`, max. 8, ohne interne IDs/URLs) erweitert.
  - `app/src/main/java/com/example/ui/components/ProgramDetailSheet.kt`: Von `ModalBottomSheet` (mit fester Listenhöhe `260.dp`) auf einen oben ausgerichteten `Dialog` (`Alignment.TopCenter`, `statusBarsPadding()`, `navigationBarsPadding()`, Klick-außerhalb-Layer ohne D-Pad-Fokus-Raub) mit `weight(1f, fill = false)` für `sheet_full_day_list` umgestellt; Anzeige aller vorhandenen EPG-Zusatzdaten (Vorschaubild, Untertitel/Episode, Jahr/Land/FSK-Badges, scrollbarer Detailbereich mit Beschreibung, Regie, Besetzung & `extraDetails`) sowie kompakter Untertitel-/Meta-Zeile in der Tagesliste. Alle bestehenden `testTag`s und Player-Buttons unverändert.
  - `app/src/main/java/com/example/ui/components/EpgTimelineView.kt`: Kompakte Anzeige von Untertitel/Episode sowie Jahr/Land/Bewertung in `EpgProgramBlock`, sofern vom Server geliefert.
- **Verifikation:** `./gradlew :app:compileDebugKotlin` (`BUILD SUCCESSFUL`).

### 2027-01-01 – Serien-Detailfenster am oberen Bildschirmrand verankert (mehr Platz für Episoden)
- **Geänderte Dateien:** `app/src/main/java/com/example/ui/components/MoviesAndSeriesViews.kt`
  - `SeriesDetailBottomSheet`: Von `ModalBottomSheet` (mit fester Episodenhöhe `340.dp`) auf einen oben ausgerichteten `Dialog` (`Alignment.TopCenter`, `statusBarsPadding()`, `navigationBarsPadding()`, Klick-außerhalb-Layer ohne D-Pad-Fokus-Raub) mit `weight(1f, fill = false)` für die Episoden-`LazyColumn` umgestellt.
  - Alle Funktionen, Buttons, Staffel-Chips, Resume-Banner, `testTag("series_detail_sheet")`, sowie das Film-Detailfenster und alle übrigen Bereiche blieben unverändert.
- **Verifikation:** `./gradlew :app:compileDebugKotlin`.

### 2027-01-01 – Einstellungen: Abschnitt „LiveTV Server-URL“ nach ganz unten verschoben
- **Geänderte Dateien:** `app/src/main/java/com/example/ui/components/SettingsView.kt`
  - `header_livetv_group` und `section_livetv_url` (`LiveTvUrlSettingsCard`) unverändert von ganz oben an das Ende der `LazyColumn` (direkt vor `settings_bottom_spacer`) verschoben; führenden `Spacer(2.dp)` an `header_playback_group` entfernt und oberhalb von `header_livetv_group` ergänzt.
  - Keine anderen Funktionen, Logiken oder Layouts wurden verändert.
- **Verifikation:** `./gradlew :app:compileDebugKotlin`.

### 2026-12-31 – Bugfix: Radio-Casting Bild-Übertragung (DLNA `albumArtURI`, lokales JPEG-Proxy, Web-Cast-Radio-Bühne & Google Cast)
- **Ursachen:**
  1. Im vorherigen Radio-DLNA-Fallback wurde `<upnp:albumArtURI>` bei `musicTrack`, `audio/mpeg` und Direkt-Stream entfernt — dadurch zeigte ein TV im Fallback-Modus kein Bild mehr.
  2. Externe HTTPS-/WebP-/Redirect-Senderlogos (oder leere Favicons) werden von vielen DLNA-Smart-TVs nicht geladen.
  3. Im Web-Cast-Empfänger fehlten `artUrl`/`posterUrl`/`badgeUrl` sowie eine sichtbare Radio-Bühne (Cover, Badgers-Logo & Visualizer), und `CastV2DirectController` sendete kein `images`-Array.
- **Neue & geänderte Dateien:**
  - `app/src/main/java/com/example/cast/CastArtworkRenderer.kt` (neu): Rendert eine lokale **960×540-JPEG-Radio-Karte** (Diablos-Design `#050505`/`#D41122`/`#FFD000`, Senderlogo SSRF-gesichert geladen oder `R.drawable.radio_badgers_logo`, `LIVE RADIO`-Badge, Titel/Untertitel, Equalizer-Balken, LRU-Cache) und liefert das gebündelte Badgers-PNG aus.
  - `app/src/main/java/com/example/cast/CastModels.kt`: Optionales Feld `localArtUrl: String? = null` an `CastMediaEndpoint`.
  - `app/src/main/java/com/example/cast/CastLanMediaServer.kt`: Routen `/cast/art/<token>.jpg` (`DLNA.ORG_PN=JPEG_MED`, `transferMode.dlna.org: Interactive`, `HEAD`-Support, PNG-Fallback) und `/cast/badge.png`, `updateActiveStreamMetadata(...)`, `buildWebStatusJson` um `posterUrl`/`artUrl`/`badgeUrl` erweitert, `buildWebReceiverHtml` um animierte `#radioStage` mit Cover, schwebendem Badgers-Logo & Equalizer erweitert.
  - `app/src/main/java/com/example/cast/DlnaCompatibilityEngine.kt`: `dlna:profileID="JPEG_MED"`/`PNG_LRG` an `<upnp:albumArtURI>`, `localArtUrl` auf **allen** primären Direkt- & HLS-Radio-Versuchen erhalten + separater Sicherheits-Fallback `Audio Kompatibel (ohne Cover)` erst direkt vor leerem DIDL.
  - `app/src/main/java/com/example/cast/CastProtocolControllers.kt` & `CastDiscoveryClients.kt`: `localArtUrl`-Vorrang in `DlnaCastController`, `images`-Array in `CastV2DirectController` und `GoogleCastSdkBridge`.
  - `app/src/test/java/com/example/CastCompatibilityUnitTest.kt`: Neue/aktualisierte Tests für `JPEG_MED`, erhaltenes `albumArtURI`, „ohne Cover“-Fallback, DLNA-Image-Header und Web-Cast-Radio-Bühne.
- **Verifikation:** `./gradlew :app:testDebugUnitTest --tests "com.example.CastCompatibilityUnitTest"` (`BUILD SUCCESSFUL`).

### 2026-12-31 – Bugfix: Web-Radio DLNA-Casting („unerwarteter Fehler“ auf Smart TVs behoben)
- **Ursachen:**
  1. `MainActivity.kt` & `UniversalCastManager.kt` übergaben `isAudioOnly = stream.isRadio` und `posterUrl = stream.logoUrl` nicht weiter, sodass Radio-URLs ohne `.mp3`/`.aac`-Endung fälschlich als HLS-Video (`.m3u8` / `video/mp2t` / `videoBroadcast`) an den TV gesendet wurden.
  2. `RadioStationEntity.toPlayableStream()` setzt `Icy-MetaData: 1`; `CastLanMediaServer` leitete diesen Header unverändert weiter, wodurch Shoutcast/Icecast-Server binäre Metadaten-Frames mitten in den Audio-Stream injizierten → sofortiger TV-Decoder-Absturz.
  3. Nicht normalisierte `Content-Type`-Header (`audio/x-mp3`, `audio/aacp`, `; charset=...`, `application/octet-stream`) sowie strikte `DLNA.ORG_PN=MP3;`/`AAC_ISO_320;`-Profile bei Live-Streams verursachten Ablehnungen auf Samsung/LG/Sony/Philips TVs.
  4. OkHttp lehnt Shoutcast-v1-Antworten (`ICY 200 OK`) mit `ProtocolException` ab; `HEAD`-Probes belegten teils doppelte Icecast-Slots.
- **Geänderte Dateien (ohne Änderung an geschütztem `RadioStationEntity.kt`):**
  - `app/src/main/java/com/example/cast/CastLanMediaServer.kt`: `stripIcyMetadataHeaders(...)`, erweiterte `inferIsAudioStream`/`inferCastMimeType` (inkl. `radioCodecHint` & URL-Pfad-Erkennung; HLS-`.m3u8`-Radio getrennt behandelt), `normalizeAudioMimeType(...)`, Weglassen von `DLNA.ORG_PN=MP3;`/`AAC_ISO_320;` bei Live-Audio (`!isLive`), synthetische schnelle `HEAD`-Antwort für Live-Audio, Raw-TCP-HTTP/1.0-Fallback `serveRawShoutcastHttpStream(...)` für Shoutcast v1 `ICY 200 OK`, `8 KB`-Flush-Puffer.
  - `app/src/main/java/com/example/cast/DlnaCompatibilityEngine.kt`: Getrennte HLS-Radio- und Direkt-Radio-Fallback-Leiter (`audioBroadcast` → `musicTrack` mit Wildcard `*` ohne blockierendes `albumArtURI` → `audio/mpeg` → leeres DIDL `""` → Direkt-Stream ohne Proxy).
  - `app/src/main/java/com/example/cast/UniversalCastManager.kt`: `effectiveAudioOnly = isAudioOnly || stream.isRadio` & `effectivePosterUrl = posterUrl.ifBlank { stream.logoUrl }` in `castToDevice`, `startWebCast`, `connectManualDevice` und `updateActiveStreamIfCasting`.
  - `app/src/main/java/com/example/MainActivity.kt`: Explizite Übergabe von `posterUrl` & `isAudioOnly` an beiden `UniversalCastSheet`-Stellen.
  - `app/src/test/java/com/example/CastCompatibilityUnitTest.kt`: Neue Regressionstests für ICY-Header-Stripping, Codec-Hint-/MIME-Normalisierung, Live-Audio-`contentFeatures` sowie Direkt- und HLS-Radio-DLNA-Fallback-Leitern.
- **Verifikation:** `:app:compileDebugKotlin` & `./gradlew :app:testDebugUnitTest --tests "com.example.CastCompatibilityUnitTest"` (`BUILD SUCCESSFUL`).

### 2026-12-30 – Version V.7.0: 4K/Bildschirm-Skalierung, EPG-Restlaufzeit, Vollbild-Start & lesbare Detail-Sheets (alle 3 Module)
- **Zentrales Skalierungs-System (`ui/scale/ResponsiveUiScale.kt`, `ResponsiveUiScaleComponents.kt`):**
  - `UiScaleMode` (`AUTO`, `NORMAL`, `LARGE`, `EXTRA_LARGE`), `DisplaySizeTier` (`PHONE_COMPACT`, `TABLET_MEDIUM`, `DESKTOP_LARGE`, `TV_4K_XLARGE`), `ResponsiveUiSpec`, `UiScaleSettings` (`SharedPreferences("ui_scale_prefs")`), `ProvideResponsiveUiScale` und `UiScaleSettingsCard` (`testTag("settings_ui_scale_card")`, `settings_ui_scale_*`).
  - Smartphones bleiben unter `AUTO` strikt bei `1.0f` unverändert; große Displays/4K-TVs heben automatisch Schrift, Seitenleiste, EPG-Karten und Dialogbreiten an.
- **Version `V.7.0` (`app/build.gradle.kts`, `MainActivity.kt`, `SettingsView.kt`, `TvNavigationRail.kt`):**
  - `versionCode = 700`, `versionName = "V.7.0"`, sichtbar in TopBar (`topbar_version_badge`), Einstellungen und IPTV-Seitenleiste.
- **Haupt-App (`KoolTV MeGa6`):**
  - `MainActivity.kt`: Root in `ProvideResponsiveUiScale` gewrappt, `maxContentWidthDp` dynamisch (`null` auf TV/4K), größere `NavigationRail` auf 4K (alle 7 Haupt-Tabs ohne Scrollen sichtbar).
  - `KoolTvViewModel.kt`: `dispatchResolvedStream` & `playDownloadedMedia` starten LiveTV, Filme, Serien und Video-Downloads auf **allen Geräten direkt im Vollbild** (Web-Radio bleibt im Mini-Player).
  - `EpgTimelineView.kt`: 30s-Auto-Update, `Noch X Min.`-Badges (`epg_channel_remaining_*`, `epg_remaining_*`), Fortschrittsbalken, adaptive Blockbreiten, mehrzeilige Sendungsbeschreibungen und `"Danach:"`-Hinweis.
  - `MoviesAndSeriesViews.kt` & `ProgramDetailSheet.kt`: Breitere `ModalBottomSheet`s (`sheetMaxWidth = uiSpec.detailSheetMaxWidthDp.dp`), 2-Spalten-Header ab `840 dp` und deutlich größere Titel-/Beschreibungstypografie.
- **IPTV-Suite (`com.example.iptv.*`):**
  - `IptvActivity.kt`: In `ProvideResponsiveUiScale` gewrappt.
  - `TvNavigationRail.kt`: Adaptive Rail-Breite (aus-/eingeklappt), Emblem-, Icon- und Label-Größen; `IPTV Suite · V.7.0`.
  - `SettingsView.kt`: `UiScaleSettingsCard` im Bereich *Wiedergabe* integriert.
  - `EpgGuideView.kt`: Adaptive Zeilenhöhen, Spaltenbreiten und Blockbreiten; `Noch X Min.` (`iptv_epg_remaining_*`) + Fortschrittsbalken + Beschreibungsvorschau in Grid-, Einzelkanal- und Detaildialog-Ansicht.
  - `MovieExplorer.kt` & `SeriesExplorer.kt`: Größere, lesbarere Plot-/Serien-/Episodenbeschreibungen und breiterer `EpisodeDetailDialog`.
- **Android TV Light (`com.example.tvlight.*`):**
  - `TvLightActivity.kt`: In `ProvideResponsiveUiScale` gewrappt; `TvSideNavigationRail` skaliert Breite, Icons und Labels dynamisch.
  - `TvLightScreens.kt`: `UiScaleSettingsCard` in den Einstellungen integriert.
  - `TvEpgScreen.kt`: Adaptive Beschreibungs-Schriftgrößen/Zeilenanzahl und größerer Detail-Dialog (bestehendes `Noch $remainingMins Min.`-Badge erhalten).
  - `TvLightViewModel.kt`: `playChannelInExoPlayer` & `playRecordingInExoPlayer` starten standardmäßig direkt im Vollbild.
- **Verifikation:** `compile_applet` (`Build succeeded - the applet is compiled`) und `./gradlew :app:testDebugUnitTest` für `ResponsiveUiScaleTest`, `CpuVideoCanvasViewTest`, `VideoDecoderSupportTest`, `LiveBufferConfigTest`, `PlaylistMetadataParserTest` & `CastCompatibilityUnitTest` (`BUILD SUCCESSFUL`).

### 2026-12-23 – Android TV 13 x86 (RTX 3080): Black Screen (HW/SW) & Absturz (SW + TextureView) behoben
- **Behobene Grundursachen (alle 5 in den 3 Player-Modulen):**
  1. IPTV-Suite (`NexusPlayerView.kt`) nutzte bisher fest `nexus_player_texture_view` und ignorierte die globale Ausgabe-Einstellung.
  2. Release-before-detach-Race-Conditions in `KoolTvPlaybackService.kt`, `PlayerManager.kt` und `TvMediaPlaybackService.kt` (`clearVideoSurface()` fehlte vor `stop()`/`release()` bzw. vor `activeTextureOutputSurface?.release()`).
  3. `key(useSurfaceView)` in `NexusPlayerSurface.kt` & `TvExoPlayerView.kt` band die neue `PlayerView`/`Surface`, bevor die alte gelöst wurde.
  4. Beide Mini-Player in `NexusPlayerSurface.kt` erzwangen hart `useSurfaceView = false` (`TextureView`).
  5. Fehlender reiner CPU-Ausgabepfad & fehlender Absturzschutz gegen defekte `HWC`-Overlays und `EGLImage`/`libhwui`/`nouveau`-Abstürze.
- **Neue Architektur (`CpuVideoCanvasView.kt`, `VideoDecoderSupport.kt`, `ResilientAudioRenderersFactory.kt`, `VideoDecoderUiComponents.kt`):**
  - Neuer `VideoRenderSurfaceMode` (`SURFACE_VIEW`, `TEXTURE_VIEW`, `CPU_CANVAS`) mit `enableSafeCpuCanvasMode(context)`, Crash-Loop-Sentinel (`KEY_PENDING_TEXTURE_VIEW_INIT`, synchron per `.commit()` vor `TextureView`-Bindung, automatischer Reset auf `SOFTWARE + CPU_CANVAS` bei nativem Absturz) und automatischer Legacy-x86-Migration (`SOFTWARE + TextureView` → `SOFTWARE + CPU_CANVAS`).
  - Neuer reiner Software-Renderer `CpuVideoCanvasView`: `MediaCodec (c2.android.*)` → `ImageReader (YUV_420_888, CPU_READ_OFTEN)` → schneller Fixed-Point YUV→ARGB-Konverter (I420/YV12/NV12/NV21, max. 1280 px Breite für flüssige Wiedergabe) → `LAYER_TYPE_SOFTWARE` `Canvas` (0 % GPU-Overlay/EGL).
  - `VideoDecoderDiagnosticsListener.onRenderedFirstFrame` meldet erfolgreiche Bildausgabe (`reportFirstVideoFrameRendered()` → `markTextureViewInitHealthy()`).
  - Einheitlicher sicherer `FrameLayout`-Container ohne `key(mode)` in `NexusPlayerSurface.kt` (alle 3 Viewports inkl. Mini-Playern), `NexusPlayerView.kt` (IPTV) und `TvExoPlayerView.kt` (TV Light).
  - `VideoDecoderSettingsCard` auf 3-Wege-Auswahl **Video-Ausgabe** (`SurfaceView` / `TextureView` / `CPU-Canvas`) + 1-Klick-Button **„Sicherer Bild-Modus (SW + CPU-Canvas)“** erweitert; `DecoderFallbackBanner` bietet zusätzlich direkten **„CPU-Canvas“**-Schnellbutton.
- **Neue & aktualisierte Tests:** `app/src/test/java/com/example/player/CpuVideoCanvasViewTest.kt` (Downscaling, FIT/FILL/ZOOM, I420 & NV12 YUV→ARGB) und `app/src/test/java/com/example/player/VideoDecoderSupportTest.kt`.

### 2026-12-23 – Live-TV-Puffer wählbar (Standard 30 s), adaptiver Puffer-Aufbau & IPTV-30s/60s-Cap-Bugfix
- **Zentrale Puffer-Schicht (`LiveBufferConfig.kt`, `LiveBufferUiComponents.kt`):**
  - `LiveBufferMode` (`FAST_15S`, `STABLE_30S` **[Standard]**, `LARGE_60S`, `MAX_90S`) und persistenter Store `LiveBufferSettings` (`SharedPreferences("live_buffer_prefs")`). Steuert `liveTargetOffsetMs`, `minOffsetMs`, `maxOffsetMs`, `minBufferMs`, `maxBufferMs` und `backBufferMs` unabhängig vom Disk-Cache-Limit (256 MB Standard → 30 s Live-Zielabstand). VOD-Inhalte bleiben unverändert.
  - Adaptive Live-Speed-Konstanten optimiert: `LIVE_MIN_PLAYBACK_SPEED = 0.95f` (baut Puffer spürbar auf), `LIVE_MAX_PLAYBACK_SPEED = 1.01f` (zieht nicht aggressiv zurück an die Live-Kante), `LIVE_REBUFFER_OFFSET_INCREMENT_MS = 6_000L`.
  - Neue Diagnose-Helfer `evaluateLiveBufferStatus(...)` (`SERVER_LIMITED` / `Puffer: Xs (Max)` vs. `Puffer: Xs / Ziel`) und `resolveIptvBufferDurationsMs(...)`.
  - Neue UI-Komponenten: `LiveBufferSettingsCard` und `LiveBufferQuickCycleChip`.
- **Player-Anbindung & Bugfix:**
  - `KoolTvPlaybackService.kt` & `NexusPlayerSurface.kt`: `activeLiveBufferMode`, positionserhaltender Rebuild (`recreatePlayerForLiveBufferChange`), dynamische Live-Fenster-Messung, aufgewertetes `LiveBufferBadge` (`Puffer: Xs / Ziel` bzw. `(Max)`) und `LiveBufferQuickCycleChip` im Live-TV-Vollbild-OSD.
  - `iptv/data/player/PlayerManager.kt` & `iptv/ui/components/NexusPlayerView.kt`: **Harten 30s/60s-Cap (`coerceIn`) entfernt** (über `resolveIptvBufferDurationsMs`), adaptive Live-Speed (`0.95f–1.01f` statt fix `1.0f`), `backBuffer = liveBufferMode.backBufferMs`, Rebuild bei Live-Puffer-Änderung.
  - `tvlight/service/TvMediaPlaybackService.kt`: `LiveBufferMode` für `DefaultLoadControl`, `BackBuffer` und `DefaultMediaSourceFactory`-Live-Config angebunden.
  - `SettingsView.kt` (Haupt-App & IPTV): `LiveBufferSettingsCard` im Bereich *Wiedergabe* integriert.
- **Neue Tests:** `app/src/test/java/com/example/player/LiveBufferConfigTest.kt`.

### 2026-12-23 – Globale Software-/Hardware-Decoding-Umschaltung & TextureView-Kompatibilitätsmodus (Android-x86 / RTX)
- **Zentrale Decoder- & Diagnose-Schicht (`VideoDecoderSupport.kt`, `ResilientAudioRenderersFactory.kt`, `VideoDecoderUiComponents.kt`):**
  - `VideoDecoderMode` (`AUTO`, `HARDWARE`, `SOFTWARE`) und persistenter `SharedPreferences`-Store (`video_decoder_prefs`) inkl. `useTextureView`, aktivem Codec-Namen, `autoFallbackActiveInSession`, `lastDecoderError` und `decoderRebuildRevision`.
  - `ResilientRenderersFactory`: `decoderMode`-Parameter, `buildMediaCodecSelector(mode)` (`SOFTWARE` filtert strikt auf Software-Decoder `c2.android.*`/`OMX.google.*` mit sicherem Fallback bei leerer Liste; `HARDWARE` bevorzugt Hardware-Decoder ohne Fallback; `AUTO` Standard mit Fallback) sowie `VideoDecoderDiagnosticsListener` (`AnalyticsListener`).
  - Reine Hilfsfunktionen: `isSoftwareCodecName`, `isDecoderFailure`, `isX86Architecture`, `detectEnvironmentHint` (Android-x86/Bliss-Hinweis für RTX/`nouveau`), `formatDiagnosticLine`.
  - Gemeinsame Diablos-UI-Komponenten: `VideoDecoderSettingsCard` (Modus-Wahl, prominenter Button **„Hardware-Decoding wieder aktivieren“**, **`TextureView`-Kompatibilitätsmodus**-Schalter, Diagnosezeile & x86-Hinweis), `DecoderQuickToggleChip` (`HW`/`SW`-Badge im Player-OSD) und `DecoderFallbackBanner` (1-Klick-Umschaltung bei Decoder-Fehler).
- **Anbindung aller 3 Player-Module & OSDs:**
  - `KoolTvPlaybackService.kt` + `NexusPlayerSurface.kt` (Vollbild `useSurfaceView = !globalUseTextureView`, positionserhaltender Rebuild, OSD-Chip & Banner).
  - `iptv/data/player/PlayerManager.kt` + `iptv/ui/components/NexusPlayerView.kt` (bereits `TextureView`-Layout, positionserhaltender Rebuild, OSD-Chip & Banner).
  - `tvlight/service/TvMediaPlaybackService.kt` + `tvlight/ui/components/TvExoPlayerView.kt` (neues `bindTextureView` mit Offscreen-`ImageReader`-Hot-Swap-Parität, `key(useTextureViewCompat)`-Umschaltung, positionserhaltender Rebuild, OSD-Chip & Banner).
- **Einstellungen:** `VideoDecoderSettingsCard` in Haupt-App `ui/components/SettingsView.kt` und IPTV `iptv/ui/components/SettingsView.kt` jeweils im Bereich *Wiedergabe* integriert.
- **Hinweis NVIDIA RTX 3080 / Android-x86:** Direkte NVDEC-Hardwarebeschleunigung ist innerhalb einer Android-APK unter Android-x86 (`nouveau`) technisch nicht verfügbar; Software-Decoding + `TextureView`-Modus beheben die GPU-/Overlay-Inkompatibilität sauber und erlauben jederzeit die 1-Klick-Rückkehr zu Hardware-Decoding.
- **Neue Tests:** `app/src/test/java/com/example/player/VideoDecoderSupportTest.kt`.

### 2026-12-20 – IPTV Connections-Anzeige (TopBar & Listen) & Live-TV Sync-Turbo
- **Connections-Erkennung & durchgängige Anzeige (`PlaylistModels.kt`, `PlaylistMetadataParser.kt`, `TopBarSection.kt`, `SettingsView.kt`, `PlaylistActionsDialog.kt`):**
  - `PlaylistEntity.getConnectionsLabel(showUnknownFallback, compact)` ergänzt (`Cons: ?` bzw. kompaktes `C:?` bei unbekannten `0/0`-Werten, kompakt `2` / `1/3` in der TopBar).
  - `PlaylistMetadataParser` um weitere Formate/Aliase (`Max Conn`, `Conn`, `Allowed Connections`, `max_conn`, `max_cons`, `max. user`, `gleichzeitige verbindungen`, `active_connections`, `curr cons` sowie Leerzeichen ohne `:`/`=`) erweitert.
  - Kompaktes `C:`-Badge (`testTag("topbar_connections_badge")`) in der aktiven TopBar-Kapsel; im Playlisten-Manager (`Playliste auswählen`) `horizontalScroll` durch `FlowRow` ersetzt, damit `Cons: ...` auf Smartphones nie abgeschnitten wird; kompakte Metadatenzeile (`Cons: ... • Status • Ablauf`) zusätzlich in `SettingsView` und `PlaylistActionsDialog`.
- **HTTP-Sync-Isolation & Sync-Turbo (`SharedHttpClients.kt`, `MacPortalClient.kt`, `XtreamCodesClient.kt`, `MainViewModel.kt`, `PrioritizedSyncEngine.kt`):**
  - `SharedHttpClients`: Isolierter `syncDispatcher` (48/24) + `syncClient` / `newSyncBuilder()` auf gemeinsamem `ConnectionPool`, genutzt von `MacPortalClient`, `XtreamCodesClient`, `MainViewModel.httpClient` und `PrioritizedSyncEngine`.
  - `MacPortalClient`: `O(N)`-Single-Pass-Partitionierung (statt `O(N²)` `contains`), kontinuierlicher Semaphore-Pool ohne `.chunked(8)`-Barriere, Streaming-`JsonReader` in `tryGetAllChannels` ohne 8-MB-Hard-Stop, `genreQueryTemplateCache` & sofortiger Early-Exit bei bestätigter leerer Genre-Antwort, vorberechnete Sortierschlüssel in `sortLiveTvChannels`, First-Winner-Probing per `Channel` in `resolvePortalEndpoint`, sowie `fetchAccountMetadata` mit Endpoint-/Token-Wiederverwendung (10 s Timeout) und erweitertem `buildMacAccountMetadataFromMaps`-Parser (verschachtelte `account_info`/`profile`/`user_info`, Aliase `max_online`/`allowed_connections`/`max_conn`/`connections`, Slash-Strings `"1/2"`).
  - `XtreamCodesClient`: Einzelner gestreamter `get_live_streams`-Aufruf ab `> 15` passenden DACH-Kategorien (statt bis zu 140 Einzelanfragen), `buildLiveStreamsUrl()` & `fetchCategories()` mit `URLEncoder.encode` für Zugangsdaten/Kategorie, Sortierung nur noch einmal am Ende von Welle 1 (`flushBuffers(sortGermanLive = true)`), erweiterte Connection-Key-Fallbacks in `fetchAccountMetadata`.
  - `MainViewModel`: Paralleler, strukturiert an `refreshJob` gebundener `async(Dispatchers.IO)`-Metadaten-Abgleich (`syncPlaylistAccountMetadata`) in **allen** Sync-Pfaden inkl. des bisher fehlenden **Xtream-M3U-Fast-Paths**.
- **Verifikation:** `compile_applet` (`Build succeeded - the applet is compiled`) und `./gradlew :app:testDebugUnitTest --tests "com.example.iptv.PlaylistMetadataParserTest" --tests "com.example.CastCompatibilityUnitTest"` (24/24 Tests grün, `BUILD SUCCESSFUL`).

### 2026-12-20 – Vollständiges Bug-, Sicherheits- & Performance-Audit umgesetzt
- **Laufzeit-, Thread- & Stabilitätshärtung:**
  - `CastProtocolControllers.kt`: EOF-Busy-Loop (100 % CPU) in `CastV2Reader` durch `CastFrameReadResult` (`Frame` / `Timeout` / `Closed`) behoben; TLS-Trust-Ausnahme auf private LAN-Adressen (`isPrivateLanAddress`) begrenzt.
  - `ContentRepository.kt`: `prefetchScope` auf `SupervisorJob() + ioDispatcher` umgestellt.
  - `MainViewModel.kt` & `BackupDialog.kt`: `exportBackup(password)` von `runBlocking(Dispatchers.IO)` auf `suspend fun ... = withContext(Dispatchers.IO)` migriert.
- **Sicherheit & Play-Policy:**
  - `EpgSyncManager.kt`: `trustAllCerts`, `hostnameVerifier { _, _ -> true }` und veraltetes `"SSL"` entfernt; auf `SharedHttpClients.newBuilder()` umgestellt.
  - `LiveTvLightStreamResolver.kt`: `MIXED_CONTENT_COMPATIBILITY_MODE` und `allowFileAccess = false` gesetzt.
  - `AndroidManifest.xml`: `android:allowBackup="false"` gesetzt.
- **Datenbank-Notfallschutz:**
  - `AppDatabase.kt`: Lesendes JSON-Notfall-Backup (`exportEmergencyPlaylistsBackup`) aller `playlists`-Einträge vor einem destruktiven Schema-Rebuild nach `filesDir/db_emergency_backup/`.
  - Beide `RadioBrowserDatabase.kt`: Diagnose-Logs in `onDestructiveMigration` ergänzt.
- **UI-, Dialog- & Parser-Bugfixes:**
  - `PlaylistImportAssistantDialog.kt`: `candidatesVersion`-Zähler ersetzt veraltetes `remember(candidates.size)` und `candidates.toList()`-Kopien; Leerzustand prüft `displayedCandidates.isEmpty()` inkl. Rücksetz-Link beim Ausblenden abgelaufener Einträge.
  - `AddPlaylistDialog.kt`: Setzt `pastedMetadata` und `detectedBatchCandidates` beim Tab-Wechsel zurück.
  - `EditPlaylistDialog.kt`: `remember(playlist.id)`-Keys für alle Eingabefelder ergänzt; ungültige Ablaufdatum-Eingaben werden mit Inline-Fehlermeldung blockiert statt still das alte Datum zu behalten.
  - `XtreamCodesClient.kt`: `buildPlayerApiUrl()` kodiert `username`/`password` per `URLEncoder.encode(..., "UTF-8")` für `checkAccountConnections()` und `fetchAccountMetadata()`.
  - `MacPortalClient.kt`: Numerischen Stalker-Status (`"1"` → `"Active"`, `"0"` → `"Inactive"`) in `parseMacAccountInfoJson` gemappt.
  - `PlaylistMetadataParser.kt`: `formatExpiryBadge()` rundet Tage bei ≥ 24 h per `ceil(...)` auf (`1d 23h` → `2 T.`, `< 24h` → `Läuft heute ab`).
  - `PinPromptDialog.kt`: Fallback `"1971"` blieb gemäß Nutzerentscheidung (`zu3 bleibt`) unverändert.
- **Performance & Dead-Code-Bereinigung:**
  - Neu: `app/src/main/java/com/example/util/DateFormats.kt` (`ThreadLocal<SimpleDateFormat>`-Cache pro `(pattern, locale, timeZone)` mit Schutz vor Zeitzonen-Mutation) – eingebunden in `XmltvParser.kt`, `PlaylistMetadataParser.kt`, `EpgGuideView.kt` und `TvEpgProvider.kt`.
  - `TopBarSection.kt`: `O(N)`-Vorbearbeitung der Sortierschlüssel (`statusRank`, `lowerStatus`, `lowerName`) vor `sortedWith`.
  - Alle 9 verbliebenen `OkHttpClient.Builder()`-Clients (`EpgSyncManager`, `XtreamCodesClient`, `MacPortalClient` (2×), `StreamRecorderHelper`, `PlayerManager`, `PrioritizedSyncEngine`, `LiveTvLightStreamResolver`, `RadioStreamRecorder`, `RadioBrowserApiClient`) auf `SharedHttpClients.newBuilder()` umgestellt.
  - 7 verifizierte ungenutzte Legacy-Dateien in `app/src/main/java/com/example/iptv/cast/protocol/` gelöscht.
- **Verifikation:** `compile_applet` (`Build succeeded - the applet is compiled`) sowie `./gradlew :app:testDebugUnitTest --tests "com.example.iptv.PlaylistMetadataParserTest" --tests "com.example.CastCompatibilityUnitTest"` (`BUILD SUCCESSFUL`, inkl. neuer Tests für `CastV2DirectController.readCastFrameResult` EOF/Frame/Oversize, `formatExpiryBadge`-Rundung, `XtreamCodesClient.buildPlayerApiUrl`, `PlaylistImportExtractor`-Edge-Cases und `DateFormats`).

### 2026-12-20 – IPTV Playlisten-Verwaltung: Automatische Metadaten-Übernahme & „Abgelaufen“-Warnung (`iptv.db` v19)
- **Parser, Datenmodell & Datenbank-Migration (`PlaylistMetadataParser.kt`, `PlaylistModels.kt`, `PlaylistDao.kt`, `AppDatabase.kt`):**
  - Neuer reiner JVM-Parser `PlaylistMetadataParser` für EN (`January 29, 2028, 3:02 pm`, `Jan 29, 2028`, Ordinalzahlen), DE/EU (`29.01.2028`, `29.01.2028 15:02`, `29/01/2028`, `29. Januar 2028`), ISO-8601 (`2028-01-29`, `2028-01-29T15:02:00Z`), Unix-Timestamps (s/ms), `Unlimited`/`Lifetime`/`Unbegrenzt`, explizites `Expired`/`Abgelaufen`, `Status`, `Max connections` / `Active connections` (`Connections: X/Y`) inkl. OCR-Tippfehlerkorrektur (`Januarv`, `2O28`). Nur-Datumsangaben enden um `23:59:59.999` lokal.
  - `PlaylistEntity` & Room-Schema `iptv.db` (verlustfreie `MIGRATION_18_19`, `version = 19`) um `expiresAtMs`, `isUnlimitedExpiry`, `accountStatus`, `maxConnections`, `activeConnections` sowie `PlaylistDao.updatePlaylistAccountMetadata(...)` erweitert.
- **Import-Extraktion & automatische Abwahl (`PlaylistImportExtractor.kt`):**
  - Ordnet Metadaten vor, zwischen, nach (nachfolgende `Exp date:`-Zeile) sowie inline (`|`/`;`/`,`/Tab) eindeutig dem jeweiligen MAC-, Xtream- oder M3U-Kandidaten zu; Deduplizierung führt Metadaten zusammen. Abgelaufene Einträge werden in der Vorschau automatisch abgewählt (`isSelected = false`), bleiben aber manuell wieder auswählbar.
- **Xtream- & MAC-API-Abgleich (`XtreamCodesClient.kt`, `MacPortalClient.kt`, `MainViewModel.kt`):**
  - Neue Methoden `fetchAccountMetadata(...)` (`player_api.php` `user_info` bzw. Stalker `type=account_info&action=get_main_info`). `syncPlaylistAccountMetadata(...)` aktualisiert beim `refreshPlaylist()`-Erfolg ausschließlich gültige/nicht-leere Felder, ohne manuell gepflegte Daten bei leeren/fehlerhaften Antworten zu überschreiben.
- **UI-Erweiterungen (`PlaylistImportAssistantDialog.kt`, `TopBarSection.kt`, `AddPlaylistDialog.kt`, `EditPlaylistDialog.kt`, `AppNavigation.kt`):**
  - **Import-Assistent:** Statusleiste (`X gültig • Y bald fällig • Z abgelaufen`), 1-Klick-Buttons **„Abgelaufene abwählen“** (`deselect_expired_button`) & **„Abgelaufene ausblenden“** (`toggle_hide_expired_button`), flexible `CandidateItemCard`-Höhe mit roter (`EXPIRED`) / gelber (`EXPIRING_SOON`, ≤ 7 Tage) / grüner (`VALID`/`UNLIMITED`) Markierung sowie Status-/Verbindungsanzeige.
  - **Playlisten-Manager („Playliste auswählen“):** Sortier-Chips **Standard / Ablaufdatum / Status** (`playlist_sort_chip_*`) sowie farbige Ablauf-Badges, Status & Verbindungen direkt an jedem Eintrag.
  - **Hinzufügen & Bearbeiten:** `AddPlaylistDialog` übernimmt und zeigt erkannte Metadaten beim Einfügen einzelner Blöcke (`onAddSingleWithMetadata`); `EditPlaylistDialog` bietet editierbare Felder für **Ablaufdatum** (mit Live-Vorschau & Leeren-Button), **Status** und **Max. Verbindungen**.
- **Verifikation:** `compile_applet` (`Build succeeded - the applet is compiled`) und neue JVM-Testsuite `app/src/test/java/com/example/iptv/PlaylistMetadataParserTest.kt` (`./gradlew :app:testDebugUnitTest --tests "com.example.iptv.PlaylistMetadataParserTest"`, `BUILD SUCCESSFUL`).

### 2026-12-16 – Komplette Überarbeitung & Vereinheitlichung der Cast- & DLNA-Funktion über alle 3 Module
- **Vereinheitlichte Architektur (Haupt-App, Android TV Light & IPTV-Suite):**
  - `app/src/main/java/com/example/iptv/cast/UniversalCastManager.kt` auf einen schlanken Adapter umgestellt, der alle Aufrufe und StateFlows direkt an die zentrale, fehlerbereinigte Engine `com.example.cast.UniversalCastManager` delegiert (keine doppelten Protokoll-Implementierungen mehr; bestehende IPTV-UI-Verträge & `testTag`s bleiben 100 % erhalten).
  - Neuer `CastForegroundService.kt` (`foregroundServiceType="mediaPlayback"` in `AndroidManifest.xml`) mit `PARTIAL_WAKE_LOCK`, `WifiLock` und Sperrbildschirm-Aktionen (*Play/Pause* & *Trennen*) hält Cast- & DLNA-Streams bei gesperrtem Display stabil aktiv.
  - Neuer `CastSavedDeviceStore.kt` speichert manuelle/favorisierte Geräte dauerhaft und migriert automatisch bestehende IPTV-Cast-Einträge.
- **100 % DLNA- & TV-Kompatibilität (Samsung, LG, Sony, Philips, Panasonic, Hisense, Android/Fire TV, Xbox, Kodi, AV-Receiver):**
  - Neue `DlnaCompatibilityEngine.kt` mit 11 Hersteller-Profilen (`DlnaDeviceProfile`), sauberer `Stop`→`SetAVTransportURI`→Delay→`Play`-Sequenz, UPnP-701-Auto-Play-Erkennung, mehrstufiger MIME-/DIDL-Lite-Fallback-Matrix (`video/mp2t` → `video/mpeg` → `application/vnd.apple.mpegurl` → `application/x-mpegURL` → Minimal-Fallback), Audio-Broadcast-Support (`audioItem`), SOAP-Fehlercode-Parser (UPnP 701/714/716) sowie 4s-Live-Status-Polling (`GetTransportInfo`, `GetPositionInfo`, `GetVolume`, `GetMute`).
  - `CastLanMediaServer.kt`: Neue kontinuierliche **HLS-zu-MPEG-TS Live-Brücke** (`/cast/ts/<token>.ts`) mit Master-Playlist-H.264-Auswahl, AES-128-Entschlüsselung & Segment-Deduplizierung, subnetz-exakte LAN-IP-Ermittlung pro Zielgerät, vollständige DLNA-/CORS-Header (`DLNA.ORG_OP=00` Live vs `01` VOD, `realTimeInfo.dlna.org`) sowie Web-Cast-Empfänger mit 3-CDN-`hls.js`-Fallback, nativem HLS-Fallback, Lautstärke-/Stumm-Sync & TV-Fernbedienungstasten.
- **Erkennung, Protokoll-Fixes & UI-Verbesserungen:**
  - `CastDiscoveryClients.kt`: Multi-Interface-SSDP (2× Burst, `MediaRenderer:1/:2`, `AVTransport:1/:2`, `URLBase` + verschachtelte `<deviceList>`-XML-Auflösung), `probeManualDlnaHost()` für automatische UPnP-Port-/Endpoint-Erkennung bei manueller IP, NSD-`MulticastLock` + serialisierte Resolve-Queue (gegen `FAILURE_ALREADY_ACTIVE`), Google Cast `CALLBACK_FLAG_PERFORM_ACTIVE_SCAN`, Behebung des Double-Load-Bugs in `onSessionStarted`, `onRouteRemoved`, echte `RemoteMediaClient.Callback`-Telemetrie & `HlsSegmentFormat.TS`.
  - `CastProtocolControllers.kt`: CastV2-5s-Heartbeat (`PING`/`PONG`) + Reader-Thread + echtes `seekRelative`/`setMuted`/`STOP`, Kodi dynamische `Player.GetActivePlayers`-ID (fix für Radio vs. Video), Roku Audio-Modus (`t=a`) & AirPlay-Device-ID/Hinweis.
  - `UniversalCastSheet.kt`, `CastControlSheet.kt`, `strings.xml`: Klartext-Diagnosekarte mit 1-Klick-Aktionen (*Im DLNA-TS-Modus testen*, *Als Web-Cast öffnen*, *Netzwerk neu scannen*), Web-Cast-QR-Code auch im Haupt-Cast-Sheet, Stumm-Button, Live-Laufzeit-Anzeige, DLNA-MPEG-TS-Kompatibilitätsschalter und gespeicherte manuelle Geräte mit Löschen-Button.
- **Verifikation:** `compile_applet` (`Build succeeded`), `./gradlew :app:compileDebugUnitTestKotlin` (`BUILD SUCCESSFUL`) sowie neue JVM-Testsuite `app/src/test/java/com/example/CastCompatibilityUnitTest.kt` (alle Tests grün).

### 2026-12-13 – Vollständiges Code-Audit: Bugfixes & Performance-Beschleunigung über alle 3 Module
- **Behobene Bugs:**
  - **Mirror-Wechsel im NexusPlayer (`NexusPlayerSurface.kt`):** `isAlreadyReadySameStream` verglich zuvor `|| title == stream.title`, wodurch beim Mirror-Wechsel mit gleichem Filmtitel der neue Mirror ignoriert werden konnte. Jetzt strikter Vergleich über die Stream-URI.
  - **Auto-Resume nach Hintergrund-Rückkehr (`NexusPlayerSurface.kt`):** Speichert nun `wasPlayingBeforeBackground` bei `ON_PAUSE` und setzt die Wiedergabe bei `ON_RESUME` sauber fort, wenn Hintergrundwiedergabe deaktiviert und das Netzwerk aktiv ist.
  - **Konfigurationswechsel-Leak (`MainActivity.kt`, `KoolTvApplication.kt`):** `TvRepository`, `DownloadRepository` und `RadioBrowserRepository` werden nun als Application-Singletons in `KoolTvApplication` gehalten statt in `MainActivity.setContent { remember }` bei jedem Activity-Neustart neu erzeugt zu werden.
  - **Cast Thread-Leaks (`CastDiscoveryClients.kt`):** Ungeschlossene `Executors.newSingleThreadExecutor()`-Instanzen in `NsdCastDiscoveryScanner` und `GoogleCastSdkBridge` auf geteilte Daemon-Executors umgestellt.
  - **IPTV WatchProgress-Kollisionen & Disk-Spam (`PlayerManager.kt`, `WatchProgressHelper.kt`):** `WatchProgressHelper.saveProgress()` in den 5-Sekunden-Throttle verschoben (vorher ~3×/s auf dem Main-Thread), wiederverwendbaren `bufferingWatchdogHandler` statt neuem `Handler` je `STATE_BUFFERING` eingeführt, Key-Hashing von `hashCode()` auf SHA-256 (mit Legacy-Read-Fallback) umgestellt und LRU-Limit (200 Einträge) ergänzt.
  - **Android TV Light `quickLaunchApps`-Race-Condition (`TvLightViewModel.kt`):** `quickAppsState` direkt in den `combine`-Flow (`extraStateFlow`) aufgenommen statt asynchron außerhalb zu lesen.
  - **60-FPS-Leerlauf-Rekompositionen behoben (`RadioExplorer.kt`, `TopBarSection.kt`, `TvComponents.kt`):** Dauerlaufende `rememberInfiniteTransition`-Animationen auf aktive Zustände (`isSyncing`, `isRefreshing`, `dynamicPulse`) begrenzt und in isolierte Leaf-Composables bzw. reine `Canvas`-DrawScopes verlagert.
- **Performance- & Geschwindigkeitsoptimierungen:**
  - **Zentraler HTTP-Pool & schneller App-Start (`SharedHttpClients.kt`, `KoolTvApplication.kt`, `IptvActivity.kt` + 18 HTTP-Clients in Haupt-App, Cast, IPTV & TV Light):** Einheitlicher `OkHttpClient`-Pool (`Dispatcher` 96/16, `ConnectionPool` 24/5 Min) inkl. Coil mit GPU-Hardware-Bitmaps (`allowHardware(true)`), 64 MB Disk-Cache & 18 % Memory-Cache; `DachMasterDatabase.initFromAssets()` aus `Application.onCreate()` lazy nach `IptvActivity` verlagert.
  - **VOD First-Winner Mirror-Racing & DataStore-Speed (`TvRepositoryImpl.kt`, `StreamValidator.kt`):** Paralleles First-Winner-Racing per `Channel` + `cancelChildren()` statt Warten auf langsamste Batch-Hoster, Hoster-Latenz-Ranking (`hosterLatencyScoreMs`), `distinctUntilChanged()` vor JSON-Deserialisierung auf allen 16 DataStore-Flows, In-Memory-Cache für `liveTvBaseUrl`, sowie verlängerte `StreamValidator`-Cache-TTL (25 s) gegen Doppel-Validierung.
  - **Fast-Zapping & gepoolter Stream-Puffer (`LiveBufferConfig.kt`):** `bufferForPlaybackMs` auf 1,0–1,5 s (Rebuffer 2,0–3,0 s) bei unverändert großen Anti-Stutter-Reserven reduziert; kurze HLS-Segmente/Manifeste nutzen direkt `BufferedInputStream(64 KB)` statt 2-MB-Allokation + neuem OS-Thread, große Streams nutzen einen gepoolten 512-KB-Read-Ahead-Puffer mit geteiltem Daemon-ThreadPool.
  - **Off-Main-Thread-Verarbeitung & Allokations-Reduktion (`KoolTvViewModel.kt`, `RadioExplorer.kt`, `ChannelFilterEngine.kt`, `KoolToApiClient.kt`, `MegakinoClient.kt`, `TvLightViewModel.kt`):** `by lazy` auf abgeleiteten `KoolTvUiState`-Properties + `.flowOn(Dispatchers.Default)`, asynchrone Radio-Filterung/Sortierung (`produceState`), gehoistete Regex- & Filter-Konstanten ohne Doppel-Scans in `ChannelFilterEngine`, nicht-blockierendes Live-Zapping-Persistieren und `Dispatchers.Default`-Offload im TV-Light-EPG-Sync.
- **Verifikation:** `compile_applet` (`Build succeeded`) sowie `./gradlew :app:compileDebugUnitTestKotlin` (`BUILD SUCCESSFUL`) fehlerfrei.

### 2026-12-06 – Hotfix EXTRAS / IPTV: `DachMasterDatabase` Initialisierungsfehler (`ExceptionInInitializerError`) beim Synchronisieren & Empty-State-Button-Umbruch behoben
- **Ursache:** (1) In `DachMasterDatabase.kt` wurde `snapshot = buildBuiltInSnapshot()` vor `ALIAS_NORM_REGEX` initialisiert und nutzte ungeschützte `Pattern.compile`-Aufrufe mit redundanten Escapes (`\–\—`) im `<clinit>`, was auf Android ART `ExceptionInInitializerError` / `NoClassDefFoundError: com.example.iptv.data.country.DachMasterDatabase` auslösen konnte; zudem hatte der vorherige Cloud-Build einen `504`-Timeout. (2) In `StudioEmptyStateCard` (`AppNavigation.kt`) wurden `+ Playliste hinzufügen` und `⚡ Live TV Light öffnen` auf schmalen Smartphones nebeneinander in einer `Row` gestaucht.
- **Behoben in:** `app/src/main/java/com/example/iptv/data/country/DachMasterDatabase.kt` (`safeCompilePattern`, ICU4C-konforme Zeichenklassen, `ALIAS_NORM_REGEX`/`matchCache` vor `snapshot`, `try/catch`-geschütztes `buildBuiltInSnapshot()`), `app/src/main/java/com/example/iptv/ui/navigation/AppNavigation.kt` (responsives Stapeln der Buttons in `StudioEmptyStateCard` bei `< 360.dp`) sowie Regressionstest in `app/src/test/java/com/example/ExampleUnitTest.kt`.

### 2026-12-06 – Haupt-App Filme, Serien & Offline-Downloads: Interaktiver Fortschrittsbalken & Weiterschauen-Ausbau integriert
- **Erledigte Aufgaben:**
  - **Neue Komponente `app/src/main/java/com/example/ui/components/VodPlaybackSeekBar.kt`:** Interaktive VOD-Zeitleiste (`VodPlaybackSeekBar`) mit ruckelfreiem Seek-on-Release-Scrubbing, Live-Zielzeit-Badge beim Ziehen, gepuffertem Spur-Indikator (`bufferedPositionMs`), Zeitstempeln (`Aktuell / Gesamt` + Restlaufzeit `-MM:SS`), D-Pad-Fokus inkl. 15-Sekunden-Schritten auf Android TV (`◀ 15s ▶`) sowie das In-Player-Weiterschauen-Banner (`VodResumeNoticeBanner`: „Fortgesetzt ab …“ mit 1-Klick-„Von vorne“-Aktion und Schließen-Button).
  - **Haupt-Player `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt`:** Integration von `VodPlaybackSeekBar` und `VodResumeNoticeBanner` in **allen drei Ansichten** (Vollbild-OSD, angedockter Querformat-/TV-Mini-Player inkl. neuer `-10s/+10s`-Buttons und angedockter Hochformat-Mini-Player) für Filme, Serien und Offline-Downloads. OSD-Auto-Hide pausiert automatisch beim Ziehen; D-Pad Links/Rechts im ausgeblendeten Vollbild-OSD spult und blendet die Zeitleiste sofort ein; abgesicherter einmaliger `STATE_READY`-Fallback-Seek sorgt für zuverlässiges Fortsetzen bei HLS-/MP4-Hostern; jeder Seek speichert sofort den neuen Weiterschauen-Zeitstempel.
  - **ViewModel, Favoriten & Strings (`KoolTvViewModel.kt`, `MainActivity.kt`, `strings.xml`):** Neuer Intent `RestartActiveVodFromBeginning` (setzt gespeicherten Fortschritt sauber zurück), `allUnfinishedVodProgress` sowie gebündelte **„Weiterschauen (Filme & Serien)“**-Sektion im Favoriten-Tab zusätzlich zu den bestehenden Bereichen in Filme & Serien.
- **Verifikation:** `compile_applet` fehlerfrei (`Build succeeded`).

### 2026-12-06 – EXTRAS / IPTV: Abstürze beim Kanal-Synchronisieren (Rücksprung ins Radio) behoben
- **Ursachen:** Beim Synchronisieren stürzte `IptvActivity` durch fünf zusammenwirkende Fehlerquellen ab, wodurch Android zurück in die darunterliegende `MainActivity` (Radio) sprang: (1) Doppelte Kanal-IDs in Mid-Sync-Batches (z. B. identische Xtream-`stream_id` über mehrere Kategorien) lösten in Compose `LazyVerticalGrid`/`LazyColumn` auf dem Main-Thread `IllegalArgumentException: Key "..." was already used` aus; (2) `DachMasterDatabase.findMatch()` las während `initFromAssets()` unsynchronisiert aus mutierten `LinkedHashMap`/`HashMap`-Strukturen (`ConcurrentModificationException`); (3) `MacPortalClient.tryGetAllChannels()` lud große Stalker-JSON-Antworten (30–150 MB) komplett per `body?.string()` in den RAM (`OutOfMemoryError`, von `catch (e: Exception)` nicht abgefangen) und ließ OkHttp-Responses ungeschlossen; (4) `MainViewModel.refreshPlaylist()` hatte keinen Single-Flight-Schutz gegen parallele Sync-Läufe, ließ M3U-Responses/Streams offen, fing keine `Throwable`/`OutOfMemoryError` ab und führte `finally`-DB-Aufrufe ungeschützt aus; (5) `loadChannelsForPlaylist()` hatte keinen Fallback bei `SQLiteBlobTooBigException`/`OutOfMemoryError` (CursorWindow-Limit).
- **Behoben in:**
  - `app/src/main/java/com/example/iptv/data/country/DachMasterDatabase.kt`: Lock-freier atomarer `IndexSnapshot`-Tausch (`@Volatile`) statt mutierender Maps.
  - `app/src/main/java/com/example/iptv/ui/navigation/AppNavigation.kt`, `MovieExplorer.kt`, `SeriesExplorer.kt`: Konsequente `distinctBy { it.id }`-Deduplizierung und garantiert eindeutige Header-Keys für alle Compose-Listen/Grids.
  - `app/src/main/java/com/example/iptv/data/parser/MacPortalClient.kt`: Neuer speicherbegrenzter `readBodySafely()`-Helper (max. 8 MB mit automatischem Fallback auf seitenweisen Genre-Sync), durchgängiges `.use {}`-Schließen aller OkHttp-Responses und `catch (e: Throwable)` mit `CancellationException`-Rethrow.
  - `app/src/main/java/com/example/iptv/data/parser/XtreamCodesClient.kt`: Batch-Deduplizierung, fehlertoleranter `writerJob`, `.use {}` für alle HTTP-Antworten und sauberes `CancellationException`-Rethrow.
  - `app/src/main/java/com/example/iptv/ui/viewmodel/MainViewModel.kt`, `PrioritizedSyncEngine.kt`, `ChannelDao.kt`: Single-Flight-Schutz (`refreshJob` + `refreshingPlaylistId`), `CoroutineExceptionHandler`, geschlossene HTTP-Responses/Streams, 500er-DB-Chunks, `Throwable`/OOM-Behandlung inkl. `runCatching`-geschütztem `finally` sowie sicherer Paging-Fallback in `loadChannelsForPlaylist()`.

### 2026-12-06 – LiveTV Kanalübersicht: Letzte Scroll-Position dauerhaft erhalten
- **Ursache:** `ChannelProgramList` (`ProgramGuideList.kt`) erzeugte einen eigenen, nicht gehoisteten `LazyGridState` innerhalb des `LazyVerticalGrid`, und `PlayerBrowseOverlayWindow` (`MainActivity.kt`, aktiv sobald ein Stream im Mini-Player läuft) teilte keinen Scroll-Zustand mit dem LiveTV-Haupttab. Beim Öffnen/Schließen des Overlays (z. B. Sender starten), beim Wechsel ins Vollbild, beim Drehen oder bei Tab-Wechseln sprang die LiveTV-Kanalübersicht daher stets auf Position 0 zurück.
- **Behoben in:** `app/src/main/java/com/example/ui/components/ProgramGuideList.kt` (`gridState: LazyGridState`-Parameter für `ChannelProgramList`) & `app/src/main/java/com/example/MainActivity.kt` (`liveTvGridState = rememberLazyGridState()` in `KoolTvRootScreen` oberhalb von Vollbild-Return und `PlayerBrowseOverlayWindow` gehoistet und gemeinsam für Haupt-Tab & Browse-Overlay verwendet).

### 2026-12-06 – LiveTV Smartphone-Querformat-Vollbild: Schwarze Ränder links/rechts entfernt
- **Ursache:** Im Vollbild-Player (`NexusPlayerSurface.kt`) startete `resizeMode` stets mit `RESIZE_MODE_FIT` (16:9-LiveTV auf modernen 19,5:9–21:9-Smartphones erzeugt breite schwarze Balken links & rechts), und `layoutInDisplayCutoutMode` war im Vollbild nicht explizit auf `ALWAYS`/`SHORT_EDGES` gesetzt (zusätzlicher schwarzer Rand im Kamera-Cutout-Bereich).
- **Behoben in:** `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt` – Im Smartphone-Querformat-Vollbild für LiveTV wechselt der Player automatisch auf randloses `RESIZE_MODE_FILL` (mit sofortigem `requestLayout()` und automatischer Rückkehr zu `RESIZE_MODE_FIT` im Hochformat, solange kein manueller Formatwechsel über das OSD gewählt wurde) und setzt `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` (API 30+) bzw. `SHORT_EDGES` (API 28–29) für echte Edge-to-Edge-Darstellung ohne schwarze Seitenränder.

### 2026-12-06 – EXTRAS / IPTV: Fenster „Playliste auswählen“ auf echtes Vollbild umgestellt
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/iptv/ui/components/TopBarSection.kt`: Den Modal-Dialog „Playliste auswählen“ von der zentrierten `430×460dp`-Karte (`heightIn(max = 230.dp)` für die Liste) auf eine vollflächige Vollbild-Ansicht (`fillMaxSize()`, `DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)`, `systemBarsPadding()` & `imePadding()`) umgestellt; die Playlisten-`LazyColumn` nutzt nun `weight(1f)` über die gesamte Bildschirmhöhe. Alle Aktionsbuttons (`Import-Assistent`, `+ MAC Portal`, `M3U / Xtream`, `Alle löschen`, `Foto-Assistent`), Suche, Bearbeiten/Löschen und `testTag`s blieben erhalten.

### 2026-12-04 – Bugfix: KSP `AWT-EventQueue-0` / `ApplicationManager.getApplication() is null`-Fehler behoben
- **Ursache:** Bekannter Upstream-Bug in Google KSP `2.3.5` (`google/ksp#2763`), bei dem der interne AWT-Thread in Headless-Build-Umgebungen eine `NullPointerException` auf `ksp.com.intellij.openapi.application.ApplicationManager.getApplication()` auslöste.
- **Behoben in:** `gradle/libs.versions.toml` (`googleDevtoolsKsp` von `2.3.5` auf Patch-Version `2.3.6` aktualisiert). Verifiziert per `gradle :app:kspDebugKotlin --rerun-tasks` (fehlerfrei, ohne AWT-Exception) und `compile_applet`.

### 2026-12-02 – Einstellungen: Änderbare LiveTV Server-URL ergänzt (ohne Veränderung an der Playermechanik)
- **Erledigte Aufgaben:**
  - **API & URL-Normalisierung (`KoolToApiClient.kt`):** `DEFAULT_LIVE_TV_BASE_URL` (`https://www.kool.to`), `normalizeLiveTvBaseUrl(...)` (ergänzt fehlendes `https://`, bereinigt Leerzeichen, abschließende `/` und ggf. mitkopierte `/mediahubmx-*.json`-Endpfade, prüft gültiges `http`/`https`-Schema + Host) sowie thread-sicheres `setCustomPrimaryLiveHost(...)`. `orderedLiveHosts()` priorisiert die eigene URL gemäß Option B immer an Position 1 mit automatischem Fallback auf die bisherigen Standard-Hosts bei Nicht-Erreichbarkeit.
  - **Domain & DataStore-Persistenz (`TvRepository.kt`, `TvUseCases.kt`, `TvRepositoryImpl.kt`):** Neues `liveTvBaseUrl: Flow<String>`, `setLiveTvBaseUrl(url: String?)` (DataStore-Schlüssel `live_tv_base_url`), `SetLiveTvBaseUrlUseCase` sowie automatische Synchronisation an `KoolToApiClient` vor Katalog-/Resolve-/Scan-Aufrufen.
  - **ViewModel & UI (`KoolTvViewModel.kt`, `SettingsView.kt`, `MainActivity.kt`, `strings.xml`):** Neuer Abschnitt **„LiveTV“** ganz oben unter *Einstellungen* (`testTag("settings_livetv_url_card")`, `settings_livetv_url_input`, `settings_livetv_url_save_button`, `settings_livetv_url_reset_button`, `settings_livetv_url_status`) mit aktiver URL-Anzeige, Validierungs-/Speicher-Feedback, **Speichern**-Button (inkl. sofortigem Neuladen der LiveTV-Senderliste) und **Standard**-Reset-Button. Playermechanik blieb vollständig unverändert.
- **Geänderte Dateien:** `KoolToApiClient.kt`, `TvRepository.kt`, `TvUseCases.kt`, `TvRepositoryImpl.kt`, `KoolTvViewModel.kt`, `SettingsView.kt`, `MainActivity.kt`, `strings.xml`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-12-02 – Filme & Serien: „Film / Serie fortsetzen“-Funktion (Continue Watching) integriert
- **Erledigte Aufgaben:**
  - **Domain & Persistenz (`TvModels.kt`, `TvRepository.kt`, `TvUseCases.kt`, `TvRepositoryImpl.kt`):** Neues Modell `VodWatchProgress` (für Filme & Serien-Episoden inkl. `SxxExx`, Fortschrittsanteil, Restlaufzeit, Zeitformatierung und Abschluss-Schwelle ab ≥ 92 % bzw. ≤ 45 s Restzeit; Mindestzeit 5 s) sowie `startPositionMs` an `PlayableStream`. Persistente JSON-Speicherung in DataStore (`VOD_WATCH_PROGRESS_JSON`, bis 60 Einträge) inkl. `SaveVodWatchProgressUseCase` und `RemoveVodWatchProgressUseCase`.
  - **Player-Tracking & Direkt-Fortsetzen (`KoolTvPlaybackService.kt`, `NexusPlayerSurface.kt`, `KoolTvViewModel.kt`, `MainActivity.kt`):** `KoolTvPlaybackEngine.prepareAndPlay` startet unvollständige VOD-Streams direkt an `startPositionMs` (`player.setMediaItem(item, startPositionMs)`); `NexusPlayerDock` meldet die VOD-Position periodisch alle 5 s, bei Pause, bei `STATE_ENDED`, bei `ON_PAUSE`/`onDispose` sowie direkt vor `stopPlayback` (Schließen, VLC-Handover, Exit). `KoolTvViewModel` setzt unvollständige Filme & Folgen automatisch fort, unterstützt explizites „Von vorn“ (`startFromBeginning = true`) und erhält die Position bei Mirror-Wechsel/Auto-Fallback.
  - **Hochkontrast-UI in Rot, Gelb & Schwarz (`VodContinueWatchingSection.kt`, `MoviesAndSeriesViews.kt`, `MainActivity.kt`, `strings.xml`):** Neue Bereiche **„Filme fortsetzen“** (Tab *Filme*) und **„Serien fortsetzen“** (Tab *Serien*) mit Fortschrittsbalken, Zeitstempel, Restlaufzeit, `SxxExx`-Badge, 1-Klick-Fortsetzen und Entfernen-Aktion (`X`); gelbe Fortschrittsbalken & Fortsetzen-Buttons auf `VodMovieCard`, `VodSeriesCard` (inkl. Favoriten) sowie prominente Fortsetzen-/„Von vorn“-Karten in `MovieDetailBottomSheet` und `SeriesDetailBottomSheet` (inkl. automatischer Vorauswahl der zuletzt gesehenen Staffel und Episoden-Fortschritt).
- **Neue Dateien:** `app/src/main/java/com/example/ui/components/VodContinueWatchingSection.kt`.
- **Geänderte Dateien:** `TvModels.kt`, `TvRepository.kt`, `TvUseCases.kt`, `TvRepositoryImpl.kt`, `KoolTvPlaybackService.kt`, `NexusPlayerSurface.kt`, `KoolTvViewModel.kt`, `MoviesAndSeriesViews.kt`, `MainActivity.kt`, `strings.xml`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-12-02 – Farbschema app-weit auf Hochkontrast Rot, Gelb & Schwarz (Diablos Edition) umgestellt
- **Erledigte Aufgaben:**
  - **Haupt-App (`ui/theme/Color.kt`, `ui/theme/Theme.kt`, `MainActivity.kt`, `MoviesAndSeriesViews.kt`, `RadioExplorer.kt`, `UniversalCastSheet.kt`, `res/values/colors.xml`):** Tiefschwarze & neutrale Carbon-Flächen ohne Violettstich (`#050505`, `#0E0E0E`, `#161616`, `#222222`, Trennlinie `#3E3832`), kräftiges **Signalrot** (`#D41122` / `#FF3B30` / `#FF6B57`, 5,4:1 mit Weiß), leuchtendes **Signalgelb** (`#FFD000`, 14,3:1 mit Schwarz / 12,8:1 auf Schwarz) sowie hochkontrastreiche Schriftfarben (`#FFFFFF` / `#E2E2E2` / `#B5B0A8`). Aktive Bottom-Nav- und TV-Rail-Tabs nutzen roten Rahmen-/Container-Akzent mit gelbem Icon & Label für maximale Erkennbarkeit.
  - **IPTV-Suite (`iptv/ui/theme/Color.kt`, `Theme.kt`, `VodContinueWatchingScreen.kt`, `PlaylistImportAssistantDialog.kt`, `RecordingTimerAndDownloadManagerDialogs.kt`):** Durchgängige Umstellung auf Tiefschwarz, Signalgelb (`#FFD000` mit schwarzer Schrift) und Signalrot (`#D41122` / `#E51926` mit weißer Schrift) ohne off-palette Violett-/Blautöne.
  - **Android TV Light (`tvlight/ui/theme/Color.kt`, `Theme.kt`, `TvLightActivity.kt`, `TvComponents.kt`, `TvExoPlayerView.kt`, `TvEpgScreen.kt`, `TvLightScreens.kt`) & Web Cast (`CastLanMediaServer.kt`):** Standard- und Ultra-Kontrast-Theme sowie alle verbliebenen hartcodierten Charcoal-/Violett-Hexwerte und der HTML5-Web-Cast-Empfänger auf reines Schwarz, Signalgelb und Signalrot umgestellt.
- **Geänderte Dateien:** `ui/theme/Color.kt`, `ui/theme/Theme.kt`, `iptv/ui/theme/Color.kt`, `iptv/ui/theme/Theme.kt`, `tvlight/ui/theme/Color.kt`, `tvlight/ui/theme/Theme.kt`, `res/values/colors.xml`, `MainActivity.kt`, `UniversalCastSheet.kt`, `MoviesAndSeriesViews.kt`, `RadioExplorer.kt`, `CastLanMediaServer.kt`, `VodContinueWatchingScreen.kt`, `PlaylistImportAssistantDialog.kt`, `RecordingTimerAndDownloadManagerDialogs.kt`, `TvLightActivity.kt`, `TvComponents.kt`, `TvExoPlayerView.kt`, `TvEpgScreen.kt`, `TvLightScreens.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-12-01 – Radio-Autostart beim App-Start (ROCK ANTENNE Deutschrock)
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/data/radio/RadioStationDao.kt` & `RadioBrowserRepository.kt`: Persistente Einstellung `radioAutostartEnabled` (Standard: `true` in `radio_browser_prefs`) sowie 3-stufige Sender-Auflösung `resolveAutostartDeutschrockStation()` (1. Lokal-DB `findByNameLike`, 2. kurzer `radio-browser.info`-Online-Lookup mit 3,5s-Timeout, 3. direkter offizieller Fallback `https://stream.rockantenne.de/deutschrock/stream/mp3`, DE, Deutschrock).
  - `app/src/main/java/com/example/presentation/KoolTvViewModel.kt`: Automatischer Start nach entsperrtem Installations-PIN (einmalig pro App-Start) mit Wechsel in den **Radio-Tab**, Hintergrund-Sync (`ensureInitialSyncIfEmpty()`), direkter Wiedergabe im integrierten **NexusPlayer** (kein ungefragter VLC-Start), Offline-Nachstart bei Netz-Wiederkehr sowie `userInteractedWithPlayback`-Schutz gegen Unterbrechung manueller Nutzeraktionen.
  - `app/src/main/java/com/example/ui/components/SettingsView.kt`, `MainActivity.kt` & `strings.xml`: Neue Einstellungs-Kachel **„Radio-Autostart beim App-Start“** (`testTag("settings_radio_autostart_card")`, `testTag("settings_radio_autostart_switch")`) in *Einstellungen → Wiedergabe*.
- **Geänderte Dateien:** `RadioStationDao.kt`, `RadioBrowserRepository.kt`, `KoolTvViewModel.kt`, `SettingsView.kt`, `MainActivity.kt`, `strings.xml`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-12-01 – Bugfix: `AudioSink.UnexpectedDiscontinuityException` (`MediaCodecAudioRenderer: Audio sink error`) behoben
- **Ursache:** Bei Live-TV-, HLS- und Webradio-Streams traten durch unmarkierte Segment-/PTS-Zeitsprünge (z. B. ~10 s ohne `#EXT-X-DISCONTINUITY`) im Standard-`DefaultAudioSink.handleBuffer` `AudioSink.UnexpectedDiscontinuityException`-Fehler in `MediaCodecAudioRenderer` auf.
- **Behoben in:**
  - `app/src/main/java/com/example/player/ResilientAudioRenderersFactory.kt` (neu): `ResilientRenderersFactory` & `ResilientDiscontinuityAudioSink` (auf Basis von `ForwardingAudioSink`), die PTS-Sprünge (> 150 ms) proaktiv erkennen, `handleDiscontinuity()` zur nahtlosen Neusynchronisation auslösen, verbleibende `UnexpectedDiscontinuityException`-Ausnahmen abfangen und sauber wiederholen sowie `onAudioSinkError` dafür entkoppeln.
  - Eingebunden in alle drei ExoPlayer-Instanzen: `KoolTvPlaybackService.kt`, `TvMediaPlaybackService.kt` und `iptv/data/player/PlayerManager.kt`.

### 2026-12-01 – Installationspfad für Parallel-Installation geändert (`iptv.kool666.badgers`, `KoolTV Badgers`)
- **Erledigte Aufgaben:**
  - `applicationId` in `app/build.gradle.kts` von `iptv.kool666.uwvogj` auf **`iptv.kool666.badgers`** umgestellt (`namespace = "com.example"`, `versionName = "V.6.66"`, `versionCode = 666` sowie `signingConfigs` unverändert).
  - App-Namen zur klaren Unterscheidung neben der regulären App synchron auf **`KoolTV Badgers`** gesetzt (`app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`).
  - Parallel-Konfliktprüfung durchgeführt: `FileProvider` (`${applicationId}.fileprovider`), lokale Proxy-Server (`ServerSocket(0)` / dynamische Port-Auswahl) und explizite Service-Intents laufen vollständig isoliert; öffentliche Aufnahme-/Download-Ordner blieben unverändert.
- **Geänderte Dateien:** `app/build.gradle.kts`, `app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-12-01 – Neues Badgers-Logo (Android App-Icon & Android-TV-Banner) + fliegendes Badgers-Overlay im Radio-Player
- **Erledigte Aufgaben:**
  - **Android App-Icon (Adaptive + alle Raster-Dichten):** Aus `public/assets/aistudio/logo_43c3c8af.jpg` das zentrierte Vordergrund-Asset `app/src/main/res/drawable/ic_launcher_badgers_fg.png` (512×512 auf `#000000`) erzeugt, `ic_launcher_foreground.xml` (66dp Safe-Zone) & `ic_launcher_background.xml` (`#000000`) aktualisiert sowie alle 5 `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}`-Dichten (`ic_launcher.png` und kreismaskiertes `ic_launcher_round.png`) neu generiert. Das In-App-Kopfleisten-Logo (`kooltv_mega_logo.png`) blieb gemäß Vorgabe unverändert.
  - **Android-TV-Favoritenbanner (16:9 Option B):** Alle 6 `tv_banner.png`-Dichten (`drawable` + `mdpi` bis `xxxhdpi`, 160×90 bis 640×360 px) neu gestaltet: transparent freigestelltes Badgers-Emblem links, vertikaler & unterer *Cinema-Crimson*-Akzent (`#E5092F`), Outfit-Schriftzug „KoolTV MeGa6“ & „BADGERS EDITION“ rechts auf tiefschwarzem Hintergrund mit dezenter dunkelroter Vignette.
  - **Fliegendes Badgers-Logo im Radio-Player (`app/src/main/java/com/example/ui/components/RadioBadgersOverlay.kt` + `NexusPlayerSurface.kt`):**
    - Transparent freigestelltes weißes Badgers-Emblem (`app/src/main/res/drawable/radio_badgers_logo.png`) ohne schwarzes Rechteck und ohne Rand-Artefakte.
    - `RadioBadgersOverlay` (`testTag("radio_badgers_floating_logo")`): passt sich über `BoxWithConstraints` dynamisch an den angedockten und Vollbild-Radio-Player an, gleitet langsam per `withFrameNanos` + `graphicsLayer` (rekompositionsfrei) über Senderlogo/Anzeige und prallt weich an allen vier Rändern ab.
    - Play/Pause-gekoppelt (`isPlaying`): pausiert sanft an Ort und Stelle bei Pause; dezenter *Cinema-Crimson*-Glow hinter dem Emblem; blockiert weder Touch noch D-Pad.
    - `rememberOledRadioDriftProvider` in `RadioPlayerVisualizerCanvas`: minimaler OLED-/TV-Einbrennschutz-Drift für den zentralen Sender- & Songtitel-Block im Vollbild-Radio-Modus (bei erhaltenem Senderlogo). Die 1-zeilige Android-TV-Slim-Radio-Leiste beim Browsen blieb unverändert.
- **Neue Dateien:** `app/src/main/java/com/example/ui/components/RadioBadgersOverlay.kt`, `app/src/main/res/drawable/ic_launcher_badgers_fg.png`, `app/src/main/res/drawable/radio_badgers_logo.png`.
- **Geänderte Dateien:** `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/drawable/ic_launcher_background.xml`, `app/src/main/res/mipmap-*/ic_launcher*.png`, `app/src/main/res/drawable*/tv_banner.png`, `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-29 – Alle Video-Aufnahmen app-weit auf echtes MPEG-4 (`.mp4`) statt TS-Stream umgestellt
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/data/media/TsToMp4Remuxer.kt` (neu) & `androidx.media3:media3-muxer:1.5.1` (`gradle/libs.versions.toml`, `app/build.gradle.kts`): Verlustfreier, schneller Stream-Copy-Remuxer (`TsExtractor` → `Mp4Muxer` mit Fast-Start `moov`-vor-`mdat` und Android-`MediaExtractor`/`MediaMuxer`-Fallback sowie direktem Fast-Path für bereits vorliegende ISO-BMFF-MP4/fMP4-Streams). Wandelt MPEG-TS-Rohdaten zuverlässig in echte, standardkonforme `.mp4`-Container (`ftyp`/`moov`/`mdat`) um.
  - **KoolTV MeGa6 Haupt-App (`app/src/main/java/com/example/data/repository/DownloadManagerRepositoryImpl.kt`)**: Live-TV-Aufnahmen (`toggleLiveRecording`) und HLS-/TS-VOD-Downloads (`executeSequentialDownloadItem`, `downloadProgressiveVod`, `guessVideoExtension`) speichern nicht mehr als `.ts` (`video/mp2t`), sondern zwischenpuffern in `cacheDir` und remuxen beim Beenden verlustfrei zu echtem `.mp4` (`video/mp4`).
  - **EXTRAS / Android TV Light (`app/src/main/java/com/example/tvlight/data/recorder/TvStreamRecorder.kt`)**: Live-HLS-Aufnahmen werden nicht mehr als rohe TS-Segmente unter `.mp4`-Endung geschrieben, sondern beim Stoppen via `TsToMp4Remuxer` verlustfrei in echtes `.mp4` (`Download/MaDIPTV/`) finalisiert.
  - **EXTRAS / IPTV (`StreamRecorderHelper.kt`, `LiveRecordingDataSource.kt`, `DownloadStorageHelper.kt`, `IptvDownloadService.kt`, `iptv/ui/viewmodel/MainViewModel.kt`)**: Direkt-/HLS-/Timer-Aufnahmen (`StreamRecorderHelper`), parallele ExoPlayer-Mitschnitte (`LiveRecordingSink`, asynchron auf `Dispatchers.IO` finalisiert) und `.ts`-VOD-Downloads remuxen verlustfrei zu echtem `.mp4` (`Download/MaDIPTVPublic/`); MediaScanner nutzt ausschließlich `video/mp4`.
  - **Keine weiteren Veränderungen** an UI, Menüs, Einstellungen oder Radio-Audioaufnahmen.
- **Verifikation:** `compile_applet` fehlerfrei (`Build succeeded`), `TsToMp4RemuxerTest` (H.264 + AAC MPEG-TS → verifiziertes ISO-BMFF-MP4 mit `ftyp`/`moov`/`mdat`/`avc1`/`mp4a`) per `gradle :app:testDebugUnitTest --tests "com.example.TsToMp4RemuxerTest"` bestanden (`BUILD SUCCESSFUL`); `DownloadManagerRobolectricTest.kt` auf `.mp4` aktualisiert.

### 2026-11-26 – Installations-PIN von `1971` auf `197119711971` geändert (übrige PIN-Abfragen unverändert)
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/domain/usecase/TvUseCases.kt`: `VerifyInstallationPinUseCase.VALID_INSTALLATION_PIN` von `"1971"` auf `"197119711971"` (12-stellig, passend zu `MAX_PIN_FIELD_LENGTH = 12`) umgestellt.
  - Alle übrigen PIN-Abfragen (u. a. IPTV-Einstellungen, Playlisten-Bearbeitung, Backup/Restore, Kinderschutz) blieben unverändert.
  - Unit-/Robolectric-Tests in `app/src/test/java/com/example/ExampleUnitTest.kt` und `app/src/test/java/com/example/ExampleRobolectricTest.kt` auf den neuen Installations-PIN aktualisiert.

### 2026-11-26 – EXTRAS / Android TV Light: Vollständige Universal-Cast-Integration (alle 7 Cast-Funktionen)
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/tvlight/TvLightActivity.kt`: `UniversalCastManager` und `UniversalCastSheet` in `AndroidTvLightApp` eingebunden; neuer Stream-Mapper `buildTvLightPlayableStream(uiState)` übersetzt den aktuell laufenden Live-TV-Sender (Deutsches TV, Österreich TV, DE TV2, TV3, EPG inkl. HTTP-Headers `Referer: https://www.2ix2.com/` & Browser-`User-Agent` sowie Ersatz-Streams) oder eine laufende MP4-Aufnahme (`RecordedVideoItem`) in einen `PlayableStream` für den lokalen `CastLanMediaServer`-Proxy.
  - **Automatische Kanalwechsel-Synchronisation:** `LaunchedEffect` in `TvLightActivity` überträgt jeden Sender- oder Aufnahmewechsel während einer aktiven Cast-Sitzung automatisch via `UniversalCastManager.updateActiveStreamIfCasting(context, activePlayableStream)` an das verbundene TV-/Empfängergerät.
  - **Drei prominente, ohne Scrollen erreichbare Cast-Zugänge in TV Light:**
    1. **TopBar (`TvCompactTopBar`, `testTag("header_cast_button")`)**: 1-Klick-Cast-Button mit Live-Verbindungsstatus (`CAST` vs. `CAST: <Gerätename>`) sofort oben im Hauptbildschirm sichtbar.
    2. **ExoPlayer OSD (`TvExoPlayerView`, `testTag("exo_cast_top_button")` & `testTag("exo_cast_chip_button")`)**: Cast-Icon oben rechts im Player-Header sowie als prominenter `TV Cast`-Chip direkt neben dem Vollbild-Button in der unteren Player-Leiste (sowohl im angedockten Player als auch im Vollbild).
    3. **Sektion TV-Steuerung (`RemoteAndSettingsSectionContent`, `testTag("setting_universal_cast_card")`)**: Eigene Universal-TV-Cast-Steuerkarte zum Verbinden, Steuern und Trennen aller 7 Cast-Technologien (**Google Cast / Chromecast**, **DLNA / UPnP**, **Roku**, **Apple AirPlay**, **Kodi**, **Web Cast** mit lokalem LAN-HTML5-Empfänger inkl. Link-Kopieren/Teilen und **Miracast** sowie **manuelle IP/Port-Direktverbindung** und **Remote-Steuerung** für Play/Pause, ±10s Spulen, Lautstärke).
  - `app/src/main/java/com/example/cast/UniversalCastManager.kt`: `pauseLocalExoPlayer()`, `resumeLocalExoPlayerIfLoaded()` und Miracast-Transportsteuerung um `TvPlayerManager.currentPlayerOrNull()` erweitert, sodass der lokale TV-Light-ExoPlayer beim Starten einer Cast-Übertragung automatisch pausiert und beim Trennen fortgesetzt wird.
- **Verifikation:** `compile_applet` fehlerfrei abgeschlossen (`Build succeeded`).

### 2026-11-26 – IPTV Länderselektor geprüft, auf DE/AT/CH (Adult aus) umgestellt & alle 31 Selektoren getestet
- **Erledigte Aufgaben:**
  - **Standard strikt nur `DE`, `AT`, `CH` aktiv – `ADULT` ausgeschaltet:** `MainViewModel.getDefaultDisabledCountries()` und `disableAllCountries()` auf `DE, AT, CH` (ohne `ADULT`) begrenzt, Prefs-Key auf `disabled_countries_v7` migriert (schaltet `ADULT` auch bei bestehenden Installationen aus), `IptvCategoryPrioritizer.PRIORITY_COUNTRY_CODES` & `ProviderCategoryEngine.PRIORITY_COUNTRIES` auf `DE, AT, CH` bereinigt; in `CountrySelectorDialog` den dauerhaften `ADULT`-Schnellwahl-Chip entfernt, das `DACH`-Badge korrekt auf `DE/AT/CH` (`rank <= 3`) begrenzt und `ADULT` ans Listenende verschoben (bei Bedarf weiterhin manuell einschaltbar).
  - **Korrekte Selektion & Kollisionsschutz (`ChannelFilterEngine`, `ContentClassifier`, `CountrySummary`, `MainViewModel`, `TopBarSection`):**
    - Präfix-Kollisionen behoben (`DE` matcht nicht mehr `DENMARK`, `CH` nicht `CHINA`/`CHILE`, `AT` nicht `ATLAS`, `UK` nicht `UKRAINE`, `US` nicht `USER`).
    - Präfixierte Adult-Gruppen (z. B. `DE: ADULT 18+`, `DE: XXX Erotik`, `US: ADULT 18+`) werden strikt als `ADULT` klassifiziert und bei ausgeschaltetem Adult in Live-TV, Filmen, Serien, Radio, Favoriten, Suche und Kategorien zuverlässig ausgeblendet.
    - Einheitliches `ChannelFilterEngine.matchesCountrySelection()` auch für **Filme**, **Serien** und **Radio** integriert (inkl. Alias-Mapping `UK/GB`, `ALB/AL`, `EXYU/SRB/…`, `PT/BR`, `SE/NO/DK/FI`, `CZ/SK`).
    - State-Bugs behoben: `setSelectedCategory("ALLE"/"FAVORITEN"/"SPORT")` setzt `_selectedCountryCode` sauber zurück, `SPORT` wirft deutsche Sportkanäle nicht mehr raus, Deaktivieren eines aktiven Landes springt sauber auf `ALLE` zurück, `enableAllCountries()`/`selectCountry()` laden große Kataloge inkl. DB-Aliasen nach, `CountrySummary` trennt `ADULT` & `OTHER` sauber und `TopBarSection` zählt aktive Länder exakt.
- **Verifikation:**
  - Neue Test-Suite `app/src/test/java/com/example/iptv/IptvCountrySelectorTest.kt` (8 Testfälle, deckt alle 31 bekannten Länderselektoren, DACH-Standard mit Adult-Aus, Präfix-Kollisionsschutz, Filme/Serien/Radio, Sport, `CountrySummary` & `buildCountryFolders` ab) per `gradle :app:testDebugUnitTest --tests "com.example.iptv.IptvCountrySelectorTest"` erfolgreich durchlaufen (`8/8 passed`).

### 2026-11-26 – IPTV Performance-Turbo: Live-TV-First DACH-Sync (DE → AT/CH), separater Filme-/Serien-Sync & Room-DB v18
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/iptv/data/sync/SyncContentScope.kt` (neu): Typ-Scope (`LIVE_ONLY`, `MOVIES_ONLY`, `SERIES_ONLY`, `ALL`) und strikte DACH-Wellen-Priorisierung (`DachSyncPriority`: Standard-Länder exklusiv `DE`, `AT`, `CH`; Welle 1 = `DE` / `(DE)` / `DE:`, Welle 2 = `AT`/`CH`; alle weiteren Länder nur noch auf Abruf über den Länderselektor).
  - `app/src/main/java/com/example/iptv/data/model/PlaylistModels.kt`, `data/local/AppDatabase.kt`, `data/local/ChannelDao.kt`: 24 redundante SQLite-Indizes auf `channels` auf **6 scharfe Composite-Indizes** reduziert, verlustfreie Room-Migration `MIGRATION_17_18` (`version = 18`), PRAGMA-Performance-Callback (`WAL`, `synchronous=NORMAL`, `cache_size`, `mmap_size`, `temp_store=MEMORY`) auf Haupt- und Fallback-Builder, `PRAGMA optimize` nach jedem Sync sowie typ-isolierte `DELETE`-/`COUNT`-Queries (`deleteLiveChannelsByPlaylist`, `deleteMoviesByPlaylist`, `deleteSeriesByPlaylist`, `getChannelCountByPlaylistAndType`), damit Live-TV-, Filme- und Serien-Sync sich gegenseitig nicht mehr überschreiben.
  - `app/src/main/java/com/example/iptv/data/parser/XtreamCodesClient.kt`, `MacPortalClient.kt`, `M3UParser.kt`, `data/sync/PrioritizedSyncEngine.kt`:
    - Strikte 2-Wellen-Ausführung (**Welle 1 `DE`** kanonisch vorsortiert und sofort in DB + UI ausgespielt → **Welle 2 `AT`/`CH`**), kein automatischer `ADULT`- oder Auslands-Vorab-Sync mehr.
    - Nicht-blockierender **Coroutine-`Channel`-Pipeline-DB-Writer** (entkoppelt SQLite-Batch-Inserts von HTTP-Downloads außerhalb des `bufferMutex`), Per-Sync-**Kategorie-Klassifikations-Cache** (`CachedXtreamCategoryMeta` / `CachedM3uGroupMeta`), kategorie-gezielter DE-Fast-Path für Xtream VOD/Serien sowie Behebung des bestehenden `dachChannels`-Clear-Bugs in `M3UParser`.
  - `app/src/main/java/com/example/iptv/ui/viewmodel/MainViewModel.kt`: `refreshPlaylist()` auf schnellen Live-TV-Only-Sync (DE → AT/CH) umgestellt; neue On-Demand-Sync-Flows `syncMoviesForActivePlaylist` & `syncSeriesForActivePlaylist` (inkl. `isSyncingMovies` / `isSyncingSeries`) mit automatischem Erst-Sync beim Klick auf den **Filme**- bzw. **Serien**-Tab (wenn lokal `0` Einträge vorhanden); Tab-fokussiertes Filtern in `computeFilteredChannels()` (kein unnötiges Hintergrund-Sortieren von Filmen/Serien während Live-TV-Browsing/-Sync).
  - `app/src/main/java/com/example/iptv/ui/components/MovieExplorer.kt`, `SeriesExplorer.kt`, `ui/navigation/AppNavigation.kt`: Eigene **Extra-Sync-Buttons** in der Filme- (`iptv_sync_movies_button`, `iptv_sync_movies_empty_button`) und Serien-Ansicht (`iptv_sync_series_button`, `iptv_sync_series_empty_button`) mit Lade-Indikator.
- **Verifikation & Behobene Fehler:**
  - Kotlin-Typinferenz für nullable `vodDeferred`/`seriesDeferred` in `MacPortalClient.kt` explizit als `Deferred<List<ChannelItem>>?` typisiert; `compile_applet` (inkl. KSP Room v18 Schema-Generierung) fehlerfrei bestanden.

### 2026-11-25 – Neues Feature IPTV: Foto-, Screenshot- & Kamera-Assistent für M3U / Xtream / MAC Stalker (On-Device OCR + QR)
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/iptv/data/parser/PlaylistPhotoOcrEngine.kt` (neu): 100 % lokale On-Device-Texterkennung (Google ML Kit Text Recognition `16.0.1`) + QR-/Barcode-Erkennung (`17.3.0`) für Kamera-Fotos und Galerie-/Screenshot-Stapel (1–10 Bilder), inkl. IPTV-OCR-Autokorrektur (URL-Schemas/Leerzeichen/Zeilenumbrüche, MAC-Adressen `00:1A:79` inkl. `O`/`0`- & `I`/`1`-Korrektur) und `FileProvider`-Temp-Foto-Verwaltung.
  - `app/src/main/java/com/example/iptv/ui/components/PlaylistImportAssistantDialog.kt`: Um `initialTab` und neuen Tab **„📷 Foto / Kamera“** erweitert – Kamera-Aufnahme (`TakePicture` + Laufzeitabfrage `CAMERA` „Bei Nutzung der App“ auf Geräten mit Kamera-Hardware; auf Android TV ohne Kamera ausgeblendet), berechtigungsfreier Mehrfach-Android-Photo-Picker (`PickMultipleVisualMedia(10)` ohne `READ_MEDIA_IMAGES`) sowie editierbare OCR-/QR-Textvorschau vor dem Übernehmen in die bestehende Kandidatenliste.
  - `app/src/main/java/com/example/iptv/ui/components/TopBarSection.kt` & `AppNavigation.kt`: Direkte Schaltfläche **„📷 Foto-Assistent (Kamera / Galerie / QR)“** (`testTag("playlist_selector_photo_assistant_button")`) auf der Kachel **„Playliste auswählen“** ergänzt (öffnet den Import-Assistenten direkt im Foto-/Kamera-Tab).
  - `app/src/main/AndroidManifest.xml`, `gradle/libs.versions.toml`, `app/build.gradle.kts`: `CAMERA`-Berechtigung, optionale Kamera-Hardware-Features (`required="false"`) sowie ML-Kit-Abhängigkeiten ergänzt.

### 2026-11-25 – Bugfix IPTV: Video-Downloads laufen beim Minimieren der App zuverlässig im Hintergrund weiter (`IptvDownloadService`)
- **Ursache:** IPTV-VOD-Downloads (`enqueueVodDownloads` / `triggerVodQueueWorker`) liefen bisher ausschließlich als Coroutine im Activity-gebundenen `MainViewModel.viewModelScope` ohne Foreground-Service, ohne `WakeLock`/`WifiLock` und ohne HTTP-`Range`-Wiederaufnahme. Beim Minimieren der App, Sperren des Bildschirms oder Verlassen von `IptvActivity` drosselte bzw. beendete Android Netzwerk-Sockets/Prozess oder brach den `viewModelScope` ab; zudem wurde auf Android 10+ `actualTargetFile.length()` vor `outputStream.close()` geprüft.
- **Behoben in:**
  - `app/src/main/java/com/example/iptv/service/IptvDownloadService.kt` (neu): Dedizierter Google-Play-konformer `dataSync`-Foreground-Service (`FOREGROUND_SERVICE_TYPE_DATA_SYNC` inkl. Android-14/15/16-`onTimeout()`-Schutz) mit `PARTIAL_WAKE_LOCK`, `WifiLock`, laufender Fortschritts-Benachrichtigung samt **Abbrechen**-Aktion, dediziertem `OkHttpClient` (30s/60s Timeouts), automatischem Reconnect + HTTP-`Range`-Fortsetzen (bis zu 4 Wiederholungsversuche bei kurzzeitigem Netzwechsel) sowie sauberem `close()` vor Abschlussprüfung.
  - `app/src/main/AndroidManifest.xml`: `FOREGROUND_SERVICE_DATA_SYNC`-Berechtigung und `<service android:name=".iptv.service.IptvDownloadService" android:foregroundServiceType="dataSync" />` ergänzt.
  - `app/src/main/java/com/example/iptv/ui/viewmodel/MainViewModel.kt`: VOD-Download-Warteschlange, Metadaten-Übergabe, Status-Meldungen und Abbruch/Löschen an `IptvDownloadService` angebunden; aktive `DOWNLOADING`/`QUEUED`/`RECORDING`-Einträge beim Start vor der Dummy-Bereinigung geschützt.

### 2026-11-25 – Dauerhafte Scroll- & Browse-Positionserhaltung in allen Modulen (IPTV, KoolTV MeGa6 & Android TV Light)
- **Erledigte Aufgaben:**
  - `app/src/main/java/com/example/iptv/ui/navigation/AppNavigation.kt`: `rememberSaveableStateHolder()` für den Browse-Baum (`iptv_browse_shell`) sowie pro `MainTab` (`iptv_tab_*`) ergänzt, `liveLayoutMode` (Grid/Komfort/Kompakt) via `rememberSaveable` gespeichert und `liveGridState`/`liveListState` gehoistet.
  - `app/src/main/java/com/example/iptv/ui/components/MovieExplorer.kt`: `selectedLanguageFilter` & `selectedCategoryFolder` via `rememberSaveable` erhalten und `moviesGridState` gehoistet.
  - `app/src/main/java/com/example/iptv/ui/components/SeriesExplorer.kt`: Such-/Filter-States, `selectedSeriesId` & `selectedSeasonNumber` via `rememberSaveable` erhalten sowie `seriesGridState` (Übersicht) und `detailListState` (Episodenliste) gehoistet.
  - `app/src/main/java/com/example/MainActivity.kt`: `rememberSaveableStateHolder()` für den Haupt-Browse-Baum (`kooltv_main_shell`) sowie pro `NavigationTab` (`kooltv_tab_*`) über dem Vollbild-Player-Return und Browse-Overlay ergänzt.
  - `app/src/main/java/com/example/tvlight/TvLightActivity.kt`: `rememberSaveableStateHolder()` für die Hauptansicht (`tvlight_main_shell`) und alle 10 `TvSection`-Bereiche (`tvlight_section_*`) über dem Vollbild-Player/Ambient-Branch ergänzt.
  - **Dauerhafte Nutzervorgabe** in Sektion 1 & `FUNKTIONSUEBERSICHT.md` verankert.

### 2026-11-25 – Bugfix IPTV: Speicherpfad auf `Download/MaDIPTVPublic/` korrigiert & Schreibrechte repariert
- **Ursache:** `DownloadStorageHelper` prüfte auf Android 11+ `Environment.isExternalStorageManager()` und öffnete `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` (ohne Play-unzulässiges `MANAGE_EXTERNAL_STORAGE` im Manifest wirkungslos), aktualisierte den UI-Status in `SettingsView` nie per `ON_RESUME`, schrieb mangels MediaStore-Integration nicht direkt nach `Download/MaDIPTVPublic/` und zeigte überall den falschen Pfadnamen `Downloads/MaDIPTVPublic` bzw. `Downloads/IPTV`.
- **Behoben in:**
  - `app/src/main/java/com/example/iptv/data/storage/DownloadStorageHelper.kt`: Einheitlicher Pfad `Download/MaDIPTVPublic/` (`DISPLAY_FOLDER_PATH`), natives Play-konformes Schreiben direkt nach `/storage/emulated/0/Download/MaDIPTVPublic/` via `MediaStore.Downloads` auf Android 10+ (API 29+), optionale persistente SAF-Ordnerfreigabe (`saveSafTreeUri`/`getPersistedSafTreeUri`), `WRITE_EXTERNAL_STORAGE`-Unterstützung für Android ≤ 9 sowie MediaStore-Löschung (`deleteFile(context, filePath)`).
  - `app/src/main/java/com/example/iptv/ui/components/SettingsView.kt`: Reaktiver Berechtigungsstatus mit `Lifecycle.Event.ON_RESUME`, funktionierender Compose-`RequestPermission`-Launcher (Android ≤ 9) und `OpenDocumentTree`-SAF-Ordnerpicker (Android 10+, inkl. Fallback-Hinweis auf Android TV) sowie korrigierte Pfadtexte `Download/MaDIPTVPublic/`.
  - `app/src/main/AndroidManifest.xml`: Legacy-`WRITE_EXTERNAL_STORAGE` strikt begrenzt auf `android:maxSdkVersion="28"`.
  - `app/src/main/java/com/example/iptv/ui/components/NexusPlayerView.kt`, `RecordingTimerAndDownloadManagerDialogs.kt`, `data/radio/RadioStreamRecorder.kt`, `ui/viewmodel/MainViewModel.kt`: Alle Pfad-Anzeigen einheitlich auf `Download/MaDIPTVPublic/` korrigiert.

### 2026-11-25 – Smartphone Auto-Vollbild beim Drehen ins Querformat (KoolTV, IPTV & TV Light)
- **Erledigte Aufgaben:**
  - Gemeinsamen Compose-Helper `PhoneLandscapeAutoFullscreenEffect` & `PhoneLandscapeFullscreenController` (`app/src/main/java/com/example/ui/components/PhoneOrientationFullscreenEffect.kt`) erstellt: wechselt auf Smartphones (`!isTvDevice && smallestScreenWidthDp < 600`, Display aktiv) bei laufenden Videos/LiveTV/Filmen/Serien (kein Radio) beim Drehen ins Querformat automatisch ins Vollbild, **bleibt beim Zurückdrehen ins Hochformat im Vollbild** bis zum manuellen Beenden und respektiert manuelles Vollbild-Verlassen im Querformat ohne Rücksprung.
  - `MainActivity.kt` & `NexusPlayerSurface.kt`: Auto-Vollbild-Effekt integriert und redundanten `validateAndPrepare`-Roundtrip beim Übergang Dock ↔ Vollbild für bereits laufende Streams (`isAlreadyReadySameStream && validationNonce == 0`) übersprungen für nahtloses, ruckelfreies Umschalten ohne Buffering.
  - `TvLightActivity.kt`: Querformat-Automatik auf denselben Controller umgestellt (nur Smartphone & aktiver Sender, beim Zurückdrehen im Vollbild bleiben, manuelles Beenden im Querformat jederzeit möglich).
  - `iptv/ui/components/NexusPlayerView.kt`: `DisposableEffect`-Flackern der Systemleisten beim Drehen beseitigt und immersiven Vollbild-Modus für IPTV-Videos nach Querformat-Drehung auch beim Zurückdrehen ins Hochformat flüssig beibehalten.
- **Neue Dateien:** `app/src/main/java/com/example/ui/components/PhoneOrientationFullscreenEffect.kt`.
- **Geänderte Dateien:** `app/src/main/java/com/example/MainActivity.kt`, `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt`, `app/src/main/java/com/example/tvlight/TvLightActivity.kt`, `app/src/main/java/com/example/iptv/ui/components/NexusPlayerView.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-25 – Android TV: IPTV & TV Light in die Kopfleiste verschoben (alle Funktionen ohne Scrollen sichtbar)
- **Erledigte Aufgaben:**
  - Auf Android TV (`isTvDevice` sowie TV-Boxen im kompakten Querformat mit Seitenleiste `useNavigationRail && maxHeight < 680.dp`) die Buttons **IPTV** (`testTag("rail_tab_iptv")`, Cinema Crimson) und direkt daneben **TV Light** (`testTag("rail_tab_tv_light")`, Champagne Gold) in Zeile 2 von `KoolTvTopAppBar` direkt rechts neben `… TV • … Filme • … Serien` platziert (mit D-Pad-Fokusrahmen und Player-Handover); der bestehende **NexusPlayer / VLC Player**-Button ganz rechts blieb unverändert.
  - **IPTV** und **TV Light** auf Android TV aus der linken `KoolTvNavigationRail` entfernt und die verbleibenden 7 Hauptbereiche (*LiveTV, EPG, Filme, Serien, Radio, Favoriten, Einstellungen*) vertikal kompakt (`48.dp`-Tiles) angeordnet, sodass auf 1080p-Android-TVs alle Funktionen ohne Scrollen sichtbar sind.
  - Smartphone-Layout (Ordner **EXTRAS** unten rechts) blieb 100 % unverändert.
- **Geänderte Dateien:** `app/src/main/java/com/example/MainActivity.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-25 – Erweiterte Radio-Metadaten-Erkennung (ICY/ID3/Vorbis) & Laufschrift
- **Erledigte Aufgaben:**
  - Zentralen `RadioMetadataParser` (`app/src/main/java/com/example/player/RadioMetadataParser.kt`) erstellt: kombiniert getrennte `artist` + `title`-Felder (`Interpret – Titel`), liest zusätzlich Roh-Metadaten-Frames (`IcyInfo`, `IcyHeaders`, ID3 `TIT2`/`TPE1`/`TPE2`/`TIT3`/`TRSN`/`TALB`/`TXXX`, `CommentFrame`, `VorbisComment`) aus `Player.Listener.onMetadata(...)` und bereinigt typische Sender-Fülltexte (reine URLs, Bindestriche, Platzhalter wie `N/A`/`Live`/`Werbung`, Sendername-Duplikate sowie redundante Sender-Präfixe/-Suffixe).
  - `KoolTvPlaybackService.kt`: Garantiert `Icy-MetaData: 1` für sämtliche Radio-Streams (Medien-Benachrichtigung/Notification gemäß Nutzervorgabe unverändert belassen).
  - `NexusPlayerSurface.kt`: Zusätzlicher `onMetadata`-Listener, initialer Abgleich von `exoPlayer.mediaMetadata` bei Tab-/Ansichtswechseln sowie sanfte Laufschrift (`basicMarquee`) für lange Musiktitel und Sendungsnamen in der Android-TV-Radio-Leiste und im `RadioPlayerVisualizerCanvas`.
- **Neue Dateien:** `app/src/main/java/com/example/player/RadioMetadataParser.kt`.
- **Geänderte Dateien:** `app/src/main/java/com/example/player/KoolTvPlaybackService.kt`, `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-25 – Bugfix: Radio-Player auf Android TV schlank gemacht & Senderauswahl frei scrollbar
- **Ursache:** Auf Android TV (`540dp` Gesamthöhe) beanspruchten der angedockte `NexusPlayerDock` mit `184x104dp`-Video-Box (`~158dp`) sowie der starr fixierte `RadioExplorerScreen`-Header inkl. Suchfeld, Scope-Pills und Filter-Chips (`~236dp`) zusammen mit der TopBar fast den gesamten Bildschirm (`~482dp`), sodass kaum noch Platz für die Radiosenderliste blieb.
- **Behoben in:**
  - `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt`: Eigene, einzeilige **Slim-Radio-Leiste** (`~64dp` Gesamthöhe statt `~158dp`) für `useCompactMiniLayout && stream.isRadio` (Android TV / Tablet / Querformat) mit allen Steuerungen (Zapping, Play/Pause, REC, Vollbild-Visualizer, Cast, Reload, VLC, Schließen) und D-Pad-Fokus; Video-Streams bleiben unverändert.
  - `app/src/main/java/com/example/ui/components/RadioExplorer.kt`: Header, Suchfeld, Lokal-/Online-Umschalter und Genre-Chips als vollbreite Kopfelemente in das `LazyVerticalGrid` integriert, sodass beim Durchblättern mit der TV-Fernbedienung die volle Bildschirmhöhe für die Radiosenderkarten zur Verfügung steht.

### 2026-11-25 – M3U-Playlisten in der IPTV-LiveTV-Konfiguration ergänzt
- **Erledigte Aufgaben:**
  - `German TV (DE)` (`m3u_german_tv_josxha`) auf die gewünschte URL `https://raw.githubusercontent.com/josxha/german-tv-m3u/main/german-tv.m3u` aktualisiert (ohne Duplikat; automatische Übernahme beim Start über `MainViewModel`).
  - Neue M3U-Playlist **IPTV-Org Deutsch (DE/AT/CH)** (`m3u_iptv_org_deu_lang`, `https://iptv-org.github.io/iptv/languages/deu.m3u`) in `SampleData.getInitialPlaylists()` hinzugefügt.
- **Geänderte Dateien:** `app/src/main/java/com/example/iptv/data/parser/SampleData.kt`, `PROTOKOLL.md`.

### 2026-11-25 – Vier Standard-M3U-Playlisten im IPTV-LiveTV entfernt
- **Erledigte Aufgaben:**
  - Die 4 vorinstallierten M3U-Playlisten **Free Live Sports** (`m3u_free_live_sports`), **LG TV** (`m3u_lg_tv`), **Rakuten TV** (`m3u_rakuten_tv`) und **Kool.to Live TV** (`m3u_kool_to_live`) aus `SampleData.getInitialPlaylists()` entfernt.
  - Einmalige Datenbank-Bereinigung (`startup_removed_default_m3u_v7_done`) in `MainViewModel.kt` ergänzt, damit die 4 Playlisten samt Kanälen auch bei bestehenden Installationen sauber aus `iptv.db` entfernt werden.
  - Alle übrigen Playlisten (Pluto TV, DE & Internationales, German TV, IPTV-Org Deutschland) sowie das Haupt-LiveTV von KoolTV MeGa6 blieben unberührt.
- **Geänderte Dateien:** `app/src/main/java/com/example/iptv/data/parser/SampleData.kt`, `app/src/main/java/com/example/iptv/ui/viewmodel/MainViewModel.kt`, `PROTOKOLL.md`.

### 2026-11-24 – IPTV-Funktion auf Smartphones in den Ordner „EXTRAS“ verschoben
- **Erledigte Aufgaben:**
  - **IPTV** (`testTag("nav_tab_iptv")`) aus Zeile 2 der Smartphone-TopBar (`KoolTvTopAppBar`) entfernt und als eigene Kachel in `ExtrasFolderSheet` (zusammen mit **Radio** und **TV Light**) aufgenommen.
  - Tablet-/Android-TV-`NavigationRail` blieb unverändert (IPTV, Radio & TV Light direkt erreichbar).
- **Geänderte Dateien:** `app/src/main/java/com/example/ui/components/ExtrasFolderSheet.kt`, `app/src/main/java/com/example/MainActivity.kt`, `app/src/main/res/values/strings.xml`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-24 – Kompakte Smartphone-Funktionsleiste & neuer Ordner „EXTRAS“ (Radio & TV Light)
- **Erledigte Aufgaben:**
  - Untere Smartphone-Funktionsleiste (`KoolTvBottomNavigation`) kompakter gestaltet (`56.dp` Höhe, `20.dp`-Icons, `10.sp`-Outfit-Labels, `48.dp`-Touch-Targets) für 6 einzeilige Tabs ohne Abhacken: **LiveTV | EPG | Filme | Serien | Favoriten | EXTRAS** (unten rechts neben Favoriten, `testTag("nav_tab_extras")`).
  - Erweiterbares `ExtrasFolderSheet` (`ModalBottomSheet` im *Cinema Crimson & Warm Charcoal*-Design) für den Ordner **EXTRAS** erstellt und **Radio** (`testTag("nav_tab_radio")`) sowie **TV Light** (`testTag("nav_tab_tv_light")`) dorthin verschoben – inkl. Aktiv-/Live-Indikator am EXTRAS-Tab, automatischem Schließen bei Auswahl und `BackHandler`-Unterstützung.
  - Smartphone-TopBar (`KoolTvTopAppBar`) aufgeräumt: Radio-Icon und TV-Light-Pill entfernt; **IPTV**, **Einstellungen** und **NexusPlayer / VLC Player** blieben unverändert.
  - Tablet-/Android-TV-`NavigationRail` blieb 100 % unverändert.
- **Neue Dateien:** `app/src/main/java/com/example/ui/components/ExtrasFolderSheet.kt`.
- **Geänderte Dateien:** `app/src/main/java/com/example/MainActivity.kt`, `app/src/main/res/values/strings.xml`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-24 – Bugfix: Beenden von Android TV Light kehrt jetzt zuverlässig zum Hauptbildschirm von KoolTV MeGa6 zurück
- **Ursache:** Beim Beenden von `TvLightActivity` gab `TvPlayerManager.shutdownAndRelease()` den `ExoPlayer` frei, noch bevor `SurfaceView.surfaceDestroyed()`, `TvExoPlayerView` (`ON_STOP`/`onDispose`) und `TvMediaPlaybackService.onDestroy()` abgebaut waren – dadurch führte `player.setVideoSurface(...)` / `exoPlayer.removeListener(...)` auf dem bereits freigegebenen Player zum Prozess-Absturz (gesamte App schloss sich); zusätzlich fehlte in `TvLightActivity.onStop()` und `TvExoPlayerView` die Prüfung auf `isFinishing`/`isShuttingDown`, sodass der Foreground-Service beim Beenden neu gestartet wurde.
- **Behoben in:**
  - `app/src/main/java/com/example/tvlight/service/TvMediaPlaybackService.kt`: Zweiphasiger Shutdown (`stopPlaybackForExit()` → `shutdownAndRelease(context, sessionToken)`), `isShuttingDown`-Guard, dynamischer Player-Zugriff (`currentPlayerOrNull()`) in `SurfaceHolder.Callback`/Listenern/`onDestroy()` und saubere Freigabe-Reihenfolge (`mediaSession.release()` vor `exoPlayer.release()`).
  - `app/src/main/java/com/example/tvlight/ui/components/TvExoPlayerView.kt`: `ON_STOP`/`ON_RESUME`/`onDispose` gegen `isFinishing`/`isShuttingDown` abgesichert und `SurfaceHolder.Callback` in `AndroidView.onRelease` entfernt.
  - `app/src/main/java/com/example/tvlight/TvLightActivity.kt`: Zentrales `returnToKoolTvMain()` für **EXIT**-Button und Zurück-Taste auf der Startseite (inkl. `isTaskRoot`-Fallback direkt zu `MainActivity`), `onStart`/`onStop`-Guard sowie `sessionToken`-abgesichertes `onDestroy()`.

### 2026-11-24 – App umbenannt in `KoolTV MeGa6`
- **Erledigte Aufgaben:**
  - App-Name in `app/src/main/res/values/strings.xml` (`app_name`), `settings.gradle.kts` (`rootProject.name`) und `metadata.json` (`name`) auf `KoolTV MeGa6` aktualisiert.
  - Sichtbare Rückkehr-Bezeichnungen in der IPTV-Navigation (`TopBarSection.kt`, `TvNavigationRail.kt`) konsistent auf `KoolTV MeGa6` angepasst.
- **Geänderte Dateien:** `app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`, `app/src/main/java/com/example/iptv/ui/components/TopBarSection.kt`, `app/src/main/java/com/example/iptv/ui/components/TvNavigationRail.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-24 – Versionsnummer & Installationspfad aktualisiert (`iptv.kool666`, `V.6.66`)
- **Erledigte Aufgaben:**
  - `applicationId` (Installationspfad) in `app/build.gradle.kts` auf `iptv.kool666` aktualisiert (`namespace = "com.example"` unverändert).
  - `versionName` auf `V.6.66` und `versionCode` auf `666` aktualisiert.
  - Keine weiteren Änderungen an Code, Layout, App-Name oder Funktionen vorgenommen.
- **Geänderte Dateien:** `app/build.gradle.kts`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-24 – Komplette Integration der IPTV-Funktion aus `MaD20211971/MaD-Internet-TV-5.5-public`
- **Erledigte Aufgaben:**
  - Gesamte IPTV-Codebasis (119 Dateien) strikt isoliert unter `com.example.iptv.*` portiert: **M3U/M3U8**, **Xtream Codes API**, **Stalker MAC-Portal**, **Lokaler M3U-Ordner-Scanner & Manager (`LocalM3uManagerView`)**, **Playlist-Import-Assistent**, **Backup & Restore**, **Room-Datenbank (`iptv.db`) mit FTS & Paging 3**, **DACH-Master-Datenbank** (`assets/dach_*.json` asynchron initialisiert in `KoolTvApplication`), **Länder-/Kategorie-/Qualitäts-Engine**, **IPTV Live-TV, EPG-Guide & 24h-Programmplan (XMLTV + Free-EPG + manuelles Mapping), Filme, Serien (inkl. Aggregation), Weiterschauen, Favoriten, Globale Suche, Kinderschutz-PIN (`PinPromptDialog`), dedizierter IPTV-Player (`NexusPlayerView` + `PlayerManager` + `StreamPlaybackService`), Live-Aufnahme/Timer/Download-Manager, QR-Cast & IPTV-Einstellungen**.
  - Doppelte bzw. fachfremde Module (`androidtvlight/`, `InstallationPasswordDialog`, `RadioExplorer`, `LiveTvLightView`, `WebStreamBrowserView`) gezielt ausgeschlossen bzw. aus Navigation/Rails entfernt.
  - Farbpalette & UI-Chrome vollständig an das **Cinema Crimson & Warm Charcoal**-Design von KoolTV MeGa5 angepasst (`com.example.iptv.ui.theme.*` + App-Logo `kooltv_mega_logo`).
  - Dedizierte `IptvActivity` mit 1-Klick-Rückkehr (`Zurück zu KoolTV` in TopBar & TV-Rail) und sauberem Player-/Service-Shutdown beim Beenden erstellt; prominenten **IPTV**-Button in Smartphone-TopBar (`testTag("nav_tab_iptv")`) und Tablet-/TV-`NavigationRail` (`testTag("rail_tab_iptv")`) inkl. automatischem Player-Handover (pausiert KoolTV-NexusPlayer) verdrahtet.
  - Dependencies ergänzt: `room-paging`, `paging-runtime`, `paging-compose`, `media3-datasource-okhttp`, `media3-database`, `media3-datasource`, `media3-common`, `androidx-browser`, `zxing-core`; `FileProvider` & Play-konformer Speicherzugriff (ohne `MANAGE_EXTERNAL_STORAGE`). Keine bestehenden Funktionen entfernt oder verändert.
- **Neue Dateien:**
  - `app/src/main/java/com/example/iptv/**` (119 Kotlin-Dateien inkl. `IptvActivity.kt`, Room-DB, Parser, DACH-Engine, Player, Cast, UI-Komponenten & Cinema-Crimson-Theme)
  - `app/src/main/assets/dach_channels.json`, `dach_channel_aliases.json`, `dach_channel_validation.json`, `dach_popularity.json`
  - `app/src/main/res/xml/file_paths.xml`, `app/src/main/res/drawable/ic_play.xml`, `ic_pause.xml`, `ic_stop.xml`, `ic_tv_notification.xml`
- **Geänderte Dateien:**
  - `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/KoolTvApplication.kt`, `app/src/main/java/com/example/MainActivity.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.
- **Verifikation & Behobene Fehler:**
  - Verbleibende `LiveTvLightCatalog`-Referenz in `AppNavigation.kt` (Fullscreen-Player-Senderliste) auf reine IPTV-Kanäle bereinigt.
  - `compile_applet` (Debug-APK inkl. KSP Room-Generierung für `AppDatabase` + `RadioBrowserDatabase`) und `gradle :app:compileDebugUnitTestKotlin` fehlerfrei bestanden.

### 2026-11-24 – Komplette Integration von „Android TV Light“ aus `MaD20211971/Android-TV-Light`
- **Erledigte Aufgaben:**
  - Gesamte Android-TV-Light-Codebasis (16 Dateien, alle 10 Sektionen: Startseite, Deutsches TV, Österreich TV, DE TV2, TV3 mit 531 deutschen Sendern, Vollbild-EPG mit RSS-Auto-Update, dedizierter ExoPlayer Live inkl. Track-Dialog/Zapper/Hintergrundwiedergabe, `TvStreamRecorder` nach `Download/MaDIPTV`, Ambient Light inkl. Vollbild & Augenschutz-Filter, TV-Steuerung & Virtuelles Steuerkreuz) strikt isoliert unter `com.example.tvlight.*` portiert (eigene DataStore-Datei `android_tv_light_prefs`, eigene `NOTIFICATION_ID = 4101`).
  - Doppelte innere Installations-PIN-Abfrage in `TvLightActivity` entfernt (KoolTV MeGa5 entsperrt bereits beim Start).
  - **EXIT**-Button sowie Zurück-Taste auf der Startseite in `TvLightActivity` so angepasst, dass laufende Aufnahmen, `TvPlayerManager` und `TvMediaPlaybackService` sauber beendet werden und die App direkt zur Hauptansicht von KoolTV MeGa5 zurückkehrt (`finish()`).
  - Farbpalette & UI-Chrome von Android TV Light vollständig an **Cinema Crimson & Warm Charcoal** angepasst (inkl. WCAG-konformem Kontrast auf allen aktiven Chips/Buttons sowie funktionierendem Ultra-Kontrast- und Große-Schrift-Modus).
  - `androidx.media3:media3-exoplayer-dash:1.5.1` in `gradle/libs.versions.toml` & `app/build.gradle.kts` ergänzt.
  - Minimal-additiven Einstiegspunkt in `MainActivity.kt` verdrahtet: **TV Light**-Button in der Smartphone-TopBar (`testTag("nav_tab_tv_light")`) sowie **TV Light**-Eintrag in der Tablet-/TV-`NavigationRail` (`testTag("rail_tab_tv_light")`) mit automatischer Pause des KoolTV-NexusPlayers (Player-Handover). Keine bestehenden Funktionen entfernt oder verändert.
- **Neue Dateien:**
  - `app/src/main/java/com/example/tvlight/TvLightActivity.kt`
  - `app/src/main/java/com/example/tvlight/domain/model/TvModels.kt`, `domain/usecase/TvUseCases.kt`
  - `app/src/main/java/com/example/tvlight/data/epg/TvEpgProvider.kt`, `data/recorder/TvStreamRecorder.kt`, `data/repository/Tv3CatalogProvider.kt`, `data/repository/TvLightRepository.kt`
  - `app/src/main/java/com/example/tvlight/service/TvMediaPlaybackService.kt`
  - `app/src/main/java/com/example/tvlight/ui/viewmodel/TvLightViewModel.kt`
  - `app/src/main/java/com/example/tvlight/ui/components/TvComponents.kt`, `TvExoPlayerView.kt`
  - `app/src/main/java/com/example/tvlight/ui/screens/TvEpgScreen.kt`, `TvLightScreens.kt`
  - `app/src/main/java/com/example/tvlight/ui/theme/Color.kt`, `Theme.kt`, `Type.kt`
- **Geänderte Dateien:**
  - `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/MainActivity.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.
- **Verifikation:**
  - `compile_applet` (Debug-APK) und `gradle :app:compileDebugUnitTestKotlin` im ersten Durchlauf ohne Fehler bestanden.

### 2026-11-24 – Komplette Integration der Radio-Funktion aus `MaD20211971/MaDIPTVprivat`
- **Erledigte Aufgaben:**
  - Room & KSP (`androidx.room:room-ktx/runtime/compiler`) in `app/build.gradle.kts` aktiviert und isolierte lokale Radio-Datenbank (`radio_browser.db`) implementiert.
  - Vollständige Radio-Datenschicht portiert: `RadioStationEntity`, `RadioStationDao` (Priorisierung Favoriten → Deutschrock → DE/AT/CH → Votes/Klicks), `RadioBrowserDatabase`, `RadioBrowserApiClient` (Multi-Mirror-Failover über `de1`, `de2`, `at1`, `fi1`, `all.api.radio-browser.info`, Katalog-Sync & weltweite Suche, Click-Reporting), `RadioBrowserRepository` sowie `RadioStreamRecorder` (verlustfreie 1:1-Aufnahme in Original-Qualität MP3/AAC/AAC+/OGG/OPUS/FLAC inkl. ICY-Demuxer, `.pls`/`.m3u`-Auflösung und Speicherung unter `Downloads/KoolTV_MeGa5/Radio` mit MediaScanner-Registrierung).
  - Playback & Recording integriert: `KoolTvPlaybackService` erkennt `isRadio` (überspringt Video-Validator & HLS-Zwang/Disk-Cache, löst `.pls`/`.m3u` auf und sendet `Icy-MetaData: 1`); `DownloadManagerRepositoryImpl` routet Radio-Aufnahmen an `RadioStreamRecorder`, stellt Live-Qualitäts-/Dauer-/Größen- und ICY-Songtitel-Status bereit und speichert fertige Aufnahmen als `DownloadMediaType.RADIO_RECORDING`.
  - `KoolTvViewModel` um Radio-State, 7 Radio-Intents, Auto-Sync beim ersten Öffnen des Radio-Tabs, Radio-Zapping und Offline-Wiedergabe von Radio-Aufnahmen erweitert (rückwärtskompatibel zu bestehenden Tests).
  - Neue `RadioExplorerScreen`-UI im „Cinema Crimson & Warm Charcoal“-Design erstellt (Suche, Lokal-DB vs. Weltweite Online-Suche, „Nur MP3“-Filter, 12 Kategorie-/Regions-Chips, adaptives 1–3-Spalten-Grid, TV-D-Pad-Fokus, Favoriten, Lokal-Speichern, NexusPlayer- & VLC-Start).
  - `NexusPlayerSurface` um Audio-MIME-Priorität für VLC, ExoPlayer-ICY-Metadata-Listener, animierten `RadioPlayerVisualizerCanvas` (Vollbild, Kompakt/TV & Hochformat) sowie Radio-REC-Stop-Bestätigungsdialog erweitert.
  - Navigation in `MainActivity` integriert: Radio-Button in der Smartphone-TopBar (`testTag("nav_tab_radio")`, 5 Bottom-Tabs unverändert ohne Abhacken), Radio-Tab in der Tablet-/TV-`NavigationRail` (`testTag("rail_tab_radio")`) und Radio-Sektion in `FavoritesCombinedScreen`.
- **Neue Dateien:**
  - `app/src/main/java/com/example/data/radio/RadioStationEntity.kt`, `RadioStationDao.kt`, `RadioBrowserDatabase.kt`, `RadioBrowserApiClient.kt`, `RadioBrowserRepository.kt`, `RadioStreamRecorder.kt`
  - `app/src/main/java/com/example/ui/components/RadioExplorer.kt`
- **Geänderte Dateien:**
  - `app/build.gradle.kts`, `app/src/main/res/values/strings.xml`, `app/src/main/java/com/example/domain/model/TvModels.kt`, `DownloadModels.kt`, `app/src/main/java/com/example/domain/repository/DownloadRepository.kt`, `app/src/main/java/com/example/data/repository/DownloadManagerRepositoryImpl.kt`, `app/src/main/java/com/example/player/KoolTvPlaybackService.kt`, `app/src/main/java/com/example/presentation/KoolTvViewModel.kt`, `app/src/main/java/com/example/ui/components/DownloadManagerSheet.kt`, `NexusPlayerSurface.kt`, `app/src/main/java/com/example/MainActivity.kt`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.
- **Verifikation & Behobene Fehler:**
  - Fehlendes `DownloadMediaType.RADIO_RECORDING` im `when`-Ausdruck von `DownloadManagerRepositoryImpl.executeSequentialDownloadItem` ergänzt.
  - `compile_applet` (inkl. KSP Room-Codegenerierung) fehlerfrei durchgelaufen.

### 2026-11-24 – Bugfix: Dauerhaft sichtbarer Buffering-Ring beim Drehen im LiveTV behoben
- **Ursache:** Beim Drehen des Bildschirms (Hochformat ↔ Querformat) bzw. beim Layout-/Vollbild-Wechsel behielt `KoolTvPlaybackEngine` den bereits laufenden `ExoPlayer` im Zustand `STATE_READY` (`needsPrepare = false`), ohne ein erneutes `onPlaybackStateChanged(STATE_READY)` auszulösen. `NexusPlayerDock` setzte jedoch `isBuffering = true` und synchronisierte den Zustand weder nach `validateAndPrepare`, noch beim Registrieren des `Player.Listener`, noch im 1-Sekunden-Monitor; zudem löste `NexusVideoViewportView` beim Verlassen der Composition kein `playerView.player = null` (`onRelease`) aus.
- **Behoben in:** `app/src/main/java/com/example/ui/components/NexusPlayerSurface.kt` (Initialisierung & Synchronisation von `isBuffering`/`isPlaying` mit `ExoPlayer.playbackState`, konsistente `playerError == null`-Prüfung im Hochformat-Viewport, saubere `onRelease`-Oberflächenübergabe in `NexusVideoViewportView`). Keine weiteren Funktionen verändert oder entfernt.

### 2026-11-24 – App-Identität & Version aktualisiert (`iptv.kool5`, `KoolTV MeGa5`, `V.5.0`)
- **Erledigte Aufgaben:**
  - `applicationId` (Installationspfad) in `app/build.gradle.kts` auf `iptv.kool5` gesetzt (Android-konforme Punkt-Notation ohne Leerzeichen; `namespace = "com.example"` unverändert).
  - `versionName` auf `V.5.0` und `versionCode` auf `5` gesetzt.
  - App-Namen auf `KoolTV MeGa5` aktualisiert (`app_name` in `strings.xml`, `rootProject.name` in `settings.gradle.kts` und Plattform-Sync in `metadata.json`).
  - Keine weiteren Änderungen an Code, Layout oder Funktionen vorgenommen.
- **Geänderte Dateien:** `app/build.gradle.kts`, `app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`, `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md`.

### 2026-11-24 – Komplette GUI-Neugestaltung („Cinema Crimson & Warm Charcoal“) & Zero-Truncation-Optimierung
- **Erledigte Aufgaben:**
  - Neues Farb-, Formen- und Typografie-System **Cinema Crimson & Warm Charcoal** eingeführt und lokale Google-Font **Outfit** (`res/font/outfit.ttf`) installiert.
  - TopAppBar in 2 aufgeräumte Zeilen gegliedert, Einstellungen-Icon auf Smartphones in die TopBar verschoben (`testTag("nav_tab_settings")`) und Bottom-Navigation auf 5 großzügige Haupt-Tabs (*LiveTV, EPG, Filme, Serien, Favoriten*) ohne Label-Abhacken entzerrt; NavigationRail für Tablet/TV harmonisiert.
  - Live-TV-Senderkarten, EPG-Zeitleiste, Zuletzt-gesehen-Karussell und Programm-Detail-Sheet komplett neu gestaltet (u. a. Entfernung der `48.dp`-Gruppen-Badge-Begrenzung gegen abgeschnittene Sendernamen/Gruppen).
  - Filme- & Serien-Ansichten inkl. Detail-Sheets, Mirror-Zeilen und Episoden-Download-Buttons überarbeitet.
  - Einstellungen thematisch mit `SectionTitleRow`-Überschriften gruppiert, Kontraste (weiß auf Crimson statt altem Dunkel-Teal `0xFF001F26`) in allen Buttons, Chips, Dialogen und Player-Overlays korrigiert.
  - Download-Manager, Universal-Cast-Sheet, PIN-Sperrbildschirm, Netzwerk-Fehleransichten, mHub-Challenge-Dialog-Chrome und NexusPlayer-Overlays an das neue Design angepasst.
  - **Null funktionale Änderungen:** Sämtliche ViewModel-Intents, Repositories, Player-/Proxy-/mHub-/Cast-Logiken blieben unberührt.
- **Geänderte/Neue Dateien:**
  - `app/src/main/res/font/outfit.ttf` (neu)
  - `app/src/main/res/values/colors.xml`, `app/src/main/res/values/themes.xml`
  - `app/src/main/java/com/example/ui/theme/Color.kt`, `Theme.kt`, `Type.kt`
  - `app/src/main/java/com/example/MainActivity.kt`
  - `app/src/main/java/com/example/ui/components/UiModifiers.kt`, `ProgramGuideList.kt`, `RecentlyWatchedSection.kt`, `EpgTimelineView.kt`, `ProgramDetailSheet.kt`, `MoviesAndSeriesViews.kt`, `SettingsView.kt`, `DownloadManagerSheet.kt`, `UniversalCastSheet.kt`, `InstallationPinScreen.kt`, `NetworkErrorView.kt`, `MhubChallengeDialog.kt`, `NexusPlayerSurface.kt`
  - `FUNKTIONSUEBERSICHT.md`, `PROTOKOLL.md` (neu)
- **Verifikation & Behobene Fehler:**
  - Parametername `countBadge` bei `SectionTitleRow`-Aufrufen in `SettingsView.kt` korrigiert sowie doppeltes `"NexusPlayer"`-Text-Badge in der Sektionsüberschrift entfernt (kompatibel mit `AdaptiveGuiRobolectricTest`).
  - `compile_applet` (Debug-Build) erfolgreich ohne Fehler abgeschlossen; Test-Quellen (`compileDebugUnitTestKotlin`) fehlerfrei kompiliert (Robolectric-Runtime-Download von `android-all-instrumented:16` aktuell durch Maven Central `HTTP 429` blockiert).
