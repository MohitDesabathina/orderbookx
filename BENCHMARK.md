# Matching measurements

The [CI workflow](.github/workflows/ci.yml) measures the following operation on a shared GitHub runner.

**Match an order from scheduled arrival to completion** · 100,000 samples from `target/latency.csv`.

Open a successful [workflow run](https://github.com/MohitDesabathina/orderbookx/actions/workflows/ci.yml) to see p50, p95 and p99 in milliseconds. The summary sorts nanoseconds and takes one-based rank `ceil(n × p / 100)`. The summary uses exact ranks, so it can differ from the histogram below. The full CSV is generated during the run and is not retained. Timing varies with runner load. The check validates the sample count and format, without a latency threshold.

## Historical workstation results

The original raw files are unavailable in this checkout. The figures below describe a separate run and cannot be verified from the new CI timings.

Windows 11 Intel Core i5-12500T, Temurin 21.0.13.1+2. 10,000 resting orders with 1,000 lots each. In-memory one-lot buys plus periodic liquidity replenishment. No journal, HTTP or UI. Measurements predate the ID suggestion refinement. Desktop scheduling is noisy.

## Scheduled arrivals

After setup on Windows, `verify.bat full` invokes `book.Latency`. HdrHistogram records completion relative to each scheduled arrival at 10 microsecond intervals, including backlog. After 20,000 warmups, 100,000 samples, p50 700 ns, p95 11,935,743 ns and p99 41,648,127 ns. The harness writes `target/latency.csv` in nanoseconds. It reports percentiles from a three-significant-digit histogram, so exact sorted CSV values can differ slightly. This workload has long stalls and does not establish sustained capacity.

## Service time

With the project JDK on PATH, run the following command from the project root in Command Prompt.

```bat
java -cp "target/classes;.runtime/bench/*" org.openjdk.jmh.Main book.Latency -f 1 -wi 2 -i 3 -w 250ms -r 250ms -jvmArgs "-Xmx512m"
```

The historical run gave 26,032 sampled operations, p50 100 ns, p95 500 ns, p99 4096 ns. Sampled service time omits backlog. A short single fork cannot justify changing languages.

JMH prints its summary to the console. The historical `evidence/latency.csv` and `evidence/jmh-summary.txt` are absent from the checkout. Treat both sets of numbers as reported observations from separate experiments.
