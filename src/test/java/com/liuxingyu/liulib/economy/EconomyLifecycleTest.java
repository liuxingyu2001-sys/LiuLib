package com.liuxingyu.liulib.economy;

import org.bukkit.Server;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class EconomyLifecycleTest {
    public static final class FakeEconomy {
        public Object receipt;
        public final CompletableFuture<Object> pending = new CompletableFuture<>();
        public CompletableFuture<Object> transferConfirmedAsync(UUID id, double amount, boolean deposit) {
            return pending;
        }
        public double getBalance(OfflinePlayer player) { return 100; }
        public Object withdrawPlayer(OfflinePlayer player, double amount) { return receipt; }
        public Object depositPlayer(OfflinePlayer player, double amount) { return receipt; }
        public boolean isEnabled() { return true; }
        public boolean supportsConfirmedTransfers() { return true; }
    }

    private static <T> T fake(Class<T> contract, Function<String, Object> fn) {
        return contract.cast(Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[]{contract},
                (proxy, method, args) -> fn.apply(method.getName())));
    }

    private static void set(EconomyService service, String name, Object value) throws Exception {
        var field = EconomyService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    public static final class Receipt {
        public double amount;
        public boolean transactionSuccess() { return true; }
    }

    private final AtomicBoolean enabled = new AtomicBoolean(true);
    private final FakeEconomy provider = new FakeEconomy();
    private final Plugin owner = fake(Plugin.class, name -> enabled.get());
    private final AtomicReference<RegisteredServiceProvider<FakeEconomy>> registration =
            new AtomicReference<>(new RegisteredServiceProvider<>(FakeEconomy.class, provider, ServicePriority.Normal, owner));

    private EconomyService hooked() throws Exception {
        ServicesManager manager = fake(ServicesManager.class, name -> registration.get());
        Server server = fake(Server.class, name -> manager);
        Plugin plugin = fake(Plugin.class, name -> switch (name) {
            case "getLogger" -> Logger.getAnonymousLogger();
            case "getServer" -> server;
            default -> throw new AssertionError(name);
        });
        var service = new EconomyService(plugin);
        set(service, "economy", provider);
        set(service, "economyClass", FakeEconomy.class);
        set(service, "isEnabledMethod", FakeEconomy.class.getMethod("isEnabled"));
        set(service, "getBalanceMethod", FakeEconomy.class.getMethod("getBalance", OfflinePlayer.class));
        set(service, "withdrawMethod", FakeEconomy.class.getMethod("withdrawPlayer", OfflinePlayer.class, double.class));
        set(service, "depositMethod", FakeEconomy.class.getMethod("depositPlayer", OfflinePlayer.class, double.class));
        return service;
    }

    @Test
    void legacySuccessMustReportExactlyTheRequestedAmount() throws Exception {
        var service = hooked();
        var player = fake(OfflinePlayer.class, name -> UUID.randomUUID());
        var receipt = new Receipt();
        provider.receipt = receipt;
        receipt.amount = 50;
        assertTrue(service.withdraw(player, 50).success());
        assertTrue(service.deposit(player, 50).success());
        for (double actual : new double[]{0, 49, 51, Double.NaN, Double.POSITIVE_INFINITY}) {
            receipt.amount = actual;
            var result = service.withdraw(player, 50);
            assertFalse(result.success());
            assertEquals(50, result.amount());
            assertTrue(result.error().contains("核对"));
            assertFalse(service.deposit(player, 50).success());
        }
        provider.receipt = new Object() { public boolean transactionSuccess() { return true; } };
        assertFalse(service.withdraw(player, 50).success());
    }

    @Test
    void lateConfirmedReceiptFromUnregisteredProviderNeedsReview() throws Exception {
        var service = hooked();
        var transfer = service.transferConfirmedAsync(UUID.randomUUID(), 20, false);
        assertFalse(transfer.toCompletableFuture().isDone());
        registration.set(null);
        provider.pending.complete(new ConfirmedTransferTest.Response(ConfirmedTransferTest.Type.SUCCESS, 20));
        assertEquals(EconomyService.TransferStatus.UNKNOWN, transfer.toCompletableFuture().join());
    }

    @Test
    void staleProviderCannotKeepOperatingAfterDisableRemovalOrReplacement() throws Exception {
        var service = hooked();
        assertTrue(service.supportsConfirmedTransfers());
        enabled.set(false);
        assertFalse(service.available());
        enabled.set(true);
        registration.set(null);
        assertFalse(service.available());
        registration.set(new RegisteredServiceProvider<>(FakeEconomy.class, new FakeEconomy(),
                ServicePriority.Normal, owner));
        assertFalse(service.supportsConfirmedTransfers());
        assertEquals(EconomyService.TransferStatus.UNSUPPORTED,
                service.transferConfirmedAsync(UUID.randomUUID(), 1, false).toCompletableFuture().join());
    }
}
