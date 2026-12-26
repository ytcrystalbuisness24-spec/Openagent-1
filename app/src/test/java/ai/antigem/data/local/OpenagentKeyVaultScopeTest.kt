package ai.antigem.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class OpenagentKeyVaultScopeTest {

    @Test
    fun prefsNameForUserPreservesGuestScopeAndIsolatesSignedInUsers() {
        assertEquals("openagent_byok_vault", OpenagentKeyVault.prefsNameForUser(null))
        assertEquals("openagent_byok_vault", OpenagentKeyVault.prefsNameForUser("   "))

        val alice = OpenagentKeyVault.prefsNameForUser("uid_alice_01")
        val bob = OpenagentKeyVault.prefsNameForUser("uid_bob_02")
        assertNotEquals("openagent_byok_vault", alice)
        assertNotEquals(alice, bob)
        assertEquals("openagent_byok_vault_u_uid_alice_01", alice)

        val sanitized = OpenagentKeyVault.prefsNameForUser("user/with:bad chars!")
        assertEquals("openagent_byok_vault_u_user_with_bad_chars_", sanitized)
    }
}
