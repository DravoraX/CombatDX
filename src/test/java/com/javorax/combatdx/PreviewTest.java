package com.javorax.combatdx;

import org.junit.jupiter.api.Test;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class PreviewTest {
    @Test void visualCacheMatchesFreshQueriesAtAllRadii() {
        Zones.Area regions = (x,y,z) -> Math.floorMod(2*x + z, 9) <= 3 && y > 64;
        var preview = new Preview();
        var rng = new Random(12);
        for (int n = 0; n < 1200; n++) {
            int x = rng.nextInt(-16, 18), y = rng.nextInt(63, 68), z = rng.nextInt(-12, 13);
            var cell = new Geometry.Cell(x,y,z);
            int radius = 2 + n % 7, height = 2 + n % 8;
            assertEquals(Geometry.wall(regions,x,y,z,radius,height),
                Geometry.wall(preview.frame(regions, cell,n*100L),x,y,z,radius,height));
            preview.release();
        }
    }

    @Test void overlappingFramesSaveLookupsAndExpire() {
        var calls = new AtomicInteger();
        Zones.Area outside = (x,y,z) -> { calls.incrementAndGet(); return false; };
        var preview = new Preview();
        for (int i = 0; i < 2; i++) {
            var cell = new Geometry.Cell(i,60,0);
            Geometry.wall(preview.frame(outside,cell,i*250),i,60,0,5,5);
            preview.release();
        }
        assertEquals(169+13, calls.get());
        var center = new Geometry.Cell(1,60,0);
        assertTrue(preview.frame((x,y,z)->true,center,950).safe(1,60,0));
        preview.reset();
        assertFalse(preview.frame(outside,center,951).safe(1,60,0));
    }
}
