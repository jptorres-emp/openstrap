@file:Suppress("MatchingDeclarationName")

package org.openstrap.app.ui.device

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.data.JournalHabit
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.CardFill
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.SwitchRow

/** What a journal day has ticked, as one stable value for Compose. */
@Immutable
data class JournalTicks(val habits: Set<JournalHabit>)

/**
 * Yesterday's journal in a sheet (the fork's, jptorres-emp/openstrap), from the You page and the Reports page: a
 * switch for each habit, filled in with what was ticked ([ticked]), then Cancel and Save. Save keeps them, even with
 * none ticked (the day then counts as one without them, [onSave]); Cancel, or pulling the sheet down, changes nothing.
 */
@Composable
internal fun JournalSheet(ticked: JournalTicks, onSave: (Set<JournalHabit>) -> Unit, onDismiss: () -> Unit) {
    var shown by rememberJournalTicks(ticked)
    HaloSheet(
        onDismiss, stringResource(R.string.fork_journal_title), note = stringResource(R.string.fork_journal_note),
        footer = {
            ButtonPair(
                stringResource(R.string.you_action_cancel), onDismiss, stringResource(R.string.you_action_save), { onSave(shown.habits) },
            )
        },
    ) {
        JournalContent(shown, { h, on -> shown = shown.with(h, on) })
    }
}

/** These with [habit] ticked or not. */
internal fun JournalTicks.with(habit: JournalHabit, on: Boolean): JournalTicks = JournalTicks(if (on) habits + habit else habits - habit)

/**
 * What's ticked while the sheet is open, [first] as it opens. The page behind draws itself again on every sync and
 * connection change, which must never put the switches back; they last through a rotation too.
 */
@Composable
internal fun rememberJournalTicks(first: JournalTicks): MutableState<JournalTicks> =
    rememberSaveable(stateSaver = TicksSaver) { mutableStateOf(first) }

private val TicksSaver = Saver<JournalTicks, String>(
    save = { t -> t.habits.joinToString(",") { it.key } },
    restore = { s -> JournalTicks(s.split(',').mapNotNull(JournalHabit::of).toSet()) },
)

/** The journal sheet's switches, one a habit with what counts under its name, in one card of rows. */
@Composable
internal fun JournalContent(ticked: JournalTicks, onTick: (JournalHabit, Boolean) -> Unit, modifier: Modifier = Modifier) {
    HaloCard(modifier, fill = CardFill.Rows) {
        JournalHabit.entries.forEachIndexed { i, h ->
            SwitchRow(stringResource(h.label), stringResource(h.hint), h in ticked.habits, { on -> onTick(h, on) }, divider = i > 0)
        }
    }
}
