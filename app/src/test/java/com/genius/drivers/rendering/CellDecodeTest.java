package com.genius.drivers.rendering;

import org.junit.Test;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public final class CellDecodeTest {
    @Test public void obsoleteDecodesLeaveTheQueueAndReleaseOnlyStartedResults() throws Exception {
        ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
        CountDownLatch started=new CountDownLatch(1), finish=new CountDownLatch(1);
        AtomicInteger releases=new AtomicInteger(), decodes=new AtomicInteger();
        try {
            CellDecode<Integer> running=new CellDecode<>(worker,()->{
                started.countDown();
                try {finish.await();}
                catch (InterruptedException e) {throw new AssertionError(e);}
                return 1;
            });
            assertTrue(started.await(5,TimeUnit.SECONDS));
            running.discard(worker,releases::addAndGet);
            for (int i=0;i<100;i++)
                new CellDecode<>(worker,decodes::incrementAndGet).discard(worker,releases::addAndGet);
            assertTrue(worker.getQueue().isEmpty());
            CellDecode<Integer> wanted=new CellDecode<>(worker,()->2);
            finish.countDown();
            assertEquals(2,(int)wanted.get(5,TimeUnit.SECONDS));
            assertEquals(0,decodes.get());
            assertEquals(1,releases.get());
            wanted.discard(worker,releases::addAndGet);
            assertEquals(3,releases.get());
        } finally {
            finish.countDown();
            worker.shutdown();
        }
    }
}
