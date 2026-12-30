package space.suitlink.phone

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.phone.bridge.ConnectedWatchNode
import space.suitlink.phone.bridge.WatchInstallManager
import space.suitlink.phone.bridge.WatchInstallTransport
import space.suitlink.protocol.DataLayerPaths

class WatchInstallManagerTest {

    private class FakeInstallTransport(
        var nodes: List<ConnectedWatchNode> = emptyList(),
        var capabilities: Map<String, Set<String>> = emptyMap(),
        var failingNodeIds: Set<String> = emptySet(),
    ) : WatchInstallTransport {
        val launched = mutableListOf<Pair<String, String>>()

        override suspend fun connectedNodes(): List<ConnectedWatchNode> = nodes

        override suspend fun nodeIdsWithCapability(capability: String): Set<String> =
            capabilities[capability].orEmpty()

        override suspend fun startRemotePlayStore(nodeId: String, packageName: String) {
            if (nodeId in failingNodeIds) {
                throw IllegalStateException("Remote launch failed for $nodeId")
            }
            launched.add(nodeId to packageName)
        }
    }

    @Test
    fun playStoreMarketUriUsesExpectedSchemeAndPackageName() {
        assertEquals(
            "market://details?id=space.suitlink.wear",
            WatchInstallManager.playStoreMarketUri(DataLayerPaths.PACKAGE_WEAR_APP),
        )
        assertEquals(
            "market://details?id=space.suitlink.wear.watchface",
            WatchInstallManager.playStoreMarketUri(DataLayerPaths.PACKAGE_WATCH_FACE),
        )
    }

    @Test
    fun queryStatusHandlesNoWatchesAndInstallCombinations() = runBlocking {
        val emptyManager = WatchInstallManager(FakeInstallTransport())
        val emptyStatus = emptyManager.queryStatus()
        assertFalse(emptyStatus.hasAnyWatch)
        assertEquals(0, emptyStatus.connectedCount)
        assertEquals(0, emptyManager.promptInstallWearApp(emptyStatus).launchedCount)

        val watchA = ConnectedWatchNode("w-a", "Pixel Watch 5")
        val watchB = ConnectedWatchNode("w-b", "Galaxy Watch")
        val transport = FakeInstallTransport(
            nodes = listOf(watchA, watchB),
            capabilities = mapOf(
                DataLayerPaths.CAPABILITY_WEAR_HUD to setOf("w-a"),
                DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED to emptySet(),
            ),
        )
        val manager = WatchInstallManager(transport)
        val status = manager.queryStatus()

        assertTrue(status.hasAnyWatch)
        assertEquals(2, status.connectedCount)
        assertFalse(status.allWearAppsInstalled)
        assertFalse(status.allWatchFacesInstalled)
        assertEquals(listOf("w-b"), status.nodesMissingWearApp.map { it.nodeId })
        assertEquals(listOf("w-a", "w-b"), status.nodesMissingWatchFace.map { it.nodeId })

        val bothInstalledTransport = FakeInstallTransport(
            nodes = listOf(watchA),
            capabilities = mapOf(
                DataLayerPaths.CAPABILITY_WEAR_HUD to setOf("w-a"),
                DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED to setOf("w-a"),
            ),
        )
        val bothStatus = WatchInstallManager(bothInstalledTransport).queryStatus()
        assertTrue(bothStatus.allWearAppsInstalled)
        assertTrue(bothStatus.allWatchFacesInstalled)
    }

    @Test
    fun promptInstallTargetsOnlyMissingWatchesAndReportsPartialFailures() = runBlocking {
        val transport = FakeInstallTransport(
            nodes = listOf(
                ConnectedWatchNode("w-a", "Pixel Watch 5"),
                ConnectedWatchNode("w-b", "Galaxy Watch"),
                ConnectedWatchNode("w-c", "OnePlus Watch"),
            ),
            capabilities = mapOf(
                DataLayerPaths.CAPABILITY_WEAR_HUD to setOf("w-a"),
                DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED to setOf("w-a", "w-b"),
            ),
            failingNodeIds = setOf("w-c"),
        )
        val manager = WatchInstallManager(transport)
        val status = manager.queryStatus()

        val wearResult = manager.promptInstallWearApp(status)
        assertEquals(
            listOf("w-b" to DataLayerPaths.PACKAGE_WEAR_APP),
            transport.launched,
        )
        assertEquals(1, wearResult.launchedCount)
        assertEquals(1, wearResult.failedCount)
        assertTrue(wearResult.message.contains("Galaxy Watch"))
        assertTrue(wearResult.message.contains("OnePlus Watch"))

        transport.launched.clear()
        val faceResult = manager.promptInstallWatchFace(status)
        assertEquals(0, faceResult.launchedCount)
        assertEquals(1, faceResult.failedCount)
        assertTrue(faceResult.message.contains("OnePlus Watch"))
        assertTrue(transport.launched.isEmpty())
    }
}
