package com.liuxingyu.liulib.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class QueueShutdownTest {
    private final CountDownLatch started = new CountDownLatch(1);

    private void block() {
        started.countDown();
        try {
            new CountDownLatch(1).await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void interruptClose(Runnable close) {
        Thread.currentThread().interrupt();
        try {
            close.run();
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void sqliteRejectsOnlyUnstartedWork(@TempDir Path temp) throws Exception {
        Path db = temp.resolve("db");
        try (Sqlite sqlite = new Sqlite(new SqliteConfig(true, db.toString(), ""), db, Logger.getAnonymousLogger())) {
            assertTrue(sqlite.init());
            var running = sqlite.executeAsync(this::block);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            var queued = sqlite.executeAsync(() -> fail("queued task ran"));
            interruptClose(sqlite::close);
            assertTrue(queued.isCompletedExceptionally());
            running.get(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void mysqlResolvesQueuedReadsAndWrites() throws Exception {
        try (var executor = Executors.newFixedThreadPool(1);
             var mysql = new MySql(SqlConfig.disabled(), Logger.getAnonymousLogger())) {
            var field = MySql.class.getDeclaredField("executor");
            field.setAccessible(true);
            field.set(mysql, executor);
            var running = mysql.executeAsync(this::block);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            var write = mysql.executeAsync(() -> fail("queued task ran"));
            var read = mysql.supplyAsync(() -> fail("queued task ran"));
            interruptClose(mysql::close);
            assertTrue(write.isCompletedExceptionally());
            assertTrue(read.isCompletedExceptionally());
            running.get(2, TimeUnit.SECONDS);
        }
    }
}
