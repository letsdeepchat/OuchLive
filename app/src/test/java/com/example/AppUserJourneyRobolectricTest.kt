package com.example

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.OuchLiveDatabase
import com.example.data.models.UserProfile
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.screens.AgeVerificationScreen
import com.example.ui.screens.ProfileSetupScreen
import com.example.ui.viewmodel.OuchLiveViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class AppUserJourneyRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var database: OuchLiveDatabase
    private lateinit var viewModel: OuchLiveViewModel
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        database = OuchLiveDatabase.getDatabase(app)
        viewModel = OuchLiveViewModel(app)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        database.close()
    }

    @Test
    fun testAgeVerificationScreenJourney() {
        val initialProfile = UserProfile(
            id = 1,
            nickname = "GuestTester",
            birthday = "",
            isVerified18Plus = false,
            profileCreated = false
        )

        composeTestRule.setContent {
            MyApplicationTheme(darkTheme = true) {
                AgeVerificationScreen(viewModel = viewModel, profile = initialProfile)
            }
        }

        composeTestRule.waitForIdle()

        // 1. Verify introductory text and age check buttons exist
        composeTestRule.onNodeWithText("Are you 18 or older? 🔞").assertIsDisplayed()
        composeTestRule.onNodeWithTag("yes_18_button").assertHasClickAction().assertIsDisplayed()
        composeTestRule.onNodeWithTag("no_18_button").assertHasClickAction().assertIsDisplayed()

        // 2. Perform "No, I am under 18" interaction to check active security compliance blocking
        composeTestRule.onNodeWithTag("no_18_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Access Blocked 🚫").assertIsDisplayed()
        composeTestRule.onNodeWithText("Go Back").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // 3. Confirm returning back safely to step 1
        composeTestRule.onNodeWithText("Are you 18 or older? 🔞").assertIsDisplayed()

        // 4. Click "Yes, I am 18+" to start standard Face Scanner view
        composeTestRule.onNodeWithTag("yes_18_button").performClick()
        composeTestRule.waitForIdle()

        // Verify face audit scan initializes
        composeTestRule.onNodeWithText("Adult Face Audit Scan").assertIsDisplayed()
    }

    @Test
    fun testProfileSetupScreenInputsAndSubmission() {
        val unconfiguredProfile = UserProfile(
            id = 1,
            nickname = "OldGuest",
            birthday = "",
            isVerified18Plus = true,
            profileCreated = false
        )

        composeTestRule.setContent {
            MyApplicationTheme(darkTheme = true) {
                ProfileSetupScreen(viewModel = viewModel, profile = unconfiguredProfile)
            }
        }

        composeTestRule.waitForIdle()

        // 1. Verify input text fields and prompt information are loaded on-screen
        composeTestRule.onNodeWithText("Assemble Your Caller Profile 🎭").assertIsDisplayed()
        composeTestRule.onNodeWithTag("setup_name_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("setup_dob_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("setup_place_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("setup_language_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("submit_profile_button").assertIsDisplayed()

        // 2. Type private profile user inputs to emulate caller initialization
        composeTestRule.onNodeWithTag("setup_name_input").performTextInput("Vikas Malhotra")
        composeTestRule.onNodeWithTag("setup_dob_input").performTextInput("12/10/1995")
        composeTestRule.onNodeWithTag("setup_place_input").performTextInput("New Delhi")
        composeTestRule.onNodeWithTag("setup_language_input").performTextInput("Hindi & English")
        composeTestRule.onNodeWithTag("submit_profile_button").performClick()

        composeTestRule.waitForIdle()

        // 3. Verify user profile updates securely inside memory/DB ViewModel states
        val localProfile = viewModel.userProfile.value
        assertNotNull(localProfile)
        assertEquals("Vikas Malhotra", localProfile?.nickname)
        assertEquals("12/10/1995", localProfile?.birthday)
        assertEquals("New Delhi", localProfile?.place)
        assertEquals("Hindi & English", localProfile?.language)
        assertTrue(localProfile?.profileCreated == true)
    }
}
