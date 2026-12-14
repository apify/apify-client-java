# Apify Java client documentation

This directory documents the public API of the Apify Java client, organized by resource. Each page
lists the available methods with their parameters and short snippets. The snippets are code
fragments that assume a configured `client` and the imports listed below, not standalone `main`
programs; [examples.md](examples.md) has more fragments in the same style, and the complete,
runnable programs live under
[`src/test/java/com/apify/client/examples/`](https://github.com/apify/apify-client-java/tree/master/src/test/java/com/apify/client/examples). For an
overview, configuration, error handling and the full resource table, see the
[top-level README](../README.md).

All snippets assume a configured client:

```java
ApifyClient client = ApifyClient.create("my-api-token");
```

`ApifyClient.create` takes the token as an explicit argument; it does not read `APIFY_TOKEN`
automatically. Use `ApifyClient.builder()` for non-default settings (base URL, retries, timeout tiers,
compression, default headers, user-agent suffix, custom HTTP transport). `client.withTimeout(...)`
returns a client that sends every request with a different timeout (see
[Timeouts](../README.md#timeouts)).

Create an API token on the
[Apify Console → Settings → API & Integrations](https://console.apify.com/settings/integrations)
page. The Console shows the token only once, right after you create or rotate it, so copy it and
store it somewhere safe.

Every network-calling method returns a `CompletableFuture` (`java.util.concurrent.CompletableFuture`)
rather than blocking the calling thread; see [Asynchronous API](../README.md#asynchronous-api) in
the top-level README. Methods that fetch a single resource complete with an `Optional<T>`: a missing
resource is reported by an empty `Optional` rather than an exception. API failures surface as the
future's exceptional completion, wrapping an `ApifyApiException` (see
[error handling](../README.md#error-handling)).

## Imports and dependencies

Client types are **not** all in one package: `import com.apify.client.*;` only resolves
`ApifyClient`, its builder, and the shared kernel types below; a wildcard import does not reach
into sub-packages in Java. Every resource has its own sub-package for its client(s), model(s) and
option types, so import each resource you use from its own package:

| Package | Contains |
|---|---|
| `com.apify.client` (root) | `ApifyClient`, `ApifyClientBuilder`, `Version`, `PaginationList<T>`, `ListOptions`, `StorageListOptions`, `ApifyResource` |
| `com.apify.client.http` | `ApifyClientException`, `ApifyApiException`, `ApifyTransportException`, `HttpTransport`, `DefaultHttpTransport`, `HttpTimeoutException`, `Timeout`, `HttpCompressor`, `BrotliHttpCompressor`, `GzipHttpCompressor`, `ZstdHttpCompressor` |
| `com.apify.client.actor` | `Actor`, `ActorClient`, `ActorCollectionClient`, `ActorListOptions`, `ActorStartOptions`, `ActorCallOptions`, `ActorBuildOptions`, `ActorStandby`, `ActorVersion`, `SourceCodeFile`, `ActorVersionClient`, `ActorVersionCollectionClient`, `ActorEnvVar`, `ActorEnvVarClient`, `ActorEnvVarCollectionClient`, `ValidateInputOptions`, `ActorStats`, `ActorDefaultRunOptions` |
| `com.apify.client.build` | `Build`, `BuildClient`, `BuildCollectionClient`, `BuildActVersion`, `ActorDefinition`, `ActorDefinitionMeta`, `ActorDefinitionStorages`, `BuildMeta`, `BuildStats`, `BuildOptions`, `BuildUsage` |
| `com.apify.client.run` | `ActorRun`, `ActorRunStats`, `ActorRunOptions`, `ActorRunMeta`, `ActorRunStandby`, `ActorRunUsage`, `RunClient`, `RunCollectionClient`, `RunListOptions`, `LastRunOptions`, `MetamorphOptions`, `RunChargeOptions`, `RunResurrectOptions`, `SetStatusMessageOptions` |
| `com.apify.client.dataset` | `Dataset`, `DatasetClient`, `DatasetCollectionClient`, `DatasetListItemsOptions`, `DatasetDownloadOptions`, `DownloadItemsFormat` |
| `com.apify.client.keyvalue` | `KeyValueStore`, `KeyValueStoreClient`, `KeyValueStoreCollectionClient`, `KeyValueStoreRecord`, `KeyValueStoreRecordStream`, `KeyValueStoreKeysPage`, `KeyValueStoreKey`, `GetRecordOptions`, `SetRecordOptions`, `ListKeysOptions` |
| `com.apify.client.requestqueue` | `RequestQueue`, `RequestQueueClient`, `RequestQueueCollectionClient`, `RequestQueueRequest`, `RequestQueueHead`, `LockedRequestQueueHead`, `RequestQueueOperationInfo`, `RequestLockInfo`, `UnlockRequestsResult`, `RequestsList`, `BatchAddResult`, `BatchDeleteResult`, `DeletedRequestInfo`, `ListRequestsOptions`, `BatchAddRequestsOptions` |
| `com.apify.client.task` | `Task`, `TaskStats`, `TaskOptions`, `TaskClient`, `TaskCollectionClient`, `TaskStartOptions`, `TaskCallOptions` |
| `com.apify.client.schedule` | `Schedule`, `ScheduleNotifications`, `ScheduleClient`, `ScheduleCollectionClient` |
| `com.apify.client.webhook` | `Webhook`, `WebhookStats`, `WebhookLastDispatch`, `WebhookClient`, `WebhookCollectionClient`, `WebhookDispatchCollectionClient`, `NestedWebhookCollectionClient`, `WebhookDispatch`, `WebhookDispatchClient`, `WebhookDispatchCall`, `WebhookDispatchWebhookInfo`, `WebhookDispatchEventData` |
| `com.apify.client.user` | `User`, `UserClient`, `UserProfile`, `UserProxy`, `UserPlan`, `ProxyGroup` |
| `com.apify.client.store` | `ActorStoreListItem`, `StoreActorStats`, `StoreCollectionClient`, `StoreFilterOptions`, `StoreListOptions`, `StoreSearchOptions`, `StoreSearchResult`, `PricingInfo` |
| `com.apify.client.log` | `LogClient`, `LogOptions`, `StreamedLog`, `StreamedLogOptions` |

For example, the [top-level README's dataset snippet](../README.md#quick-start) needs
`com.apify.client.ApifyClient`, `com.apify.client.PaginationList`,
`com.apify.client.dataset.DatasetListItemsOptions`, `com.apify.client.run.ActorRun`,
`com.apify.client.actor.ActorStartOptions` and `tools.jackson.databind.JsonNode`; five
different packages for one short snippet.

Snippets in these docs also assume the standard-library types they use are imported
(`java.util.List`, `java.util.ArrayList`, `java.util.Map`, `java.util.Optional`,
`java.util.UUID`, `java.util.function.Consumer`, `java.util.concurrent.CompletableFuture`,
`java.util.concurrent.Flow`, `java.util.concurrent.CountDownLatch`, `java.time.Duration`,
`java.time.Instant`, `java.io.InputStream`).
`java.time.Instant` is returned by many model getters (e.g. `createdAt`, `modifiedAt`, `nextRunAt`,
`lockExpiresAt`).

Raw-JSON return values use Jackson's `tools.jackson.databind.JsonNode`. Jackson (3.x; note the
`tools.jackson.*` package, not the older `com.fasterxml.jackson.databind.*` from Jackson 2) is a
transitive dependency of this client, so it is already on your classpath.

## Cancellation

Cancelling a future a client method returned (`future.cancel(true)`), or the `Flow.Subscription` of
an iteration, aborts the request in flight and stops the retries, the `waitForFinish`/`call` polling
and the pages that would follow; see [Cancellation](../README.md#cancellation) for the details and
the caveat about derived stages. A cancelled `call(...)` also stops redirecting the run's log, but
the run itself keeps running.

## Raw JSON values

A few methods return data whose shape is not modelled by this client and is instead exposed as a
Jackson `JsonNode` (or accept an arbitrary `Object` serialized to JSON):

- Read, returning a required `JsonNode` (never absent; a 404 throws rather than returning empty;
  see [error handling](../README.md#error-handling)): `me().monthlyUsage(...)`, `me().limits()` (and the same on `user(id)`),
  `dataset(id).getStatistics()`, `task(id).getInput()`.
- Read, returning `Optional<JsonNode>` (empty when the underlying resource has none):
  `build(id).getOpenApiDefinition()`.
- Write: `task(id).updateInput(...)` (itself returning a required `JsonNode`, the updated input)
  and `me().updateLimits(...)` accept an arbitrary JSON-serializable value, as do
  definition/`update`/`create` arguments generally; a `Map`, a `JsonNode`, or your own POJO.
- A few typed models still carry one or more raw-JSON fields where the shape is a discriminated
  union (or otherwise not worth fully modelling): `RequestQueueRequest.getUserData()`,
  `Webhook.getCondition()`, `Schedule.getActions()` (a `List<JsonNode>`), `Task.getInput()` (the
  task's stored input, on the `Task` model itself; distinct from the live-fetching
  `task(id).getInput()` client call listed above), and `ActorRun`, which carries two:
  `getPricingInfo()` and `getStorageIds()`.

Navigate a `JsonNode` with `node.get("field")`, `node.path("a").asString()`, etc.

The request-queue lock/list operations (`listRequests`, `listAndLockHead`, `prolongRequestLock`,
`unlockRequests`, `batchDeleteRequests`) return typed models (`RequestsList`,
`LockedRequestQueueHead`, `RequestLockInfo`, `UnlockRequestsResult`, `BatchDeleteResult`) rather
than raw `JsonNode`; see [Storages](storages.md#request-queues).

## What `ApifyResource` is

`ApifyResource` (root package) is the base class every response model extends; both the top-level
resources (`Actor`, `Dataset`, `Schedule`, `ActorRun`, and so on) and the nested value DTOs embedded
in them (`ActorRunStats`, `ActorRunMeta`, `BuildStats`, `WebhookStats`, `UserProfile`, `PricingInfo`,
and every other nested model in this client). It has no fields of its own beyond the `extra` map
described below; it exists purely so every model shares one place to capture unmodelled API fields,
and so code that only needs the common capability (rare; most call sites use a concrete model type
directly) can accept `ApifyResource` rather than a specific model.

## Model fields and unmodeled data (`getExtra`)

Response models expose the commonly-used fields as typed getters. The API returns more fields than
are modelled; every model, including nested value DTOs, not only the top-level resources, also
carries a `getExtra()` map (`Map<String, Object>`, inherited from `ApifyResource` above) holding any
field not mapped to a typed getter, so nothing the API returns is lost, now or as the API grows new
fields later. For example a `me()` `User`'s private account details (email, plan, proxy settings,
…) are available via `getExtra()`, since `User` models only its most commonly used fields.

```java
User me = client.me().get().join().orElseThrow();
Object plan = me.getExtra().get("plan");
```

## Setting the current run's status message

`client.setStatusMessage(String message, SetStatusMessageOptions)` (import from
`com.apify.client.run`) sets the status message of the current Actor run (identified by the
`ACTOR_RUN_ID` environment variable); it only works from inside a run and throws
`IllegalStateException` otherwise. `SetStatusMessageOptions.isStatusMessageTerminal(boolean)` marks
the message as final.

```java
client.setStatusMessage("half way there", new SetStatusMessageOptions().isStatusMessageTerminal(false)).join();
```

## Optional option fields

Option objects use fluent setters and nullable (boxed) fields; an unset field means "use the API
default". Leave a setter uncalled to omit that parameter.

```java
ActorListOptions options = new ActorListOptions().my(true).limit(10L);
PaginationList<Actor> page = client.actors().list(options).join();
```

## Common list options: `ListOptions`

Most `list` methods (builds, tasks, schedules, webhooks, Actor versions) take the shared
`ListOptions`, which carries the standard pagination/ordering controls. Runs additionally take a
`RunListOptions` status filter; `runs().list(ListOptions, RunListOptions)`; see [Runs](runs.md).

| Method | Type | Meaning |
|---|---|---|
| `offset(Long)` | `Long` | Number of items to skip from the start of the list. |
| `limit(Long)` | `Long` | Maximum number of items to return. |
| `desc(Boolean)` | `Boolean` | If `true`, return items newest-first. |

```java
PaginationList<Build> builds = client.builds().list(new ListOptions().limit(50L).desc(true)).join();
```

## Pagination: `PaginationList<T>`

`list` methods return a `PaginationList<T>` page with `getTotal()`, `getOffset()`, `getLimit()`,
`getCount()`, `isDesc()` and `getItems()`. `getCount()` is the number of entries on the page. On a
page of dataset items it is the number of dataset rows the API scanned for it, or the number of items
returned when that is larger, which filters (`clean`, `skipEmpty`) can leave above `getItems().size()`.
The next page starts at `offset + Math.min(count, limit)`; the cap matters only with `unwind`, which
can return more items than the rows scanned. Within-storage listers (`listKeys`, `listHead`) return
their own page/head containers instead.

## Iteration: `iterate` / `iterateItems` / `iterateKeys`

Each paginated collection also offers a lazy `Flow.Publisher` (`java.util.concurrent.Flow.Publisher`,
the JDK's built-in Reactive Streams type) that fetches pages only as the subscriber signals demand:
`iterate(...)` on the collection clients, `DatasetClient.iterateItems(...)`, and
`KeyValueStoreClient.iterateKeys(...)` (request-queue requests use
`RequestQueueClient.paginateRequests(...)`). The options' `limit` caps the **total** number of rows read,
that is the rows each page covers (`PaginationList.getCount()`, capped at the page limit that was
requested). That is the number of items yielded, unless a page's count differs from its items:
filtered or unwound dataset items, or a Store list that drops entries after counting them.
`null`/unset, or a non-positive value such as `0`, means no cap, so every item is yielded. (This
differs from `list(...)`, which sends `limit=0` to the server verbatim rather than treating it as
unbounded.) The per-request
page size is an optional trailing `chunkSize` argument: the per-resource tables below show the
`chunkSize` form, and each publisher also has an overload that omits it (using the server's default
page size). The page size does not change which items a collection publisher yields; note the one
exception in [Storages](storages.md); `iterateItems` combined with server-side item filters, where
the page size can affect the result.

Consume a publisher either by implementing `Flow.Subscriber<T>` yourself (see
[Asynchronous API](../README.md#asynchronous-api) in the top-level README for the shape), or with
the convenience bridge `com.apify.client.Publishers.collect(publisher)`, which subscribes with
unbounded demand and returns a `CompletableFuture<List<T>>`:

```java
List<Actor> actors = Publishers.collect(client.actors().iterate(new ActorListOptions())).join();
```

## Resource pages

- [Actors, versions, environment variables & Server Actors](actors.md)
- [Builds](builds.md)
- [Runs](runs.md)
- [Storages (datasets, key-value stores, request queues)](storages.md)
- [Tasks](tasks.md)
- [Schedules](schedules.md)
- [Webhooks & dispatches](webhooks.md)
- [Store, users & logs](misc.md)
- [Examples](examples.md)
