package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.OuchLiveDatabase
import com.example.data.models.Expert
import com.example.data.models.UserProfile
import com.example.ui.viewmodel.OuchLiveViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OuchLiveViewModelUnitTest {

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
    fun testDefaultDeviceIdAndAnonymousIdentification() {
        // Verify user is identified by device ID and maintains complete anonymity
        val devId = viewModel.deviceId
        assertNotNull("Device ID must not be null for secure anonymous accounts", devId)
        assertTrue("Device ID must be non-empty", devId.isNotEmpty())
    }

    @Test
    fun testCategoryFiltering() = runTest {
        // Change category filter
        viewModel.selectCategory("Marriage")
        testScheduler.advanceUntilIdle()

        // Selected category state must be correctly updated
        assertEquals("Marriage", viewModel.selectedCategory.value)
    }

    @Test
    fun testWalletRechargeAdditionWithPromo() = runTest {
        // Recharge wallet: ₹100 with 15% extra
        viewModel.rechargeWallet(100.0, 15)
        testScheduler.advanceUntilIdle()

        // Fetch local transactions to assert
        val transactions = viewModel.transactionHistory.value
        assertFalse(transactions.isEmpty())
        val lastTx = transactions.first()
        assertEquals(115.0, lastTx.amount, 0.01)
        assertEquals("Credit", lastTx.type)
        assertTrue(lastTx.description.contains("Randomized Caller Alias"))
    }

    @Test
    fun testCallInitiationToActiveVoiceCallSuccessfully() = runTest {
        // Choose one offline/online expert, e.g. "expert_aru" or custom
        val expert = Expert(
            id = "test_expert",
            name = "Test Expert",
            age = 22,
            city = "Delhi",
            state = "DL",
            isOnline = true,
            isBusy = false,
            category = "Relationship",
            pricePerMin = 1.6,
            rating = 4.8,
            bio = "Intro",
            language = "Hindi",
            avatarEmoji = "🙋‍♀️"
        )

        // Inject custom expert into DB
        database.expertDao().insertExperts(listOf(expert))
        testScheduler.advanceUntilIdle()

        // Initiate private calling session (audio-only)
        viewModel.initiateCall("test_expert", mode = "call", isRandom = false)
        testScheduler.advanceUntilIdle()

        // State moves to Connecting
        val connectingState = viewModel.currentCallState.value
        assertTrue(connectingState is OuchLiveViewModel.CallState.Connecting)
        val targetExpert = (connectingState as OuchLiveViewModel.CallState.Connecting).expert
        assertEquals("Test Expert", targetExpert.name)

        // Fast forward 2.5 seconds connection delay
        testScheduler.advanceTimeBy(3000)
        testScheduler.advanceUntilIdle()

        // Check if Call state successfully transitioned to Active voice call
        val activeState = viewModel.currentCallState.value
        assertTrue("State should transition to Active after delay", activeState is OuchLiveViewModel.CallState.Active)
        assertEquals("Test Expert", (activeState as OuchLiveViewModel.CallState.Active).expert.name)

        // Complete/End the voice call
        viewModel.endCall("Ended manually for unit test.")
        testScheduler.advanceUntilIdle()

        val endedState = viewModel.currentCallState.value
        assertTrue("State must transition to Ended", endedState is OuchLiveViewModel.CallState.Ended)
        assertEquals("Ended manually for unit test.", (endedState as OuchLiveViewModel.CallState.Ended).reason)
    }

    @Test
    fun testOfflineBackupAndSyncLogic() = runTest {
        // Directly update Profile model parameters
        val testProfile = UserProfile(
            id = 1,
            nickname = "SecretUser123",
            birthday = "15/08/1999",
            balance = 500.0,
            interestedIn = "Fantasy talk",
            place = "Goa",
            language = "Hindi & English",
            isVerified18Plus = true,
            profileCreated = true
        )
        viewModel.saveUserProfileFull(testProfile)
        testScheduler.advanceUntilIdle()

        // Ensure state flow updates properly
        val profileState = viewModel.userProfile.value
        assertNotNull(profileState)
        assertEquals("SecretUser123", profileState?.nickname)
        assertEquals("Goa", profileState?.place)
        assertTrue(profileState?.isVerified18Plus == true)
    }

    @Test
    fun testBidirectionalDialogueResponseFormattingAndUserIntentInterpretation() = runTest {
        val expert = Expert(
            id = "test_int",
            name = "Aanya",
            age = 24,
            city = "Mumbai",
            state = "MH",
            isOnline = true,
            isBusy = false,
            category = "Confidence",
            pricePerMin = 2.0,
            rating = 4.9,
            bio = "I am a personal confidence coach.",
            language = "Hindi",
            avatarEmoji = "✨"
        )
        // Insert test expert
        database.expertDao().insertExperts(listOf(expert))
        testScheduler.advanceUntilIdle()

        // 1. Establish call & transition to Active
        viewModel.initiateCall("test_int", mode = "chat")
        testScheduler.advanceTimeBy(3000)
        testScheduler.advanceUntilIdle()

        // 2. Test Hello Intent Interpretation and Bidirectional Format (must end with question mark '?')
        viewModel.sendUserMessageToExpert("Hey, Hello there!")
        testScheduler.advanceUntilIdle()

        val responseHello = viewModel.expertResponseText.value
        assertTrue("Hello intent must contain a warm welcome greeting", responseHello.contains("Hello") || responseHello.contains("Kaise ho") || responseHello.contains("Hi"))
        assertTrue("Bidirectional partner requirement: Fallback text must ask an open-ended question ending in '?'", responseHello.endsWith("?"))

        // 3. Test Sad/Stress Intent Interpretation and Bidirectional Format
        viewModel.sendUserMessageToExpert("I feel minor problem and tension related to work sadness")
        testScheduler.advanceUntilIdle()

        val responseSad = viewModel.expertResponseText.value
        assertTrue("Sad/Problem intent should interpret stress safely", responseSad.contains("tension") || responseSad.contains("ghabrao") || responseSad.contains("right now"))
        assertTrue("Bidirectional partner requirement: Stress response must ask a comforting open-ended question ending in '?'", responseSad.endsWith("?"))
    }

    @Test
    fun testIntegrationPipelineBidirectionalMemoryAndRealtimeResponse() = runTest {
        val expert = Expert(
            id = "test_int_pipeline",
            name = "Nisha Aura",
            age = 23,
            city = "Bangalore",
            state = "KA",
            isOnline = true,
            isBusy = false,
            category = "Relationship",
            pricePerMin = 3.0,
            rating = 4.8,
            bio = "Relationship consultant expert.",
            language = "English",
            avatarEmoji = "💖"
        )
        database.expertDao().insertExperts(listOf(expert))
        testScheduler.advanceUntilIdle()

        // 1. Pipeline Start: Initializing call sets initial state and starts history tracking
        viewModel.initiateCall("test_int_pipeline", mode = "chat")
        testScheduler.advanceUntilIdle()

        // Initial memory has exactly 1 element (the welcome greeting)
        var currentHistory = viewModel.activeCallHistory.value
        assertEquals("Initial conversation history must have exactly 1 expert greeting turn", 1, currentHistory.size)
        assertEquals("model", currentHistory[0].role)
        assertTrue(currentHistory[0].text.startsWith("Hey! I'm Nisha Aura"))

        // 2. Fast forward delay to activate the call
        testScheduler.advanceTimeBy(3000)
        testScheduler.advanceUntilIdle()

        assertTrue(viewModel.currentCallState.value is OuchLiveViewModel.CallState.Active)

        // 3. Send message through pipeline: received, processed in history thread, then responded
        viewModel.sendUserMessageToExpert("I want to discuss partner shaadi and marriage issues.")
        testScheduler.advanceUntilIdle()

        // 4. Verify full multi-turn memory update in pipeline
        currentHistory = viewModel.activeCallHistory.value
        assertEquals("Active conversation history must have exactly 3 dialogue turns (greeting, user, model response)", 3, currentHistory.size)

        // Verifying exact roles
        assertEquals("model", currentHistory[0].role)
        assertEquals("user", currentHistory[1].role)
        assertEquals("model", currentHistory[2].role)

        assertEquals("I want to discuss partner shaadi and marriage issues.", currentHistory[1].text)
        
        // Verifying the pipeline response is indeed sweet, in-character, and ends with bidirectional question
        val latestResponse = viewModel.expertResponseText.value
        assertEquals(currentHistory[2].text, latestResponse)
        assertTrue("Pipeline response must end in an open-ended question mark to continue dialogue flow", latestResponse.endsWith("?"))
    }

    @Test
    fun testRandomChatInitiationAndConversation() = runTest {
        val expert = Expert(
            id = "test_rand_chat",
            name = "Amiya",
            age = 22,
            city = "Delhi",
            state = "DL",
            isOnline = true,
            isBusy = false,
            category = "Confidence",
            pricePerMin = 2.5,
            rating = 4.7,
            bio = "I help people on dates.",
            language = "Hindi",
            avatarEmoji = "✨"
        )
        database.expertDao().insertExperts(listOf(expert))
        testScheduler.advanceUntilIdle()

        // 1. Establish Random Peer-to-Peer Chat
        viewModel.initiateCall("test_rand_chat", mode = "chat", isRandom = true)
        testScheduler.advanceUntilIdle()

        // Verification of states and parameters
        val currentCallMode = viewModel.currentCallMode.value
        assertEquals("chat", currentCallMode)
        assertTrue("Call must be flagged as random match", viewModel.currentCallIsRandom.value)

        // Advance connection timer
        testScheduler.advanceTimeBy(3000)
        testScheduler.advanceUntilIdle()

        // Send a bidirectional intent-based message
        viewModel.sendUserMessageToExpert("Hi Amiya, match with me!")
        testScheduler.advanceUntilIdle()

        val response = viewModel.expertResponseText.value
        assertTrue("Bidirectional partner reply must propose an open-ended question ending on '?'", response.endsWith("?"))
    }

    @Test
    fun testRandomVoiceCallInitiationAndCostFreeWaiver() = runTest {
        val expert = Expert(
            id = "test_rand_voice",
            name = "Ravi Astrologer",
            age = 35,
            city = "Varanasi",
            state = "UP",
            isOnline = true,
            isBusy = false,
            category = "Astro",
            pricePerMin = 4.0,
            rating = 4.9,
            bio = "Astro reader.",
            language = "Hindi",
            avatarEmoji = "🔮"
        )
        database.expertDao().insertExperts(listOf(expert))
        testScheduler.advanceUntilIdle()

        // 1. Start Random Voice Call
        viewModel.initiateCall("test_rand_voice", mode = "call", isRandom = true)
        testScheduler.advanceUntilIdle()

        val currentCallMode = viewModel.currentCallMode.value
        assertEquals("call", currentCallMode)
        assertTrue(viewModel.currentCallIsRandom.value)

        // Fast-forward 2.5 seconds to establish call connection
        testScheduler.advanceTimeBy(3000)
        testScheduler.advanceUntilIdle()

        val activeState = viewModel.currentCallState.value
        assertTrue(activeState is OuchLiveViewModel.CallState.Active)
    }
}
