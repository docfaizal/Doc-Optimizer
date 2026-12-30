package com.poco.opthelper.next

import com.poco.opthelper.next.ui.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationsTest {
    @Test
    fun routesAreUniqueAndExcludeVoWifi() {
        val routes = Destination.entries.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
        assertTrue(routes.none { it.contains("vowifi", ignoreCase = true) })
        assertEquals(5, Destination.bottomBarItems.size)
    }
}
