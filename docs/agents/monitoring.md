# Monitoring

How metrics are scraped and shown locally, and what each metric counts. Open it to add, rename or read a metric.

## Prometheus + Grafana
- **Prometheus**: Scrapes metrics from backend (`:9081/actuator/prometheus`) and worker (`:8081/actuator/prometheus`) every 15s, without a token
- **Backend management port**: the backend serves actuator (`health`, `prometheus`) only on `management.server.port`, 9081 by default (`MANAGEMENT_SERVER_PORT` overrides it; a branch backend from `scripts/dev-branch-servers.sh` gets a free one from 18280). On the API port 8080, `/actuator/**` answers 401 like any other protected path. The port is the guard: in production only containers on the compose network reach it
- **Prometheus config in production**: the container mounts `infra/prometheus/` (the directory, so a `git pull` reaches it), and `scripts/deploy-prod.sh` sends it a SIGHUP when a deploy changes that directory. After such a deploy, the targets page should show every backend replica `up`
- **Grafana**: `http://localhost:3001` (admin/admin) — auto-provisioned with Prometheus datasource and CodeBite Overview dashboard
- **Config**: `infra/prometheus/` (scrape configs), `infra/grafana/provisioning/` (datasource + dashboards)

## Custom Metrics
| Metric | Type | Source | Description |
|--------|------|--------|-------------|
| `codebite.submissions.created` | Counter | Backend | Total submissions created |
| `codebite.submissions.completed` | Counter | Worker | Submissions completed (tags: `status`, `language`) |
| `codebite.submissions.processing.duration` | Timer | Worker | Time to process a submission through Judge0 |
| `codebite.submissions.publish.failures` | Counter | Backend | Submission events the Kafka send failed for; the row stays PENDING for the re-drive sweep (`SubmissionEventProducer`) |
| `codebite.submissions.redriven` | Counter | Backend | Submissions still PENDING past `app.submission.redrive.min-age-seconds` that the re-drive sweep re-published to Kafka (`StuckSubmissionRedriver`) |
| `codebite.submissions.abandoned` | Counter | Backend | Submissions still PENDING past `app.submission.redrive.max-age-seconds` that the sweep closed as Abandoned (INTERNAL_ERROR, never judged) |
| `codebite.sse.connections.open` | Gauge | Backend | Result streams (SSE connections) this instance holds open (`SubmissionEmitterRegistry`); per replica, so sum across instances |
| `codebite.solution.commits` | Counter | Backend | Solution Commits by final outcome after retries (tag: `outcome` = `committed`, `failed`, or `broken` when the installation or repository is gone, which is never retried). An Import counts each commit in its batch |
| `codebite.tutorial.milestones` | Counter | Backend | Tutorial milestones reached, each reported once per run of the Tutorial by the browser (tag: `milestone` = `started`, `ran`, `submitted`, `accepted`, `skipped`); anonymous |
| `codebite.recall.answers` | Counter | Backend | Recall answers as each is stored (`RecallService`), to find Recall Questions almost everyone gets right or wrong (tags: `problem` = Slug, `question` = Recall Question id, `outcome` = `right` or `wrong`); never by user, and an admin preview counts nothing |

## Built-in Metrics (via Actuator)
- `http_server_requests_seconds` — HTTP request rate, latency, status codes per endpoint
- `jvm_memory_used_bytes` — JVM heap/non-heap memory
- `hikaricp_connections_*` — Database connection pool (active, idle, pending)
- `kafka_consumer_fetch_manager_records_lag` — Kafka consumer lag per partition
