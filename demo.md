# Demo runbook

Use GraalVM 25 and set `OPENAI_API_KEY` before starting. Build the executable
once, or run the application on the JVM with `./mvnw mn:run` after configuring
the database.

```bash
./mvnw clean package -Dpackaging=native-image -DskipTests
```

## Linux with ADB and Phoenix

Set `ORACLE_JDBC_URL`, `DB_PASSWORD`, and `DB_USERNAME` if it differs from
`ADMIN`. Podman runs directly on Linux.

```bash
podman-compose up -d phoenix
./target/swiss-travel-advisor
```

If Linux is remote, forward ports `8080` and `6006` over SSH or VS Code.

To inspect ADB rows from the terminal, use the bundled scripts.

```bash
./scripts/explore-db-list-tables.sh
./scripts/explore-db-hotels.sh
./scripts/explore-db-wishlist.sh
```

## macOS with local Oracle and Phoenix

```bash
podman machine start
podman-compose up -d phoenix
./scripts/run-with-local-oracle.sh
```

The script waits for Oracle and runs the app with the local `TRAVEL` database
user. On a fresh database, wait for the startup log to confirm that embeddings
were generated before trying a recommendation.

## Showcase

In the [chat UI](http://localhost:8080), try the following in one conversation.

1. Ask `Recommend two peaceful mountain destinations in Switzerland.` Check the destination names and regions on the cards.
2. Ask `Find a quiet lakeside hotel near Lucerne under CHF 250.` Check the nightly prices in CHF. Click **Save to wishlist** on one hotel and check the sidebar.
3. Ask `Show scenic activities within 40 km of Interlaken.` Check the season on the activity cards. To demonstrate a text save, ask `Save [activity name] to my wishlist.` Replace the bracketed text with a returned name.
4. Ask `What is currently on my wishlist?` Check that the card action and text save land in the same list. Start a new chat to show conversation scoping.
5. Ask `Find the next train connections from Zürich HB to Luzern.` Check the returned stations and departure and arrival times in Swiss local time.

In [Phoenix](http://localhost:6006), select `swiss-travel-advisor`. Open a
recommendation `AGENT` trace and expand its `LLM`, `TOOL`, `EMBEDDING`, and
`RETRIEVER` spans. Compare the Oracle results with the displayed shortlist.
Open the timetable trace and expand `findTransportConnections`. Rate an
answer in the chat to add a human annotation to its agent span.

Scrape the model request counts, latency totals, outcomes, and token usage
from [the Prometheus endpoint](http://localhost:8080/prometheus).

```bash
curl -fsS http://localhost:8080/prometheus |
  grep -E '^gen_ai_client_(operation_duration_seconds|token_usage)'
```

Model calls appear when they finish. The `outcome` label identifies failures,
and token series appear when the provider reports counts. A timetable lookup
depends on the public transport service and produces a text reply.
