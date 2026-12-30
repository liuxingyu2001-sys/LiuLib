package com.liuxingyu.liulib.fx;

import org.bukkit.Color;
import org.bukkit.Particle;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.liuxingyu.liulib.fx.EffectParameters.*;

/** 将瞬发双色图层预采样为不可变模板。总预算按实际粒子数量计算。 */
public final class ParticlePatternConfig {
    private ParticlePatternConfig() {}

    private static final Set<String> ANIMATED = Set.of("preset", "delay", "duration", "rotation", "radius",
            "height", "points", "count", "size", "from", "to", "speed");
    private static final Set<String> SPARKS = Set.of("shape", "particle", "count", "height",
            "spread_x", "spread_y", "spread_z", "speed");
    private static final Set<String> GRADIENT = Set.of("shape", "particle", "count", "height",
            "spread_x", "spread_y", "spread_z", "speed", "from", "to", "size");
    private static final Set<String> RING = Set.of("shape", "points", "radius", "height", "stride",
            "from", "to", "size", "count");
    private static final Set<String> HELIX = Set.of("shape", "points", "radius", "height", "stride",
            "from", "to", "size", "count", "per_turn", "radius_to", "rise");

    /** 缺键或空列表恢复原特效。配置错误时不覆盖当前模板。 */
    public static void bind(Object raw, String path, Consumer<ParticlePattern> install, Consumer<String> warning) {
        ParticlePattern candidate = null;
        if (raw != null && !(raw instanceof List<?> layers && layers.isEmpty())) {
            try {
                candidate = compile(raw, path);
            } catch (IllegalArgumentException invalid) {
                warning.accept(invalid.getMessage() + "，保留上次有效的粒子配置");
                return;
            }
        }
        install.accept(candidate);
    }

    public static ParticlePattern compile(Object raw, String path) {
        if (!(raw instanceof List<?> layers) || layers.isEmpty() || layers.size() > 8)
            throw new IllegalArgumentException(path + " 应包含 1 到 8 层");
        int remaining = 256, total = 4096;
        ParticlePattern pattern = null;
        for (int i = 0; i < layers.size(); i++) {
            String at = path + "[" + i + "]";
            if (!(layers.get(i) instanceof Map<?, ?> layer))
                throw new IllegalArgumentException(at + " 应为粒子参数表");
            boolean animated = layer.containsKey("preset");
            boolean burst = "burst".equals(layer.get("shape"));
            boolean helix = "helix".equals(layer.get("shape"));
            if (!animated && !burst && !helix && !"ring".equals(layer.get("shape")))
                throw new IllegalArgumentException(at + ".shape 仅支持 burst、ring 或 helix");
            int points = burst ? 1 : integer(layer, at, "points", 3, 256);
            int count = layer.containsKey("count") ? integer(layer, at, "count", 1, burst ? 256 : 16) : 1;
            int duration = animated ? integer(layer, at, "duration", 1, 100) : 1;
            total -= points * count * duration;
            if (total < 0) throw new IllegalArgumentException(at + " 总粒子数超过 4096");
            remaining -= points * count;
            if (remaining < 0) throw new IllegalArgumentException(at + " 各层每帧合计超过 256 个粒子");
            double height = layer.containsKey("height") ? number(layer, at, "height", -16, 16) : 0;
            ParticlePattern next = animated ? animated(layer, at, count, height, points, duration)
                    : burst ? burst(layer, at, count, height)
                    : curve(layer, at, count, height, points, helix);
            pattern = pattern == null ? next : pattern.then(next);
        }
        return pattern;
    }

    private static ParticlePattern animated(Map<?, ?> layer, String at, int count, double height,
                                            int points, int duration) {
        checkKeys(layer, at, ANIMATED);
        if (!(layer.get("preset") instanceof String id))
            throw new IllegalArgumentException(at + ".preset 应为预设名");
        ParticlePreset preset;
        try {
            preset = ParticlePreset.valueOf(id.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new IllegalArgumentException(at + ".preset 未知预设 " + id);
        }
        if (points < 8) throw new IllegalArgumentException(at + ".points 预设至少需要 8 点");
        int delay = layer.containsKey("delay") ? integer(layer, at, "delay", 0, 200) : 0;
        double rotation = layer.containsKey("rotation") ? number(layer, at, "rotation", -360, 360) : 0;
        double speed = layer.containsKey("speed") ? number(layer, at, "speed", 0, 4) : 0;
        float size = layer.containsKey("size") ? (float) number(layer, at, "size", 0.01, 4) : 1;
        Color from = color(layer, at, "from"), to = color(layer, at, "to");
        return preset.create(delay, duration, points, number(layer, at, "radius", 0.01, 16), rotation,
                new ParticleBurst(Particle.DUST_COLOR_TRANSITION, count, height, 0, 0, 0, speed,
                        new Particle.DustTransition(from, to, size)),
                new ParticleBurst(Particle.DUST_COLOR_TRANSITION, count, height, 0, 0, 0, speed,
                        new Particle.DustTransition(to, from, size)));
    }

    private static ParticlePattern burst(Map<?, ?> layer, String at, int count, double height) {
        boolean sparks = "end_rod".equals(layer.get("particle"));
        if (!sparks && !"gradient".equals(layer.get("particle")))
            throw new IllegalArgumentException(at + ".particle 仅支持 end_rod 或 gradient");
        checkKeys(layer, at, sparks ? SPARKS : GRADIENT);
        Particle.DustTransition dust = sparks ? null : new Particle.DustTransition(
                color(layer, at, "from"), color(layer, at, "to"),
                layer.containsKey("size") ? (float) number(layer, at, "size", 0.01, 4) : 1);
        return ParticlePattern.burst(new ParticleBurst(sparks ? Particle.END_ROD : Particle.DUST_COLOR_TRANSITION,
                count, height, number(layer, at, "spread_x", 0, 16), number(layer, at, "spread_y", 0, 16),
                number(layer, at, "spread_z", 0, 16), layer.containsKey("speed") ? number(layer, at, "speed", 0, 4) : 0,
                dust));
    }

    private static ParticlePattern curve(Map<?, ?> layer, String at, int count, double height, int points, boolean helix) {
        checkKeys(layer, at, helix ? HELIX : RING);
        int stride = layer.containsKey("stride") ? integer(layer, at, "stride", 1, points) : 2;
        double radius = number(layer, at, "radius", 0, 16);
        float size = layer.containsKey("size") ? (float) number(layer, at, "size", 0.01, 4) : 1;
        Color from = color(layer, at, "from"), to = color(layer, at, "to");
        var light = ParticleBurst.dust(new Particle.DustTransition(from, to, size), count, height, 0);
        var dark = ParticleBurst.dust(new Particle.DustTransition(to, from, size), count, height, 0);
        return helix
                ? ParticlePattern.helix(integer(layer, at, "per_turn", 3, 256), points, radius,
                        number(layer, at, "radius_to", 0, 16), number(layer, at, "rise", -16, 16) / (points - 1),
                        stride, light, dark)
                : ParticlePattern.ring(points, radius, stride, light, dark);
    }

    private static Color color(Map<?, ?> layer, String at, String key) {
        if (layer.get(key) instanceof String hex && hex.matches("#[0-9a-fA-F]{6}"))
            return Color.fromRGB(Integer.parseInt(hex.substring(1), 16));
        throw new IllegalArgumentException(at + "." + key + " 应为带引号的 #RRGGBB 颜色");
    }
}
