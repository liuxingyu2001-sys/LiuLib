package com.liuxingyu.liulib.economy;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Vault 经济服务的可选封装。
 *
 * <p>通过反射调用 Vault API，因此 LiuLib 编译期不依赖 Vault；未安装 Vault 或没有
 * 经济实现时 {@link #available()} 为 false，所有操作返回失败/0，不会抛异常。</p>
 *
 * <pre>{@code
 * EconomyService economy = LiuLib.economy();
 * if (economy.available()) {
 *     EconomyService.Result result = economy.withdraw(player, 100);
 *     if (result.success()) {
 *         // 扣款成功
 *     }
 * }
 * }</pre>
 *
 * <p>Vault 的经济实现可能不是线程安全的，默认应在主线程调用；需要异步时由调用方
 * 自行调度回主线程。</p>
 */
public final class EconomyService {

    /** 一次经济操作的结果。 */
    public record Result(boolean success, double balance, double amount, String error) {

        public static Result failure(double balance, double amount, String error) {
            return new Result(false, balance, amount, error == null ? "" : error);
        }

        public static Result success(double balance, double amount) {
            return new Result(true, balance, amount, "");
        }
    }

    private final Plugin plugin;
    private final Logger logger;
    private volatile Object economy;
    private volatile Class<?> economyClass;
    private volatile Method isEnabledMethod;
    private volatile Method getBalanceMethod;
    private volatile Method hasMethod;
    private volatile Method withdrawMethod;
    private volatile Method depositMethod;
    private volatile Method formatMethod;
    private volatile Method currencySingularMethod;
    private volatile Method currencyPluralMethod;

    public EconomyService(Plugin plugin) {
        this.plugin = plugin;
        this.logger = plugin == null
                ? Logger.getLogger("LiuLib-Economy")
                : plugin.getLogger();
        refresh();
    }

    /**
     * 重新发现 Vault 经济实现；Vault 在 LiuLib 之后加载或更换实现时调用。
     *
     * @return 是否找到可用实现
     */
    public synchronized boolean refresh() {
        this.economy = null;
        this.economyClass = null;
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("Vault")) {
                Class<?> type = Class.forName("net.milkbowl.vault.economy.Economy");
                ServicesManager manager = Bukkit.getServicesManager();
                Object registration = ServicesManager.class
                        .getMethod("getRegistration", Class.class)
                        .invoke(manager, type);
                if (registration instanceof RegisteredServiceProvider<?> provider) {
                    Object instance = provider.getProvider();
                    if (instance != null && type.isInstance(instance)) {
                        this.economyClass = type;
                        this.isEnabledMethod = type.getMethod("isEnabled");
                        this.getBalanceMethod = type.getMethod("getBalance", OfflinePlayer.class);
                        this.hasMethod = type.getMethod("has", OfflinePlayer.class, double.class);
                        this.withdrawMethod = type.getMethod("withdrawPlayer",
                                OfflinePlayer.class, double.class);
                        this.depositMethod = type.getMethod("depositPlayer",
                                OfflinePlayer.class, double.class);
                        this.formatMethod = optionalMethod(type, "format", double.class);
                        this.currencySingularMethod = optionalMethod(type, "currencyNameSingular");
                        this.currencyPluralMethod = optionalMethod(type, "currencyNamePlural");
                        this.economy = instance;
                    }
                }
            }
        } catch (Throwable error) {
            logger.log(Level.FINE, "未找到 Vault 经济实现（可忽略）", error);
        }
        return available();
    }

    private static Method optionalMethod(Class<?> type, String name, Class<?>... parameters) {
        try {
            return type.getMethod(name, parameters);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    /** Vault 经济实现是否可用且启用。 */
    public boolean available() {
        return available(economy);
    }

    private boolean available(Object instance) {
        Method method = isEnabledMethod;
        if (method == null || registration(instance) == null) return false;
        try {
            return Boolean.TRUE.equals(method.invoke(instance));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return false;
        }
    }

    // 回执可能来自钱包工作线程。这里只读取服务注册，避免在回调线程调用第三方 Vault 实现。
    private RegisteredServiceProvider<?> registration(Object instance) {
        Class<?> type = economyClass;
        if (type == null || instance == null) return null;
        try {
            ServicesManager manager = plugin == null
                    ? Bukkit.getServicesManager() : plugin.getServer().getServicesManager();
            RegisteredServiceProvider<?> current = manager.getRegistration(type);
            return current != null && current.getProvider() == instance && current.getPlugin().isEnabled()
                    ? current : null;
        } catch (RuntimeException | LinkageError error) {
            return null;
        }
    }

    // ==================================================================
    // 查询
    // ==================================================================

    public double balance(OfflinePlayer player) {
        Object provider = economy;
        if (player == null || !available(provider)) {
            return 0.0D;
        }
        try {
            Object value = getBalanceMethod.invoke(provider, player);
            return value instanceof Number number ? number.doubleValue() : 0.0D;
        } catch (Throwable error) {
            logFailure("读取余额", error);
            return 0.0D;
        }
    }

    public boolean has(OfflinePlayer player, double amount) {
        Object provider = economy;
        if (player == null || !available(provider) || !validAmount(amount)) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(hasMethod.invoke(provider, player, amount));
        } catch (Throwable error) {
            logFailure("检查余额", error);
            return false;
        }
    }

    // ==================================================================
    // 写入
    // ==================================================================

    /** UNKNOWN 可能已记账，禁止自动重试、补偿或退回旧 Vault 接口。 */
    public enum TransferStatus { CONFIRMED, REJECTED, UNKNOWN, UNSUPPORTED }

    /** 仅用于显示能力，实际操作必须判断 transferConfirmedAsync 的结果。 */
    public boolean supportsConfirmedTransfers() {
        Object provider = economy;
        if (!available(provider)) return false;
        try {
            Method probe = optionalMethod(provider.getClass(), "supportsConfirmedTransfers");
            return probe != null && Boolean.TRUE.equals(probe.invoke(provider));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return false;
        }
    }

    /** 按 UUID 请求精确金额，deposit 为 true 表示存款。回调线程未指定。 */
    public CompletionStage<TransferStatus> transferConfirmedAsync(UUID playerId, double amount, boolean deposit) {
        Object provider = economy;
        RegisteredServiceProvider<?> source = available(provider) ? registration(provider) : null;
        return transferConfirmedAsync(source != null ? provider : null, playerId, amount, deposit)
                .thenApply(status -> status == TransferStatus.CONFIRMED && registration(provider) != source
                        ? TransferStatus.UNKNOWN : status);
    }

    /** 已持有 Vault 提供者的插件可以固定同一提供者扣款与退款。不会调用旧 Vault 写接口。 */
    public static CompletionStage<TransferStatus> transferConfirmedAsync(
            Object provider, UUID playerId, double amount, boolean deposit) {
        if (playerId == null || !validAmount(amount)) return CompletableFuture.completedFuture(TransferStatus.REJECTED);
        if (provider == null) return CompletableFuture.completedFuture(TransferStatus.UNSUPPORTED);
        try {
            Class<?> type = provider.getClass();
            Method probe = optionalMethod(type, "supportsConfirmedTransfers");
            if (probe == null || Boolean.FALSE.equals(probe.invoke(provider))) {
                return CompletableFuture.completedFuture(TransferStatus.UNSUPPORTED);
            }
            if (probe.getReturnType() != boolean.class) return CompletableFuture.completedFuture(TransferStatus.REJECTED);
            Method normalize = optionalMethod(type, "normalizeTransferAmount", double.class);
            if (normalize != null && (!(normalize.invoke(provider, amount) instanceof Number value)
                    || value.doubleValue() != amount)) {
                return CompletableFuture.completedFuture(TransferStatus.REJECTED);
            }
            Method transfer = type.getMethod("transferConfirmedAsync", UUID.class, double.class, boolean.class);
            Object request = transfer.invoke(provider, playerId, amount, deposit);
            if (request instanceof CompletionStage<?> stage) {
                CompletableFuture<TransferStatus> result = new CompletableFuture<>();
                stage.whenComplete((response, failure) -> result.complete(
                        failure == null ? classify(response, amount) : TransferStatus.UNKNOWN));
                return result.completeOnTimeout(TransferStatus.UNKNOWN, 30, TimeUnit.SECONDS);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // 调用可能已进入提供者，绝不能回退同步接口。
        }
        return CompletableFuture.completedFuture(TransferStatus.UNKNOWN);
    }

    private static TransferStatus classify(Object response, double amount) {
        if (response == null) return TransferStatus.UNKNOWN;
        try {
            Object type = response.getClass().getField("type").get(response);
            if (!(type instanceof Enum<?> status)) return TransferStatus.UNKNOWN;
            if (status.name().equals("FAILURE")) return TransferStatus.REJECTED;
            if (status.name().equals("SUCCESS") && responseSuccess(response)
                    && responseDouble(response, "amount", Double.NaN) == amount) {
                return TransferStatus.CONFIRMED;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // 回执不完整，需要查账。
        }
        return TransferStatus.UNKNOWN;
    }

    public Result withdraw(OfflinePlayer player, double amount) {
        return invokeResponse(withdrawMethod, player, amount, "扣款");
    }

    public Result deposit(OfflinePlayer player, double amount) {
        return invokeResponse(depositMethod, player, amount, "存款");
    }

    private Result invokeResponse(Method method, OfflinePlayer player, double amount, String action) {
        if (player == null) {
            return Result.failure(0, amount, "玩家为空");
        }
        if (!validAmount(amount)) {
            return Result.failure(balance(player), amount, "金额必须为正数");
        }
        Object provider = economy;
        if (!available(provider) || method == null) {
            return Result.failure(balance(player), amount, "经济服务不可用");
        }
        try {
            Object response = method.invoke(provider, player, amount);
            boolean success = responseSuccess(response);
            double returnedBalance = responseDouble(response, "balance", Double.NaN);
            if (!Double.isFinite(returnedBalance)) returnedBalance = balance(player);
            double actual = responseDouble(response, "amount", Double.NaN);
            if (success && (actual != amount || !available(provider))) {
                String detail = action + "回执金额不符或提供者已变更，请核对流水，禁止自动重试。请求 "
                        + amount + "，回执 " + actual;
                logger.warning(detail + "，玩家 " + player.getUniqueId());
                return Result.failure(returnedBalance, amount, detail);
            }
            String error = responseString(response, "errorMessage");
            return new Result(success, returnedBalance, amount, error);
        } catch (Throwable error) {
            logFailure(action, error);
            return Result.failure(balance(player), amount, rootMessage(error));
        }
    }

    // ==================================================================
    // 展示
    // ==================================================================

    public String format(double amount) {
        Object provider = economy;
        if (formatMethod != null && available(provider)) {
            try {
                Object value = formatMethod.invoke(provider, amount);
                if (value != null) {
                    return value.toString();
                }
            } catch (Throwable ignored) {
                // 回退默认格式
            }
        }
        return String.format(Locale.ROOT, "%.2f", amount);
    }

    public String currencyNameSingular() {
        return invokeString(currencySingularMethod, "货币");
    }

    public String currencyNamePlural() {
        return invokeString(currencyPluralMethod, "货币");
    }

    private String invokeString(Method method, String fallback) {
        Object provider = economy;
        if (method != null && available(provider)) {
            try {
                Object value = method.invoke(provider);
                if (value != null) {
                    return value.toString();
                }
            } catch (Throwable ignored) {
                // 回退
            }
        }
        return fallback;
    }

    // ==================================================================
    // 反射辅助
    // ==================================================================

    private static boolean validAmount(double amount) {
        return Double.isFinite(amount) && amount > 0;
    }

    private static boolean responseSuccess(Object response) {
        if (response == null) {
            return false;
        }
        try {
            Method method = response.getClass().getMethod("transactionSuccess");
            Object value = method.invoke(response);
            return Boolean.TRUE.equals(value);
        } catch (ReflectiveOperationException ignored) {
            // 旧版 Vault 使用 public 字段
        }
        try {
            Field field = response.getClass().getField("transactionSuccess");
            return Boolean.TRUE.equals(field.get(response));
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private static double responseDouble(Object response, String field, double fallback) {
        if (response == null) {
            return fallback;
        }
        try {
            Method method = response.getClass().getMethod(field);
            Object value = method.invoke(response);
            return value instanceof Number number ? number.doubleValue() : fallback;
        } catch (ReflectiveOperationException ignored) {
            // 尝试字段
        }
        try {
            Field found = response.getClass().getField(field);
            Object value = found.get(response);
            return value instanceof Number number ? number.doubleValue() : fallback;
        } catch (ReflectiveOperationException ignored) {
            return fallback;
        }
    }

    private static String responseString(Object response, String field) {
        if (response == null) {
            return "";
        }
        try {
            Method method = response.getClass().getMethod(field);
            Object value = method.invoke(response);
            return value == null ? "" : value.toString();
        } catch (ReflectiveOperationException ignored) {
            // 尝试字段
        }
        try {
            Field found = response.getClass().getField(field);
            Object value = found.get(response);
            return value == null ? "" : value.toString();
        } catch (ReflectiveOperationException ignored) {
            return "";
        }
    }

    private void logFailure(String action, Throwable error) {
        logger.warning("Vault 经济操作失败: " + action + " - " + rootMessage(error));
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current instanceof InvocationTargetException invocation
                && invocation.getCause() != null) {
            current = invocation.getCause();
        }
        return current == null ? "未知错误" : Objects.toString(current.getMessage(), current.toString());
    }
}
