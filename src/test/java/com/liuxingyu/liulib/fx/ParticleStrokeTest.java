package com.liuxingyu.liulib.fx;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ParticleStrokeTest {
    record Dot(double x, double y, double z) {}
    final List<Dot> dots = new ArrayList<>();
    final ParticleStroke.Pen pen = (x,y,z,i) -> {
        assertEquals(dots.size(), i);
        assertTrue(Double.isFinite(x+y+z));
        dots.add(new Dot(x,y,z));
    };

    @Test void exactArcAndNoRepeatedLastPoint() {
        ParticleStroke.arc(13,4,-1,2,0,pen);
        assertEquals(4,dots.get(6).z,1e-9);
        assertEquals(-dots.getFirst().x,dots.getLast().x,1e-9);
        dots.clear();
        ParticleStroke.arc(24,2,0,Math.TAU,.6,pen);
        assertEquals(24,new HashSet<>(dots).size());
        for (var p : dots) assertEquals(4,p.x*p.x + p.y*p.y + p.z*p.z,1e-8);
    }

    @Test void fixedTipAndTaperedEnds() {
        ParticleStroke.crescent(21,4,3,1,.3,pen);
        assertEquals(4,dots.get(10).z);
        assertEquals(3,dots.getLast().z);
        assertEquals(-dots.getFirst().y,dots.getLast().y,1e-8);
        dots.clear();
        ParticleStroke.spiral(19,1,0,2,.5,2,pen);
        assertEquals(2,dots.getLast().y);
        assertEquals(0,Math.hypot(dots.getLast().x,dots.getLast().z));
    }

    @Test void seededLightningAndEndpoint() {
        ParticleStroke.bolt(9,4,1,8,2,.5,31L,pen);
        assertEquals(37,dots.size());
        assertEquals(8,dots.getLast().y);
        assertEquals(0,dots.getFirst().x);
        var original=List.copyOf(dots); dots.clear();
        ParticleStroke.bolt(9,4,1,8,2,.5,31L,pen);
        assertEquals(original,dots);
    }

    @Test void polygonAndLines() {
        ParticleStroke.polygon(6,3,.45,0,pen);
        assertEquals(18,dots.size());
        dots.clear();
        ParticleStroke.line(13,1,2,3,5,6,7,pen);
        assertEquals(new Dot(3,4,5),dots.get(6));
    }

    @Test void boundedInputs() {
        assertThrows(IllegalArgumentException.class,()->ParticleStroke.line(1,0,0,0,0,0,0,pen));
        assertThrows(IllegalArgumentException.class,()->ParticleStroke.arc(5,1,0,2,Double.NaN,pen));
        assertThrows(IllegalArgumentException.class,()->ParticleStroke.polygon(3,Integer.MAX_VALUE,1,1,pen));
        assertThrows(IllegalArgumentException.class,()->ParticleStroke.bolt(100,6,1,1,1,1,3,pen));
    }
}
