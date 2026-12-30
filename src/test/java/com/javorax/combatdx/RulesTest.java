package com.javorax.combatdx;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    private final Windows windows = new Windows();
    private final UUID id = UUID.randomUUID();
    private final Limit rule = new Limit(10, 2, Limit.Trigger.AUTO);

    @Test void useSlotsRechargeIndividually() {
        assertEquals(0, windows.charge(id, "A", rule, 0));
        assertEquals(0, windows.remaining(id, "A", rule, 2000));
        assertEquals(7000, windows.charge(id, "A", rule, 3000));
        assertEquals(6000, windows.remaining(id, "A", rule, 4000));
        windows.charge(id, "A", rule, 5000);
        assertEquals(0, windows.remaining(id, "A", rule, 10000));
        windows.charge(id, "A", rule, 10000);
        assertEquals(3000, windows.remaining(id, "A", rule, 10000));
    }

    @Test void differentItemsPlayersAndEditedRulesAreIndependent() {
        windows.charge(id, "A", rule, 0);
        windows.charge(id, "A", rule, 1);
        assertEquals(0, windows.remaining(id, "B", rule, 2));
        assertEquals(0, windows.remaining(UUID.randomUUID(), "A", rule, 2));
        assertEquals(0, windows.remaining(id, "A", new Limit(1, 1, Limit.Trigger.AUTO), 2));
    }

    @Test void concurrentChurnReleasesAllExpiredIds() {
        IntStream.range(0, 20000).parallel().forEach(i -> {
            UUID who = new UUID(0, i);
            windows.charge(who, "MACE", rule, i);
            windows.charge(who, "MACE", rule, i);
            assertEquals(10000, windows.remaining(who, "MACE", rule, i));
        });
        assertEquals(20000, windows.size());
        windows.sweep(29998);
        assertEquals(1, windows.size());
        windows.sweep(29999);
        assertEquals(0, windows.size());
    }

    @Test void invalidLimitsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Limit(0, 1, Limit.Trigger.HIT));
        assertThrows(IllegalArgumentException.class, () -> new Limit(1, 65, Limit.Trigger.HIT));
        assertThrows(IllegalArgumentException.class, () -> new Limit(86401, 1, Limit.Trigger.HIT));
    }

    @Test void countdownNeverShowsZeroWhileActive() {
        assertEquals(2, Combat.left(1001, 0));
        assertEquals(1, Combat.left(1001, 1));
        assertEquals(1, Combat.left(1001, 1000));
        assertEquals(0, Combat.left(1001, 1001));
        assertEquals(0, Combat.left(1001, 5000));
    }

    @Test void blocksThinRegionsAndNegativeCoordinates() {
        Zones.Area strip = (x,y,z) -> x == -2;
        assertTrue(Geometry.enters(strip, -8.5, 60, 0, 10, 60, 0));
        assertTrue(Geometry.enters(strip, 0, 60, 0, -1.01, 60, 0));
        assertFalse(Geometry.enters(strip, -1.01, 60, 0, 0, 60, 0));
    }

    @Test void verticalAndCornerCrossings() {
        assertTrue(Geometry.enters((x,y,z) -> y == 50, .2, 60, 0, .2, 40, 0));
        assertFalse(Geometry.enters((x,y,z) -> x != z, 0, 60, 0, 5, 60, 5));
        assertTrue(Geometry.enters((x,y,z) -> x == z && x == 3, 0, 60, 0, 5, 60, 5));
    }

    @Test void wallsMatchIrregularEdgesAndRespectHeight() {
        var wall = Geometry.wall((x,y,z) -> x + z >= 0 && y < 66, 0,64,0,3,5);
        assertEquals(21, wall.size());
        assertTrue(wall.stream().allMatch(c -> c.x() + c.z() == 0 && c.y() >= 63 && c.y() <= 65));
    }

    @Test void noWallsForUniformRegions() {
        assertTrue(Geometry.wall((x,y,z) -> true, 0,64,0,5,5).isEmpty());
        assertTrue(Geometry.wall((x,y,z) -> false, 0,64,0,5,5).isEmpty());
    }

    @Test void higherPriorityArenaInsideSpawnHasAnInnerBoundary() {
        Zones.Area ring = (x,y,z) -> Math.abs(x) > 1 || Math.abs(z) > 1;
        var wall = Geometry.wall(ring, 0,64,0,5,4);
        assertEquals(48, wall.size());
        assertTrue(Geometry.enters(ring, 0,64,0, 3,64,0));
        assertFalse(Geometry.enters(ring, 3,64,0, 0,64,0));
    }
}
