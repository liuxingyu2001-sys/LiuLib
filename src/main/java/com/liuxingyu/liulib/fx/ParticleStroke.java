package com.liuxingyu.liulib.fx;

/**
 * 动态特效的形状采样。借鉴黑金刀锋、镜蝶弧光和曜烬锁定框的分层画法。
 * 局部坐标为横向、向上、向前。调用方选取材质、变换、观众和预算，不持有服务器对象。
 */
public final class ParticleStroke {
    private ParticleStroke() {}
    private static final double TAU = Math.PI * 2;

    @FunctionalInterface
    public interface Pen {
        void plot(double side, double up, double forward, int index);
    }

    private static void check(int samples, double... values) {
        if (samples < 2 || samples > 512) throw new IllegalArgumentException("采样点数必须在 2 至 512 之间");
        for (double n : values) if (!Double.isFinite(n)) throw new IllegalArgumentException("轨迹参数必须有限");
    }

    /** 一条完整线段，含两端。 */
    public static void line(int samples, double x, double y, double z,
                            double endX, double endY, double endZ, Pen pen) {
        check(samples, x, y, z, endX, endY, endZ);
        for (int i = 0; i < samples; i++) {
            double f = (double) i / (samples - 1);
            pen.plot(x * (1-f) + endX * f, y * (1-f) + endY * f, z * (1-f) + endZ * f, i);
        }
    }

    /** 刀弧。两端向后弯曲，倾角为弧度。 */
    public static void crescent(int samples, double advance, double width, double bend, double tilt, Pen pen) {
        check(samples, advance, width, bend, tilt);
        double c = Math.cos(tilt), s = Math.sin(tilt);
        for (int i = 0; i < samples; i++) {
            double f = 2.0 * i / (samples - 1) - 1;
            double x = width * f * .5;
            pen.plot(c * x, s * x, advance - f * f * bend, i);
        }
    }

    /** 倾斜扇弧。角度均为弧度，整圈不重复首点。 */
    public static void arc(int samples, double radius, double start, double sweep, double tilt, Pen pen) {
        check(samples, radius, start, sweep, tilt);
        double step = sweep / (Math.abs(Math.abs(sweep) - TAU) < 1e-8 ? samples : samples-1);
        double c = Math.cos(tilt), s = Math.sin(tilt);
        for (int i = 0; i < samples; i++) {
            double a = start + i * step, x = radius * Math.sin(a);
            pen.plot(x * c, x * s, radius * Math.cos(a), i);
        }
    }

    /** 旋转的双向收束光带。支持由外向内、由下向上的连续变化。 */
    public static void spiral(int samples, double startRadius, double endRadius, double height,
                              double start, double turns, Pen pen) {
        check(samples, startRadius, endRadius, height, start, turns);
        for (int i = 0; i < samples; i++) {
            double t = (double) i / (samples-1);
            double a = start + t * TAU * turns;
            double r = startRadius * (1-t) + endRadius * t;
            pen.plot(Math.sin(a) * r, t * height, Math.cos(a) * r, i);
        }
    }

    /** 立面多边形，可组成蜂巢、结界和冰晶。 */
    public static void polygon(int sides, int perSide, double radius, double start, Pen pen) {
        if (sides < 3 || sides > 32 || perSide < 1 || perSide > 512/sides)
            throw new IllegalArgumentException("多边形采样无效");
        check(sides * perSide, radius, start);
        for (int i = 0; i < sides; i++) {
            double a = start + TAU * i / sides, b = start + TAU * (i+1) / sides;
            double x = Math.cos(a), y = Math.sin(a);
            double dx = Math.cos(b) - x, dy = Math.sin(b) - y;
            for (int j = 0; j < perSide; j++) {
                double t = (double) j / perSide;
                pen.plot(radius * (x + dx*t), radius * (y + dy*t), 0, i*perSide+j);
            }
        }
    }

    /** 分段折线，两端严格固定。相同 seed 的亮芯和外晕始终重合。 */
    public static void bolt(int segments, int perSegment, double x, double y, double z, double jitter,
                            long seed, Pen pen) {
        if (segments < 2 || segments > 128 || perSegment < 1 || perSegment > 511/segments)
            throw new IllegalArgumentException("折线采样无效");
        check(segments, x, y, z, jitter);
        var random = new java.util.SplittableRandom(seed);
        double oldX=0, oldY=0, oldZ=0;
        for (int i = 1; i <= segments; i++) {
            double t = (double) i / segments;
            double offset = i == segments ? 0 : jitter;
            double nx = x*t + (random.nextDouble()*2-1)*offset;
            double ny = y*t;
            double nz = z*t + (random.nextDouble()*2-1)*offset;
            for (int j = 0; j < perSegment; j++) {
                double u = (double) j / perSegment;
                pen.plot(oldX+(nx-oldX)*u, oldY+(ny-oldY)*u, oldZ+(nz-oldZ)*u, (i-1)*perSegment+j);
            }
            oldX=nx; oldY=ny; oldZ=nz;
        }
        pen.plot(x,y,z,segments*perSegment);
    }
}
