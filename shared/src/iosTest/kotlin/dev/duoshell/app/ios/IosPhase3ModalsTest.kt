/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.feedback.IosDeckKeyFeedbackPort
import dev.duoshell.app.ssh.HostSecret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosPhase3ModalsTest {
    @Test
    fun modalHostControllerTracksTransitionsAndQuickMenu() {
        val controller = IosModalHostController()
        assertFalse(controller.isModalPresented.value)

        controller.openSettings()
        assertTrue(controller.showSettings.value)
        assertFalse(controller.showHostManager.value)
        assertTrue(controller.isModalPresented.value)

        controller.openHostManager()
        assertFalse(controller.showSettings.value)
        assertTrue(controller.showHostManager.value)
        assertTrue(controller.isModalPresented.value)

        controller.toggleHostManager()
        assertFalse(controller.showHostManager.value)
        assertFalse(controller.isModalPresented.value)

        controller.updateQuickMenuOpen(true)
        assertTrue(controller.isModalPresented.value)
        controller.dismissAll()
        assertFalse(controller.isModalPresented.value)
    }

    @Test
    fun parseCanonicalHostPortHandlesIpv4HostnameIpv6AndInvalid() {
        assertEquals(CanonicalHostPort("example.com", 22), parseCanonicalHostPort("[example.com]:22"))
        assertEquals(CanonicalHostPort("192.0.2.5", 2222), parseCanonicalHostPort("[192.0.2.5]:2222"))
        assertEquals(CanonicalHostPort("::1", 2200), parseCanonicalHostPort("[::1]:2200"))
        assertNull(parseCanonicalHostPort("example.com:22"))
        assertNull(parseCanonicalHostPort("[]:22"))
        assertNull(parseCanonicalHostPort("[example.com]:0"))
        assertNull(parseCanonicalHostPort("[example.com]:99999"))
        assertNull(parseCanonicalHostPort("[example.com]:abc"))
    }

    @Test
    fun inMemoryModalBridgeHandlesSecretsAndTofuNotifications() {
        val bridge = DefaultInMemoryIosHostModalBridge()
        var notifications = 0
        val sub = bridge.observeTrustedHostsChanges { notifications++ }
        try {
            assertNull(bridge.saveSecretWithError("p1", HostSecret(password = "secret")))
            assertEquals("secret", bridge.loadSecret("p1")?.password)

            bridge.putTrustedHostForTest("[devbox]:22", "SHA256:abc")
            assertEquals(1, notifications)
            assertEquals(1, bridge.listTrustedHosts().size)

            bridge.resetTrustedHost("[devbox]:22")
            assertEquals(2, notifications)
            assertTrue(bridge.listTrustedHosts().isEmpty())

            assertNull(bridge.validateEd25519PrivateKeyPem("-----BEGIN OPENSSH PRIVATE KEY-----\nbody"))
            assertNotNull(bridge.validateEd25519PrivateKeyPem("not-a-key"))
        } finally {
            sub.cancel()
        }
    }

    @Test
    fun iosFeedbackPortPreviewsHapticStrengthWithStrongThreshold() {
        val recorded = mutableListOf<Boolean>()
        val fakeBridge = object : IosHostFeedbackBridge {
            override fun performKeyHaptic(strong: Boolean) {
                recorded += strong
            }

            override fun performLongPressHaptic() = Unit
        }
        val port = IosDeckKeyFeedbackPort(fakeBridge)
        port.previewHapticStrength(0)
        port.previewHapticStrength(25)
        port.previewHapticStrength(75)
        assertEquals(listOf(false, true), recorded)
    }
}
