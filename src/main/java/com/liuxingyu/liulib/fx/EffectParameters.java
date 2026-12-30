package com.liuxingyu.liulib.fx;

import java.util.Map;
import java.util.Set;

/** 配置加载阶段共用的效果参数校验，错误保留动作和图层下标。 */
final class EffectParameters {
    private EffectParameters() {}

    static int integer(Map<?, ?> effect, String at, String key, int min, int max) {
        double value = number(effect, at, key, min, max);
        if (value != Math.rint(value)) throw new IllegalArgumentException(at + "." + key + " 应为整数");
        return (int) value;
    }

    static void checkKeys(Map<?, ?> effect, String at, Set<String> keys) {
        for (Object key : effect.keySet()) {
            if (!(key instanceof String name) || !keys.contains(name))
                throw new IllegalArgumentException(at + " 存在未知参数 " + key);
        }
    }

    static double number(Map<?, ?> effect, String at, String key, double min, double max) {
        if (effect.get(key) instanceof Number n) {
            double value = n.doubleValue();
            if (Double.isFinite(value) && value >= min && value <= max) return value;
        }
        throw new IllegalArgumentException(at + "." + key + " 应为 " + min + " 到 " + max + " 之间的数值");
    }
}
