package dk.dc.riddler.integration;

import dk.dc.riddler.core.FileStorage;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Closed-loop upload workload. Timing includes save, not payload generation. */
final class UploadBenchmark {
    record Settings(int bytes,int workers,int operations,int duplicatePercent,long seed) {
        Settings {
            if(bytes<16 || bytes>25*1024*1024 || workers<1 || workers>64
                    || operations<1 || operations>100000 || duplicatePercent<0 || duplicatePercent>100)
                throw new IllegalArgumentException("Invalid benchmark settings");
        }
    }
    record Sample(int index,long nanos,boolean duplicate,boolean success) {}
    record Result(List<Sample> samples,long elapsedNanos,int bytes) {
        long successes() { return samples.stream().filter(Sample::success).count(); }
        double requestsPerSecond() { return successes()*1e9/elapsedNanos; }
        double mibPerSecond() { return requestsPerSecond()*bytes/(1024.0*1024); }
        double percentile(double p) {
            var values=samples.stream().filter(Sample::success).mapToLong(Sample::nanos).sorted().toArray();
            if(values.length==0) return Double.NaN;
            return values[Math.max(0,(int)Math.ceil(p*values.length)-1)]/1e6;
        }
    }
    static Result run(FileStorage storage,Settings s) throws Exception {
        var next=new AtomicInteger();
        var samples=new Sample[s.operations()];
        var ready=new CountDownLatch(s.workers());
        var start=new CountDownLatch(1);
        byte[] common=new byte[s.bytes()];
        new Random(s.seed()).nextBytes(common);
        try(var executor=Executors.newFixedThreadPool(s.workers())) {
            var futures=new ArrayList<Future<?>>();
            for(int w=0;w<s.workers();w++) futures.add(executor.submit(()-> {
                ready.countDown();
                start.await();
                for(int i;(i=next.getAndIncrement())<s.operations();) {
                    boolean duplicate=(i%100)<s.duplicatePercent();
                    byte[] data=common;
                    if(!duplicate) {
                        data=common.clone();
                        java.nio.ByteBuffer.wrap(data).putLong(s.seed()).putLong(i);
                    }
                    long begin=System.nanoTime();
                    boolean success=false;
                    try(var input=new ByteArrayInputStream(data)) {
                        var record=storage.save("benchmark-"+i,"application/octet-stream",input);
                        success=record.size()==data.length;
                    } catch(Exception failure) {
                        System.getLogger(UploadBenchmark.class.getName()).log(System.Logger.Level.WARNING,
                                "Benchmark operation failed",failure);
                    } finally {
                        samples[i]=new Sample(i,System.nanoTime()-begin,duplicate,success);
                    }
                }
                return null;
            }));
            if(!ready.await(30,TimeUnit.SECONDS)) {
                start.countDown();
                throw new IllegalStateException("Workers failed to start");
            }
            long begin=System.nanoTime();
            start.countDown();
            for(var future:futures) future.get();
            return new Result(List.of(samples),Math.max(1,System.nanoTime()-begin),s.bytes());
        }
    }
}
