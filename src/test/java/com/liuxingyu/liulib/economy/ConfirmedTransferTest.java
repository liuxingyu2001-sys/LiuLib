package com.liuxingyu.liulib.economy;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static com.liuxingyu.liulib.economy.EconomyService.TransferStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class ConfirmedTransferTest {
    enum Type { SUCCESS, FAILURE, NOT_IMPLEMENTED }

    public static class Response {
        public final Type type;
        public final double amount;

        Response(Type type, double amount) {
            this.type = type;
            this.amount = amount;
        }

        public boolean transactionSuccess() { return type == Type.SUCCESS; }
    }

    public static class Provider {
        boolean enabled = true;
        int calls;
        boolean deposit;
        UUID id;
        final CompletableFuture<Object> receipt = new CompletableFuture<>();

        public boolean supportsConfirmedTransfers() { return enabled; }

        public double normalizeTransferAmount(double amount) { return Math.rint(amount); }

        public CompletionStage<?> transferConfirmedAsync(UUID player, double amount, boolean deposit) {
            calls++;
            id = player;
            this.deposit = deposit;
            return receipt;
        }
    }

    final UUID id = UUID.randomUUID();
    final Provider provider = new Provider();

    @Test
    void awaitsExactSuccessAndPreservesDirection() {
        var payment = EconomyService.transferConfirmedAsync(provider, id, 10, false).toCompletableFuture();
        assertFalse(payment.isDone());
        assertFalse(provider.deposit);
        assertEquals(id, provider.id);
        provider.receipt.complete(new Response(Type.SUCCESS, 10));
        assertEquals(CONFIRMED, payment.join());
        assertEquals(1, provider.calls);
        assertEquals(CONFIRMED, EconomyService.transferConfirmedAsync(provider, id, 10, true).toCompletableFuture().join());
        assertTrue(provider.deposit);
    }

    @Test
    void unsupportedAndInvalidNeverInvoke() {
        for (double amount : new double[]{0, -1, 1.25, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(REJECTED, EconomyService.transferConfirmedAsync(provider, id, amount, false).toCompletableFuture().join());
        }
        provider.enabled = false;
        for (Object p : new Object[]{provider, new Object(), null}) {
            assertEquals(UNSUPPORTED, EconomyService.transferConfirmedAsync(p, id, 10, false).toCompletableFuture().join());
        }
        assertEquals(0, provider.calls);
    }

    @Test
    void distinguishesKnownFailureFromUncertainReceipt() {
        provider.receipt.complete(new Response(Type.FAILURE, 0));
        assertEquals(REJECTED, EconomyService.transferConfirmedAsync(provider, id, 10, false).toCompletableFuture().join());
        for (Object response : new Object[]{null, new Object(), new Response(Type.SUCCESS, 9),
                new Response(Type.NOT_IMPLEMENTED, 10), new Response(Type.SUCCESS, Double.NaN)}) {
            Provider other = new Provider();
            other.receipt.complete(response);
            assertEquals(UNKNOWN, EconomyService.transferConfirmedAsync(other, id, 10, false).toCompletableFuture().join());
            assertEquals(1, other.calls);
        }
    }

    @Test
    void exceptionAndCancellationNeverRetry() {
        provider.receipt.completeExceptionally(new IllegalStateException("after commit"));
        assertEquals(UNKNOWN, EconomyService.transferConfirmedAsync(provider, id, 10, false).toCompletableFuture().join());
        assertEquals(1, provider.calls);
        Provider cancelled = new Provider();
        cancelled.receipt.cancel(false);
        assertEquals(UNKNOWN, EconomyService.transferConfirmedAsync(cancelled, id, 10, false).toCompletableFuture().join());
        assertEquals(1, cancelled.calls);
    }
}
