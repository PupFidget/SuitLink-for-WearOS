package space.suitlink.phone

import space.suitlink.phone.bridge.LanHostValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanHostValidatorTest {

    @Test
    fun allowsPrivateIpv4RangesAndLoopback() {
        val allowed = listOf(
            "127.0.0.1",
            "10.0.0.1",
            "10.255.255.254",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.0.1",
            "192.168.1.50",
            "100.64.0.1",
            "100.127.255.254",
            "169.254.1.10",
        )
        for (host in allowed) {
            val res = LanHostValidator.validateHost(host)
            assertTrue("Expected $host to be allowed, got: ${res.exceptionOrNull()}", res.isSuccess)
        }
    }

    @Test
    fun rejectsPublicAndMalformedIpv4() {
        val rejected = listOf(
            "8.8.8.8",
            "1.1.1.1",
            "172.15.255.255",
            "172.32.0.1",
            "100.63.255.255",
            "100.128.0.1",
            "192.169.1.1",
            "169.254.169.254",
            "999.168.1.1",
            "192.168.01.1",
            "192.168.1",
            "192.168.1.50:2942",
        )
        for (host in rejected) {
            assertTrue("Expected $host to be rejected", LanHostValidator.validateHost(host).isFailure)
        }
    }

    @Test
    fun allowsPrivateIpv6AndRejectsGlobalIpv6() {
        assertTrue(LanHostValidator.validateHost("::1").isSuccess)
        assertTrue(LanHostValidator.validateHost("[::1]").isSuccess)
        assertTrue(LanHostValidator.validateHost("fd00::1234").isSuccess)
        assertTrue(LanHostValidator.validateHost("fc00::1").isSuccess)
        assertTrue(LanHostValidator.validateHost("fe80::1").isSuccess)
        assertTrue(LanHostValidator.validateHost("fe80::1%wlan0").isSuccess)
        assertTrue(LanHostValidator.validateHost("fe80::1%3").isSuccess)
        assertTrue(LanHostValidator.validateHost("[fe80::1%eth0]").isSuccess)
        assertTrue(LanHostValidator.validateHost("fe80::1%").isFailure)
        assertTrue(LanHostValidator.validateHost("fe80::1%eth0:2942").isFailure)
        assertTrue(LanHostValidator.validateHost("fe80::1%wlan 0").isFailure)
        assertTrue(LanHostValidator.validateHost("fe80::1%eth0/64").isFailure)
        assertTrue(LanHostValidator.validateHost("2001:db8::1").isFailure)
        assertTrue(LanHostValidator.validateHost("2606:4700:4700::1111").isFailure)
    }

    @Test
    fun allowsLocalAndVpnHostnamesAndRejectsPublicDomains() {
        assertTrue(LanHostValidator.validateHost("localhost").isSuccess)
        assertTrue(LanHostValidator.validateHost("GAMING-PC").isSuccess)
        assertTrue(LanHostValidator.validateHost("desktop.local").isSuccess)
        assertTrue(LanHostValidator.validateHost("rig.lan").isSuccess)
        assertTrue(LanHostValidator.validateHost("pc.home.arpa").isSuccess)
        assertTrue(LanHostValidator.validateHost("gaming-pc.tailnet-abc.ts.net").isSuccess)

        assertTrue(LanHostValidator.validateHost("example.com").isFailure)
        assertTrue(LanHostValidator.validateHost("sc.mydomain.org").isFailure)
        assertTrue(LanHostValidator.validateHost("http://192.168.1.50").isFailure)
        assertTrue(LanHostValidator.validateHost("192.168.1.50/stream").isFailure)
        assertTrue(LanHostValidator.validateHost("").isFailure)
        assertTrue(LanHostValidator.validateHost("   ").isFailure)
    }

    @Test
    fun validatesPortBounds() {
        assertTrue(LanHostValidator.validatePort(0).isFailure)
        assertTrue(LanHostValidator.validatePort(1023).isFailure)
        assertEquals(1024, LanHostValidator.validatePort(1024).getOrThrow())
        assertEquals(2942, LanHostValidator.validatePort(2942).getOrThrow())
        assertEquals(65535, LanHostValidator.validatePort(65535).getOrThrow())
        assertTrue(LanHostValidator.validatePort(65536).isFailure)
    }

    @Test
    fun validatesPassphraseAsciiAndLength() {
        assertEquals("MySecret_123", LanHostValidator.validatePassphrase("  MySecret_123  ").getOrThrow())
        assertEquals("salvo-otter-scout", LanHostValidator.validatePassphrase("salvo otter scout").getOrThrow())
        assertEquals("salvo-otter-scout", LanHostValidator.validatePassphrase("  salvo   otter  scout  ").getOrThrow())
        assertTrue(LanHostValidator.validatePassphrase("").isFailure)
        assertTrue(LanHostValidator.validatePassphrase("   ").isFailure)
        assertTrue(LanHostValidator.validatePassphrase("a".repeat(128)).isSuccess)
        assertTrue(LanHostValidator.validatePassphrase("a".repeat(129)).isFailure)
        assertTrue(LanHostValidator.validatePassphrase("bad\npass").isFailure)
        assertTrue(LanHostValidator.validatePassphrase("café").isFailure)
    }
}
