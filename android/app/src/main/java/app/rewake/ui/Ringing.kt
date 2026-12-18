package app.rewake.ui

import app.rewake.tr
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Fmt
import app.rewake.Ringing
import java.time.LocalDateTime

@Composable
fun RingingScreen(r: Ringing, now: State<LocalDateTime>, use24h: Boolean, onSnooze: (Int) -> Unit, onStop: () -> Unit) {
    val t = rememberInfiniteTransition(label = "ring")
    val pulse by t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    val minute by rememberMinute(now)
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1C1C1E), Color.Black))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AlarmIcon(Ios.orange, 44.dp, Modifier.graphicsLayer { alpha = pulse })
            Spacer(Modifier.height(12.dp))
            Txt(r.label, 30.sp, color = Ios.label2, weight = FontWeight.Medium)
            Txt(Fmt.time(minute.hour, minute.minute, use24h), 170.sp, family = Ios.display, weight = FontWeight.SemiBold,
                tnum = true, letter = (-4).sp, lineHeight = 180.sp)
            Spacer(Modifier.height(30.dp))
            if (r.canSnooze) {
                Pill(tr("Snooze ${r.snoozeMin} min", "Posponer ${r.snoozeMin} min"), Modifier.width(480.dp), bg = Ios.orange, fg = Color.Black, size = 30.sp, height = 96.dp) { onSnooze(r.snoozeMin) }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(5, 10, 15, 20, 30).filter { it != r.snoozeMin }.forEach { m ->
                        Box(Modifier.width(104.dp).height(52.dp).clip(RoundedCornerShape(50)).background(Ios.card2).tap { onSnooze(m) },
                            contentAlignment = Alignment.Center) { Txt("$m min", 18.sp, weight = FontWeight.SemiBold, maxLines = 1) }
                    }
                }
                Spacer(Modifier.height(22.dp))
            }
            Pill(tr("Stop", "Detener"), Modifier.width(480.dp), bg = Ios.card3, size = 26.sp, height = 76.dp, onClick = onStop)
            Spacer(Modifier.height(14.dp))
            Txt(tr("Volume buttons snooze the alarm", "Los botones de volumen posponen la alarma"), 15.sp, color = Ios.label3, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
