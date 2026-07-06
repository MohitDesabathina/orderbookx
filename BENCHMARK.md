# Matching measurements
Windows 11 Intel Core i5-12500T, Temurin 21.0.13.1+2. 10,000 resting orders with 1,000 lots each. In-memory one-lot buys plus periodic liquidity replenishment. No journal, HTTP or UI. Measurements predate the ID suggestion refinement. Desktop scheduling is noisy.

verify.bat full invokes book.Latency. HdrHistogram records completion relative to each scheduled arrival at 10 microsecond intervals, including backlog. After 20,000 warmups, 100,000 samples, p50 700 ns, p95 11,935,743 ns and p99 41,648,127 ns. Raw evidence/latency.csv. This workload has long stalls and does not establish sustained capacity.

java -cp "target/classes;.runtime/bench/*" org.openjdk.jmh.Main book.Latency -f 1 -wi 2 -i 3 -w 250ms -r 250ms -jvmArgs "-Xmx512m" gave 26,032 sampled operations, p50 100 ns, p95 500 ns, p99 4096 ns. See evidence/jmh-summary.txt. Sampled service time omits backlog. A short single fork cannot justify changing languages.
