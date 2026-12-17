# Microbenchmarks

The opt-in Maven profile builds JMH outside the normal production reactor.
Run on Java 21:

```sh
mvn -B -Pbenchmarks -pl riddler-benchmarks -am clean verify
java -jar riddler-benchmarks/target/riddler-benchmarks-3.0.0-SNAPSHOT-benchmarks.jar -prof gc -rf json -rff jmh-baseline.json
```

Record host CPU, memory, OS, JVM and commit with results. Defaults use two
forks, three warmup iterations and five measurement iterations; payloads are
deterministic and allocated outside timed operations. Each request encoding
or decoding allocates its normal production frame; SHA-256 measures digest
reuse, not provider lookup. Response benchmarks cover two bounded text sizes.
Results are microseconds per operation and GC profiler allocation metrics.
They do not measure disk, database, network, container or end-to-end latency.
CI uses shortened smoke parameters only; do not treat smoke scores as a baseline.
No optimization or performance claims until repeatable measurements exist.
