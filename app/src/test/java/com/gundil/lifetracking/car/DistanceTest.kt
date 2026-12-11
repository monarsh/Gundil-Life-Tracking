package com.gundil.lifetracking.car

import org.junit.Assert.assertEquals
import org.junit.Test

class DistanceTest {
    @Test fun zeroForSamePoint() = assertEquals(0.0, distanceM(3.1, 101.6, 3.1, 101.6), 0.001)

    @Test fun oneDegreeLatitudeIsAbout111Km() =
        assertEquals(111_195.0, distanceM(0.0, 0.0, 1.0, 0.0), 50.0)

    @Test fun klccToKlSentral() =
        // Petronas Towers to KL Sentral, about 3.9 km straight line.
        assertEquals(3_900.0, distanceM(3.1579, 101.7116, 3.1340, 101.6865), 300.0)
}
