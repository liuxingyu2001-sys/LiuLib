package com.liuxingyu.liulib.fx;

import java.util.Objects;
import static com.liuxingyu.liulib.fx.ParticlePattern.Dot;

/** 只在装配阶段计算轨迹。定向特效以原点的水平朝向为正前方。 */
public enum ParticlePreset {
    SLASH, SWORD_RAIN, MAGIC_CIRCLE, LIGHTNING, VORTEX, TRAIL, EXPLOSION, WINGS, BLACK_HOLE, SHOCKWAVE;

    private static final double TAU = 2 * Math.PI;

    public ParticlePattern create(int delay, int duration, int points, double radius, double rotation,
                                  ParticleBurst light, ParticleBurst base) {
        Objects.requireNonNull(light);
        Objects.requireNonNull(base);
        if (points < 8 || !Double.isFinite(radius) || radius <= 0 || !Double.isFinite(rotation)
                || Math.abs(rotation) > 360)
            throw new IllegalArgumentException("预设每帧至少 8 点，半径须为正，旋转速度每刻最多 360 度");
        return ParticlePattern.animation(delay, duration, points, frame -> {
            Dot[] dots = new Dot[points];
            double t = duration == 1 ? 0.5 : frame / (duration - 1.0);
            double spin = Math.toRadians(rotation * frame);
            for (int i = 0; i < points; i++) {
                ParticleBurst style = i % 4 == 0 ? light : base;
                dots[i] = point(i, points, t, spin, radius, style);
            }
            return dots;
        });
    }

    private Dot point(int i, int n, double t, double spin, double radius, ParticleBurst style) {
        double u = i / (double) n, v = i / (n - 1.0);
        double angle = TAU * u + spin, r = 1, y = 0;
        switch (this) {
            case SLASH -> {
                angle = (v - 0.5) * Math.PI * 0.85 + spin;
                r = 0.65 + 0.35 * t;
                y = (v - 0.5) * 0.65 + (0.5 - t) * 0.5;
            }
            case SWORD_RAIN -> {
                // 每八点组成一把带护手的落剑，分散在黄金角螺旋上。
                int blade = i / 8, j = i % 8;
                angle = blade * 2.399963229728653 + spin;
                r = Math.sqrt((blade + 0.5) / Math.ceil(n / 8.0));
                y = 2 * (1 - t) + (j < 6 ? j : 4) * 0.09;
                if (j >= 6) r += j == 6 ? -0.12 : 0.12;
            }
            case MAGIC_CIRCLE -> {
                angle = TAU * (2 * u) + (i < n / 2 ? spin : -spin);
                if (i >= n / 2) r = 0.55 + 0.25 * Math.cos(6 * angle + 7 * spin);
            }
            case LIGHTNING -> {
                int trunk = n / 2;
                int branch = i < trunk ? 0 : (i - trunk) % 2 + 1;
                int j = branch == 0 ? i : (i - trunk) / 2;
                double h = branch == 0 ? j / (trunk - 1.0) : j / Math.ceil((n - trunk) / 2.0);
                y = branch == 0 ? 2 * (1 - h) : 1 - h;
                angle = spin + (branch == 2 ? Math.PI : 0);
                r = branch == 0 ? 0 : h * 0.75;
                r += 0.09 * Math.sin(67 * y + 19 * t);
            }
            case VORTEX -> {
                angle = 3 * TAU * u + spin;
                r = 0.15 + 0.85 * v;
                y = 1.4 * v;
            }
            case TRAIL -> {
                angle = TAU * 2 * v + spin;
                return new Dot(radius * 0.12 * Math.sin(angle), style.height() + radius * 0.12 * Math.cos(angle),
                        -radius * v * (0.15 + 0.85 * t), style, true);
            }
            case EXPLOSION -> {
                double expansion = 1 - Math.pow(1 - t, 3);
                double h = 1 - 2 * (i + 0.5) / n;
                angle = i * 2.399963229728653 + spin;
                r = Math.sqrt(1 - h * h) * expansion;
                y = h * expansion;
            }
            case WINGS -> {
                double span = (i / 2) / Math.max(1.0, Math.ceil(n / 2.0) - 1);
                double flap = 0.45 * Math.sin(TAU * t + spin);
                double side = i % 2 == 0 ? 1 : -1;
                return new Dot(side * radius * span * Math.cos(flap),
                        style.height() + radius * (Math.sin(span * Math.PI * 0.7) * 0.8 - (i / 2 % 3) * 0.1),
                        -radius * (0.2 + span * Math.sin(flap)), style, true);
            }
            case BLACK_HOLE -> {
                angle = i % 3 * TAU / 3 + v * TAU * 1.5 + spin;
                r = (1 - 0.9 * t) * (0.15 + 0.85 * v);
                y = -0.25 * (1 - r);
            }
            case SHOCKWAVE -> r = 0.08 + 0.92 * t;
        }
        return new Dot(radius * r * Math.sin(angle), style.height() + radius * y,
                radius * r * Math.cos(angle), style, this == SLASH);
    }
}
