# Swiss Travel Advisor

An AI-powered travel assistant for discovering Swiss destinations, hotels, and
activities. Ask questions in plain language—"recommend a cozy ski town" or
"add Zermatt to my wishlist"—and the assistant understands your intent, not
just your keywords.

Built with Micronaut 5, Micronaut LangChain4j 2.4.0, Oracle AI Database, and
GraalVM Native Image.

![Micronaut Langchain4j Architecture](assets/micronaut-langchain4j-architecture.png)

## How It Works

When a user asks a question, the app embeds the query using OpenAI's
`text-embedding-3-small` model, then uses Micronaut Data repositories to run
Oracle AI Database vector similarity search. For location-aware requests, it
combines that with Oracle Spatial radius filters over seeded Swiss destination
coordinates. The LLM decides which tools to call (search, nearby search,
wishlist, etc.), and LangChain4j handles execution and message routing. A
bounded chat history is stored in Oracle by conversation ID so follow-up
requests retain their context across application restarts.

After a search, a separate AI service uses a generated JSON schema to select
and order up to five recommendations. The server matches every type and ID
against the Oracle rows returned in that turn and renders those rows as cards.
Card actions save directly to the conversation's Oracle wishlist. Timetable
questions use the [Swiss public transport API](https://transport.opendata.ch/docs.html).

Nearby search resolves location names from the seeded destination catalog, not
an external geocoder. The current anchors are Zermatt, Interlaken, Lucerne,
Lausanne, St. Moritz, Lugano, and Zurich.

On startup, Flyway runs database migrations and loads destinations, hotels, and
activities. The `DataInitializer` then generates and persists vector embeddings
for all entries, enabling semantic search from the first request.

### Exact vector search and scaling

The current application uses **exact vector search**. Oracle calculates cosine
distance for every row that satisfies the SQL filters, orders those rows by
distance, and returns the closest five. This is appropriate for the small demo
catalog: it is simple, deterministic, and returns the exact nearest results.

Flyway owns the schema and intentionally does not create a vector index, so the
demo does not use IVF or HNSW indexing.

For a large catalog, add an Oracle IVF or HNSW vector index and use an
approximate top-K query when exact scans no longer meet the required latency or
throughput. Approximate search examines a smaller candidate space and can be
substantially faster, at the cost of possibly not returning every true nearest
neighbor. The decision should be based on measurements of latency, throughput,
recall, index memory, and update cost rather than on a fixed row-count rule.

See Oracle's [vector-index guidelines](https://docs.oracle.com/en/database/oracle/oracle-database/26/vecse/guidelines-using-vector-indexes.html)
and [`VECTOR_DISTANCE` documentation](https://docs.oracle.com/en/database/oracle/oracle-database/26/vecse/vector_distance.html).

## Demo Flow

### 1. Configure the services

The default setup uses
[Oracle Autonomous Database](https://www.oracle.com/autonomous-database/) via a
TLS connection:

```bash
export OPENAI_API_KEY='<openai-api-key>'
export ORACLE_JDBC_URL='<oracle-jdbc-url>'
export DB_PASSWORD='<database-password>'
```

`DB_USERNAME` defaults to `ADMIN`. Micronaut's
`DATASOURCES_DEFAULT_URL`, `DATASOURCES_DEFAULT_USERNAME`, and
`DATASOURCES_DEFAULT_PASSWORD` variables can be used instead and take
precedence.

Start Phoenix separately so it remains available if the database is switched:

```bash
podman machine start
podman-compose up -d phoenix
```

### 2. Build and run

Build the Native Image executable once:

```bash
./mvnw clean package -Dpackaging=native-image -DskipTests
```

Run it against ADB:

```bash
./target/swiss-travel-advisor
```

Open [http://localhost:8080](http://localhost:8080) for the chat interface. The
JSON API is available under `/api`.

The same executable works with both ADB and local Oracle. The database URL,
credentials, OpenAI key, and model are runtime configuration; a separate local
build is not required.

### Terminal database explorer

If the VS Code database viewer is unavailable, use the bundled SQLcl command
through the project's small read-only explorer. It uses the saved
`MT ADB Alina Production` connection without putting its password in shell
history:

```bash
# List tables in MICRONAUTADMIN.
./scripts/explore-db-list-tables.sh

# Show up to 20 rows from HOTELS in a terminal table.
./scripts/explore-db-hotels.sh

# Show up to 10 wishlist rows.
./scripts/explore-db-wishlist.sh 10
```

The preview automatically hides vector embeddings, binary values, and Oracle
object columns so wide AI and spatial fields do not overwhelm the terminal.
The wishlist preview resolves each internal `item_id` to its destination,
hotel, or activity name and displays useful catalog details.
For another travel table, use `./scripts/explore-db.sh TABLE [ROW_COUNT]`.
Set `DBTOOLS_CONNECTION` to use a differently named saved SQL Developer
connection, or `DB_SCHEMA` to browse another schema.

### 3. Try the demo

Open the chat UI and run the [showcase](demo.md#showcase) to try cards,
wishlist saves, Swiss public transport, Phoenix traces, and model metrics.
The [2.4.0 follow-up post](BLOG-MICRONAUT-LANGCHAIN4J-2.4.md) walks through the implementation.

With HTTPie:

```bash
http POST http://localhost:8080/api/chat message="recommend best ski resorts"
http POST http://localhost:8080/api/chat message="find quiet lakeside hotels near Lucerne under 250 CHF"
http POST http://localhost:8080/api/chat message="show scenic activities within 40 km of Interlaken"
http POST http://localhost:8080/api/chat message="show best activities in Zurich"
```

Or with curl:

```bash
curl -X POST http://localhost:8080/api/chat \
  -H "Content-Type: application/json" \
  -d '{"message": "I want to visit a peaceful mountain resort"}'
```

GET and POST `/api/chat` still return `conversationId`, `message`, and the trace
`spanId` when available. The optional `recommendations` array contains verified
cards. Pass the same ID on a follow-up request.

```bash
curl -X POST http://localhost:8080/api/chat \
  -H "Content-Type: application/json" \
  -d '{
    "conversationId": "<conversation-id-from-the-first-response>",
    "message": "Which of those is the most affordable?"
  }'
```

Omit `conversationId` to start a new conversation. Conversation IDs are UUIDs,
and the most recent 20 messages in each conversation are retained. Use the same
conversation ID when adding or retrieving items from that conversation's
wishlist.

The UI saves a card with `POST /api/wishlist`, passing `conversationId`,
`itemType`, and `itemId` as JSON. Repeat saves of the same item are idempotent.
`GET /api/wishlist?conversationId=<id>` reads the saved items. Reopened
conversations show the stored prose, and saved items remain in the wishlist.

### 4. Showcase hybrid ranking and its score

Use a request that combines meaning with a hard location constraint:

```text
Find a quiet lakeside destination within 50 km of Lucerne.
```

For nearby destination searches, `DestinationRepository` runs one explicit
Micronaut Data `@Query` that applies Oracle Spatial's radius predicate and then
orders the remaining rows with Oracle vector cosine distance. It returns a
`DestinationSearchResult` projection rather than the complete database entity.
The projection includes the raw cosine distance, and the tool output labels it
clearly: **lower is closer**. It is a ranking signal, not a confidence percentage
or a guarantee that the recommendation is correct.

For a reliable on-stage view, open the corresponding `TOOL` span in Phoenix.
Its output shows each destination and cosine distance even if the assistant
chooses not to repeat the numeric value in its prose.

### 5. Verify the build and real Oracle query

The scripted tests exercise the AI services, tool calls, shortlist validation,
and wishlist intent without Oracle or an OpenAI key.

```bash
./mvnw -Dtest=ScriptedTravelChatTest test
./mvnw test
```

Verify Oracle's vector and spatial path on a running instance after embedding
backfill completes. The request below returns a shortlist from a price-bounded
nearby hotel search. The corresponding Phoenix retriever span shows the
Oracle results used to validate the cards.

```bash
curl -fsS http://localhost:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"Find quiet lakeside hotels within 15 km of Lucerne under CHF 250."}' |
  jq '{message, recommendations, spanId}'
```

For a native smoke test, build and launch the executable as shown above, then
run the same flow against that process. The 2.4.0 processor emits metadata under
`target/classes/META-INF/native-image/io.micronaut.langchain4j/` for the AI
service proxies and structured output records. The remaining application
metadata covers runtime dependencies, including the Oracle conversation
message codec and Flyway.

### 6. Use local Oracle if ADB is unavailable

Stop the application with `Ctrl-C`, then run:

```bash
./scripts/run-with-local-oracle.sh
```

The script starts only Oracle Database Free using
`gvenzl/oracle-free:23-faststart`, waits until it is healthy, configures the
local `TRAVEL` user, and launches the same Native Image executable. Phoenix is
left running. The local connection does not require a wallet.

Flyway creates and seeds the same schema used with ADB. The `oracle-data` volume
retains the database and generated embeddings between runs. The local-only demo
password can be overridden with `LOCAL_ORACLE_PASSWORD`.

### 7. Shut down after the demo

Stop the application with `Ctrl-C`, then stop the remaining demo containers:

```bash
./scripts/stop-demo-containers.sh
```

The script preserves the containers, downloaded images, Phoenix traces, and
local database data for the next run.

## Phoenix traces and Micrometer metrics

Tracing is enabled by default for the demo. Open
[http://localhost:6006](http://localhost:6006) and select the
`swiss-travel-advisor` project after sending a chat request.

A chat turn appears as an `AGENT` span with nested `LLM`, `TOOL`, `EMBEDDING`,
and `RETRIEVER` spans. This makes it possible to inspect model latency, tool
selection, vector and spatial retrieval, prompts, responses, token usage, and
errors in one trace. Conversation IDs are propagated as `session.id`, so
multi-turn conversations also appear in the Sessions tab.
Recommendation turns include a second `LLM` span for the shortlist selection.
Timetable turns include a `findTransportConnections` tool span.

Retriever spans include the ranked Oracle results using OpenInference
`retrieval.documents` attributes. Each document carries its catalog ID,
display content, cosine-similarity score, rank, and raw cosine distance.
New assistant responses also show thumbs-up/down controls; feedback is
published to the corresponding `AGENT` span as a Phoenix `HUMAN` annotation.

Generate a curated set of traces with:

```bash
./scripts/generate-demo-traces.sh
```

Use `DEMO_ROUNDS=3` to generate more samples. The script requires `curl` and
`jq`.

Scrape the application's Micrometer metrics after a chat request.

```bash
curl -fsS http://localhost:8080/prometheus |
  grep -E '^gen_ai_client_(operation_duration_seconds|token_usage)'
```

`gen_ai_client_operation_duration_seconds_count` counts completed model
requests. The matching `_sum` series reports total duration in seconds.
Filter by `outcome="ERROR"` for failures. Token usage reports input and output
separately when the chat provider supplies counts. Tool round trips and the
shortlist step each make model requests, so one chat turn can add several
samples. Keep the demo metrics endpoint on a local or protected network.

Prompt and response content is captured by default to make the demo useful for
debugging. Disable content capture while retaining operational telemetry with:

```bash
AI_TRACING_INCLUDE_CONTENT=false ./target/swiss-travel-advisor
```

## Main Components

- `SwissTravelAssistant` — LangChain4j `@AiService` for conversation and tool
  orchestration
- `RecommendationSelector` and `ChatTurnContext` — structured shortlist and
  verification against search rows
- `TravelTools` — semantic search, nearby search, and wishlist `@Tool` methods
- `TransportTools` — Swiss timetable lookup
- Micronaut Data repositories — Oracle vector `Near` queries and Oracle Spatial
  radius queries
- `EmbeddingService` and `DataInitializer` — embedding generation and backfill
- `OracleChatMemoryStore` — bounded conversation history stored as JSON in
  Oracle

For development, the application can also be run on the JVM with:

```bash
./mvnw mn:run
```

## Running with Mistral

The default environment still uses OpenAI for chat and embeddings. Both Mistral
chat environments keep OpenAI's `text-embedding-3-small` embeddings, so set
`OPENAI_API_KEY` and use the existing Oracle schema and vectors.

For Mistral's hosted API, set the key in your shell and start the `mistral`
environment:

```bash
export MISTRAL_API_KEY=...
MICRONAUT_ENVIRONMENTS=mistral ./mvnw mn:run
```

The default hosted model is `mistral-small-2603`. Override it with
`MISTRAL_CHAT_MODEL` if needed.

For local open weights, install and start Ollama, then run:

```bash
ollama pull ministral-3:8b
MICRONAUT_ENVIRONMENTS=mistral-local ./mvnw mn:run
```

The local model and endpoint can be changed with `OLLAMA_CHAT_MODEL` and
`OLLAMA_BASE_URL`. The same app can use Mistral's hosted API or an open-weight
Ministral model on your own hardware through configuration. Ministral 3 is
Apache 2.0 licensed. See [Mistral's pricing page](https://docs.mistral.ai/inference/pricing)
for current hosted API prices. Small local models may choose tools less reliably
than the hosted model.

Mistral embeddings would require a separate Oracle schema with 1024-dimensional
vector columns and a full embedding backfill. The environments above keep the
existing 1536-dimensional schema.
