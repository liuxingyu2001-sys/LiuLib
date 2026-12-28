package com.liuxingyu.liulib.ui;

import com.liuxingyu.liulib.config.LiuLibConfig;
import net.momirealms.sparrow.ui.window.Window;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SparrowUiTest {
    private final SparrowUi ui = new SparrowUi((Plugin) Proxy.newProxyInstance(
            Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
            (proxy, method, args) -> Logger.getAnonymousLogger()), new LiuLibConfig.Ui(true, true));

    private static final class Menu {
        private Consumer<?> close;
        private final CompletableFuture<Window.OpenResult> result = new CompletableFuture<>();
        private final Window window = (Window) Proxy.newProxyInstance(Window.class.getClassLoader(),
                new Class<?>[]{Window.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "addCloseHandler" -> close = (Consumer<?>) args[0];
                    case "open" -> result;
                    case "close" -> CompletableFuture.completedFuture(null);
                    case "equals" -> proxy == args[0];
                    default -> throw new AssertionError(method.getName());
                });
    }

    @Test
    void lateCloseOfOldWindowDoesNotRemoveReplacement() {
        var player = UUID.randomUUID();
        var old = new Menu();
        var current = new Menu();
        ui.openTracked(player, old.window);
        old.result.complete(Window.OpenResult.OPENED);
        ui.openTracked(player, current.window);
        current.result.complete(Window.OpenResult.OPENED);
        old.close.accept(null);
        assertEquals(1, ui.openWindows());
        current.close.accept(null);
        assertEquals(0, ui.openWindows());
    }

    @Test
    void unavailableAndExceptionalOpensReleaseTracking() {
        var player = UUID.randomUUID();
        var unavailable = new Menu();
        ui.openTracked(player, unavailable.window);
        unavailable.result.complete(Window.OpenResult.VIEWER_UNAVAILABLE);
        assertEquals(0, ui.openWindows());
        var failed = new Menu();
        ui.openTracked(player, failed.window);
        failed.result.completeExceptionally(new IllegalStateException());
        assertEquals(0, ui.openWindows());
        assertNull(ui.currentWindowToken(null));
    }
}
