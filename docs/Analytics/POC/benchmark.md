# Commander simulation throughput benchmark

**Two workers had the highest completed-game throughput in this pilot.** They completed 2.86 games per minute, about 27% more than one worker. One worker finished all 12 seeds. Two workers timed out on one seed, and four workers timed out on three.

The [workflow profile](workflow-profile.md) traces the cost of individual AI decisions, engine work, and waits.

## Setup

The benchmark runs the default POC lineup with the heuristic AI and the `Default` profile at every seat. Every configuration runs the same 12 seeds, 123 through 134, with the same seat order. The runs use the checkout’s compiled Forge classes and card data at revision `1e5864529ef` on an ARM64 workstation reporting 10 logical CPUs, with Java `27.0.1.1`.

Each worker is its own JVM with an isolated Forge profile. It loads Forge once, then creates a fresh `Match` and reseeds Forge for each attempt. Seeds are assigned round-robin across workers. Each attempt has a 120-second limit. The worker process is replaced after a timeout so any unfinished game cannot carry over to the next attempt.

The configurations run sequentially to avoid CPU contention between configurations. Batch wall time includes worker startup and shutdown. Per-game time includes deck loading, match setup, and the engine run. The analytics subscriber and Markdown game export are disabled. Forge’s internal game log still runs.

## Throughput

| Workers | Batch wall time | Completed | Timeouts | Completions/min | Median completed game | Slowest completed game | Estimated time for 100 completions |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 319.9 s | 12/12 | 0 | 2.25 | 11.9 s | 109.3 s | 44.4 min |
| 2 | 230.5 s | 11/12 | 1 | 2.86 | 17.6 s | 71.7 s | 34.9 min |
| 4 | 219.7 s | 9/12 | 3 | 2.46 | 38.8 s | 106.3 s | 40.7 min |

The last column scales the observed completion rate and applies only to a workload with similar game lengths and timeout behavior. A timeout uses wall time but contributes no completed game. The median and slowest times are for completed attempts only. This is one batch per configuration, with work assigned in advance. A shared queue and other deck lineups could produce different results.

## Per-seed results

The winner and turn columns show the one-worker baseline. All attempts that completed with two or four workers had the same winner as the baseline. One completed game had a different turn count, as marked below. Turn counts refer to all turns across the table.

| Seed | Winner | Baseline turns | 1 worker | 2 workers | 4 workers |
| ---: | --- | ---: | ---: | ---: | ---: |
| 123 | Seat 2 | 65 | 38.3 s | 49.1 s | Timeout |
| 124 | Seat 2 | 65 | 7.1 s | 17.6 s | 49.5 s |
| 125 | Seat 4 | 160 | 109.3 s | Timeout | Timeout |
| 126 | Seat 3 | 85 | 13.2 s | 19.3 s | 69.2 s |
| 127 | Seat 4 | 73 | 14.1 s | 24.9 s | 57.4 s |
| 128 | Seat 1 | 73 | 51.9 s | 71.7 s | Timeout |
| 129 | Seat 3 | 64 | 10.5 s | 9.7 s | 38.8 s |
| 130 | Seat 1 | 136 | 43.7 s | 61.0 s | 106.3 s (107 turns) |
| 131 | Seat 1 | 75 | 7.1 s | 7.2 s | 16.1 s |
| 132 | Seat 4 | 52 | 6.3 s | 10.2 s | 24.1 s |
| 133 | Seat 1 | 66 | 5.5 s | 5.5 s | 22.0 s |
| 134 | Seat 2 | 66 | 9.0 s | 15.0 s | 30.2 s |

Seed 125 was the longest game in the baseline and timed out with both parallel configurations. If slow games systematically time out under load, comparisons based only on completed games can overrepresent shorter games. Seed 130 also shows that a fixed seed did not guarantee the same turn count across worker layouts. This benchmark does not isolate the cause of that divergence.

## Same-seed warmup check

After the throughput runs, one fresh worker played seed 123 three times with a fresh match each time. The games took **37.5 s**, **33.0 s**, and **31.5 s**. All three ended with seat 2 winning on game turn 65. The last run was about 16% faster than the first. The much larger differences between seeds in the throughput test should therefore not be attributed to warmup alone.
