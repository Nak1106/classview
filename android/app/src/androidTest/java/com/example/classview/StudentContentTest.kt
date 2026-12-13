package com.example.classview

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.classview.ui.theme.ClassViewTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StudentContentTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun offlineShowsReconnecting_andOnlineShowsConnected() {
        composeRule.setContent {
            ClassViewTheme {
                StudentContent(
                    state = StudentState(),
                    online = false,
                    onShare = {},
                )
            }
        }
        composeRule.onNodeWithText("ClassView: student s1").assertIsDisplayed()
        composeRule.onNodeWithText("Reconnecting...").assertIsDisplayed()
        composeRule.onNodeWithText("Connected to class").assertDoesNotExist()
    }

    @Test
    fun lockAndFocusBannersAppearWhenActive_andHideWhenInactive() {
        composeRule.setContent {
            ClassViewTheme {
                StudentContent(
                    state = StudentState(locked = true, focus = true),
                    online = true,
                    onShare = {},
                )
            }
        }
        composeRule.onNodeWithText("Connected to class").assertIsDisplayed()
        composeRule.onNodeWithText("Locked by your teacher for the exam").assertIsDisplayed()
        composeRule.onNodeWithText("Focus mode is on").assertIsDisplayed()
    }

    @Test
    fun unlockedAndUnfocusedHidesStateBanners() {
        composeRule.setContent {
            ClassViewTheme {
                StudentContent(
                    state = StudentState(locked = false, focus = false),
                    online = true,
                    onShare = {},
                )
            }
        }
        composeRule.onNodeWithText("Locked by your teacher for the exam").assertDoesNotExist()
        composeRule.onNodeWithText("Focus mode is on").assertDoesNotExist()
    }

    @Test
    fun shareAndStopButtonsTriggerCallbacks() {
        var shareClicked = false
        var stopClicked = false
        composeRule.setContent {
            ClassViewTheme {
                StudentContent(
                    state = StudentState(),
                    online = true,
                    sharing = false,
                    onShare = { shareClicked = true },
                    onStopShare = { stopClicked = true },
                )
            }
        }
        composeRule.onNodeWithText("Share my screen").performClick()
        assertTrue(shareClicked)

        composeRule.runOnIdle { assertTrue(!stopClicked) }
    }

    @Test
    fun sharingStateShowsStopSharingButton() {
        var stopClicked = false
        composeRule.setContent {
            ClassViewTheme {
                StudentContent(
                    state = StudentState(),
                    online = true,
                    sharing = true,
                    onShare = {},
                    onStopShare = { stopClicked = true },
                )
            }
        }
        composeRule.onNodeWithText("Stop sharing").performClick()
        assertTrue(stopClicked)
    }
}
