# FlightScope India

How long did Bengaluru → Mumbai flights spend in the air around 8am? Select an airport pair, airline and date range. The chart shows median minutes by local takeoff hour, with a count under each bar. Hover for the 90th percentile.

**These are historical observations, not forecasts or scheduled delays.** The route sample spans 1 October–13 December 2026. Inferred endpoints are optional. The other two reports cover airline punctuality and cancellations, not specific routes. [Source links, definitions, missing data and licensing](data/SOURCES.md).

## Run

Use a JDK 17 or newer, with both `java` and `javac`. No build tool, API credentials or network download is needed. On macOS, open `FlightScope.command` or use the terminal command below. Scripts assume macOS or Linux.

```sh
sh run.sh
```

Try **BLR → BOM**. With inferred endpoints off, the sample contains 1,810 legs across 68 dates. Median airborne time is 84.9 minutes; the 90th percentile is 110.5 minutes. Enable inferred endpoints to include another 51 legs. Change dates or carriers to inspect smaller samples.

## Failure demo

1. In **Sources & nodes**, stop A. Return to **Route times**. The same query now reads two October/December blocks from B's replica, alongside B's November block.
2. Stop B as well and repeat. The UI flags the missing blocks and withholds the entire result, rather than showing a smaller sample as complete.
3. Restart the nodes and reopen the route tab. Verified blocks are read from their owners again.

A complete read means all matching **snapshot blocks** were verified, not that tracking covered all flights. An empty filter or a key outside the catalogue is distinct from an unavailable partition.

## How it works

- `Snapshot` validates the pinned gzip and builds an ordered catalogue and byte-offset indexes for the immutable data. Even months are assigned to A, odd months to B. Each JVM has its own data directory and an identical copy of the other partition. Each start checks and repairs derived files from the bundled snapshot.
- `Node` listens only on an ephemeral loopback TCP port. It receives a block key, seeks into a file using the on-disk index, and returns length-prefixed UTF-8 TSV. It exits when the parent closes its input pipe.
- `Cluster` dispatches independent month requests concurrently. It checks lengths and SHA-256 against the local catalogue and retries a failed or corrupt block on the other process. Results are merged in chronological block order. The desktop filters matching records and computes the chart away from the storage services.
- Two replicas cover a process outage, not loss of this computer. Replication does not add storage capacity. This read-only design has no write consensus or automatic rebalancing. Initial ingestion groups the snapshot in memory and is linear in the data volume apart from ordering the index.

## Verify

```sh
sh test.sh
java -cp build/classes flight.FlightScope --smoke build/window.png
```

The checks compare indexed reads with a full scan, verify date and airline filters, and check the official cancellation subtotals. They corrupt an isolated block, terminate one real child process, take both nodes offline and restart them. The smoke command uses a short-lived Swing window on a desktop or a Swing offscreen render in headless mode. It checks the default query, writes a PNG if requested and closes the services.

The data credits include adsb.lol contributors via RouteGap, OurAirports, DGCA and the Ministry of Civil Aviation via Vonter, and the Ministry's replies to Parliament. Derived route and punctuality data are under [ODbL 1.0](data/ODbL-1.0.txt).
