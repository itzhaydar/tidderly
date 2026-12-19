package com.itzhaydar.tidderly

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

internal val Forest = Color(0xFF17372B)
internal val Lime = Color(0xFFDCF89D)
internal val SelectedTint = Color(0xFFE0EDDB)
private val PillTint = Color(0xFFEBF1E8)

internal enum class Symbol(val data: String) {
    Home("M3 10L12 3L21 10V20H15V14H9V20H3Z"),
    Explore("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12 M15.5 8.5L13.5 13.5L8.5 15.5L10.5 10.5Z"),
    Plus("M12 5V19M5 12H19"),
    Mic("M9 6A3 3 0 0 1 15 6V12A3 3 0 0 1 9 12Z M5 11V12A7 7 0 0 0 19 12V11M12 19V22M9 22H15"),
    Profile("M15.5 8A3.5 3.5 0 1 1 8.5 8A3.5 3.5 0 1 1 15.5 8 M5 21V19A7 5 0 0 1 19 19V21"),
    Arrow("M5 12H19M13 6L19 12L13 18"),
    Search("M16 10.5A5.5 5.5 0 1 1 5 10.5A5.5 5.5 0 1 1 16 10.5 M15 15L20 20"),
    Up("M12 19V5M6 11L12 5L18 11"),
    Chat("M20 11.5A7.5 7.5 0 0 1 12.5 19H5L6.3 16A7.5 7.5 0 1 1 20 11.5Z"),
    Layers("M12 3L21 8L12 13L3 8Z M3 12L12 17L21 12 M3 16L12 21L21 16"),
    Mountain("M2 19L9 8L13 14L16 10L22 19Z M19 5A2 2 0 1 1 15 5A2 2 0 1 1 19 5"),
    Book("M12 7V21M3 4H7A5 5 0 0 1 12 7A5 5 0 0 1 17 4H21V19H17A5 5 0 0 0 12 21A5 5 0 0 0 7 19H3Z"),
    Grid("M4 4H10V10H4Z M14 4H20V10H14Z M4 14H10V20H4Z M14 14H20V20H14Z"),
}

@Composable
internal fun LineIcon(symbol: Symbol, color: Color = Green, size: Dp = 20.dp) {
    val path = remember(symbol) { PathParser().parsePathString(symbol.data).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, this.size.height / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color, style = Stroke(1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun CommunityMark(theme: String, size: Dp = 26.dp, symbol: Symbol? = null) {
    val (mark, background, ink) = when (theme) {
        "lilac" -> Triple(Symbol.Layers, Color(0xFFECE5FC), Color(0xFF593DA4))
        "mint" -> Triple(Symbol.Mountain, Color(0xFFE1F2EA), Color(0xFF286B50))
        "peach" -> Triple(Symbol.Book, Color(0xFFFAE9D9), Color(0xFF92532B))
        else -> Triple(Symbol.Grid, Color(0xFFE3F0DA), Color(0xFF295B44))
    }
    Box(Modifier.size(size).background(background, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        LineIcon(symbol ?: mark, ink, if (size <= 26.dp) 15.dp else 19.dp)
    }
}

@Composable
internal fun LinkText(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 28.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, color = LinkGreen, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun Pill(label: String, icon: Symbol, onClick: (() -> Unit)? = null, selected: Boolean = false, enabled: Boolean = true) {
    val shape = RoundedCornerShape(50)
    val action = if (onClick == null) Modifier else Modifier
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { if (icon == Symbol.Up) this.selected = selected }
    Row(
        Modifier.clip(shape).background(if (selected) SelectedTint else PillTint)
            .then(action).defaultMinSize(minHeight = 44.dp).padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (selected) LinkGreen else Muted
        LineIcon(icon, color, 16.dp)
        Text(label, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun WelcomeHero(explore: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(Forest).padding(16.dp)) {
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 9.dp).rotate(-12f)
            .size(width = 60.dp, height = 44.dp).background(Color(0xFF254839), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) { LineIcon(Symbol.Chat, Color(0xFF63864D), 26.dp) }
        Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 28.dp).rotate(12f)
            .size(width = 36.dp, height = 26.dp).background(Color(0xFF618453), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) { Text("···", color = Forest, fontWeight = FontWeight.Bold) }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Find your people.", color = Color(0xFFF8FAEF), fontSize = 32.sp,
                lineHeight = 35.sp, letterSpacing = (-0.06).em, fontWeight = FontWeight.ExtraBold)
            Text("Join the conversation.", color = Color(0xFFD5F682), fontSize = 17.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-0.025).em)
            Button(explore, Modifier.padding(top = 13.dp), shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Explore communities", fontWeight = FontWeight.Bold)
                    LineIcon(Symbol.Arrow, Ink, 16.dp)
                }
            }
        }
    }
}

@Composable
internal fun MingleEntry(go: () -> Unit) {
    Panel(accent = Color(0xFF9CC78D)) {
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            CommunityMark("sky", 35.dp, Symbol.Mic)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Mingle", style = MaterialTheme.typography.titleLarge)
                Text("Meet someone new through a random voice conversation.", color = Muted)
                LinkText("Start mingling →", go)
            }
        }
    }
}
