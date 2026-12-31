> **Historical development log.** Checkpoints, pending tasks and artifact paths refer to the local builds described below. Files mentioned here may be absent from this checkout. See the [README](README.md) for usage instructions and notes on reconstructed dates.

# IMPLEMENTING | Approved row and definition read. New app. Next build matching engine and acceptance tests.
Maven verify exit 0 9/9 in 10.543s. evidence/matching.log. Added local web, CLI, recovery and JMH paths. Next benchmark.
Resolved JMH Level import and missing benchmark classpath. verify.bat full and JMH exit 0. Initial probe hit log creation race. Fixed polling and probe exit 0 two restarts and CLI. Both images inspected. Next test recovery and ID selection.
Maven -o verify exit 0 11 tests 9.663s evidence/recovery.log. Added process halt and torn tail recovery tests. OSV 61 coordinates, 1 unresolved build finding. Next clean release.

## VERIFYING | independent audit pending
pwsh -File release.ps1 exit 0. .release/2a266cf/steps.txt offline setup 16.889s, fast 8.694s 11 tests, full 10.295s 11 tests plus histogram, launcher 4.907s HTTP twice plus CLI. All exit 0. Clean histogram p50 200 ns p95 10807 ns p99 2551807 ns, raw in Test é/target/latency.csv. Unlike earlier stressed run. node ../../.tools-reverse/keyboard37.cjs exit 0 theme, eight focus checks and 25-lot bid. Evidence .release/keyboard.log.
Audit .release/2a266cf/source-1.zip SHA256 F9EDF038F10E872A24EA8EF0CEB5BE289EDC1BA79CE089ED28E5EAFCD50DDCFD same as second build. Before/after manifest SHA256 647E51A35F3D7A261233D7B043106B5E01059AA72562B5DDADA54D6ECF7EE67C. Only this status changed afterwards. Check exact archive, restore source to a fresh path and repeat tests. Mac, fresh online script and app-specific cache corruption tests remain unverified. No independent score.
The original ZIPs and TRANSFER.sha256 predate these changes.
