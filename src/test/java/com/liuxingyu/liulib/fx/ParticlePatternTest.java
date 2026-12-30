package com.liuxingyu.liulib.fx;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ParticlePatternTest {
    private Map<String,Object> layer(ParticlePreset type, int delay, int frames, int size) {
        return Map.of("preset", type.name(), "delay", delay, "duration", frames,
                "points", size, "radius", 2, "from", "#FFFFFF", "to", "#861607");
    }

    @Test void finiteSamplingAndDelay() {
        for (var type : ParticlePreset.values()) {
            var p = ParticlePatternConfig.compile(List.of(layer(type, 3, 6, 24)), "test");
            assertEquals(9, p.frameCount());
            var count = new AtomicInteger();
            for (int i = -1; i <= 9; i++) {
                assertEquals(i >= 3 && i < 9 ? 24 : 0, p.points(i));
                p.emit(i, 67, (x,y,z,color) -> {
                    assertTrue(Double.isFinite(x+y+z));
                    count.addAndGet(color.count());
                });
            }
            assertEquals(144, count.get());
        }
    }

    @Test void rotationAndLimits() {
        var p = ParticlePatternConfig.compile(List.of(layer(ParticlePreset.SLASH, 0, 1, 25)), "blade");
        var front = new ArrayList<Double>();
        var left = new ArrayList<Double>();
        p.emit(0, 0, (x,y,z,style) -> front.add(z));
        p.emit(0, 90, (x,y,z,style) -> left.add(-x));
        for (int i=0; i<25; i++) assertEquals(front.get(i), left.get(i), 1e-7);
        assertThrows(IllegalArgumentException.class, () -> ParticlePatternConfig.compile(
                List.of(layer(ParticlePreset.LIGHTNING, 0, 80, 64)), "over"));
        var a = layer(ParticlePreset.MAGIC_CIRCLE, 0, 2, 130);
        assertThrows(IllegalArgumentException.class, () -> ParticlePatternConfig.compile(List.of(a,a), "over"));
    }
}
