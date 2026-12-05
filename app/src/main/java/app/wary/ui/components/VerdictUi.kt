package app.wary.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.wary.core.Format
import app.wary.risk.CheckResult
import app.wary.risk.CheckStatus
import app.wary.risk.Verdict
import app.wary.risk.VerdictLevel
import app.wary.ui.theme.WaryThemeExt

data class Tone(val color: Color, val container: Color, val onContainer: Color, val icon: ImageVector, val label: String)

@Composable
fun toneFor(level: VerdictLevel): Tone {
    val v = WaryThemeExt.verdict
    return when (level) {
        VerdictLevel.DANGER -> Tone(v.danger, v.dangerContainer, v.onDangerContainer, Icons.Rounded.GppBad, "High risk")
        VerdictLevel.CAUTION -> Tone(v.caution, v.cautionContainer, v.onCautionContainer, Icons.Rounded.GppMaybe, "Caution")
        VerdictLevel.CLEAR -> Tone(v.clear, v.clearContainer, v.onClearContainer, Icons.Rounded.GppGood, "No red flags")
        VerdictLevel.UNKNOWN -> Tone(v.unknown, v.unknownContainer, v.onUnknownContainer, Icons.AutoMirrored.Rounded.HelpOutline, "Not enough data")
    }
}

@Composable
fun toneFor(status: CheckStatus): Tone {
    val v = WaryThemeExt.verdict
    return when (status) {
        CheckStatus.FAIL -> Tone(v.danger, v.dangerContainer, v.onDangerContainer, Icons.Rounded.Report, "Red flag")
        CheckStatus.WARN -> Tone(v.caution, v.cautionContainer, v.onCautionContainer, Icons.Rounded.Warning, "Warning")
        CheckStatus.PASS -> Tone(v.clear, v.clearContainer, v.onClearContainer, Icons.Rounded.CheckCircle, "OK")
        CheckStatus.INFO -> Tone(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Icons.Rounded.Info, "Info")
        CheckStatus.UNKNOWN -> Tone(v.unknown, v.unknownContainer, v.onUnknownContainer, Icons.AutoMirrored.Rounded.HelpOutline, "No data")
    }
}

@Composable
fun VerdictPill(level: VerdictLevel, modifier: Modifier = Modifier, compact: Boolean = false) {
    val tone = toneFor(level)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(tone.container)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 3.dp else 5.dp)
            .semantics { contentDescription = "Verdict: ${tone.label}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(if (compact) 14.dp else 16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            tone.label,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = tone.onContainer,
        )
    }
}

@Composable
fun VerdictHero(verdict: Verdict, modifier: Modifier = Modifier, showReasons: Boolean = true) {
    val tone = toneFor(verdict.level)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = tone.container,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(tone.color.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(verdict.title, style = MaterialTheme.typography.headlineSmall, color = tone.onContainer)
                    Text(verdict.headline, style = MaterialTheme.typography.bodyMedium, color = tone.onContainer.copy(alpha = 0.85f))
                }
            }
            if (showReasons && verdict.reasons.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                verdict.reasons.forEach { reason ->
                    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier
                                .padding(top = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(tone.color),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(reason, style = MaterialTheme.typography.bodyMedium, color = tone.onContainer)
                    }
                }
            }
        }
    }
}

@Composable
fun CheckRow(check: CheckResult, modifier: Modifier = Modifier, initiallyExpanded: Boolean = false) {
    var expanded by rememberSaveable(check.id) { mutableStateOf(initiallyExpanded) }
    val tone = toneFor(check.status)
    val canExpand = check.evidence.isNotEmpty() || check.explainer != null
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = canExpand, role = Role.Button, onClickLabel = if (expanded) "Hide data" else "Show data") {
                expanded = !expanded
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(tone.icon, contentDescription = tone.label, tint = tone.color, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(check.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(check.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canExpand) {
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(start = 32.dp, top = 8.dp)) {
                check.explainer?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                }
                check.evidence.forEach { e ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
                            .padding(10.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(e.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            Text(e.value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "${e.source} · ${e.endpoint}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Field: ${e.field}" + (e.asOf?.let { " · as of ${Format.ago(it)}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FlagCounts(fails: Int, warns: Int, modifier: Modifier = Modifier, iconSize: Dp = 14.dp) {
    val v = WaryThemeExt.verdict
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (fails > 0) {
            Icon(Icons.Rounded.Report, null, tint = v.danger, modifier = Modifier.size(iconSize))
            Text(" $fails", style = MaterialTheme.typography.labelSmall, color = v.danger)
            Spacer(Modifier.width(8.dp))
        }
        if (warns > 0) {
            Icon(Icons.Rounded.Warning, null, tint = v.caution, modifier = Modifier.size(iconSize))
            Text(" $warns", style = MaterialTheme.typography.labelSmall, color = v.caution)
        }
    }
}
