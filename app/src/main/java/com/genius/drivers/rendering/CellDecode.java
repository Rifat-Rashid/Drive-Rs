package com.genius.drivers.rendering;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Remove obsolete queued work without interrupting a running native mesh cook. */
final class CellDecode<T> extends CompletableFuture<T> implements Runnable {
    private final Supplier<T> decode;

    CellDecode(ThreadPoolExecutor executor,Supplier<T> decode) {
        this.decode=decode;
        executor.execute(this);
    }

    @Override public void run() {
        try { complete(decode.get()); }
        catch (Throwable error) { completeExceptionally(error); }
    }

    void discard(ThreadPoolExecutor executor,Consumer<T> release) {
        if (executor.remove(this)) cancel(false);
        else thenAccept(release);
    }
}
