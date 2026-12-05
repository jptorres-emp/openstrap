package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import org.openstrap.app.ui.components.cardNumber
import org.openstrap.app.ui.dashboard.NewsTag
import org.openstrap.app.ui.glow.draw.DotSize
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.Space

/*
 * The pieces the cards of Today and the tabs share: a number with its unit, and the status line under it.
 */

/**
 * A card's number in dots with its [unit] after it, or the dim waiting dash while there is no [value]. Used by
 * [CardNumber] and [EdgeValue].
 */
@Composable
internal fun NumberWithUnit(value: String?, unit: String?, modifier: Modifier = Modifier, dot: DotSize = DotSize.Edge) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        if (value != null) HaloBigNumber(value, cardNumberSize(dot), Modifier.cardNumber(value))
        else WaitingDash(Modifier.padding(vertical = Space.S8), onTile = true)
        if (unit != null && value != null) Text(
            unit, color = Ink.Secondary, style = GlowType.secondary, modifier = Modifier.padding(start = Space.S8),
        )
    }
}

/**
 * A card's number in dots with its [unit] and news [tag] after it ([NumberWithTag]), or the waiting dash. The tag
 * waits with the number. Used by the Sleep, Activity, Recovery and Healthspan cards.
 */
@Composable
internal fun CardNumber(value: String?, unit: String?, tag: NewsTag?, modifier: Modifier = Modifier, dot: DotSize = DotSize.Edge) {
    NumberWithTag(tag.takeIf { value != null }, modifier) { NumberWithUnit(value, unit, dot = dot) }
}

/**
 * The line under a card's number, ellipsised at [maxLines], [top] below the number. Each card passes the lines and gap
 * it has always used, so they differ from card to card.
 */
@Composable
internal fun CardStatus(
    text: String, top: Dp, maxLines: Int, modifier: Modifier = Modifier, color: Color = Ink.Secondary,
) = Text(
    text, modifier.padding(top = top), color = color, style = GlowType.secondary,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)
