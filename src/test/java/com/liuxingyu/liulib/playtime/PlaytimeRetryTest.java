package com.liuxingyu.liulib.playtime;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class PlaytimeRetryTest {
    @Test
    void failureInMiddleKeepsUnprocessedPlayersAndNewArrivals() {
        var queue = new ConcurrentLinkedQueue<PlaytimeService.PendingWrite>();
        var committed = new ArrayList<Long>();
        AtomicBoolean fail = new AtomicBoolean(true);
        for (long n = 1; n <= 3; n++) queue.add(write(n));
        PlaytimeStore store = (PlaytimeStore) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{PlaytimeStore.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("add")) throw new AssertionError(method);
                    long delta = (Long) args[3];
                    if (delta == 2 && fail.getAndSet(false)) {
                        queue.add(write(4));
                        throw new SQLException("connection lost");
                    }
                    committed.add(delta);
                    return null;
                });
        PlaytimeService.retryBatch(queue, store, false, Logger.getAnonymousLogger());
        assertEquals(3, queue.size());
        PlaytimeService.retryBatch(queue, store, true, Logger.getAnonymousLogger());
        assertEquals(List.of(1L, 2L, 3L, 4L), committed.stream().sorted().toList());
        assertTrue(queue.isEmpty());
    }

    private PlaytimeService.PendingWrite write(long seconds) {
        return new PlaytimeService.PendingWrite(UUID.randomUUID(), "player", "2026-12-28", seconds);
    }
}
