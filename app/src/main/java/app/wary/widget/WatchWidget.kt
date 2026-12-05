package app.wary.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.wary.MainActivity
import app.wary.container
import app.wary.core.Format
import app.wary.data.store.StoredLevel
import app.wary.data.store.WatchItem
import app.wary.ui.quick.QuickCheckActivity

class WatchWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = context.container.store.watchlistNow()
        provideContent {
            GlanceTheme {
                WidgetBody(items.take(5))
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) {
            runCatching { WatchWidget().updateAll(context) }
        }
    }
}

class WatchWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WatchWidget()
}

private val Bg = ColorProvider(Color(0xFF11141B))
private val Row = ColorProvider(Color(0xFF181C25))
private val TextMain = ColorProvider(Color(0xFFE8EBF2))
private val TextMuted = ColorProvider(Color(0xFF9AA3B5))
private val Brand = ColorProvider(Color(0xFF8B7CFF))
private val Gain = ColorProvider(Color(0xFF41D98D))
private val Loss = ColorProvider(Color(0xFFFF6B6E))

private fun levelColor(level: StoredLevel) = ColorProvider(
    when (level) {
        StoredLevel.DANGER -> Color(0xFFFF6B6E)
        StoredLevel.CAUTION -> Color(0xFFFFB648)
        StoredLevel.CLEAR -> Color(0xFF41D98D)
        StoredLevel.UNKNOWN -> Color(0xFF9AA3B5)
    },
)

@Composable
private fun WidgetBody(items: List<WatchItem>) {
    Column(
        modifier = GlanceModifier.fillMaxSize().background(Bg).cornerRadius(20.dp).padding(12.dp),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Wary",
                style = TextStyle(color = Brand, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(Intent(Intent.ACTION_MAIN).setClassName("app.wary", MainActivity::class.java.name))),
            )
            Text(
                "Check copied",
                style = TextStyle(color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier
                    .background(Row)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .clickable(
                        actionStartActivity(
                            Intent(QuickCheckActivity.ACTION_CHECK_CLIPBOARD).setClassName("app.wary", QuickCheckActivity::class.java.name),
                        ),
                    ),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        if (items.isEmpty()) {
            Text(
                "Watch a token in Wary to see it here. Alerts arrive even when the app is closed.",
                style = TextStyle(color = TextMuted, fontSize = 12.sp),
            )
        } else {
            items.forEach { item ->
                WidgetRow(item)
                Spacer(GlanceModifier.height(4.dp))
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        Text("Data by Coingecko API", style = TextStyle(color = TextMuted, fontSize = 10.sp))
    }
}

@Composable
private fun WidgetRow(item: WatchItem) {
    val change = item.lastChange24h
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(Row)
            .cornerRadius(12.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .clickable(
                actionStartActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("wary://token/${item.mint}")).setClassName("app.wary", MainActivity::class.java.name),
                ),
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = GlanceModifier.size(10.dp).background(levelColor(item.level)).cornerRadius(5.dp)) {}
        Spacer(GlanceModifier.width(8.dp))
        Text(
            item.symbol ?: item.mint.take(4),
            style = TextStyle(color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.Bold),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )
        Text(Format.usdPrice(item.lastPriceUsd), style = TextStyle(color = TextMain, fontSize = 13.sp))
        Spacer(GlanceModifier.width(8.dp))
        Text(
            Format.percentSigned(change),
            style = TextStyle(color = if ((change ?: 0.0) >= 0) Gain else Loss, fontSize = 12.sp, fontWeight = FontWeight.Medium),
        )
    }
}
