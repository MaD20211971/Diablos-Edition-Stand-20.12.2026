package com.example.iptv

import com.example.iptv.data.model.PlaylistType
import com.example.iptv.data.parser.PlaylistExpiryStatus
import com.example.iptv.data.parser.PlaylistImportExtractor
import com.example.iptv.data.parser.PlaylistMetadataParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class PlaylistMetadataParserTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Test
    fun parsesEnglishFullMonthDateTimePm() {
        val meta = PlaylistMetadataParser.extractFromLine("Exp date: January 29, 2028, 3:02 pm")
        assertNotNull(meta.expiresAtMs)
        assertFalse(meta.isUnlimitedExpiry)
        assertFalse(meta.explicitlyExpired)

        val cal = Calendar.getInstance().apply { timeInMillis = meta.expiresAtMs!! }
        assertEquals(2028, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, cal.get(Calendar.MONTH))
        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(15, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(2, cal.get(Calendar.MINUTE))
    }

    @Test
    fun parsesEnglishShortMonthAndOrdinal() {
        val ts1 = PlaylistMetadataParser.parseDateToMillis("Jan 29, 2028", utc)
        assertNotNull(ts1)
        val cal1 = Calendar.getInstance(utc).apply { timeInMillis = ts1!! }
        assertEquals(2028, cal1.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, cal1.get(Calendar.MONTH))
        assertEquals(29, cal1.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, cal1.get(Calendar.HOUR_OF_DAY))
        assertEquals(59, cal1.get(Calendar.MINUTE))
        assertEquals(59, cal1.get(Calendar.SECOND))
        assertEquals(999, cal1.get(Calendar.MILLISECOND))

        val ts2 = PlaylistMetadataParser.parseDateToMillis("29th Jan 2028, 9:15 am", utc)
        assertNotNull(ts2)
        val cal2 = Calendar.getInstance(utc).apply { timeInMillis = ts2!! }
        assertEquals(9, cal2.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, cal2.get(Calendar.MINUTE))
    }

    @Test
    fun parsesGermanAndEuAndIsoFormats() {
        val deDateOnly = PlaylistMetadataParser.parseDateToMillis("29.01.2028", utc)
        assertNotNull(deDateOnly)
        val calDe = Calendar.getInstance(utc).apply { timeInMillis = deDateOnly!! }
        assertEquals(2028, calDe.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, calDe.get(Calendar.MONTH))
        assertEquals(29, calDe.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, calDe.get(Calendar.HOUR_OF_DAY))
        assertEquals(59, calDe.get(Calendar.MINUTE))

        val deDateTime = PlaylistMetadataParser.parseDateToMillis("29.01.2028 15:02", utc)
        assertNotNull(deDateTime)
        val calDeTime = Calendar.getInstance(utc).apply { timeInMillis = deDateTime!! }
        assertEquals(15, calDeTime.get(Calendar.HOUR_OF_DAY))
        assertEquals(2, calDeTime.get(Calendar.MINUTE))

        val euSlash = PlaylistMetadataParser.parseDateToMillis("29/01/2028", utc)
        assertNotNull(euSlash)
        assertEquals(deDateOnly, euSlash)

        val deAlpha = PlaylistMetadataParser.parseDateToMillis("29. Januar 2028", utc)
        assertNotNull(deAlpha)
        assertEquals(deDateOnly, deAlpha)

        val isoDate = PlaylistMetadataParser.parseDateToMillis("2028-01-29", utc)
        assertNotNull(isoDate)
        assertEquals(deDateOnly, isoDate)

        val isoUtc = PlaylistMetadataParser.parseDateToMillis("2028-01-29T15:02:00Z", utc)
        assertNotNull(isoUtc)
        val calIso = Calendar.getInstance(utc).apply { timeInMillis = isoUtc!! }
        assertEquals(15, calIso.get(Calendar.HOUR_OF_DAY))
        assertEquals(2, calIso.get(Calendar.MINUTE))
    }

    @Test
    fun parsesUnixSecondsAndMilliseconds() {
        val targetSec = 1832770920L // 2028-01-29T15:02:00Z
        val parsedSec = PlaylistMetadataParser.parseDateToMillis(targetSec.toString(), utc)
        val parsedMs = PlaylistMetadataParser.parseDateToMillis((targetSec * 1000L).toString(), utc)
        assertEquals(targetSec * 1000L, parsedSec)
        assertEquals(targetSec * 1000L, parsedMs)
    }

    @Test
    fun handlesUnlimitedAndExplicitExpired() {
        val unlimitedEn = PlaylistMetadataParser.extractFromLine("Exp: Unlimited")
        assertTrue(unlimitedEn.isUnlimitedExpiry)
        assertNull(unlimitedEn.expiresAtMs)
        assertEquals(PlaylistExpiryStatus.UNLIMITED, unlimitedEn.resolveStatus())

        val lifetime = PlaylistMetadataParser.extractFromLine("Valid until: Lifetime")
        assertTrue(lifetime.isUnlimitedExpiry)

        val unlimitedDe = PlaylistMetadataParser.extractFromLine("Ablaufdatum: Unbegrenzt")
        assertTrue(unlimitedDe.isUnlimitedExpiry)

        val expired = PlaylistMetadataParser.extractFromLine("Exp date: Expired")
        assertTrue(expired.explicitlyExpired)
        assertEquals(PlaylistExpiryStatus.EXPIRED, expired.resolveStatus())

        val expiredDe = PlaylistMetadataParser.extractFromLine("Status: Abgelaufen")
        assertTrue(expiredDe.explicitlyExpired)
        assertEquals("Expired", expiredDe.accountStatus)
        assertEquals(PlaylistExpiryStatus.EXPIRED, expiredDe.resolveStatus())
    }

    @Test
    fun repairsCommonOcrTypos() {
        val ocrMeta = PlaylistMetadataParser.extractFromLine("Exp date: Januarv 29, 2O28, 3:02 p.m.")
        assertNotNull(ocrMeta.expiresAtMs)
        val cal = Calendar.getInstance().apply { timeInMillis = ocrMeta.expiresAtMs!! }
        assertEquals(2028, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, cal.get(Calendar.MONTH))
        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(15, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(2, cal.get(Calendar.MINUTE))
    }

    @Test
    fun extractsStatusAndConnections() {
        val slashMeta = PlaylistMetadataParser.extractFromLine(
            "Status: Active | Connections: 1/3 | Exp: 29.01.2028"
        )
        assertEquals("Active", slashMeta.accountStatus)
        assertEquals(1, slashMeta.activeConnections)
        assertEquals(3, slashMeta.maxConnections)
        assertNotNull(slashMeta.expiresAtMs)

        val separateMeta = PlaylistMetadataParser.extractFromLine(
            "Max connections: 5, Active connections: 2, Status: Trial"
        )
        assertEquals("Trial", separateMeta.accountStatus)
        assertEquals(5, separateMeta.maxConnections)
        assertEquals(2, separateMeta.activeConnections)
    }

    @Test
    fun evaluatesExpiryStatusesAccurately() {
        val now = 1_700_000_000_000L
        val day = 24L * 60L * 60L * 1000L

        assertEquals(
            PlaylistExpiryStatus.EXPIRED,
            PlaylistMetadataParser.evaluateExpiryStatus(now - 1000L, false, "Active", now)
        )
        assertEquals(
            PlaylistExpiryStatus.EXPIRING_SOON,
            PlaylistMetadataParser.evaluateExpiryStatus(now + 3 * day, false, "Active", now)
        )
        assertEquals(
            PlaylistExpiryStatus.VALID,
            PlaylistMetadataParser.evaluateExpiryStatus(now + 30 * day, false, "Active", now)
        )
        assertEquals(
            PlaylistExpiryStatus.UNLIMITED,
            PlaylistMetadataParser.evaluateExpiryStatus(null, true, "Active", now)
        )
        assertEquals(
            PlaylistExpiryStatus.EXPIRED,
            PlaylistMetadataParser.evaluateExpiryStatus(now + 30 * day, false, "Banned", now)
        )
    }

    @Test
    fun extractorAttachesMetadataAndAutoDeselectsExpiredMacAndXtreamBlocks() {
        val input = """
            Portal: http://valid-portal.example:8080/c/
            MAC: 00:1A:79:11:22:33
            Exp date: January 29, 2028, 3:02 pm
            Status: Active
            Connections: 1/2

            Portal: http://expired-portal.example:8080/c/
            MAC: 00:1A:79:AA:BB:CC
            Exp date: January 10, 2020, 10:00 am
            Status: Expired
        """.trimIndent()

        val extracted = PlaylistImportExtractor.extractFromText(input, "Test")
        val validMac = extracted.firstOrNull { it.macAddress == "00:1A:79:11:22:33" }
        val expiredMac = extracted.firstOrNull { it.macAddress == "00:1A:79:AA:BB:CC" }

        assertNotNull(validMac)
        assertEquals(PlaylistType.MAC_PORTAL, validMac!!.type)
        assertNotNull(validMac.expiresAtMs)
        assertEquals("Active", validMac.accountStatus)
        assertEquals(1, validMac.activeConnections)
        assertEquals(2, validMac.maxConnections)
        assertTrue(validMac.isSelected)

        val entity = validMac.toPlaylistEntity()
        assertEquals(validMac.expiresAtMs, entity.expiresAtMs)
        assertEquals("Active", entity.accountStatus)
        assertEquals(2, entity.maxConnections)

        assertNotNull(expiredMac)
        assertTrue(expiredMac!!.isExpired)
        assertFalse(expiredMac.isSelected)
    }

    @Test
    fun extractorAttachesInlinePipeMetadataAndLeadingMetadata() {
        val inlineXtream = """
            http://line.example.com:8080 | demoUser | demoPass | Exp: 29.01.2028 | Max connections: 4
        """.trimIndent()
        val extracted = PlaylistImportExtractor.extractFromText(inlineXtream, "Inline")
        val xtream = extracted.firstOrNull { it.type == PlaylistType.XTREAM_CODES }
        assertNotNull(xtream)
        assertNotNull(xtream!!.expiresAtMs)
        assertEquals(4, xtream.maxConnections)
    }

    @Test
    fun formatsExpiringSoonDaysWithCeilingRounding() {
        val now = 1_700_000_000_000L
        val hour = 60L * 60L * 1000L

        assertEquals(
            "Läuft heute ab",
            PlaylistMetadataParser.formatExpiryBadge(now + 12 * hour, false, "Active", now, isEnglish = false)
        )
        assertEquals(
            "Expires today",
            PlaylistMetadataParser.formatExpiryBadge(now + 12 * hour, false, "Active", now, isEnglish = true)
        )
        assertEquals(
            "Läuft in 2 T. ab",
            PlaylistMetadataParser.formatExpiryBadge(now + 47 * hour, false, "Active", now, isEnglish = false)
        )
        assertEquals(
            "Expires in 2d",
            PlaylistMetadataParser.formatExpiryBadge(now + 47 * hour, false, "Active", now, isEnglish = true)
        )
    }

    @Test
    fun xtreamBuildPlayerApiUrlEncodesSpecialCharacters() {
        val client = com.example.iptv.data.parser.XtreamCodesClient()
        val url = client.buildPlayerApiUrl(
            serverUrl = "panel.example.com:8080/",
            username = "user name&1",
            password = "p+a#s=s word"
        )
        assertEquals(
            "http://panel.example.com:8080/player_api.php?username=user+name%261&password=p%2Ba%23s%3Ds+word",
            url
        )
    }

    @Test
    fun extractorHandlesEmptyInputAndDuplicateBlocks() {
        assertTrue(PlaylistImportExtractor.extractFromText("   \n\t  ", "Empty").isEmpty())

        val duplicateInput = """
            Portal: http://dup-portal.example:8080/c/
            MAC: 00:1A:79:22:33:44
            Exp date: January 29, 2028, 3:02 pm

            Portal: http://dup-portal.example:8080/c/
            MAC: 00:1A:79:22:33:44
            Exp date: January 29, 2028, 3:02 pm
        """.trimIndent()
        val extracted = PlaylistImportExtractor.extractFromText(duplicateInput, "Dup")
        assertEquals(1, extracted.count { it.macAddress == "00:1A:79:22:33:44" })
    }

    @Test
    fun dateFormatsCacheParsesIsoAndBerlinWithoutMutationLeak() {
        val utcMs = com.example.util.DateFormats.parseMillis(
            input = "2028-01-29T15:02:00Z",
            pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'",
            locale = java.util.Locale.US,
            timeZone = utc
        )
        assertNotNull(utcMs)
        val formattedUtc = com.example.util.DateFormats.format(
            timestampMs = utcMs!!,
            pattern = "dd.MM.yyyy HH:mm",
            locale = java.util.Locale.GERMANY,
            timeZone = utc
        )
        assertEquals("29.01.2028 15:02", formattedUtc)
    }

    @Test
    fun parsesBroadenedConnectionAliasesAndSlashForms() {
        assertEquals(3, PlaylistMetadataParser.extractFromLine("Max Conn: 3").maxConnections)
        assertEquals(2, PlaylistMetadataParser.extractFromLine("Allowed Connections 2").maxConnections)
        assertEquals(4, PlaylistMetadataParser.extractFromLine("max_conn=4").maxConnections)
        assertEquals(5, PlaylistMetadataParser.extractFromLine("Gleichzeitige Verbindungen: 5").maxConnections)

        val connSlash = PlaylistMetadataParser.extractFromLine("Conn 1/2")
        assertEquals(1, connSlash.activeConnections)
        assertEquals(2, connSlash.maxConnections)

        val activeOnly = PlaylistMetadataParser.extractFromLine("Aktive Verbindungen: 1")
        assertEquals(1, activeOnly.activeConnections)
    }

    @Test
    fun playlistEntityFormatsConnectionsLabelCompactAndFallback() {
        val unknown = com.example.iptv.data.model.PlaylistEntity(
            name = "Unknown",
            type = PlaylistType.XTREAM_CODES,
            url = "http://example.com",
            maxConnections = 0,
            activeConnections = 0
        )
        assertNull(unknown.getConnectionsLabel())
        assertEquals("?", unknown.getConnectionsLabel(showUnknownFallback = true))
        assertEquals("?", unknown.getConnectionsLabel(showUnknownFallback = true, compact = true))

        val maxOnly = unknown.copy(maxConnections = 2)
        assertEquals("max 2", maxOnly.getConnectionsLabel())
        assertEquals("2", maxOnly.getConnectionsLabel(compact = true))

        val both = unknown.copy(activeConnections = 1, maxConnections = 3)
        assertEquals("1/3", both.getConnectionsLabel())
        assertEquals("1/3", both.getConnectionsLabel(compact = true))

        val activeOnly = unknown.copy(activeConnections = 2, maxConnections = 0)
        assertEquals("2 aktiv", activeOnly.getConnectionsLabel())
        assertEquals("2", activeOnly.getConnectionsLabel(compact = true))
    }

    @Test
    fun xtreamBuildLiveStreamsUrlEncodesCredentialsAndCategory() {
        val client = com.example.iptv.data.parser.XtreamCodesClient()
        val allUrl = client.buildLiveStreamsUrl(
            serverUrl = "panel.example.com:8080/",
            username = "u&1",
            password = "p+2"
        )
        assertEquals(
            "http://panel.example.com:8080/player_api.php?username=u%261&password=p%2B2&action=get_live_streams",
            allUrl
        )
        val catUrl = client.buildLiveStreamsUrl(
            serverUrl = "panel.example.com:8080/",
            username = "u&1",
            password = "p+2",
            categoryId = "de 1&2"
        )
        assertEquals(
            "http://panel.example.com:8080/player_api.php?username=u%261&password=p%2B2&action=get_live_streams&category_id=de+1%262",
            catUrl
        )
    }

    @Test
    fun macAccountMetadataMapsSupportNestedAliasesAndSlashConnections() {
        val client = com.example.iptv.data.parser.MacPortalClient()
        val parsedNested = client.buildMacAccountMetadataFromMaps(
            listOf(
                emptyMap(),
                mapOf(
                    "status" to "1",
                    "max_online" to "4",
                    "active_connections" to "1",
                    "phone" to "Exp date: January 29, 2028, 3:02 pm"
                )
            )
        )
        assertNotNull(parsedNested)
        assertEquals("Active", parsedNested!!.accountStatus)
        assertEquals(4, parsedNested.maxConnections)
        assertEquals(1, parsedNested.activeConnections)
        assertNotNull(parsedNested.expiresAtMs)

        val parsedSlash = client.buildMacAccountMetadataFromMaps(
            listOf(
                mapOf("connections" to "0"),
                mapOf("max_connections" to "2/5", "status" to "1")
            )
        )
        assertNotNull(parsedSlash)
        assertEquals(2, parsedSlash!!.activeConnections)
        assertEquals(5, parsedSlash.maxConnections)
        assertEquals("Active", parsedSlash.accountStatus)
    }
}
