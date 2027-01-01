# OrderBookX

A Java matching engine processes orders in price-time order and rebuilds the book from a binary journal. The CLI example below shows how an iceberg order loses priority when its visible slice replenishes.

[Implementation](src/main/java/book/Book.java) · [Tests](src/test/java/book/PriorityIndexTest.java) · [Architecture](ARCHITECTURE.md) · [Benchmark](BENCHMARK.md) · [CI runs](https://github.com/MohitDesabathina/orderbookx/actions/workflows/ci.yml)

[Regression test](https://github.com/MohitDesabathina/orderbookx/blob/955ab8aef8adb3a43917dc5945457675d12c2add/src/test/java/book/PriorityIndexTest.java#L57) · Compare iceberg fills and cancellations against a reference queue across 80 seeded trials.

> **Project history.** Published on GitHub in December 2026. The commit history includes reconstructed milestones. [Development notes](STATUS.md) explain the dates and the scope of the tests.

## Local setup

Local simulator for a single fictional instrument. No live feeds, accounts, money or external orders. Requires Temurin 21.0.13.1+2. Set JAVA_HOME or place the JDK at .runtime/jdk. Use setup.bat, then run.bat. Open the loopback URL printed by the server. Stop with Ctrl+C. Use verify.bat fast or verify.bat full. The full mode adds scheduled latency measurements. For offline setup copy .runtime/m.zip and the locked files of .runtime/repo into the same relative locations and use setup.bat offline. Run pwsh -File release.ps1 for Windows clean packaging, with Edge installed. Mac commands are sh setup.sh, sh run.sh, sh verify.sh fast or full. Mac not runtime-verified.

Run run.bat cli (or sh run.sh cli) with one line per action, ending with EOF. Fields are ID, owner, type, side, price, lots and iceberg peak. IDs are positive unique integers through 2^53−1. Maximum price 10^9 ticks and size 10^6. For cancellation reuse the original ID and owner. Use zero for unused fields.

    1 12 ICEBERG SELL 101 12 3
    2 24 LIMIT SELL 101 4 0
    3 16 MARKET BUY 0 6 0
    depth
    1 12 CANCEL SELL 0 0 0
    depth

On an empty book, the six-lot buy takes three lots from order 1, then three from order 2. The refreshed iceberg moves behind order 2. The first depth check should show four visible lots at 101, and the second should show one.

CLI and browser modes are exclusive. GET /depth returns the best 20 levels per side, last price, stop count and ID suggestion. POST /order accepts the same seven fields, text/plain with X-Book set to local. Local trust only. Owner numbers are not authentication.

If startup rejects a partial tail, keep the original .runtime/orders.bin. Run run.bat recover to copy complete validated frames into a new file. Only use output after successful completion. Inspect it as .runtime/orders.bin in a fresh setup. For a failed checksum restore a verified backup instead. Acknowledgement may be lost after append. After reopening, retry a non-cancel command with all seven fields unchanged. The journal returns the original result without another append if the command is among the last 100 frames and has at most 20 fills. A failed fill-or-kill order still returns `unfilled` even if new liquidity has arrived. To try trading again, use a fresh ID.

A changed command under the same ID or an unavailable full result returns HTTP 409. Check the journal before issuing a new order. An exact retry is checked before the revision guard. Cancellation targets an existing ID and is evaluated against current state each time.

## Order book depth and revision checks
GET /depth includes revision, spread and imbalance on at most 20 visible levels per side. POST /order can supply X-Revision to reject stale tickets before append. Review the latest 100 commands and up to 20 fill details each. VWAP uses all fills with direct and triggered orders counted separately.
