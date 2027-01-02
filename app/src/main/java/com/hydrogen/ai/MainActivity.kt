package com.hydrogen.ai

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.hydrogen.ai.data.AppearanceStore
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.ui.theme.AppearanceController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hydrogen.ai.companion.AndroidKeystoreCompanionSessionStore
import com.hydrogen.ai.companion.HttpCompanionClient
import com.hydrogen.ai.data.AndroidContentImagePayloadLoader
import com.hydrogen.ai.data.AndroidKeystoreCredentialStore
import com.hydrogen.ai.data.CompositeRelayCredentialStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.desktop.DesktopAlertNotifications
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.desktop.DeskFix
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.model.SharedContent
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.HttpGoogleAiStudioBackend
import com.hydrogen.ai.network.RoutingChatBackend
import com.hydrogen.ai.ui.ChatScreen
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {

    private val memoryCredentialStore by lazy { InMemoryRelayCredentialStore() }

    /** Pending share from another app; consumed once by ChatScreen. */
    private var pendingShare by mutableStateOf<SharedContent?>(null)
    private var pendingModelLink by mutableStateOf<String?>(null)
    /** The address of a screenshot shared to "Fix on my PC". */
    private var pendingFix by mutableStateOf<String?>(null)

    /** Pending launcher-shortcut or Quick Settings tile action; consumed once by ChatScreen. */
    private var pendingQuickAction by mutableStateOf<QuickAction?>(null)

    private var pendingDesktopAlert by mutableStateOf<String?>(null)

    /** Theme, accent and pure black from the Appearance sheet; saved on every change. */
    private var appearance by mutableStateOf(AppearancePrefs())

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(newBase.inOpenProfile())

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep one continuous surface until Compose has the first usable frame.
        // Slow storage still gets an accessible loading state after a bounded wait.
        var firstFrameReady = false
        val deadline = android.os.SystemClock.uptimeMillis() + 1_600L
        splash.setKeepOnScreenCondition { !firstFrameReady && android.os.SystemClock.uptimeMillis() < deadline }
        // The splash library puts back the launch theme's white icons before the exit and again in remove(). They
        // vanish on the light theme, so colour them after both.
        val colorBars = {
            val night = android.content.res.Configuration.UI_MODE_NIGHT_MASK and resources.configuration.uiMode
            colorBarIcons(appearance.isDark(night == android.content.res.Configuration.UI_MODE_NIGHT_YES))
        }
        configureSplashExit<androidx.core.splashscreen.SplashScreenViewProvider>(
            motionEnabled = android.animation.ValueAnimator::areAnimatorsEnabled,
            onExit = { listener ->
                splash.setOnExitAnimationListener { screen ->
                    colorBars()
                    listener(screen)
                }
            },
            remove = { screen ->
                screen.remove()
                colorBars()
            },
            fade = { screen ->
                screen.view.animate().alpha(0f).setDuration(OrbitMotionTokens().fastMs.toLong())
                    .withEndAction {
                        screen.remove()
                        colorBars()
                    }.start()
            },
        )
        enableEdgeToEdge()
        val crashGuard = com.hydrogen.ai.data.ChatCrashGuard.install(filesDir)
        val crashReports = com.hydrogen.ai.data.CrashReports.install(
            applicationContext, "Pagoda ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android API ${android.os.Build.VERSION.SDK_INT}"
        )
        // Connection errors say "this phone is offline" instead of blaming the server when there is no network.
        val connectivity = applicationContext.getSystemService(android.net.ConnectivityManager::class.java)
        com.hydrogen.ai.network.NetworkErrorClassifier.deviceOffline = {
            val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
            connectivity != null &&
                capabilities?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) != true
        }
        // Only on a fresh launch, so a rotation never re-applies the same share.
        if (savedInstanceState == null) {
            pendingModelLink = com.hydrogen.ai.ui.sharedModelLink(intent)
            if (pendingModelLink == null) pendingShare = readShare(intent)
            pendingFix = DeskFix.shared(intent, packageName)
            pendingQuickAction = QuickActionIntents.take(intent)
        } else {
            pendingFix = savedInstanceState.getString(FIX_PICTURE)
            pendingModelLink = savedInstanceState.getString(MODEL_LINK)
            pendingShare = savedInstanceState.getString(SHARE)?.let { runCatching { Json.decodeFromString<SharedContent>(it) }.getOrNull() }
            pendingQuickAction = QuickAction.entries.firstOrNull { it.name == savedInstanceState.getString(QUICK_ACTION) }
        }

        val alerts = DesktopAlertNotifications(applicationContext)
        pendingDesktopAlert = if (savedInstanceState == null) alerts.knownToken(intent)
            else savedInstanceState.getString(DESKTOP_ALERT_TOKEN)?.takeIf { alerts.lookup(it) != null }

        val conversationStore = FileConversationStore(File(filesDir, FileConversationStore.FOLDER))
        val configStore = SharedPrefsRelayConfigStore(applicationContext)
        val initialConfig = configStore.loadConfig()
        val credentialStore = CompositeRelayCredentialStore(
            memoryStore = memoryCredentialStore,
            persistentStore = AndroidKeystoreCredentialStore(applicationContext),
            persistEnabled = initialConfig.rememberTokenInKeystore
        )
        val attachmentStorage = LocalAttachmentStorage(File(filesDir, "hydrogen_attachments"))
        val imageLoader = AndroidContentImagePayloadLoader(applicationContext)
        val backend = RoutingChatBackend(
            relayBackend = HttpGeminiHydrogenRelayBackend(imageLoader = imageLoader),
            googleAiStudioBackend = HttpGoogleAiStudioBackend(imageLoader = imageLoader),
            anthropicBackend = com.hydrogen.ai.network.HttpAnthropicMessagesBackend(imageLoader = imageLoader),
            localBackend = com.hydrogen.ai.network.OnDeviceBackend.create(applicationContext,
                com.hydrogen.ai.network.NanoChatBackend.create(applicationContext, (application as OrbitApp).chatVisible)),
            pcBackend = com.hydrogen.ai.network.PcModelBackend.create(applicationContext)
        )
        val companionClient = HttpCompanionClient()
        val companionSessionStore = AndroidKeystoreCompanionSessionStore(applicationContext)

        val appearanceStore = AppearanceStore(applicationContext)
        appearance = appearanceStore.load()
        val updates = com.hydrogen.ai.update.UpdateCheck(applicationContext)
        if (savedInstanceState == null) updates.opened()

        setContent {
            com.hydrogen.ai.ui.KeepKeyboardSpace()
            val dark = appearance.isDark(isSystemInDarkTheme())
            // A forced Light/Dark theme must also flip the status and navigation bar icons, or they
            // turn invisible (e.g. light icons on the light theme while the phone itself is dark).
            DisposableEffect(dark) {
                window.setBackgroundDrawableResource(if (dark) R.color.orbit_night_background else R.color.orbit_paper_background)
                // Remembered by Android, so the next launch opens on the background this one closed with.
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    splashScreen.setSplashScreenTheme(if (dark) R.style.Theme_Orbit_Starting else R.style.Theme_Orbit_Starting_Paper)
                }
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LightNavScrim, DarkNavScrim) { dark }
                )
                onDispose {}
            }
            // Re-applied after every composition, so the icons stay readable on the paper background (light theme)
            // and on the night background (dark theme) even after a drawer or sheet has been open.
            SideEffect { colorBarIcons(dark) }
            val appearanceController = remember(appearance) {
                AppearanceController(appearance) { updated ->
                    appearance = updated
                    appearanceStore.save(updated)
                }
            }
            HydrogenAITheme(appearance = appearance, darkTheme = dark, controller = appearanceController) {
                val chatViewModel: ChatViewModel = viewModel(
                    factory = ChatViewModel.Factory(
                        conversationStore = conversationStore,
                        configStore = configStore,
                        credentialStore = credentialStore,
                        backend = backend,
                        companionClient = companionClient,
                        companionSessionStore = companionSessionStore,
                        onDeleteLocalAttachment = { uri -> attachmentStorage.deleteIfOwned(uri) },
                        memoryStore = com.hydrogen.ai.data.FileUserMemoryStore(filesDir),
                        toolServers = (application as OrbitApp).toolServers,
                        personalStore = com.hydrogen.ai.data.FilePersonalStore(filesDir),
                        projectStore = com.hydrogen.ai.data.FileProjectStore(filesDir),
                        appVersionStore = com.hydrogen.ai.data.SharedPrefsAppVersionStore(applicationContext),
                        errorLogStore = com.hydrogen.ai.data.FileErrorLogStore(filesDir),
                        draftStore = com.hydrogen.ai.data.FileChatDraftStore(filesDir),
                        pictureMaker = com.hydrogen.ai.network.HttpPictureMaker(),
                        pictureStore = attachmentStorage,
                        photoNotes = com.hydrogen.ai.data.FilePhotoNotesStore(filesDir),
                        relayOrderStore = com.hydrogen.ai.data.SharedPrefsRelayOrderStore(applicationContext),
                        imageSheetComposer = com.hydrogen.ai.data.AndroidImageSheetComposer(
                            applicationContext, File(cacheDir, "orbit_grids")
                        )
                    )
                )
                // Not lifecycle-bound on purpose: it must see a reply finish while backgrounded.
                LaunchedEffect(chatViewModel) {
                    chatViewModel.uiState.map { it.isSending }.distinctUntilChanged().collect { sending ->
                        ReplyKeepAliveService.setActive(applicationContext, sending)
                    }
                }
                com.hydrogen.ai.ui.UpdateCheckEffect(updates)
                androidx.compose.runtime.CompositionLocalProvider(
                    com.hydrogen.ai.ui.LocalChatCrashGuard provides crashGuard,
                    com.hydrogen.ai.data.LocalCrashReports provides crashReports,
                    com.hydrogen.ai.update.LocalUpdateCheck provides updates
                ) {
                ChatScreen(
                    viewModel = chatViewModel,
                    onContentReady = { firstFrameReady = true },
                    sharedContent = pendingShare,
                    onSharedContentConsumed = { pendingShare = null },
                    quickAction = pendingQuickAction,
                    onQuickActionConsumed = { pendingQuickAction = null },
                    desktopAlertToken = pendingDesktopAlert,
                    onDesktopAlertClosed = { pendingDesktopAlert = null },
                    fixPicture = pendingFix,
                    onFixPictureTaken = { pendingFix = null }
                )
                pendingModelLink?.let { link ->
                    androidx.compose.runtime.key(link) {
                        com.hydrogen.ai.ui.PhoneModelBrowser(link) { pendingModelLink = null }
                    }
                }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); (application as OrbitApp).chatWindow(true) }
    override fun onStop() { (application as OrbitApp).chatWindow(false); super.onStop() }

    override fun onDestroy() {
        // A finished activity takes its ViewModel (and any reply) with it.
        if (isFinishing) ReplyKeepAliveService.setActive(applicationContext, false)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingDesktopAlert?.let { outState.putString(DESKTOP_ALERT_TOKEN, it) }
        pendingFix?.let { outState.putString(FIX_PICTURE, it) }
        pendingModelLink?.let { outState.putString(MODEL_LINK, it) }
        pendingShare?.let { outState.putString(SHARE, Json.encodeToString(it)) }
        pendingQuickAction?.let { outState.putString(QUICK_ACTION, it.name) }
    }

    /** Dark icons in the status and navigation bars on the light theme, light ones on the dark theme. */
    private fun colorBarIcons(dark: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val link = com.hydrogen.ai.ui.sharedModelLink(intent)
        if (link != null) pendingModelLink = link
        else readShare(intent)?.let { pendingModelLink = null; pendingShare = it }
        DeskFix.shared(intent, packageName)?.let {
            pendingModelLink = null
            pendingFix = it
        }
        QuickActionIntents.take(intent)?.let { pendingQuickAction = it }
        DesktopAlertNotifications(applicationContext).knownToken(intent)?.let { pendingDesktopAlert = it }
    }

    private companion object {
        const val DESKTOP_ALERT_TOKEN = "desktopAlertReview"
        const val FIX_PICTURE = "pendingFixPicture"
        const val MODEL_LINK = "modelLinkReview"
        const val SHARE = "pendingShare"
        const val QUICK_ACTION = "pendingLauncherAction"

        // The same scrims enableEdgeToEdge() uses by default (only visible with 3-button navigation).
        val LightNavScrim = AndroidColor.argb(0xE6, 0xFF, 0xFF, 0xFF)
        val DarkNavScrim = AndroidColor.argb(0x80, 0x1B, 0x1B, 0x1B)
    }

    @Suppress("DEPRECATION")
    private fun readShare(intent: Intent?): SharedContent? {
        if (intent == null || DeskFix.isEntry(intent)) return null
        // Extras come from another app: a malformed parcel must not crash Hydrogen.
        return runCatching {
            val streams: List<String?> = when (intent.action) {
                Intent.ACTION_SEND ->
                    listOf(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.toString())
                Intent.ACTION_SEND_MULTIPLE ->
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().map { it?.toString() }
                else -> emptyList()
            }
            ShareIntentParser.parse(
                action = intent.action,
                mimeType = intent.type,
                text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
                subject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
                streams = streams,
                ownPackage = packageName
            )
        }.getOrNull()
    }
}

