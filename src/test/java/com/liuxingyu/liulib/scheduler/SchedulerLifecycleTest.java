package com.liuxingyu.liulib.scheduler;

import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SchedulerLifecycleTest {
    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> contract, BiFunction<String, Object[], Object> fn) {
        return (T) Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[]{contract},
                (proxy, method, args) -> fn.apply(method.getName(), args));
    }

    private final List<Runnable> scheduled = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private LiuLibScheduler scheduler() {
        AsyncScheduler async = fake(AsyncScheduler.class, (name, args) -> {
            if (!name.equals("runNow")) throw new AssertionError(name);
            scheduled.add(() -> ((Consumer<ScheduledTask>) args[1]).accept(null));
            return fake(ScheduledTask.class, (k, a) -> null);
        });
        Server server = fake(Server.class, (name, args) -> async);
        Plugin plugin = fake(Plugin.class, (name, args) -> switch (name) {
            case "getLogger" -> Logger.getAnonymousLogger();
            case "getServer" -> server;
            case "isEnabled" -> true;
            default -> throw new AssertionError(name);
        });
        return new LiuLibScheduler(plugin);
    }

    @Test
    void supplierRunsExactlyOnceAndReturnsItsResult() {
        var scheduler = scheduler();
        var result = scheduler.async(() -> 788);
        assertFalse(result.isDone());
        assertEquals(1, scheduled.size());
        scheduled.getFirst().run();
        assertEquals(788, result.join());
    }

    @Test
    void shutdownCompletesEvenTasksThatNeverStarted() {
        var scheduler = scheduler();
        var result = scheduler.async(() -> { fail("retired work must not run"); });
        scheduler.shutdown();
        assertTrue(result.isCompletedExceptionally());
        scheduled.getFirst().run();
        assertTrue(scheduler.async(() -> 10).isCompletedExceptionally());
    }

    @Test
    void runningSupplierKeepsItsResultOnShutdown() {
        var scheduler = scheduler();
        var result = scheduler.async(() -> {
            scheduler.shutdown();
            return "committed";
        });
        scheduled.getFirst().run();
        assertEquals("committed", result.join());
    }

    @Test
    void entityRetiredBetweenValidationAndSubmissionIsRejected() {
        var scheduler = scheduler();
        EntityScheduler retired = fake(EntityScheduler.class, (name, args) -> null);
        Entity entity = fake(Entity.class, (name, args) -> name.equals("isValid") ? true : retired);
        assertFalse(scheduler.entity(entity, () -> fail("cannot run")));
    }
}
