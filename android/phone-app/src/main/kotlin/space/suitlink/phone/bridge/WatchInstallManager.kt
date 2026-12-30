package space.suitlink.phone.bridge

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import space.suitlink.protocol.DataLayerPaths
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ConnectedWatchNode(
    val id: String,
    val displayName: String,
)

data class WatchNodeInstallState(
    val nodeId: String,
    val displayName: String,
    val wearAppInstalled: Boolean,
    val watchFaceInstalled: Boolean,
)

data class WatchInstallStatus(
    val nodes: List<WatchNodeInstallState> = emptyList(),
) {
    val connectedCount: Int get() = nodes.size
    val hasAnyWatch: Boolean get() = nodes.isNotEmpty()
    val nodesMissingWearApp: List<WatchNodeInstallState> get() = nodes.filterNot { it.wearAppInstalled }
    val nodesMissingWatchFace: List<WatchNodeInstallState> get() = nodes.filterNot { it.watchFaceInstalled }
    val allWearAppsInstalled: Boolean get() = hasAnyWatch && nodesMissingWearApp.isEmpty()
    val allWatchFacesInstalled: Boolean get() = hasAnyWatch && nodesMissingWatchFace.isEmpty()
}

data class WatchInstallLaunchResult(
    val launchedCount: Int,
    val failedCount: Int,
    val message: String,
)

interface WatchInstallTransport {
    suspend fun connectedNodes(): List<ConnectedWatchNode>
    suspend fun nodeIdsWithCapability(capability: String): Set<String>
    suspend fun startRemotePlayStore(nodeId: String, packageName: String)
}

class PlayServicesWatchInstallTransport(context: Context) : WatchInstallTransport {
    private val appContext = context.applicationContext
    private val nodeClient = Wearable.getNodeClient(appContext)
    private val capabilityClient = Wearable.getCapabilityClient(appContext)
    private val remoteExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "suitlink-remote-install").apply { isDaemon = true }
    }
    private val remoteActivityHelper = RemoteActivityHelper(appContext, remoteExecutor)

    override suspend fun connectedNodes(): List<ConnectedWatchNode> =
        nodeClient.connectedNodes.await().map { node ->
            ConnectedWatchNode(
                id = node.id,
                displayName = node.displayName.ifBlank { "Wear OS Watch" },
            )
        }

    override suspend fun nodeIdsWithCapability(capability: String): Set<String> =
        capabilityClient
            .getCapability(capability, CapabilityClient.FILTER_ALL)
            .await()
            .nodes
            .map { it.id }
            .toSet()

    override suspend fun startRemotePlayStore(nodeId: String, packageName: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setData(Uri.parse(WatchInstallManager.playStoreMarketUri(packageName)))

        val future = remoteActivityHelper.startRemoteActivity(intent, nodeId)
        withTimeout(REMOTE_LAUNCH_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                cont.invokeOnCancellation { future.cancel(true) }
                future.addListener(
                    {
                        try {
                            future.get()
                            if (cont.isActive) cont.resume(Unit)
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(t)
                        }
                    },
                    remoteExecutor,
                )
            }
        }
    }

    private companion object {
        const val REMOTE_LAUNCH_TIMEOUT_MS = 10_000L
    }
}

/**
 * Checks whether SuitLink HUD (`wear-app`) and SuitLink Watch Face (`watch-face`) are
 * installed on paired Wear OS watches via `CapabilityClient`, and opens Google Play on
 * the watch via `RemoteActivityHelper` only when the user explicitly taps an install button.
 */
class WatchInstallManager(
    private val transport: WatchInstallTransport,
) {
    constructor(context: Context) : this(PlayServicesWatchInstallTransport(context))

    suspend fun queryStatus(): WatchInstallStatus {
        debugOverrideStatus?.let { return it }
        val nodes = runCatchingCancellable { transport.connectedNodes() }.getOrDefault(emptyList())
        if (nodes.isEmpty()) return WatchInstallStatus()

        val wearHudIds = runCatchingCancellable {
            transport.nodeIdsWithCapability(DataLayerPaths.CAPABILITY_WEAR_HUD)
        }.getOrDefault(emptySet())
        val watchFaceIds = runCatchingCancellable {
            transport.nodeIdsWithCapability(DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED)
        }.getOrDefault(emptySet())

        return WatchInstallStatus(
            nodes = nodes.map { node ->
                WatchNodeInstallState(
                    nodeId = node.id,
                    displayName = node.displayName,
                    wearAppInstalled = node.id in wearHudIds,
                    watchFaceInstalled = node.id in watchFaceIds,
                )
            },
        )
    }

    suspend fun promptInstallWearApp(status: WatchInstallStatus): WatchInstallLaunchResult =
        promptInstallPackage(
            targets = status.nodesMissingWearApp.ifEmpty { status.nodes },
            packageName = DataLayerPaths.PACKAGE_WEAR_APP,
            label = "SuitLink HUD",
        )

    suspend fun promptInstallWatchFace(status: WatchInstallStatus): WatchInstallLaunchResult =
        promptInstallPackage(
            targets = status.nodesMissingWatchFace.ifEmpty { status.nodes },
            packageName = DataLayerPaths.PACKAGE_WATCH_FACE,
            label = "SuitLink Watch Face",
        )

    private suspend fun promptInstallPackage(
        targets: List<WatchNodeInstallState>,
        packageName: String,
        label: String,
    ): WatchInstallLaunchResult {
        if (targets.isEmpty()) {
            return WatchInstallLaunchResult(
                launchedCount = 0,
                failedCount = 0,
                message = "No paired Wear OS watch connected.",
            )
        }
        var launched = 0
        var failed = 0
        val launchedNames = mutableListOf<String>()
        val failedNames = mutableListOf<String>()
        for (target in targets) {
            val result = runCatchingCancellable {
                transport.startRemotePlayStore(target.nodeId, packageName)
            }
            if (result.isSuccess) {
                launched++
                launchedNames.add(target.displayName)
            } else {
                failed++
                failedNames.add(target.displayName)
            }
        }
        val message = when {
            launched > 0 && failed == 0 ->
                "Opened Google Play for $label on ${launchedNames.joinToString(", ")}."
            launched > 0 && failed > 0 ->
                "Opened on ${launchedNames.joinToString(", ")}; failed on ${failedNames.joinToString(", ")}."
            else ->
                "Could not open Google Play on ${failedNames.joinToString(", ")}. Check watch Bluetooth connection."
        }
        return WatchInstallLaunchResult(
            launchedCount = launched,
            failedCount = failed,
            message = message,
        )
    }

    companion object {
        @Volatile
        internal var debugOverrideStatus: WatchInstallStatus? = null

        fun playStoreMarketUri(packageName: String): String = "market://details?id=$packageName"

        private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
            try {
                Result.success(block())
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
    }
}
