package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.OutfitFontFamily

enum class ChannelBrand {
    SKY,
    KABEL_1_DOKU,
    KABEL_EINS,
    N24,
    SERVUS_TV,
    NAT_GEO_WILD,
    NAT_GEO,
    WARNER,
    MAGENTA,
    MTV,
    WELT,
    SAT_3,
    ANIMAL_PLANET,
    ANIXE,
    DISNEY_CHANNEL,
    DMAX,
    DYN_SPORTS,
    FC_BAYERN,
    ESPORTS,
    FOX,
    KIKA,
    NICKELODEON,
    SPORTDIGITAL,
    TELE5,
    TNT_COMEDY,
    DISCOVERY,
    EUROSPORT,
    ORF_2,
    ORF,
    ROMANCE_TV,
    STREET_13,
    AUTO_MOTOR_SPORT,
    SONY_AXN,
    BIBEL_TV,
    CRIME_INVESTIGATION,
    DF1,
    ARD,
    EAGLE_TV,
    EURONEWS,
    AMAZON,
    NTV,
    RTL_NITRO,
    PHOENIX,
    PRO7_FUN,
    PRO7,
    S_SPORT_FOOTBALL,
    SIXX,
    UNIVERSAL_TV,
    ARTE,
    CARTOON_NETWORK,
    HISTORY,
    KINOWELT,
    SYFY,
    SUPER_RTL,
    TLC,
    SPORTDEUTSCHLAND,
    CINEDOME,
    // Major DACH complements
    ZDF,
    ZDF_NEO,
    ZDF_INFO,
    RTL,
    RTL_ZWEI,
    RTL_UP,
    VOX,
    SAT_1,
    SPORT1,
    DAZN,
    SRF,
    COMEDY_CENTRAL,
    ONE,
    TAGESSCHAU24,
    ARD_ALPHA
}

fun ChannelBrand.usesLightBackdrop(): Boolean = when (this) {
    ChannelBrand.SKY,
    ChannelBrand.AMAZON,
    ChannelBrand.NAT_GEO,
    ChannelBrand.NAT_GEO_WILD,
    ChannelBrand.ANIMAL_PLANET,
    ChannelBrand.DISCOVERY,
    ChannelBrand.HISTORY,
    ChannelBrand.ORF,
    ChannelBrand.ORF_2,
    ChannelBrand.FC_BAYERN,
    ChannelBrand.WARNER -> true
    else -> false
}

@Composable
fun BrandLogoBadge(
    brand: ChannelBrand,
    modifier: Modifier = Modifier
) {
    when (brand) {
        ChannelBrand.SKY -> SkySpectrumBadge(modifier)
        ChannelBrand.KABEL_1_DOKU -> KabelOneBadge(isDoku = true, modifier = modifier)
        ChannelBrand.KABEL_EINS -> KabelOneBadge(isDoku = false, modifier = modifier)
        ChannelBrand.N24 -> SolidBrandBadge(
            bg = Color(0xFF003B7E),
            text = "N24",
            textColor = Color.White,
            accentBar = Color(0xFFFF6600),
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.SERVUS_TV -> SolidBrandBadge(
            bg = Color(0xFF102A43),
            text = "Servus",
            subText = "TV",
            textColor = Color.White,
            subColor = Color(0xFFE53935),
            fontSizeSp = 10.5f,
            modifier = modifier
        )
        ChannelBrand.NAT_GEO, ChannelBrand.NAT_GEO_WILD -> NatGeoFrameBadge(
            isWild = brand == ChannelBrand.NAT_GEO_WILD,
            modifier = modifier
        )
        ChannelBrand.WARNER -> WarnerShieldBadge(modifier)
        ChannelBrand.MAGENTA -> SolidBrandBadge(
            bg = Color(0xFFE20074),
            text = "MAGENTA",
            textColor = Color.White,
            fontSizeSp = 8.5f,
            letterSpacingSp = 0.2f,
            modifier = modifier
        )
        ChannelBrand.MTV -> SolidBrandBadge(
            bg = Color(0xFF111111),
            text = "MTV",
            textColor = Color(0xFFFFD000),
            borderColor = Color(0xFFFFD000),
            fontSizeSp = 15f,
            modifier = modifier
        )
        ChannelBrand.WELT -> SolidBrandBadge(
            bg = Color(0xFF002F6C),
            text = "WELT",
            textColor = Color.White,
            accentBar = Color(0xFFFF6600),
            fontSizeSp = 12f,
            modifier = modifier
        )
        ChannelBrand.SAT_3 -> SolidBrandBadge(
            bg = Color(0xFFE30613),
            text = "3sat",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.ANIMAL_PLANET -> SolidBrandBadge(
            bg = Color(0xFF0B4F6C),
            text = "ANIMAL",
            subText = "PLANET",
            textColor = Color(0xFF9BE564),
            subColor = Color.White,
            fontSizeSp = 8.5f,
            modifier = modifier
        )
        ChannelBrand.ANIXE -> SolidBrandBadge(
            bg = Color(0xFF0055A4),
            text = "ANIXE",
            textColor = Color.White,
            accentBar = Color(0xFF00B4D8),
            fontSizeSp = 10.5f,
            modifier = modifier
        )
        ChannelBrand.DISNEY_CHANNEL -> SolidBrandBadge(
            bg = Color(0xFF0057B8),
            text = "Disney",
            subText = "CHANNEL",
            textColor = Color.White,
            subColor = Color(0xFFFFE566),
            fontSizeSp = 11f,
            italic = true,
            modifier = modifier
        )
        ChannelBrand.DMAX -> SolidBrandBadge(
            bg = Color(0xFF0D1B2A),
            text = "DMAX",
            textColor = Color(0xFF7CB518),
            borderColor = Color(0xFF7CB518),
            fontSizeSp = 11.5f,
            modifier = modifier
        )
        ChannelBrand.DYN_SPORTS -> SolidBrandBadge(
            bg = Color(0xFF001C3D),
            text = "DYN",
            subText = "SPORT",
            textColor = Color(0xFF00E5FF),
            subColor = Color.White,
            fontSizeSp = 12.5f,
            modifier = modifier
        )
        ChannelBrand.FC_BAYERN -> FcBayernBadge(modifier)
        ChannelBrand.ESPORTS -> SolidBrandBadge(
            bg = Color(0xFF141824),
            text = "eSports",
            textColor = Color(0xFF00F5D4),
            borderColor = Color(0xFF00F5D4),
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.FOX -> SolidBrandBadge(
            bg = Color(0xFF003366),
            text = "FOX",
            textColor = Color.White,
            accentBar = Color(0xFFFFCC00),
            fontSizeSp = 15f,
            modifier = modifier
        )
        ChannelBrand.KIKA -> SolidBrandBadge(
            bg = Color(0xFF009B77),
            text = "KiKA",
            textColor = Color.White,
            accentBar = Color(0xFFFFD000),
            fontSizeSp = 13.5f,
            modifier = modifier
        )
        ChannelBrand.NICKELODEON -> SolidBrandBadge(
            bg = Color(0xFFFF6600),
            text = "nick",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.SPORTDIGITAL -> SolidBrandBadge(
            bg = Color(0xFF101010),
            text = "SPORT",
            subText = "DIGITAL",
            textColor = Color(0xFFFFD000),
            subColor = Color.White,
            borderColor = Color(0xFFFFD000),
            fontSizeSp = 8.5f,
            modifier = modifier
        )
        ChannelBrand.TELE5 -> SolidBrandBadge(
            bg = Color(0xFF1B1F3B),
            text = "TELE 5",
            textColor = Color(0xFFFFCC00),
            borderColor = Color(0xFFFFCC00),
            fontSizeSp = 10.5f,
            modifier = modifier
        )
        ChannelBrand.TNT_COMEDY -> SolidBrandBadge(
            bg = Color(0xFF1E1E1E),
            text = "TNT",
            subText = "COMEDY",
            textColor = Color(0xFFFF3B6B),
            subColor = Color.White,
            borderColor = Color(0xFFFF3B6B),
            fontSizeSp = 12f,
            modifier = modifier
        )
        ChannelBrand.DISCOVERY -> SolidBrandBadge(
            bg = Color(0xFF003DA5),
            text = "Discovery",
            textColor = Color.White,
            accentBar = Color(0xFF00A8E8),
            fontSizeSp = 8f,
            modifier = modifier
        )
        ChannelBrand.EUROSPORT -> SolidBrandBadge(
            bg = Color(0xFF001489),
            text = "EURO",
            subText = "SPORT",
            textColor = Color.White,
            subColor = Color(0xFFFF3333),
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.ORF -> OrfBadge(label = "ORF", modifier = modifier)
        ChannelBrand.ORF_2 -> OrfBadge(label = "ORF 2", modifier = modifier)
        ChannelBrand.ROMANCE_TV -> SolidBrandBadge(
            bg = Color(0xFF9C1B5B),
            text = "Romance",
            subText = "TV",
            textColor = Color.White,
            subColor = Color(0xFFFFC2DC),
            fontSizeSp = 8.5f,
            italic = true,
            modifier = modifier
        )
        ChannelBrand.STREET_13 -> SolidBrandBadge(
            bg = Color(0xFF141414),
            text = "13TH",
            subText = "STREET",
            textColor = Color(0xFFFF2E2E),
            subColor = Color.White,
            borderColor = Color(0xFFFF2E2E),
            fontSizeSp = 10.5f,
            modifier = modifier
        )
        ChannelBrand.AUTO_MOTOR_SPORT -> SolidBrandBadge(
            bg = Color(0xFFB71C1C),
            text = "auto",
            subText = "motor·sport",
            textColor = Color.White,
            subColor = Color(0xFFFFE566),
            fontSizeSp = 8.5f,
            modifier = modifier
        )
        ChannelBrand.SONY_AXN -> SolidBrandBadge(
            bg = Color(0xFF1A1A1A),
            text = "AXN",
            subText = "SONY",
            textColor = Color(0xFFFF2424),
            subColor = Color.White,
            borderColor = Color(0xFFFF2424),
            fontSizeSp = 13f,
            modifier = modifier
        )
        ChannelBrand.BIBEL_TV -> SolidBrandBadge(
            bg = Color(0xFF005C99),
            text = "Bibel",
            subText = "TV",
            textColor = Color.White,
            subColor = Color(0xFFFFD000),
            fontSizeSp = 11f,
            modifier = modifier
        )
        ChannelBrand.CRIME_INVESTIGATION -> SolidBrandBadge(
            bg = Color(0xFF1B1B1B),
            text = "C+I",
            subText = "CRIME",
            textColor = Color(0xFFE53935),
            subColor = Color.White,
            borderColor = Color(0xFFE53935),
            fontSizeSp = 13f,
            modifier = modifier
        )
        ChannelBrand.DF1 -> SolidBrandBadge(
            bg = Color(0xFF0B2545),
            text = "DF1",
            textColor = Color.White,
            accentBar = Color(0xFF00B4D8),
            fontSizeSp = 14.5f,
            modifier = modifier
        )
        ChannelBrand.ARD -> SolidBrandBadge(
            bg = Color(0xFF0038A8),
            text = "ARD",
            subText = "Das Erste",
            textColor = Color.White,
            subColor = Color(0xFFCCE0FF),
            fontSizeSp = 12f,
            modifier = modifier
        )
        ChannelBrand.EAGLE_TV -> SolidBrandBadge(
            bg = Color(0xFF212121),
            text = "EAGLE",
            subText = "TV",
            textColor = Color(0xFFFFD000),
            subColor = Color.White,
            borderColor = Color(0xFFFFD000),
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.EURONEWS -> SolidBrandBadge(
            bg = Color(0xFF003399),
            text = "euro",
            subText = "news.",
            textColor = Color.White,
            subColor = Color(0xFF66CCFF),
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.AMAZON -> AmazonBadge(modifier)
        ChannelBrand.NTV -> SolidBrandBadge(
            bg = Color(0xFF003A70),
            text = "n-tv",
            textColor = Color.White,
            accentBar = Color(0xFF00A0DF),
            fontSizeSp = 13.5f,
            modifier = modifier
        )
        ChannelBrand.RTL_NITRO -> SolidBrandBadge(
            bg = Color(0xFF0E0E0E),
            text = "NITRO",
            textColor = Color(0xFFFFD000),
            borderColor = Color(0xFFD41122),
            fontSizeSp = 10.5f,
            modifier = modifier
        )
        ChannelBrand.PHOENIX -> SolidBrandBadge(
            bg = Color(0xFF005B6A),
            text = "phoenix",
            textColor = Color.White,
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.PRO7_FUN -> SolidBrandBadge(
            bg = Color(0xFFD50000),
            text = "Pro7",
            subText = "FUN",
            textColor = Color.White,
            subColor = Color(0xFFFFE566),
            fontSizeSp = 11.5f,
            modifier = modifier
        )
        ChannelBrand.PRO7 -> SolidBrandBadge(
            bg = Color(0xFFD50000),
            text = "Pro7",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.S_SPORT_FOOTBALL -> FootballSportBadge(modifier)
        ChannelBrand.SIXX -> SolidBrandBadge(
            bg = Color(0xFF8E24AA),
            text = "sixx",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.UNIVERSAL_TV -> SolidBrandBadge(
            bg = Color(0xFF0F2942),
            text = "UNIV.",
            subText = "TV",
            textColor = Color.White,
            subColor = Color(0xFF64B5F6),
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.ARTE -> SolidBrandBadge(
            bg = Color(0xFFFA4616),
            text = "arte",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.CARTOON_NETWORK -> CartoonNetworkBadge(modifier)
        ChannelBrand.HISTORY -> SolidBrandBadge(
            bg = Color(0xFF1A1A1A),
            text = "H",
            subText = "HISTORY",
            textColor = Color(0xFFFFD000),
            subColor = Color.White,
            borderColor = Color(0xFFFFD000),
            fontSizeSp = 13f,
            modifier = modifier
        )
        ChannelBrand.KINOWELT -> SolidBrandBadge(
            bg = Color(0xFF1E293B),
            text = "KINO",
            subText = "WELT TV",
            textColor = Color(0xFFFFB703),
            subColor = Color.White,
            fontSizeSp = 10f,
            modifier = modifier
        )
        ChannelBrand.SYFY -> SolidBrandBadge(
            bg = Color(0xFF4A148C),
            text = "SYFY",
            textColor = Color(0xFFCE93D8),
            borderColor = Color(0xFFBA68C8),
            fontSizeSp = 12.5f,
            modifier = modifier
        )
        ChannelBrand.SUPER_RTL -> SolidBrandBadge(
            bg = Color(0xFFFF5722),
            text = "SUPER",
            subText = "RTL",
            textColor = Color.White,
            subColor = Color(0xFFFFE566),
            fontSizeSp = 9f,
            modifier = modifier
        )
        ChannelBrand.TLC -> SolidBrandBadge(
            bg = Color(0xFFC2185B),
            text = "TLC",
            textColor = Color.White,
            fontSizeSp = 14.5f,
            modifier = modifier
        )
        ChannelBrand.SPORTDEUTSCHLAND -> SolidBrandBadge(
            bg = Color(0xFF002D72),
            text = "SPORT",
            subText = "DE.TV",
            textColor = Color.White,
            subColor = Color(0xFFFFCC00),
            accentBar = Color(0xFFD41122),
            fontSizeSp = 9f,
            modifier = modifier
        )
        ChannelBrand.CINEDOME -> SolidBrandBadge(
            bg = Color(0xFF1F1229),
            text = "CINE",
            subText = "DOME",
            textColor = Color(0xFFFFD000),
            subColor = Color.White,
            borderColor = Color(0xFF9B5DE5),
            fontSizeSp = 10f,
            modifier = modifier
        )
        ChannelBrand.ZDF -> SolidBrandBadge(
            bg = Color(0xFFFA7D19),
            text = "ZDF",
            textColor = Color.White,
            fontSizeSp = 15f,
            modifier = modifier
        )
        ChannelBrand.ZDF_NEO -> SolidBrandBadge(
            bg = Color(0xFF00B16A),
            text = "ZDF",
            subText = "neo",
            textColor = Color.White,
            subColor = Color(0xFFE0F7EC),
            fontSizeSp = 10f,
            modifier = modifier
        )
        ChannelBrand.ZDF_INFO -> SolidBrandBadge(
            bg = Color(0xFF005A9C),
            text = "ZDF",
            subText = "info",
            textColor = Color.White,
            subColor = Color(0xFFCCE7FF),
            fontSizeSp = 10f,
            modifier = modifier
        )
        ChannelBrand.RTL -> SolidBrandBadge(
            bg = Color(0xFF111111),
            text = "RTL",
            textColor = Color(0xFFFF6B57),
            borderColor = Color(0xFFFF6B57),
            fontSizeSp = 14.5f,
            modifier = modifier
        )
        ChannelBrand.RTL_ZWEI -> SolidBrandBadge(
            bg = Color(0xFF1A1A2E),
            text = "RTL",
            subText = "ZWEI",
            textColor = Color.White,
            subColor = Color(0xFFFF3B30),
            fontSizeSp = 10f,
            modifier = modifier
        )
        ChannelBrand.RTL_UP -> SolidBrandBadge(
            bg = Color(0xFF3E1F47),
            text = "RTLup",
            textColor = Color(0xFFFF85C0),
            fontSizeSp = 10.5f,
            modifier = modifier
        )
        ChannelBrand.VOX -> SolidBrandBadge(
            bg = Color(0xFFE2001A),
            text = "VOX",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.SAT_1 -> SolidBrandBadge(
            bg = Color(0xFF003B7E),
            text = "SAT.1",
            textColor = Color.White,
            accentBar = Color(0xFFFFCC00),
            fontSizeSp = 12f,
            modifier = modifier
        )
        ChannelBrand.SPORT1 -> SolidBrandBadge(
            bg = Color(0xFF111111),
            text = "SPORT1",
            textColor = Color(0xFFFFD000),
            borderColor = Color(0xFFFFD000),
            fontSizeSp = 9.5f,
            modifier = modifier
        )
        ChannelBrand.DAZN -> SolidBrandBadge(
            bg = Color(0xFF0C161C),
            text = "DAZN",
            textColor = Color.White,
            borderColor = Color.White.copy(alpha = 0.7f),
            fontSizeSp = 12f,
            modifier = modifier
        )
        ChannelBrand.SRF -> SolidBrandBadge(
            bg = Color(0xFFAF001E),
            text = "SRF",
            textColor = Color.White,
            fontSizeSp = 14f,
            modifier = modifier
        )
        ChannelBrand.COMEDY_CENTRAL -> SolidBrandBadge(
            bg = Color(0xFF111111),
            text = "COMEDY",
            subText = "CENTRAL",
            textColor = Color(0xFFFFD000),
            subColor = Color.White,
            fontSizeSp = 8f,
            modifier = modifier
        )
        ChannelBrand.ONE -> SolidBrandBadge(
            bg = Color(0xFF0057A8),
            text = "ONE",
            textColor = Color.White,
            fontSizeSp = 13.5f,
            modifier = modifier
        )
        ChannelBrand.TAGESSCHAU24 -> SolidBrandBadge(
            bg = Color(0xFF001E4F),
            text = "ts",
            subText = "24",
            textColor = Color.White,
            subColor = Color(0xFF4CC9F0),
            fontSizeSp = 11.5f,
            modifier = modifier
        )
        ChannelBrand.ARD_ALPHA -> SolidBrandBadge(
            bg = Color(0xFF1B3A6B),
            text = "ARD",
            subText = "alpha",
            textColor = Color.White,
            subColor = Color(0xFFFFB703),
            fontSizeSp = 10f,
            modifier = modifier
        )
    }
}

@Composable
private fun SkySpectrumBadge(modifier: Modifier = Modifier) {
    val skyBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFFFF6A00),
                Color(0xFFFF0058),
                Color(0xFF9B1EFF),
                Color(0xFF0072CE)
            ),
            start = Offset(0f, 0f),
            end = Offset(140f, 80f)
        )
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(Color.White.copy(alpha = 0.96f))
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Text(
            text = "sky",
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 18.sp,
            lineHeight = 20.sp,
            letterSpacing = (-0.5).sp,
            maxLines = 1,
            softWrap = false,
            style = androidx.compose.ui.text.TextStyle(brush = skyBrush)
        )
    }
}

@Composable
private fun KabelOneBadge(isDoku: Boolean, modifier: Modifier = Modifier) {
    SolidBrandBadge(
        bg = if (isDoku) Color(0xFF0E2A47) else Color(0xFF1F242D),
        text = "kabel 1",
        subText = if (isDoku) "DOKU" else null,
        textColor = Color(0xFFFF6600),
        subColor = Color.White,
        borderColor = Color(0xFFFF6600),
        fontSizeSp = if (isDoku) 9f else 10.5f,
        modifier = modifier
    )
}

@Composable
private fun NatGeoFrameBadge(isWild: Boolean, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(Color(0xFF111111))
            .border(2.dp, Color(0xFFFFCC00), RoundedCornerShape(8.dp))
            .padding(horizontal = 3.dp, vertical = 1.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "NAT GEO",
                color = Color.White,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 7.8.sp,
                lineHeight = 9.sp,
                maxLines = 1,
                softWrap = false
            )
            if (isWild) {
                Text(
                    text = "WILD",
                    color = Color(0xFFFFCC00),
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 7.sp,
                    lineHeight = 8.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun WarnerShieldBadge(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(
                Brush.verticalGradient(listOf(Color(0xFF0047AB), Color(0xFF002157)))
            )
            .border(1.5.dp, Color(0xFFFFD000), RoundedCornerShape(8.dp))
    ) {
        Text(
            text = "WB",
            color = Color(0xFFFFD000),
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun FcBayernBadge(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(Color(0xFFDC052D))
            .border(1.5.dp, Color.White, RoundedCornerShape(8.dp))
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "FCB",
                color = Color.White,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "BAYERN",
                color = Color(0xFFCCE5FF),
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 6.2.sp,
                lineHeight = 7.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun OrfBadge(label: String, modifier: Modifier = Modifier) {
    SolidBrandBadge(
        bg = Color(0xFFC8102E),
        text = label,
        textColor = Color.White,
        fontSizeSp = if (label.length > 3) 11.5f else 14f,
        modifier = modifier
    )
}

@Composable
private fun AmazonBadge(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(Color(0xFF131921))
            .border(1.dp, Color(0xFFFF9900), RoundedCornerShape(8.dp))
            .padding(horizontal = 3.dp, vertical = 2.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "amazon",
                color = Color.White,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 8.2.sp,
                lineHeight = 9.5.sp,
                maxLines = 1,
                softWrap = false
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .padding(horizontal = 6.dp)
            ) {
                val path = Path().apply {
                    moveTo(0f, 1f)
                    quadraticTo(size.width * 0.5f, size.height * 1.15f, size.width, 1f)
                }
                drawPath(
                    path = path,
                    color = Color(0xFFFF9900),
                    style = Stroke(width = 2.2f, cap = StrokeCap.Round)
                )
            }
        }
    }
}

@Composable
private fun CartoonNetworkBadge(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxSize()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Text(
                text = "C",
                color = Color.White,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                maxLines = 1,
                softWrap = false
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.White)
        ) {
            Text(
                text = "N",
                color = Color.Black,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun FootballSportBadge(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .background(Color(0xFF0A2E1E))
            .border(1.dp, Color(0xFF2EE58D), RoundedCornerShape(8.dp))
            .padding(horizontal = 3.dp)
    ) {
        Canvas(modifier = Modifier.size(12.dp)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = Color.White, radius = r, center = c)
            drawCircle(color = Color.Black, radius = r * 0.42f, center = c)
            drawCircle(color = Color.Black, radius = r, center = c, style = Stroke(width = 1.4f))
        }
        Text(
            text = "S",
            color = Color(0xFF2EE58D),
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(start = 3.dp)
        )
    }
}

@Composable
private fun SolidBrandBadge(
    bg: Color,
    text: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    subText: String? = null,
    subColor: Color = Color.White,
    accentBar: Color? = null,
    borderColor: Color? = null,
    fontSizeSp: Float = 12f,
    letterSpacingSp: Float = 0f,
    italic: Boolean = false
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(bg)
            .then(
                if (borderColor != null) {
                    Modifier.border(1.2.dp, borderColor, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
    ) {
        if (accentBar != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accentBar)
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 1.dp)
        ) {
            Text(
                text = text,
                color = textColor,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp + 1f).sp,
                letterSpacing = letterSpacingSp.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
            if (!subText.isNullOrBlank()) {
                Text(
                    text = subText,
                    color = subColor,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 6.8.sp,
                    lineHeight = 7.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
