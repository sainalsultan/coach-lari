package id.coachlari.phone

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.coachlari.core.Rating
import id.coachlari.core.RouteStatus
import id.coachlari.core.RunLedger
import id.coachlari.core.RunPacket
import id.coachlari.core.Template
import id.coachlari.core.WorkoutDevice
import id.coachlari.core.WorkoutMode
import id.coachlari.core.WorkoutResult
import id.coachlari.core.WorkoutStatus
import id.coachlari.core.WorkoutStore
import id.coachlari.core.WorkoutSync
import id.coachlari.core.validFinal
import id.coachlari.core.workoutDate
import java.time.YearMonth
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

@Singleton
class PhoneCloud @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: WorkoutStore,
    private val ledger: RunLedger,
) {
    data class Identity(val uid: String, val label: String, val demo: Boolean)

    private data class Firebase(val auth: FirebaseAuth, val db: FirebaseFirestore, val functions: FirebaseFunctions)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val firebase by lazy { configure() }
    private val mutableIdentity = MutableStateFlow<Identity?>(null)
    val identity = mutableIdentity.asStateFlow()
    private var deletionListener: ListenerRegistration? = null
    private var initialized = false
    val available get() = firebase != null
    fun signedInUid(): String? = firebase?.auth?.currentUser?.uid

    @Synchronized
    fun initialize() {
        if (initialized) return
        initialized = true
        val client = firebase ?: return
        client.auth.addAuthStateListener { auth ->
            val signed = auth.currentUser
            mutableIdentity.value = signed?.let { Identity(it.uid, it.displayName ?: it.email ?: "Akun Google", BuildConfig.DEMO) }
            scope.launch {
                val uid = auth.currentUser?.uid
                store.setPhoneOwner(uid)
                WorkoutSync.enqueue(context)
                if (uid != null) enqueue()
            }
            deletionListener?.remove()
            deletionListener = signed?.let { user ->
                client.db.collection("accountDeletions").document(user.uid)
                    .addSnapshotListener { snapshot, _ ->
                        if (snapshot?.exists() == true && !snapshot.metadata.isFromCache) {
                            scope.launch {
                                store.purge(user.uid, notifyWatch = true)
                                WorkoutSync.enqueue(context)
                                if (snapshot.getString("status") == "completed" && signedInUid() == user.uid) {
                                    client.auth.signOut()
                                }
                            }
                        }
                    }
            }
        }
    }

    private fun configure(): Firebase? {
        val project = if (BuildConfig.DEMO) "demo-coach-lari" else BuildConfig.FIREBASE_PROJECT_ID
        val appId = if (BuildConfig.DEMO) "1:123000000000:android:0000000000000000" else BuildConfig.FIREBASE_APP_ID
        val apiKey = if (BuildConfig.DEMO) "emulator-only" else BuildConfig.FIREBASE_API_KEY
        if (listOf(project, appId, apiKey).any(String::isBlank)) return null
        val app = FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
            .setProjectId(project).setApplicationId(appId).setApiKey(apiKey).build(), "coach-lari")
        val auth = FirebaseAuth.getInstance(app)
        val db = FirebaseFirestore.getInstance(app)
        val functions = FirebaseFunctions.getInstance(app, "us-central1")
        db.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        if (BuildConfig.DEMO) {
            auth.useEmulator(BuildConfig.EMULATOR_HOST, 9099)
            db.useEmulator(BuildConfig.EMULATOR_HOST, 8787)
            functions.useEmulator(BuildConfig.EMULATOR_HOST, 5001)
        }
        return Firebase(auth, db, functions)
    }

    suspend fun googleLogin(activity: Context) {
        val auth = requireNotNull(firebase).auth
        auth.signInWithCredential(googleCredential(activity)).await()
    }

    private suspend fun googleCredential(activity: Context): com.google.firebase.auth.AuthCredential {
        check(!BuildConfig.DEMO && BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank())
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .build()
        val credential = CredentialManager.create(activity)
            .getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
        check(credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
        return GoogleAuthProvider.getCredential(GoogleIdTokenCredential.createFrom(credential.data).idToken, null)
    }

    suspend fun demoLogin(account: Char) {
        check(BuildConfig.DEMO && account in listOf('a', 'b'))
        val auth = requireNotNull(firebase).auth
        val email = "pelari-$account@example.test"
        try {
            auth.signInWithEmailAndPassword(email, DEMO_PASSWORD).await()
        } catch (_: FirebaseAuthInvalidUserException) {
            auth.createUserWithEmailAndPassword(email, DEMO_PASSWORD).await()
        } catch (error: FirebaseAuthInvalidCredentialsException) {
            if (error.errorCode !in setOf("ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS")) throw error
            auth.createUserWithEmailAndPassword(email, DEMO_PASSWORD).await()
        }
    }

    suspend fun signOut(activity: Context) {
        firebase?.auth?.signOut()
        store.setPhoneOwner(null)
        WorkoutSync.enqueue(context)
        if (!BuildConfig.DEMO) CredentialManager.create(activity).clearCredentialState(ClearCredentialStateRequest())
    }

    suspend fun deleteAccount(activity: Context) {
        val client = requireNotNull(firebase)
        val user = requireNotNull(client.auth.currentUser)
        val uid = user.uid
        val credential = if (BuildConfig.DEMO) {
            EmailAuthProvider.getCredential(requireNotNull(user.email), DEMO_PASSWORD)
        } else googleCredential(activity)
        user.reauthenticate(credential).await()
        check(signedInUid() == uid)
        client.functions.getHttpsCallable("deleteCoachLariAccount").call(emptyMap<String, Any>()).await()
        store.purge(uid, notifyWatch = true)
        WorkoutSync.enqueue(context)
        if (signedInUid() == uid) client.auth.signOut()
    }

    suspend fun loadMonth(uid: String, month: YearMonth) {
        val client = firebase ?: return
        if (signedInUid() != uid || ledger.dao.blocked(uid)) return
        val first = month.atDay(1).toString()
        val end = month.plusMonths(1).atDay(1).toString()
        val query = client.db.collection("users").document(uid).collection("runs")
            .whereGreaterThanOrEqualTo("localDate", first).whereLessThan("localDate", end)
            .orderBy("localDate").orderBy(FieldPath.documentId()).limit(40)
        var cursor: DocumentSnapshot? = null
        var newest: WorkoutResult? = null
        do {
            val page = (cursor?.let { query.startAfter(it) } ?: query).get(Source.SERVER).await().documents
            if (signedInUid() != uid) return
            for (document in page) {
                val result = document.result(uid) ?: continue
                ledger.cacheCloud(result)
                if (newest == null || result.endedAt >= newest.endedAt) newest = result
            }
            cursor = page.lastOrNull()
        } while (page.size == 40)
        newest?.let { store.rememberResult(it) }
    }

    suspend fun loadRoute(uid: String, runId: String) {
        val client = firebase ?: return
        if (signedInUid() != uid || ledger.dao.blocked(uid) || ledger.dao.route(runId) != null) return
        val route = client.db.collection("users").document(uid).collection("routes").document(runId)
            .get(Source.SERVER).await()
        if (signedInUid() != uid || route.getLong("schemaVersion") != 1L) return
        val raw = route.get("encodedSegments") as? List<*> ?: return
        if (raw.any { it !is String }) return
        ledger.cacheCloudRoute(uid, runId, raw.filterIsInstance<String>())
    }

    fun enqueue() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "coach-lari-firestore-v02", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<UploadRuns>().setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
            ).build(),
        )
    }

    suspend fun upload(): Boolean {
        val client = firebase ?: return true
        val uid = signedInUid() ?: return true
        if (ledger.dao.blocked(uid)) return true
        val marker = client.db.collection("accountDeletions").document(uid).get(Source.SERVER).await()
        if (marker.exists()) {
            store.purge(uid, notifyWatch = true)
            WorkoutSync.enqueue(context)
            if (marker.getString("status") == "completed" && signedInUid() == uid) client.auth.signOut()
            return true
        }
        val owner = client.db.collection("users").document(uid)
        while (signedInUid() == uid && !ledger.dao.blocked(uid)) {
            val rows = ledger.dao.queued(uid, 25)
            if (rows.isEmpty()) return true
            var sent = false
            for (row in rows) {
                if (signedInUid() != uid || ledger.dao.blocked(uid)) return true
                val packet = ledger.packet(row)
                if (packet.run.ownerUid != uid || !packet.validFinal()) continue
                val batch = client.db.batch()
                batch.set(owner.collection("runs").document(row.id), packet.document())
                if (packet.encodedSegments.isNotEmpty()) batch.set(owner.collection("routes").document(row.id),
                    mapOf("schemaVersion" to 1, "encodedSegments" to packet.encodedSegments))
                batch.commit().await()
                ledger.ack(uid, row.id)
                sent = true
            }
            if (!sent) return true
        }
        return true
    }

    private fun RunPacket.document(): Map<String, Any> = buildMap {
        put("schemaVersion", 1)
        put("startedAtUtc", Timestamp(Date(run.startedAt)))
        put("endedAtUtc", Timestamp(Date(run.endedAt)))
        put("zoneId", run.zoneId)
        put("localDate", run.localDate)
        put("activeDurationMs", run.activeMs)
        put("source", run.device.name)
        put("mode", run.mode.name)
        put("templateId", run.template.name)
        put("status", run.status.name)
        put("routeStatus", run.routeStatus.name)
        run.distanceM?.let { put("distanceM", it) }
        run.rating?.takeUnless { it == Rating.SKIPPED }?.let { put("effort", it.name) }
    }

    private fun DocumentSnapshot.result(uid: String): WorkoutResult? = runCatching {
        require(getLong("schemaVersion") == 1L)
        val start = requireNotNull(getTimestamp("startedAtUtc")).toDate().time
        val zone = requireNotNull(getString("zoneId"))
        val date = requireNotNull(getString("localDate"))
        require(date == workoutDate(start, zone))
        WorkoutResult(id, Template.valueOf(requireNotNull(getString("templateId"))),
            WorkoutDevice.valueOf(requireNotNull(getString("source"))), start,
            requireNotNull(getTimestamp("endedAtUtc")).toDate().time, requireNotNull(getLong("activeDurationMs")),
            WorkoutStatus.valueOf(requireNotNull(getString("status"))),
            getString("effort")?.let(Rating::valueOf) ?: Rating.SKIPPED, uid,
            WorkoutMode.valueOf(requireNotNull(getString("mode"))), zone, date,
            RouteStatus.valueOf(requireNotNull(getString("routeStatus"))), getDouble("distanceM"))
    }.getOrNull()

    private companion object { const val DEMO_PASSWORD = "coach-lari-emulator-only" }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PhoneCloudDependencies { fun cloud(): PhoneCloud }

class UploadRuns(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val cloud = EntryPointAccessors.fromApplication(applicationContext, PhoneCloudDependencies::class.java).cloud()
        return try {
            withTimeout(30_000) { cloud.upload() }
            Result.success()
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            Result.retry()
        } catch (error: FirebaseFirestoreException) {
            when (error.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED, FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                    Result.success()
                else -> Result.retry()
            }
        }
    }
}
