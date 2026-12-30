package com.liuxingyu.liulib.fx;

import org.bukkit.Particle;

/** 单层瞬发粒子。预先创建并复用，位置、世界和技能状态不保存在模板中。 */
public record ParticleBurst(Particle particle, int count, double height, double spreadX, double spreadY,
                            double spreadZ, double speed, Particle.DustOptions dust) {
    public ParticleBurst {
        if (count <= 0 || !Double.isFinite(height) || !Double.isFinite(speed)
                || !Double.isFinite(spreadX) || !Double.isFinite(spreadY) || !Double.isFinite(spreadZ))
            throw new IllegalArgumentException("瞬发粒子数量须为正，偏移与速度须为有限值");
        if (dust == null ? particle.getDataType() != Void.class : !particle.getDataType().isInstance(dust))
            throw new IllegalArgumentException("粒子类型与颜色参数不匹配");
    }

    public static ParticleBurst scatter(Particle particle, int count, double height, double spread, double speed) {
        return new ParticleBurst(particle, count, height, spread, spread, spread, speed, null);
    }

    public static ParticleBurst dust(Particle.DustOptions color, int count, double height, double spread) {
        Particle type = color instanceof Particle.DustTransition ? Particle.DUST_COLOR_TRANSITION : Particle.DUST;
        return new ParticleBurst(type, count, height, spread, spread, spread, 0, color);
    }
}
