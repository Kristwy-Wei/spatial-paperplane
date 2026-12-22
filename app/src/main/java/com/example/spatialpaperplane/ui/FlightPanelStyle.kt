package com.example.spatialpaperplane.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text

/** Shared appearance for every state of the one flight HUD Attachment. */
internal object FlightPanelStyle {
    val Ink = Color(0xFFE8F2EC)
    val Mint = Color(0xFFB4F6DF)
    val Dim = Color(0xFF9DBCB1)
    val Gold = Color(0xFFEDCF91)
    val Surface = Color(0xDC111B22)
    val Action = Color(0xFF293A40)
    val OnAccent = Color(0xFF172A25)
    val Error = Color(0xFFFFAC97)
    val PanelShape = RoundedCornerShape(12.dp)
    val ActionShape = RoundedCornerShape(8.dp)
}

@Composable
internal fun PanelHeading(title: String, caption: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(caption, fontSize = 11.sp, color = FlightPanelStyle.Dim, fontFamily = FontFamily.Monospace)
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = FlightPanelStyle.Ink)
    }
}

@Composable
internal fun PanelAction(label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    val accent = selected || primary
    Button(onClick = onClick, modifier = modifier, enabled = enabled, size = ButtonDefaults.Small,
        shape = FlightPanelStyle.ActionShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) FlightPanelStyle.Gold else if (selected) FlightPanelStyle.Mint else FlightPanelStyle.Action,
            contentColor = if (accent) FlightPanelStyle.OnAccent else FlightPanelStyle.Ink,
        )) { Text(label) }
}

@Composable
internal fun GuideStep(number: String, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(number, fontSize = 14.sp, color = FlightPanelStyle.Gold, fontFamily = FontFamily.Monospace)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FlightPanelStyle.Ink)
            Text(body, fontSize = 14.sp, color = FlightPanelStyle.Dim)
        }
    }
}
