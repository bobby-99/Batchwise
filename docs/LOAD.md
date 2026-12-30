# Local k6 measurement

On 30 December 2026, the local Docker Desktop stack at b32580b ran with PostgreSQL 18 Alpine, RabbitMQ 4 Alpine, Java 21 and a 512 MiB API limit. The Windows host had an Intel Core i5-1135G7 (4 cores, 8 threads) and 8,269,651,968 bytes of visible RAM. Docker reported 8 logical CPUs and 3,947,073,536 bytes of memory.

The script uses loopback inside the API network namespace. Setup gets CSRF, starts a demo buyer session and resolves the demo supplier. Five virtual users shared 50 one-unit orders, each immediately cancelled with a separate idempotency key. The sample includes the three setup requests. The brief run measures this local workload only.

| Measure | Observed |
| --- | ---: |
| HTTP requests | 103 |
| Failed HTTP requests | 0 |
| Successful business checks | 100 / 100 |
| HTTP requests per second | 58.38 |
| Completed cycles per second | 28.34 |
| Mean HTTP duration | 57.64 ms |
| Median HTTP duration | 35.73 ms |
| p90 / p95 HTTP duration | 58.61 / 230.72 ms |
| Maximum HTTP duration | 386.09 ms |
| p95 cycle duration | 416.26 ms |

To reproduce in PowerShell, generate local secrets per DEPLOY.md, then run the following from the root. Wait for health to report UP before k6.

    $env:DEMO_ENABLED='true'
    $env:LOCAL_PORT='18083'
    docker compose -p bwload up -d --build
    curl.exe -fsS http://127.0.0.1:18083/actuator/health
    docker run --rm --network container:bwload-api-1 -v "${PWD}/infra:/scripts:ro" grafana/k6:latest run --quiet /scripts/orders.k6.js
    docker compose -p bwload down
