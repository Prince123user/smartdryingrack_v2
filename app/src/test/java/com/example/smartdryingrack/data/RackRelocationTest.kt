package com.example.smartdryingrack.data

import com.example.smartdryingrack.data.hardware.rest.DiscoveredRack
import com.example.smartdryingrack.data.hardware.rest.chooseRelocatedRack
import org.junit.Assert.*
import org.junit.Test

class RackRelocationTest {
    private val saved = "http://192.168.1.50"
    private val mine = DiscoveredRack("smart-drying-rack", "http://192.168.1.77", "24:6F:28:AA:BB:CC", "1.1.7")
    private val neighbour = DiscoveredRack("smart-drying-rack (2)", "http://192.168.1.90", "24:6F:28:00:00:01", "1.1.7")

    @Test fun knownRackIsFollowedToItsNewAddress() {
        assertEquals(mine, chooseRelocatedRack(saved, mine.deviceId, listOf(neighbour, mine)))
    }

    @Test fun knownRackNeverSwitchesToAnotherDevice() {
        assertNull(chooseRelocatedRack(saved, mine.deviceId, listOf(neighbour)))
    }

    @Test fun unpairedAddressMovesOnlyToASingleRack() {
        assertEquals(mine, chooseRelocatedRack(saved, null, listOf(mine)))
        assertNull(chooseRelocatedRack(saved, null, listOf(mine, neighbour)))
        assertNull(chooseRelocatedRack(saved, null, emptyList()))
    }

    @Test fun rackStillAtSavedAddressNeedsNoChange() {
        assertNull(chooseRelocatedRack(mine.address, mine.deviceId, listOf(mine)))
    }
}
