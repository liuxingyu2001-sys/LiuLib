package com.liuxingyu.liulib.storage;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;

/** 只有 shutdownNow 退回的任务确定尚未开始，运行中的任务仍自行报告结果。 */
record QueuedSqlTask(CompletableFuture<?> result, Runnable work) implements Runnable {
    @Override
    public void run() {
        work.run();
    }

    static void stopNow(ThreadPoolExecutor executor) {
        for (Runnable pending : executor.shutdownNow()) {
            if (pending instanceof QueuedSqlTask task) {
                task.result.completeExceptionally(new LiuSqlException("数据库已关闭，排队任务未执行"));
            }
        }
    }
}
