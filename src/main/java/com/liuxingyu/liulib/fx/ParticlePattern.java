package com.liuxingyu.liulib.fx;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.Objects;

/** 固定形状的粒子预设。创建时采样一次，只保留相对坐标与样式，可跨玩家和世界复用。 */
public final class ParticlePattern {
    private static final int MAX_POINTS = 4096;
    record Dot(double x, double y, double z, ParticleBurst style, boolean oriented) {
        Dot(double x, double y, double z, ParticleBurst style) {
            this(x, y, z, style, false);
        }
    }
    private static final Dot[] EMPTY = new Dot[0];
    private final Dot[][] frames;
    private final int samples;

    private ParticlePattern(Dot[] dots) {
        this(new Dot[][]{dots}, dots.length);
    }

    private ParticlePattern(Dot[][] frames, int samples) {
        this.frames = frames;
        this.samples = samples;
    }

    static ParticlePattern animation(int delay, int duration, int points,
                                     java.util.function.IntFunction<Dot[]> sample) {
        if (delay < 0 || delay > 200 || duration < 1 || duration > 100
                || points < 1 || points > MAX_POINTS / duration)
            throw new IllegalArgumentException("延迟须为 0 到 200 刻，时长 1 到 100 刻，采样总数最多 4096");
        Dot[][] frames = new Dot[delay + duration][];
        java.util.Arrays.fill(frames, 0, delay, EMPTY);
        for (int i = 0; i < duration; i++) frames[delay + i] = sample.apply(i);
        return new ParticlePattern(frames, duration * points);
    }

    public int frameCount() {
        return frames.length;
    }

    /** 在原点依次播放多层瞬发粒子，层高相对原点，可继续叠加环或螺旋。 */
    public static ParticlePattern burst(ParticleBurst... layers) {
        if (layers.length == 0 || layers.length > MAX_POINTS)
            throw new IllegalArgumentException("瞬发预设须包含 1 到 4096 层");
        Dot[] dots = new Dot[layers.length];
        for (int i = 0; i < layers.length; i++) {
            ParticleBurst layer = Objects.requireNonNull(layers[i]);
            dots[i] = new Dot(0, layer.height(), 0, layer);
        }
        return new ParticlePattern(dots);
    }

    public static ParticlePattern ring(int points, double radius, int stride,
                                       ParticleBurst highlight, ParticleBurst base) {
        return helix(points, points, radius, radius, 0, stride, highlight, base);
    }

    /** 每 stride 个点从第 0 点开始使用一次高光，rise 为每点相对上一个点的高度增量。 */
    public static ParticlePattern helix(int pointsPerTurn, int samples, double startRadius, double endRadius,
                                        double rise, int stride, ParticleBurst highlight, ParticleBurst base) {
        Objects.requireNonNull(highlight);
        Objects.requireNonNull(base);
        if (samples < 1 || samples > MAX_POINTS || stride < 1 || !Double.isFinite(startRadius)
                || !Double.isFinite(endRadius) || !Double.isFinite(rise * samples))
            throw new IllegalArgumentException("预设采样点须在 1 到 4096 之间，高光间隔须为正，半径和高度须有限");
        Dot[] dots = new Dot[samples];
        Circle.of(pointsPerTurn).helix(samples, startRadius, endRadius, rise, (i, x, y, z) -> {
            ParticleBurst style = i % stride == 0 ? highlight : base;
            dots[i] = new Dot(x, style.height() + y, z, style);
        });
        return new ParticlePattern(dots);
    }

    /** 按传入顺序叠加各层，保留每层的坐标、颜色与粒子数量。 */
    public ParticlePattern then(ParticlePattern next) {
        int size = samples + next.samples;
        if (size > MAX_POINTS) throw new IllegalArgumentException("组合预设超过 4096 个采样点");
        Dot[][] combined = new Dot[Math.max(frames.length, next.frames.length)][];
        for (int i = 0; i < combined.length; i++) {
            Dot[] a = i < frames.length ? frames[i] : EMPTY;
            Dot[] b = i < next.frames.length ? next.frames[i] : EMPTY;
            if (a.length == 0 || b.length == 0) {
                combined[i] = a.length == 0 ? b : a;
            } else {
                combined[i] = java.util.Arrays.copyOf(a, a.length + b.length);
                System.arraycopy(b, 0, combined[i], a.length, b.length);
            }
        }
        return new ParticlePattern(combined, size);
    }

    /** 静态模板只绘制首帧。多帧动画由调用方决定何时播放和停止。 */
    public void draw(World world, Location origin) {
        drawFrame(world, origin, 0);
    }

    public void drawFrame(World world, Location origin, int frame) {
        if (world == null) return;
        emit(frame, origin.getYaw(), (dx, dy, dz, s) ->
                world.spawnParticle(s.particle(), origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz,
                        s.count(), s.spreadX(), s.spreadY(), s.spreadZ(), s.speed(), s.dust()));
    }

    /** 接收相对偏移，调用者可按半径缩放、限制预算、按受众发送，不需要创建实体。 */
    @FunctionalInterface
    public interface Sink {
        void point(double x, double y, double z, ParticleBurst style);
    }

    public int points(int frame) {
        return frame < 0 || frame >= frames.length ? 0 : frames[frame].length;
    }

    /** yaw 使用 Bukkit 的角度。超出范围的帧不产生采样。 */
    public void emit(int frame, float yawDegrees, Sink sink) {
        if (frame < 0 || frame >= frames.length) return;
        double cos = 1, sin = 0;
        boolean rotated = false;
        for (Dot dot : frames[frame]) {
            ParticleBurst style = dot.style;
            double dx = dot.x, dz = dot.z;
            if (dot.oriented) {
                if (!rotated) {
                    double yaw = Math.toRadians(yawDegrees);
                    cos = Math.cos(yaw);
                    sin = Math.sin(yaw);
                    rotated = true;
                }
                dx = dot.x * cos - dot.z * sin;
                dz = dot.x * sin + dot.z * cos;
            }
            sink.point(dx, dot.y, dz, style);
        }
    }
}
