package com.jjrapps.constanza.e2e

import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput

/**
 * Fills the open habit editor with a reminder and [name], and taps Save.
 *
 * **The switch goes first, before anything opens the keyboard.** Typing focuses the name field, and
 * the real keyboard then arrives at a moment Compose's idling does not wait for: the Save bar rises
 * above it and the scrolling form shrinks. `performClick` taps at coordinates, so a keyboard landing
 * between the scroll and the tap left the switch outside the visible form and the tap hit nothing.
 * The habit was then saved with no reminder. On api37 this happened in 2 of 20 repetitions.
 *
 * The switch is addressed as "the one toggleable node" rather than by its label, because unlike the
 * habit list's archived filter this row is not `toggleable` as a whole: tapping its label does
 * nothing. [assertIsOn] is what makes a lost tap fail here, by name, instead of later as a habit
 * that mysteriously has no occurrences.
 */
fun ComposeTestRule.saveNewHabitWithReminder(name: String, nameLabel: String, saveLabel: String) {
    onNode(isToggleable()).performScrollTo().performClick()
    onNode(isToggleable()).assertIsOn()
    onNodeWithText(nameLabel).performScrollTo().performTextInput(name)
    onNodeWithText(saveLabel).performClick()
}
