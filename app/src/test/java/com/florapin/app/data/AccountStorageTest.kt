package com.florapin.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AccountStorageTest {
    @Test
    fun oldStorageRemainsReservedForItsIdentifiedOwner() {
        val owner = AccountStorage.forAccount("alice", "alice")
        val another = AccountStorage.forAccount("bob", "alice")
        val signedOut = AccountStorage.forAccount(null, "alice")

        for (resource in listOf("florapin.db", "photos", "saved_flowers", "florapin_sync")) {
            assertEquals(resource, owner.name(resource))
            assertNotEquals(owner.name(resource), another.name(resource))
            assertNotEquals(another.name(resource), signedOut.name(resource))
        }
    }

    @Test
    fun newAccountsHaveStableSeparateStorageEvenWithoutALegacyOwner() {
        val alice = AccountStorage.forAccount("alice", null).name("florapin.db")
        val bob = AccountStorage.forAccount("bob", null).name("florapin.db")

        assertNotEquals(alice, bob)
        assertNotEquals("florapin.db", alice)
        assertEquals(alice, AccountStorage.forAccount("alice", null).name("florapin.db"))
    }
}
