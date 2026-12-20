package com.example.nexa.core.common

import android.content.Context
import com.example.R
import com.example.nexa.core.calls.AndroidCallForegroundBridge
import com.example.nexa.core.calls.CallSessionController
import com.example.nexa.core.calls.WebRtcCallEngine
import com.example.nexa.core.crypto.E2eeManager
import com.example.nexa.core.crypto.FirestoreKeyBundleGateway
import com.example.nexa.core.crypto.KeyBundleGateway
import com.example.nexa.core.database.NexaDatabase
import com.example.nexa.core.datastore.PreferencesRepository
import com.example.nexa.core.media.MediaDownloader
import com.example.nexa.core.media.MediaFileStager
import com.example.nexa.core.presence.FirestorePresenceTransport
import com.example.nexa.core.presence.PresenceCoordinator
import com.example.nexa.core.presence.PresenceTransport
import com.example.nexa.core.security.NetworkMonitor
import com.example.nexa.data.ai.NexaAiRepository
import com.example.nexa.data.ai.NexaAiService
import com.example.nexa.data.calls.CallRepository
import com.example.nexa.data.communities.CommunityRepository
import com.example.nexa.data.media.FirebaseStorageUploadTransport
import com.example.nexa.data.media.MediaUploadManager
import com.example.nexa.data.media.MediaUploadProcessor
import com.example.nexa.data.media.MediaUploadTransport
import com.example.nexa.data.messaging.MessagingRepository
import com.example.nexa.data.updates.StatusRepository
import com.example.nexa.data.users.UserRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val applicationContext: Context get() = appContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val databaseId: String = appContext.getString(R.string.firestore_database_id)
    val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)
    val auth: FirebaseAuth = Firebase.auth
    val storage: FirebaseStorage = Firebase.storage

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20L, TimeUnit.SECONDS)
        .readTimeout(60L, TimeUnit.SECONDS)
        .writeTimeout(60L, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    val localDatabase: NexaDatabase = NexaDatabase.getInstance(appContext)
    val preferencesRepository: PreferencesRepository = PreferencesRepository(appContext)
    val networkMonitor: NetworkMonitor = NetworkMonitor(appContext)

    val keyBundleGateway: KeyBundleGateway = FirestoreKeyBundleGateway(firestore, auth)
    val e2eeManager: E2eeManager = E2eeManager(
        dao = localDatabase.e2eeDao(),
        keyBundleGateway = keyBundleGateway
    )

    val userRepository: UserRepository = UserRepository(firestore, auth)
    val messagingRepository: MessagingRepository = MessagingRepository(firestore, auth, e2eeManager)
    val communityRepository: CommunityRepository = CommunityRepository(firestore, auth)
    val statusRepository: StatusRepository = StatusRepository(firestore, auth)
    val callRepository: CallRepository = CallRepository(firestore, auth)
    val aiRepository: NexaAiService = NexaAiRepository()

    val presenceTransport: PresenceTransport = FirestorePresenceTransport(firestore, auth)
    val presenceCoordinator: PresenceCoordinator = PresenceCoordinator(
        transport = presenceTransport,
        onLegacyProfileSync = { online -> userRepository.updatePresence(online) },
        scope = appScope
    )

    val mediaDownloader: MediaDownloader = MediaDownloader(appContext, okHttpClient, e2eeManager)
    val mediaUploadTransport: MediaUploadTransport = FirebaseStorageUploadTransport(storage)
    val mediaUploadProcessor: MediaUploadProcessor = MediaUploadProcessor(
        dao = localDatabase.mediaUploadDao(),
        transport = mediaUploadTransport,
        messaging = messagingRepository,
        e2eeManager = e2eeManager,
        onCacheSentMedia = { file, uploadId, mime ->
            MediaFileStager.copyToSharedCache(appContext, file, uploadId, mime)
        },
        onDeleteManagedFile = { path ->
            MediaFileStager.deleteStagedFileIfManaged(appContext, path)
        }
    )
    val mediaUploadManager: MediaUploadManager = MediaUploadManager(
        context = appContext,
        dao = localDatabase.mediaUploadDao(),
        transport = mediaUploadTransport
    )

    val callController: CallSessionController = CallSessionController(
        signaling = callRepository,
        engineFactory = { WebRtcCallEngine(appContext) },
        foregroundBridge = AndroidCallForegroundBridge(appContext),
        scope = appScope
    )

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
    }
}
