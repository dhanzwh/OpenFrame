package org.openframe.player

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhaseOneLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchesIntoEmptyPlayerState() {
        composeRule.onNodeWithText("OpenFrame").assertIsDisplayed()
        composeRule.onNodeWithText("Choose a video to begin playback.").assertIsDisplayed()
        composeRule.onNodeWithText("Open video").assertIsDisplayed()
        composeRule.onNodeWithText("Restart").assertIsNotEnabled()
        composeRule.onNodeWithText("Audio (0)").assertIsNotEnabled()
        composeRule.onNodeWithText("Subtitles (0)").assertIsNotEnabled()
        composeRule.onNodeWithText("Playback: Idle").assertIsDisplayed()
    }
}
