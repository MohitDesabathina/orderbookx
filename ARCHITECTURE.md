# Order lifecycle
The synchronized journal serializes clients. Exclusive OS lock, sequence and forced writes precede application. An ambiguous write failure stops further submissions until reopen. Once a new non-cancel command reaches the book, its ID stays used even if the order cannot fill. A stale revision rejected before append consumes no ID. TreeMap levels maintain sorted prices. LinkedHashSet preserves arrival order at each level. Triggered stops wait for the current order to finish matching. Used IDs accumulate for the life of the journal. No compaction or bounded memory guarantee.

The binary journal protocol is big-endian. Each 44-byte frame holds magic 0x4f425801 (4), sequence starting at one (8), order ID (8), owner (4), type ordinal (1, LIMIT MARKET IOC FOK ICEBERG STOP CANCEL), side (1, buy 1), reserved zero (2), price (4), quantity (4), peak (4) and CRC32C (4) of the previous 40 bytes. Sequence and checksum detect missing middle frames and byte damage. Removal of entire trailing records is not detectable. Binary interchange is file based. The [browser client](src/main/resources/index.html) schedules its next poll one second after the previous cycle finishes. It skips the refresh while a request is busy.

## Retry boundary

The journal checks the book’s used IDs under the writer lock. For a repeated non-cancel ID it searches the bounded audit window for the original command, skipping legacy duplicate frames and cancellations. It compares every field and returns only complete results. Conflicts and retries append no frames. Startup rebuilds the same window from disk. The raw matching engine still rejects duplicate IDs.

## Priority and cost

[Book](src/main/java/book/Book.java) takes the best crossing price and fills against the oldest visible maker at that price. The maker sets the execution price. An incoming order stops at its own maker to prevent a self-trade. Fill-or-kill checks available liquidity before changing the book. This check may walk many resting orders even when the order ultimately fails.

An open-ID hash map points to the exact order. Cancellation looks up the relevant price in a tree and removes the order from its set. With P price levels this costs O(log P) for the tree and expected O(1) for the hash operations. Stop orders use separate threshold trees. A trade collects the crossed thresholds and sorts the triggered batch by arrival before adding it to the pending queue. Sorting k triggers costs O(k log k).

[Journal](src/main/java/book/Journal.java) forces a complete frame before matching. Startup replays every validated frame in sequence. The recent audit window bounds what the interface retains for display, while recovery time still grows with the full file.

[Latency](src/main/java/book/Latency.java) compares two clocks. The scheduled loop measures from a planned arrival every 10 microseconds to completion, so a pause affects later arrivals. JMH samples the work of the method itself. Both call the in-memory book and exclude journal durability.
