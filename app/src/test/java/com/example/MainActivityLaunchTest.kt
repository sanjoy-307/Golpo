package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.example.viewmodel.StudioViewModel
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_createsStudioViewModelAndDisplaysHome() {
        val vm = ViewModelProvider(composeRule.activity)[StudioViewModel::class.java]
        assertNotNull(vm)

        composeRule.onNodeWithText("গল্পকার স্টুডিও").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_mode_card").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_mode_card").assertIsDisplayed()
    }

    @Test
    fun mainActivity_navigatesToAiModeAndManualModeWithoutCrash() {
        composeRule.onNodeWithTag("ai_mode_card").performClick()
        composeRule.onNodeWithTag("ai_story_idea_input").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_back_button").performClick()

        composeRule.onNodeWithTag("manual_mode_card").performClick()
        composeRule.onNodeWithTag("editor_back_button").assertIsDisplayed()
        composeRule.onNodeWithText("গল্পের তথ্য").assertIsDisplayed()
    }

    @Test
    fun activityScenario_coldLaunchSucceeds() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[StudioViewModel::class.java]
                assertNotNull(vm.currentProject.value)
            }
        }
    }
}
