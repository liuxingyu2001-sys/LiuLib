package com.liuxingyu.liulib.fx;

import java.util.concurrent.atomic.AtomicReferenceArray;

/** 常用采样数按需缓存，超大圆环直接计算，避免配置值控制数组大小。 */
public final class Circle {
    public enum Shape {
        RING(0), ARC_156(78), ARC_160(80), FAN_60(30), FAN_90(45), ARC_124(62);

        private final AtomicReferenceArray<Circle> cache = new AtomicReferenceArray<>(129);
        private final int halfAngle;

        Shape(int halfAngle) {
            this.halfAngle = halfAngle;
        }

        public Circle sample(int points) {
            if (points < 1) throw new IllegalArgumentException("采样点数必须为正数");
            if (points >= cache.length()) return new Circle(points, this, false);
            Circle circle = cache.get(points);
            if (circle == null) cache.set(points, circle = new Circle(points, this, true));
            return circle;
        }
    }

    private final int points;
    private final Shape shape;
    private final double[] coordinates;

    public static Circle of(int points) {
        return Shape.RING.sample(points);
    }

    /** 扇形波按每个分段的中点取样。非标准角度留给调用方按原公式计算。 */
    public static Circle cachedFan(int points, double halfAngleRad) {
        if (points <= 0 || points > 128) return null;
        if (halfAngleRad == Math.toRadians(30)) return Shape.FAN_60.sample(points);
        if (halfAngleRad == Math.toRadians(45)) return Shape.FAN_90.sample(points);
        return null;
    }

    private double angle(int i) {
        int halfAngle = shape.halfAngle;
        if (shape == Shape.FAN_60 || shape == Shape.FAN_90)
            return ((i + 0.5) / points - 0.5) * 2.0 * Math.toRadians(halfAngle);
        if (halfAngle == 0) return i * Math.PI * 2 / points;
        double t = (double) i / Math.max(1, points - 1);
        return Math.toRadians(-halfAngle + 2 * halfAngle * t);
    }

    private Circle(int points, Shape shape, boolean cache) {
        this.points = points;
        this.shape = shape;
        coordinates = cache ? new double[2 * points] : null;
        if (coordinates == null) return;
        for (int i = 0; i < points; i++) {
            double angle = angle(i);
            coordinates[2 * i] = Math.cos(angle);
            coordinates[2 * i + 1] = Math.sin(angle);
        }
    }

    public double x(int i) {
        return coordinates == null ? Math.cos(angle(i)) : coordinates[2 * i];
    }

    public double z(int i) {
        return coordinates == null ? Math.sin(angle(i)) : coordinates[2 * i + 1];
    }

    @FunctionalInterface
    public interface Point {
        void draw(int index, double x, double z);
    }

    @FunctionalInterface
    public interface Offset {
        void draw(int index, double x, double y, double z);
    }

    /** 每圈 points 个点，按步高上升，首尾半径线性插值。回调接收相对坐标。 */
    public void helix(int samples, double startRadius, double endRadius, double risePerPoint, Offset point) {
        if (shape != Shape.RING) throw new IllegalStateException("螺旋采样需要完整圆环");
        int last = Math.max(1, samples - 1);
        for (int i = 0; i < samples; i++) {
            double t = (double) i / last;
            double r = startRadius == endRadius ? startRadius : startRadius * (1 - t) + endRadius * t;
            int index = i % points;
            point.draw(i, x(index) * r, i * risePerPoint, z(index) * r);
        }
    }

    /** 只用于视觉采样。整圈共用一次旋转，回调接收绝对坐标。 */
    public void visit(double cx, double cz, double radius, double phase, Point point) {
        if (phase == 0) {
            for (int i = 0; i < points; i++)
                point.draw(i, cx + x(i) * radius, cz + z(i) * radius);
            return;
        }
        double u = radius * Math.cos(phase), v = radius * Math.sin(phase);
        for (int i = 0; i < points; i++) {
            double x = x(i), z = z(i);
            point.draw(i, cx + (x * u - z * v), cz + (z * u + x * v));
        }
    }
}
