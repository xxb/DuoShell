/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpenSshConfigParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `applies strict first-match-wins across Host blocks and Host star defaults`() {
        val config = """
            # Global implicit defaults only take effect if earlier blocks didn't set a directive
            Host prod-web
                HostName 10.10.1.20
                User deploy
                IdentityFile ~/.ssh/id_prod

            Host prod-*
                User fallback-prod
                Port 2222
                IdentityFile .ssh/id_team

            Host *
                User global-user
                Port 2200
                IdentityFile id_default
        """.trimIndent()

        val doc = OpenSshConfigParser.parse(config)
        val prod = doc.resolve("prod-web")
        assertEquals("10.10.1.20", prod.hostName)
        assertEquals("deploy", prod.user)
        assertEquals(2222, prod.port)
        assertEquals(listOf("id_prod", "id_team", "id_default"), prod.identityFiles)
        assertEquals("id_prod", prod.primaryIdentityFile)
        assertFalse(prod.hasUnsupportedJumpOptions)

        // When Host * appears BEFORE a more specific block, Host * wins per OpenSSH spec
        val wildcardFirstConfig = """
            Host *
                User wildcard-wins
                Port 2200

            Host app-box
                HostName 192.0.2.50
                User specific-ignored
                Port 2222
        """.trimIndent()
        val resolvedWildcardFirst = OpenSshConfigParser.parse(wildcardFirstConfig).resolve("app-box")
        assertEquals("192.0.2.50", resolvedWildcardFirst.hostName)
        assertEquals("wildcard-wins", resolvedWildcardFirst.user)
        assertEquals(2200, resolvedWildcardFirst.port)
    }

    @Test
    fun `supports wildcard question-mark negation patterns and percent-h expansion`() {
        val config = """
            Host *.corp.internal !db.corp.internal
                HostName %h.edge.lan
                User corpuser
                Port=2222

            Host web-?
                User = webop

            Host !onlynegated
                User should-never-match
        """.trimIndent()

        val doc = OpenSshConfigParser.parse(config)

        val apiCorp = doc.resolve("api.corp.internal")
        assertEquals("api.corp.internal.edge.lan", apiCorp.hostName)
        assertEquals("corpuser", apiCorp.user)
        assertEquals(2222, apiCorp.port)

        val dbCorp = doc.resolve("db.corp.internal")
        assertNull(dbCorp.hostName)
        assertNull(dbCorp.user)

        assertEquals("webop", doc.resolve("web-1").user)
        assertNull(doc.resolve("web-10").user)
        assertNull(doc.resolve("anything").user)
    }

    @Test
    fun `resolves relative Include inside store with glob sorting cycle guard and traversal protection`() {
        val vaultDir = File(tempFolder.root, "ssh_vault")
        val store = EncryptedSshStore(vaultDir, AesGcmSshVaultCipher(InMemorySecretKeyProvider()))

        store.putBytes(
            "config",
            """
            Include /etc/ssh/forbidden.conf
            Include ../outside.conf
            Include config.d/*.conf
            Include ~/.ssh/extra.conf

            Host main-only
                HostName 198.51.100.10
                User mainuser
            """.trimIndent().toByteArray()
        )
        store.putBytes(
            "config.d/10-work.conf",
            """
            Host work-api
                HostName 10.0.1.5
                User work-first

            Include config.d/20-cycle.conf
            """.trimIndent().toByteArray()
        )
        store.putBytes(
            "config.d/20-cycle.conf",
            """
            Include config.d/10-work.conf

            Host work-api
                User should-not-override
                Port 2201
            """.trimIndent().toByteArray()
        )
        store.putBytes(
            "extra.conf",
            """
            Host extra-host
                HostName 203.0.113.7
                IdentityFile "~/.ssh/keys/my key"
            """.trimIndent().toByteArray()
        )

        val doc = OpenSshConfigParser.parseFromStore(store)
        val work = doc.resolve("work-api")
        assertEquals("10.0.1.5", work.hostName)
        assertEquals("work-first", work.user)
        assertEquals(2201, work.port)

        val mainOnly = doc.resolve("main-only")
        assertEquals("198.51.100.10", mainOnly.hostName)
        assertEquals("mainuser", mainOnly.user)

        val extra = doc.resolve("extra-host")
        assertEquals("203.0.113.7", extra.hostName)
        assertEquals("keys/my key", extra.primaryIdentityFile)

        // Include inside a Host block must keep its enclosing Host condition and restore it after returning
        val scopedDoc = OpenSshConfigParser.parse(
            configText = """
                Host alpha
                    HostName 10.1.1.1
                    Include sub.conf
                    User alpha-after-include
            """.trimIndent(),
            includeProvider = { path ->
                if (path == "sub.conf") {
                    """
                    Host beta
                        HostName 10.2.2.2
                        User beta-user
                    """.trimIndent()
                } else {
                    null
                }
            }
        )
        assertEquals("alpha-after-include", scopedDoc.resolve("alpha").user)
        assertNull("Host beta inside Host alpha must not apply to beta", scopedDoc.resolve("beta").user)
        assertEquals(listOf("alpha"), scopedDoc.listImportableHostEntries().map { it.alias })

        val matchingParentDoc = OpenSshConfigParser.parse(
            configText = """
                Host alpha beta
                    Include sub.conf
                    User alpha-after-include
            """.trimIndent(),
            includeProvider = { path ->
                if (path == "sub.conf") "Host beta\nUser beta-user\n" else null
            }
        )
        assertEquals("alpha-after-include", matchingParentDoc.resolve("alpha").user)
        assertEquals("beta-user", matchingParentDoc.resolve("beta").user)
    }

    @Test
    fun `skips Match blocks without crashing or leaking directives`() {
        val config = """
            Host app
                HostName 10.0.0.1

            Match host * exec "test -f /tmp/flag"
                User leaked-match-user
                HostName 9.9.9.9
                Port 9999
                Include config.d/should_not_load.conf

            Host app
                User real-app-user
                Port 2222
        """.trimIndent()

        var matchIncludeLoaded = false
        val doc = OpenSshConfigParser.parse(
            configText = config,
            includeProvider = {
                matchIncludeLoaded = true
                "User from-match-include\n"
            }
        )

        assertFalse("Include inside skipped Match block must not execute", matchIncludeLoaded)
        val resolved = doc.resolve("app")
        assertEquals("10.0.0.1", resolved.hostName)
        assertEquals("real-app-user", resolved.user)
        assertEquals(2222, resolved.port)
    }

    @Test
    fun `flags ProxyJump and ProxyCommand and filters wildcards in listImportableHostEntries`() {
        val config = """
            Host bastion jump-alias
                HostName jump.example.com
                User ops
                IdentityFile ~/.ssh/id_ops

            Host internal-db
                HostName 10.8.0.12
                User postgres
                ProxyJump bastion

            Host tunneled
                HostName 10.8.0.99
                ProxyCommand ssh -W %h:%p bastion

            Host direct-none
                HostName 203.0.113.20
                ProxyJump none
                ProxyCommand none

            Host *.internal !db.internal
                User pattern-only

            Host web-?
                User question-pattern

            Host *
                Port 2222
                IdentityFile ~/.ssh/id_default
        """.trimIndent()

        val entries = OpenSshConfigParser.parse(config).listImportableHostEntries()
        assertEquals(
            listOf("bastion", "jump-alias", "internal-db", "tunneled", "direct-none"),
            entries.map { it.alias }
        )

        val bastion = entries[0]
        assertEquals("jump.example.com", bastion.hostName)
        assertEquals("ops", bastion.user)
        assertEquals(2222, bastion.port)
        assertEquals(listOf("id_ops", "id_default"), bastion.identityFiles)
        assertFalse(bastion.hasUnsupportedJumpOptions)

        val internalDb = entries[2]
        assertTrue(internalDb.hasUnsupportedJumpOptions)
        assertEquals("bastion", internalDb.proxyJump)

        val tunneled = entries[3]
        assertTrue(tunneled.hasUnsupportedJumpOptions)
        assertEquals("ssh -W %h:%p bastion", tunneled.proxyCommand)

        val directNone = entries[4]
        assertFalse(directNone.hasUnsupportedJumpOptions)
        assertNull(directNone.proxyJump)
        assertNull(directNone.proxyCommand)
    }

    @Test
    fun `strips unquoted inline comments while preserving hash inside quoted values`() {
        val config = """
            Host edge # production edge node
                HostName 192.0.2.1 # internal
                Port 2222 # custom ssh port
                User ops # deploy user
                IdentityFile "~/.ssh/id_#1" # key with literal hash
        """.trimIndent()

        val resolved = OpenSshConfigParser.parse(config).resolve("edge")
        assertEquals("192.0.2.1", resolved.hostName)
        assertEquals(2222, resolved.port)
        assertEquals("ops", resolved.user)
        assertEquals(listOf("id_#1"), resolved.identityFiles)
    }

    @Test
    fun `preserves directive evaluation ordering across Include boundaries`() {
        val parent = """
            Host alpha
                Include config.d/alpha.conf
                Port 9999
                User ops
        """.trimIndent()
        val included = """
            Host alpha
                HostName 10.20.30.40
                Port 2222
        """.trimIndent()

        val doc = OpenSshConfigParser.parse(
            configText = parent,
            includeProvider = { path -> if (path == "config.d/alpha.conf") included else null }
        )
        val resolved = doc.resolve("alpha")
        assertEquals("10.20.30.40", resolved.hostName)
        assertEquals(2222, resolved.port)
        assertEquals("ops", resolved.user)
    }

    @Test
    fun `preserves enclosing Host scope across adjacent Includes and nested HostMatch blocks`() {
        val adjacentConfig = """
            Host alpha
                Include opens-beta.conf
                Include common.conf
                Port 9999
            Host *
                User default-user
        """.trimIndent()
        val adjacentIncludes = mapOf(
            "opens-beta.conf" to "Host beta\n    HostName 10.0.0.2\n",
            "common.conf" to "User ops\n"
        )
        val adjacentDoc = OpenSshConfigParser.parse(
            configText = adjacentConfig,
            includeProvider = { adjacentIncludes[it] }
        )
        val alpha = adjacentDoc.resolve("alpha")
        assertEquals("ops", alpha.user)
        assertEquals(9999, alpha.port)
        val beta = adjacentDoc.resolve("beta")
        assertEquals("default-user", beta.user)
        assertNull(beta.hostName)
        assertEquals("default-user", adjacentDoc.resolve("gamma").user)

        val multiFileConfig = """
            Host alpha
                Include s1.conf s2.conf
                Port 7777
        """.trimIndent()
        val multiIncludes = mapOf(
            "s1.conf" to "Host beta\n    User s1-beta\n",
            "s2.conf" to "User s2-nohost\n"
        )
        val multiDoc = OpenSshConfigParser.parse(
            configText = multiFileConfig,
            includeProvider = { multiIncludes[it] }
        )
        assertEquals("s2-nohost", multiDoc.resolve("alpha").user)
        assertEquals(7777, multiDoc.resolve("alpha").port)
        assertNull(multiDoc.resolve("beta").user)
    }

    @Test
    fun `enforces enclosing Host conditions on included sections across nesting depths`() {
        val root = """
            Host web.* *.prod
                Include outer.conf
                Port 9999
        """.trimIndent()
        val includes = mapOf(
            "outer.conf" to "Host *.prod\n    Include inner.conf\n",
            "inner.conf" to "User nested-user\nHost *\n    Port 4444\n"
        )
        val doc = OpenSshConfigParser.parse(
            configText = root,
            includeProvider = { includes[it] }
        )

        val webProd = doc.resolve("web.prod")
        assertEquals("nested-user", webProd.user)
        assertEquals(4444, webProd.port)

        val dbProd = doc.resolve("db.prod")
        assertEquals("nested-user", dbProd.user)
        assertEquals(4444, dbProd.port)

        val webDev = doc.resolve("web.dev")
        assertNull(webDev.user)
        assertEquals(9999, webDev.port)
    }
}
