# Changelog

All notable changes to the Apify Java client are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and this project
adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.17.0] - 2026-12-18

### Added

- `Actor.getIsListed`, `Actor.getListedAt`, and `Actor.getDelistedAt`, the Apify Store listing state of an Actor.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-12-17T150442Z`.
- Documented that `ActorDefinition.getReadme` and `getChangelog` hold file content, not a path, and that the flat monthly pricing model is no longer supported.
- Documented which discount tiers `Actor.getPricingInfos` and `ActorRun.getPricingInfo` return.

## [0.16.0] - 2026-12-11

### Added

- `runTimeoutSecs` on `ActorStartOptions`, `ActorCallOptions`, `TaskStartOptions`, `TaskCallOptions`, and `RunResurrectOptions`, the run timeout under the name the JS client uses.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-12-11T143942Z`.
- Documented the `updateLimits` fields `maxMonthlyUsageUsd` and `dataRetentionDays`.
- `module-info.java` now declares `requires transitive tools.jackson.databind`, because `JsonNode` is part of the public API. Module-path users no longer need their own `requires` for it.

### Deprecated

- The `timeoutSecs` methods of `ActorStartOptions`, `ActorCallOptions`, `TaskStartOptions`, `TaskCallOptions`, and `RunResurrectOptions`. Use `runTimeoutSecs`.
- `ActorStartOptions.encodeWebhooks` and every public constructor, `nested` factory, `RunClient.lastRun`, and `apply`/`applyFilters` method that takes an internal type (`HttpClientCore`, `QueryParams`). Obtain clients from `ApifyClient`. They will be removed in a future major version.

## [0.15.0] - 2026-12-03

### Added

- `StoreCollectionClient.search`, with `StoreSearchOptions` and `StoreSearchResult`, for a Store search. It sends one request and completes with the Actors and the limit the API applied.
- `StoreFilterOptions`, the filters that `StoreListOptions` and `StoreSearchOptions` share.
- `StreamedLogOptions.since` and `StreamedLog.getLastRedirectedAt`, to redirect only the log lines from a given time and to continue a redirection later.
- `StoreActorStats`, the statistics of a Store Actor: `totalUsers`, `totalRuns`, `totalUsers7Days`, `totalUsers30Days`, `totalUsers90Days`, `actorReviewRating`, and `actorReviewCount`.
- `ActorStoreListItem` getters for `userFullName`, `categories`, `notice`, `isVerified`, and `badge`.
- `KeyValueStoreClient.setRecord` overloads that take an `InputStream`. The stream is sent without being held in memory, and the upload is not retried or compressed. Like a request to an Actor's server, it needs an `HttpTransport` that can disable redirects.
- `KeyValueStoreClient.getRecordStream` and `KeyValueStoreRecordStream`, which read a record as an `InputStream`. The request is retried like any other.
- `InputStream` as the input of `ActorClient.start`, `ActorClient.call`, `TaskClient.start`, and `TaskClient.call`, and as the body of `ActorServerClient.request` and `requestStream`. A stream is sent once, with no retry, and needs an `HttpTransport` that can disable redirects.
- `APIFY_AI` run origin.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-12-02T102104Z`.
- **Breaking:** `ActorStoreListItem.getStats()` returns `StoreActorStats` instead of `ActorStats`. The Store no longer returns `totalBuilds`, `totalMetamorphs`, and `lastRunStartedAt`.
- **Breaking:** the `StoreListOptions` filter setters (`category`, `username`, `pricingModel`, `includeUnrunnableActors`, `responseFormat`, `includeInputSchema`) now come from `StoreFilterOptions`. Code compiled against 0.14.x must be recompiled.
- **Breaking:** `StreamedLog` takes `since` instead of `fromStart`: `new StreamedLog(logClient, destination, since)`.
- A `StreamedLog` reopens a log stream that is cut off while the run is still going and continues after the last redirected message.
- `StoreListOptions.category` takes comma-separated category IDs.
- `LogClient.stream` and `DatasetClient.streamItems` retry the request like any other, until the response headers arrive.
- `ActorVersionCollectionClient.create` and `ActorVersionClient.update` use the long timeout tier, since a version can carry its source files.
- Documented that creating an Actor with a name you already use fails with a `ConflictError` (`actor-name-not-unique`).
- Documented that the build OpenAPI definition needs an API token with access to the build, unless the Actor is public or the build's owner allows anyone with the ID to read.
- Documented that a public storage URL grants read access to the whole storage, and that its options do not limit it.
- `ActorClient.validateInput` and `RunClient.metamorph` throw `IllegalArgumentException` for an `InputStream` input, instead of serializing it to JSON.

### Removed

- **Breaking:** `StoreListOptions.search`. Use `StoreCollectionClient.search`: the Store answers a search with one page of at most 100 Actors and ignores `offset`.
- **Breaking:** `StoreListOptions.sortBy`, which the API ignores.
- **Breaking:** `StreamedLogOptions.fromStart`. Use `StreamedLogOptions.since`: `fromStart(false)` becomes `since(Instant.now())`, and `fromStart(true)` is the default.
- **Breaking:** `StoreListOptions.allowsAgenticUsers` and `ActorStoreListItem.getIsWhiteListedForAgenticPayments`, which the API no longer has.

## [0.14.1] - 2026-11-20

### Changed

- Updated to Apify OpenAPI specification `v2-2026-11-18T151559Z`.
- `User` and `UserClient.get` docs describe which user fields are set, including the reduced data for an Apify Proxy password.
- Javadoc of `RunClient.charge` and `Actor.getActorStandby` uses the Server Actors wording.
- `RunClient.charge` docs say to call it from inside the Actor run, with the run's `APIFY_TOKEN`.
- `ActorRun.getUsageUsd` docs say when the field is present: runs you own that pay for platform usage, not standard pay-per-event Actors.
- `docs/runs.md` states that `abort`, `reboot`, and `metamorph` work on a `lastRun()` client.
- API token docs say that Apify Console shows a token only once.

## [0.14.0] - 2026-11-10

### Added

- `ZstdHttpCompressor` for `Content-Encoding: zstd` request bodies (optional `com.github.luben:zstd-jni` dependency).
- `ActorServerRequestOptions.parentRequestId(String)`, sent as the `X-Actor-Request-ID` header so a called multi-tenant Server Actor charges at the pricing tier of the incoming request.

### Fixed

- `StreamedLog.stop()` and `close()` no longer interrupt the reader thread, so a log consumer that is running or blocked is not interrupted and does not lose its message.
- `StreamedLog.close()` called from the log consumer no longer deadlocks while another thread is stopping the same `StreamedLog`, and `stop()` or `close()` from an interrupted thread still ends the reader.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-11-09T143926Z`: `zstd` is an accepted `Content-Encoding`.
- Documented that `RunChargeOptions.requestId` is ignored by runs of single-tenant Server Actors.

## [0.13.0] - 2026-11-06

### Added

- Server Actor support: `ActorClient.server()` returns an `ActorServerClient` (`request`, `requestStream`, `getUrl`, `getOpenApiSpec`) configured by `ActorServerRequestOptions`; `ActorClient.standby()` is a deprecated alias.
- `ServerActorException` for an Actor that is not a Server Actor or a build that does not exist.
- `HttpTransport.sendAsync(HttpRequest, boolean)` and `sendStreamingAsync(HttpRequest, boolean)` to send a request without following redirects.
- `ApiResponse.bodyAsString()` and `ApiResponse.bodyAs(Class)`.
- `Actor.getStandbyUrl()`, `ActorVersion.getActorPath()` and `BuildActVersion.getActorPath()`.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-11-04T151257Z`.
- `PaginationList.getCount()` of a dataset items page is the number of rows scanned, or the items returned if larger; offset iteration advances by it, and its `limit` counts rows.
- `createItemsPublicUrl` and `createKeysPublicUrl` throw `IllegalArgumentException` before any request when `expiresInSecs` is not positive or exceeds 4611686018427387.
- Documented that `DatasetClient.iterateItems(...)` without `chunkSize` loads the whole dataset in one response.
- Documented the `.actor/`-relative Actor definition paths, the `ActorStandby` fields `tenancy`, `isConsoleAuthEnabled` and `isTokenlessEnabled`, and that a `TARBALL` source is a zip archive.

### Deprecated

- `PaginationList.getScannedCount()` and `setScannedCount(...)`, replaced by `getCount()`.

## [0.12.0] - 2026-10-30

### Added

- Timeout tiers: `Timeout` (`SHORT`, `MEDIUM`, `LONG`, `NO_TIMEOUT`, `of(Duration)`), the builder
  setters `timeoutShort`, `timeoutMedium`, `timeoutLong` (defaults 5s, 30s, 360s) and `timeoutMax`
  (cap of a single attempt, default 360s), and `ApifyClient.withTimeout(Timeout)` to replace the tier
  of every request a client sends. Every method now picks its tier as the reference client does
  (metadata reads and writes `SHORT`; listing, batch and trigger calls `MEDIUM`; downloads, uploads
  and streaming `LONG`), a request with `waitForFinish` adds the hold to its tier, and the polling of
  `waitForFinish`/`call` has no timeout. `SetRecordOptions.timeout(Timeout)`.
- Configurable request compression: `HttpCompressor`, `BrotliHttpCompressor` (quality 0-11) and
  `GzipHttpCompressor` (level 1-9, default 6) with `ApifyClientBuilder.compression(...)`.
- `ApifyClientBuilder.header(name, value)`: default headers sent with every request.
- `RunClient.iterateDatasetItems(...)`: iterate the items of a run's default dataset while the run
  is still producing them.
- `RunListOptions.deployment(...)` and `StoreListOptions.includeInputSchema(...)`.
- `UserClient.limits()`, `updateLimits(...)` and `monthlyUsage(...)` work for any user id.
- Typed fields: `ActorRun.getStandby()` (`ActorRunStandby`), `getConsoleUrl()`, `getOutput()`,
  `getEventUsage()`, `getAccountedChargedEventCounts()`, `getExternalChargedTotalUsd()`,
  `getIntegrationTracking()`, `getCreatedByOrganizationMemberUserId()`; `ActorRunMeta` origin ids;
  `title`, `consoleUrl` and public URLs on `Dataset`, `KeyValueStore`, `KeyValueStoreKey` and
  `RequestQueue`; `Webhook` integration fields; `Schedule.getUiState()`; `Task.getStandbyUrl()`;
  `TaskStats.getLastRunStartedAt()`; `Build` and `BuildOptions` fields; `ActorVersion` webhook ids
  and source URLs; `ActorEnvVar.getValueHash()`; `ActorStandby` tenancy and auth flags; the
  `maxTotalChargeUsd` run options.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-10-29T100357Z`.
- The `format: uri` fields of the models are returned in the normalized WHATWG form (empty path `/`,
  lowercase punycode host, default port dropped, unsafe characters percent-encoded).
- A resource client's id is percent-encoded into a single path segment, and an empty id or a bare
  `.`/`..` is rejected with `IllegalArgumentException` instead of addressing the collection.
- `ApifyClientBuilder.timeout(Duration)` is deprecated: it is an alias of `timeoutMax(Duration)`.
- The silent fallback from a failing brotli encode to gzip is gone: the configured compressor is the
  only one that runs, and its failure fails the request. Brotli stays the default (quality 6) where
  its native library loads, gzip elsewhere.
- `batchAddRequests` serializes each request once instead of twice.
- A `waitForFinish` hold extends the timeout of its request (the tier's plus the hold) instead of
  being clamped below it; a hold is cut down only to what `timeoutMax` (or a `withTimeout` override)
  leaves, so the API still answers before the client gives up. The polls of `waitForFinish`/`call`
  have no timeout and ignore `withTimeout`.
- `Build.getChangelog()` is deprecated, as the specification deprecates `Build.changelog`.
- The integration tests wait up to 90 s for a just-created resource to appear in a listing.

### Fixed

- A `pushItems` request that times out is no longer retried, so the items cannot be stored twice.
- Cancelling a future the client returned (`CompletableFuture.cancel`) now aborts the request in
  flight and stops the retries, `waitForFinish`/`call` polling and iteration pages that would follow;
  cancelling a derived stage (`thenApply`, `thenCompose`, ...) cancels the call it comes from.
  Cancelling `call(...)` also stops its log redirection, and closing a `StreamedLog` while its
  stream is still opening launches no reader thread (the `start()` future is cancelled). See the
  Cancellation section of the README.
- `pushItems` rejects what the API rejects (anything but an object or an array of objects) before a
  request is sent, and sends a pre-serialized `String` as it is.
- An Actor or task input given as `byte[]` or `String` is sent as it is instead of being wrapped in
  a second layer of JSON.

## [0.11.0] - 2026-10-26

### Added

- `Build.getActorDefinition()` and the `ActorDefinition`, `ActorDefinitionMeta` and
  `ActorDefinitionStorages` models for the build's `actorDefinition`, including the new `title`,
  `description`, `output`, `meta`, `storages.datasets`, `storages.keyValueStore`,
  `webServerSchema` and `webServerMcpPath` fields.

### Fixed

- An explicit JSON `null` for a raw-JSON (`JsonNode`) model field, such as `Task.getInput()`, is now
  returned as Java `null` instead of a `NullNode`.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-10-26T112451Z`.
- Documented that only runs with status `SUCCEEDED`, `FAILED`, `ABORTED` or `TIMED-OUT` can be
  resurrected with `RunClient.resurrect`.

## [0.10.0] - 2026-10-21

### Added

- `RunChargeOptions.requestId(String)`, sent as `requestId` in the charge request body: the ID of the
  Server Actor request being charged, required for multi-tenant Server Actor runs.
- `Build.getActVersion()` and the `BuildActVersion` model (with the `SourceCodeFile` model for its
  inline `sourceFiles`); `buildTag` is `null` for a version without a build tag.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-10-20T121847Z`.
- Documented that the `FLAT_PRICE_PER_MONTH` (rental) pricing model is deprecated and no longer
  listed as a Store `pricingModel` filter value.

## [0.9.0] - 2026-10-19

### Added

- `SetRecordOptions.contentEncoding(String)`, matching the reference client's `setRecord`
  `contentEncoding` option: upload a pre-compressed record value (e.g. a gzipped file) without the
  client compressing it again.
- `DatasetClient.streamItems(DownloadItemsFormat, DatasetDownloadOptions)`, resolving to an
  `InputStream` over the dataset export instead of fully buffering it, so a large export can be
  processed in chunks without holding all of it in memory.
- `LogClient.getAsBytes()` / `getAsBytes(LogOptions)`, resolving to the log's raw bytes instead of
  decoding them as text, matching the reference clients' `buffer`/`get_as_bytes` option.

## [0.8.0] - 2026-10-12

### Added

- `UserProfile.getReadme()`, mirroring the OpenAPI spec's new `Profile.readme` field.
- `ActorStartOptions.waitForResources()`/`TaskStartOptions.waitForResources()` (and the matching
  `ActorCallOptions`/`TaskCallOptions` overloads): retry starting a run while the account lacks the
  memory or a concurrent-run slot for it, matching the reference client.

### Fixed

- `RunClient.waitForFinish()`/`BuildClient.waitForFinish()` polled a run/build id that kept
  returning 404 for the entire wait budget (up to ~11.5 days when unbounded) instead of giving up
  promptly; they now throw the `NotFoundError` once the id has been missing for 3 seconds straight,
  matching the reference client.
- `StreamedLog` silently stopped redirecting (without ever reopening) when the live log stream ended
  immediately with no bytes - the case for a run that has not logged anything yet (e.g. still queued
  for resources). It now reopens the stream, with capped exponential backoff, until it delivers
  content; if stopped first, it fetches the log in one plain request instead of redirecting nothing.

### Changed

- Updated to Apify OpenAPI specification `v2-2026-10-08T073338Z`.

## [0.7.0] - 2026-10-02

### Added

- `Build.getImageDigest()`, mirroring the OpenAPI spec's new `Build.imageDigest` field.
- `ApifyApiException` subclasses by HTTP status, matching the reference JS client:
  `InvalidRequestError` (400), `UnauthorizedError` (401), `ForbiddenError` (403), `NotFoundError`
  (404), `ConflictError` (409), `RateLimitError` (429), `ServerError` (5xx).
- `DatasetClient.createItemsPublicUrl(DatasetListItemsOptions, Long, DownloadItemsFormat)` overload
  to set the public URL's serialization format.
- `ScheduleInvoked` model.

### Fixed

- `ScheduleClient.getLog()` was fetching the raw response body as text; the endpoint's response is
  a JSON envelope wrapping an array of log entries. It now returns `List<ScheduleInvoked>`.
- `DatasetClient.iterateItems`/the publisher driving it could repeat or silently skip items when
  combined with server-side item filters (`clean`/`skipEmpty`/`skipHidden`) or `unwind`: it now
  paginates by the `X-Apify-Pagination-Count` scanned-row count the API reports whenever that count
  is nonzero (a reported `0` is trusted only when the page also returned nothing, since scanning zero
  rows can never produce items; any other `0` falls back to the returned count, as before), not just
  by the number of items returned.
- `ApifyClientBuilder`'s `baseUrl`/`publicBaseUrl` doubled the `/v2` suffix when the caller already
  included it (e.g. `"https://api.apify.com/v2"` became `".../v2/v2"`).
- `ResourceContext.toSafeId` replaced only the first `/` in a resource id; it now replaces all of
  them, and `encodePathSegment` rejects an empty or dot-only (`.`/`..`) path segment instead of
  encoding it, matching the reference client's URL path-traversal hardening.
- Request-body compression now skips content types that already carry their own compression
  (images, audio, video, archives, office/zip packages, web fonts), matching the reference client.

### Changed

- A 404 on a resource client reached through a run/task/build without an explicit id of its own
  (`run.dataset()`, `run.keyValueStore()`, `run.requestQueue()`, `run.log()`, `build.log()`) now
  throws `NotFoundError` from `get()`/`delete()`/`log().get()` instead of resolving to an empty
  `Optional`/no-op, since the 404 is ambiguous between the parent and the sub-resource being gone.
  Resources addressed by an explicit id are unaffected.
- `DatasetClient.getStatistics()` and `TaskClient.getInput()` now throw `NotFoundError` on a 404
  (returning `JsonNode` directly) instead of resolving to `Optional.empty()`, for the same reason.
- Bumped `Version.API_SPEC_VERSION` to `v2-2026-10-01T153946Z` and `Version.CLIENT_VERSION` to
  `0.7.0`.

## [0.6.5] - 2026-09-29

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-09-28T115051Z` and `Version.CLIENT_VERSION` to
  `0.6.5`.

## [0.6.4] - 2026-09-11

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-09-10T091137Z` and `Version.CLIENT_VERSION` to
  `0.6.4`. No functional client change required.

## [0.6.3] - 2026-09-04

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-09-02T154542Z` and `Version.CLIENT_VERSION` to
  `0.6.3`. The spec delta over this window loosened several schemas (`generalAccess` on `Run`,
  storage resources, and `ActorDefinition.readme`/`input`/`changelog` are now nullable; some
  `UserPrivateInfo` fields are no longer required; task `input` can now also be an array) and added
  `Task.description`/`CreateTaskRequest.description`/`UpdateTaskRequest.description` plus a
  `format: date-time` annotation on `DailyServiceUsages.date`. None of it changes this client:
  every affected field is already modeled as nullable, passed through as raw JSON, or (for
  `Task.description`) already implemented.

## [0.6.2] - 2026-08-28

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-08-27T071624Z` and `Version.CLIENT_VERSION` to
  `0.6.2`.
- Reworded a stale temporal reference ("(this PR)") in a `spotbugs-exclude.xml` comment.

## [0.6.1] - 2026-08-15

### Fixed

- `TaskClient.unpublish()`'s doc comment incorrectly claimed it needs write permission to the task
  only, not its Actor. The spec states both `publish()` and `unpublish()` require write permission
  to the task's Actor; corrected the comment (and the matching integration-test comment) to say so.

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-08-14T072928Z`. The new spec version documents the
  previously-undocumented `Task.isPublic` / `Task.publicConfig` fields and adds the
  `TaskPublicConfig` schema - already implemented here - so this is a metadata/doc-accuracy sync,
  not a code change. Updated `Task.getIsPublic()` / `TaskPublicConfig`'s doc comments accordingly:
  they no longer describe these as undocumented.

## [0.6.0] - 2026-08-11

### Added

- `TaskClient.publish()` / `TaskClient.unpublish()`, and `Task.getIsPublic()` /
  `Task.getPublicConfig()` (`TaskPublicConfig`), mirroring the reference JS client.

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-08-05T133145Z`.
- Request-body brotli compression now falls back to gzip if the brotli encoding call itself fails,
  not only when the native codec fails to load, matching the reference JS client.

## [0.5.0] - 2026-07-23

### Changed

- **Breaking:** migrated from Jackson 2 to Jackson 3. Dependency `groupId` changes from
  `com.fasterxml.jackson.core` to `tools.jackson.core` for `jackson-databind`;
  `jackson-datatype-jsr310` is no longer a dependency (Java-time (de)serialization is now built into
  `jackson-databind`). Any public type coming from `com.fasterxml.jackson.databind` (e.g. `JsonNode`
  on `DatasetClient`/`TaskClient`/`ActorClient`/...) now comes from `tools.jackson.databind` instead;
  `com.fasterxml.jackson.annotation` (the annotation types) is unchanged.
- **Breaking:** every network-calling method on `ApifyClient` and its resource clients is now
  asynchronous and non-blocking, returning a `java.util.concurrent.CompletableFuture` instead of
  blocking the calling thread and returning its result directly (e.g. `Optional<T> get()` is now
  `CompletableFuture<Optional<T>> get()`; a `void`-returning call is now `CompletableFuture<Void>`).
- **Breaking:** every paginated `iterate(...)`/`paginateRequests(...)` method now returns a
  `java.util.concurrent.Flow.Publisher` instead of a blocking `java.util.Iterator`, fetching pages
  only as the subscriber signals demand (`Flow.Subscription#request(long)`).
- **Breaking:** `HttpTransport.send`/`sendStreamingResponse` replaced with non-blocking
  `sendAsync`/`sendStreamingAsync`, both returning `CompletableFuture<HttpResponse<...>>`;
  `DefaultHttpTransport` is now backed by the JDK `HttpClient`'s own `sendAsync`.
- **Breaking:** `HttpTimeoutException` no longer extends `java.io.IOException`; it is now a plain
  unchecked `RuntimeException`, matching the transport contract no longer declaring any checked
  exception.
- Retry backoff and the `waitForFinish`/`batchAddRequests` polling delays are now scheduled timers
  instead of `Thread.sleep`, so no thread is blocked while a call is being retried or polled.
- Bumped `Version.API_SPEC_VERSION` to `v2-2026-07-22T122437Z`.

### Added

- `com.apify.client.Publishers.collect(Flow.Publisher<T>)`: a convenience that subscribes with
  unbounded demand and collects a publisher's items into a `CompletableFuture<List<T>>`, for callers
  that do not need backpressure.

### Fixed

- `Webhook.getRequestUrl()`/`WebhookDispatchWebhookInfo.getRequestUrl()` javadoc now documents that
  the field is `null` for a hook action other than the conventional HTTP case (e.g. a Slack or email
  notification), matching the OpenAPI specification.
- A JSON `null` for a primitive numeric model field (e.g. `ActorRunStats` fields before a run's
  stats are fully populated) no longer fails deserialization; Jackson 3 defaults this stricter than
  Jackson 2 did, so the mapper now explicitly restores the previous, lenient (`null` -> zero)
  behavior.

## [0.4.0] - 2026-07-20

### Changed

- **Breaking:** split the single `com.apify.client` package into resource-scoped sub-packages
  (`com.apify.client.actor`, `.build`, `.run`, `.dataset`, `.keyvalue`, `.requestqueue`, `.task`,
  `.schedule`, `.webhook`, `.user`, `.store`, `.log`, `.http`); `ApifyClient`, its builder, shared
  value types and the exception hierarchy stay in the root package. Pure implementation plumbing
  (`ResourceContext`, `QueryParams`, `HttpClientCore`, `Json`, `Signatures`, `Statuses`,
  `DataEnvelope`, `ApiPaths`, `PaginatedIterator`, ...) moved to a new, non-exported
  `com.apify.client.internal` package; a `module-info.java` exports only the resource-scoped
  packages above.
- **Breaking:** renamed the replaceable transport: `HttpBackend` -> `HttpTransport`,
  `DefaultHttpBackend` -> `DefaultHttpTransport`, `HttpBackend.sendStreaming` ->
  `HttpTransport.sendStreamingResponse`, `ApifyClientBuilder.httpBackend` ->
  `ApifyClientBuilder.httpTransport`.
- **Breaking:** reworked the exception hierarchy: added a common `ApifyClientException` base that
  `ApifyApiException` and the new public `ApifyTransportException` both extend; timeout detection
  is transport-agnostic via a new `HttpTimeoutException` that any `HttpTransport` implementation
  can throw.
- **Breaking:** `ApifyClient.getUserAgent()`/`getApiBaseUrl()` are no longer public.
- **Breaking:** `RunClient.setLastRunParams` is no longer public; last-run construction is now
  internal to `RunClient.lastRun(...)`, used by `ActorClient.lastRun`/`TaskClient.lastRun`.
- `DatasetClient`/`KeyValueStoreClient` are now fully immutable: the public-base-URL is set at
  construction instead of through a self-mutating `withPublicBase` step. `ResourceContext` no
  longer has any in-place-mutating call site.
- Lowered the default HTTP connection-establishment timeout from 30s to 10s and made it
  configurable (`DefaultHttpTransport(Duration)`).
- Consolidated the internal `call`/`callWithHeaders` overloads under a single `call` name.
- Error-response body parsing now maps to typed Jackson classes instead of navigating a raw
  `JsonNode` tree; error-reporting path extraction now parses the URL instead of using string
  offsets.
- Brotli request-body compression is now opt-in: the client depends only on the brotli4j core API
  (`optional`, no native codec bundled); a consumer that wants brotli over the always-available
  gzip fallback adds brotli4j's native artifact for their platform themselves.
- The default log-redirection destination now logs through SLF4J instead of `java.util.logging`.
- Centralized the API's resource-collection path segments (e.g. `datasets`, `actor-builds`) into a
  single `ApiPaths` constants class, referenced by each dedicated resource client instead of being
  passed in from `ApifyClient`.
- Bumped `Version.API_SPEC_VERSION` to `v2-2026-07-20T094852Z`.
- Extracted a shared `AbstractCollectionClient<T, O>` (internal) for the repetitive
  offset/limit `list`/`iterate` boilerplate on `DatasetCollectionClient`,
  `KeyValueStoreCollectionClient`, `RequestQueueCollectionClient`, `ActorCollectionClient`,
  `ScheduleCollectionClient`, `TaskCollectionClient`, `BuildCollectionClient` and
  `RunCollectionClient`; behavior is unchanged.
- Extracted a shared `RunStartSupport` helper (internal) backing `ActorClient`/`TaskClient`'s
  `start`/`call`, removing the duplicated implementation between the two. `ActorClient`/
  `TaskClient` pass their options' behavior in as plain values and method references (e.g.
  `options::apply`), so `ActorStartOptions`/`TaskStartOptions`/`ActorCallOptions`/`TaskCallOptions`'s
  internal `apply`/`contentTypeOrDefault` accessors stay package-private with no public marker
  interface needed; the options classes themselves remain public. Behavior is unchanged.
- Tightened `spotbugs-exclude.xml` to only the entries that currently reproduce a real finding.
- `java-integration-tests.yml` now declares an explicit, least-privilege `permissions: contents:
  read` block.
- **Breaking:** moved `ValidateInputOptions` from `com.apify.client.task` to
  `com.apify.client.actor` (its only consumer is `ActorClient.validateInput`); its internal
  `apply`/`contentTypeOrDefault` are package-private again now that it's same-package with that
  consumer.
- **Breaking:** `ActorRunOptions.getTimeoutSecs()`/`getMemoryMbytes()`/`getDiskMbytes()` now return
  boxed `Long` instead of primitive `long`, matching the boxed-when-optional convention used by
  every sibling field, so an unset value is distinguishable from a real `0`.
- **Breaking:** `ApiResponse` is now a `record` (`statusCode`, `headers`, `body` are accessor
  methods, e.g. `resp.body()`, not public fields); its shape and no-copy `body` contract are
  unchanged. `HttpClientCore.Compressed` (internal, non-exported) is likewise now a record.
- `StoreCollectionClient` and `WebhookDispatchCollectionClient` now extend
  `AbstractCollectionClient<T, O>` instead of hand-rolling `list`/`iterate` (`StoreListOptions` now
  implements `ListOptionsLike`); behavior is unchanged.
- `RunClient.metamorph` now normalizes `targetActorId` via the same `username~actorName` safe-id
  form as every other Actor-id-accepting call, instead of sending it raw.

### Added

- `ApifyClient.setStatusMessage(String, SetStatusMessageOptions)`, matching the reference client's
  top-level `setStatusMessage`.
- `ActorClient.call(Object, ActorCallOptions, Long)` / `TaskClient.call(Object, TaskCallOptions,
  Long)`: a log-streaming `call` overload that streams the run's log for the duration of the wait
  by default, matching the reference client's `call` defaulting `options.log` to `'default'`.
  `ActorCallOptions`/`TaskCallOptions` mirror `ActorStartOptions`/`TaskStartOptions` (minus
  `waitForFinish`) and add `disableLogStreaming()` / `logOptions(StreamedLogOptions)`.
- Typed return values for `RequestQueueClient.listAndLockHead` (`LockedRequestQueueHead`),
  `prolongRequestLock` (`RequestLockInfo`), `unlockRequests` (`UnlockRequestsResult`),
  `batchDeleteRequests` (`BatchDeleteResult`) and `listRequests` (`RequestsList`), replacing raw
  `JsonNode`. `RequestQueueHead`/`RequestQueueRequest` gained `queueModifiedAt`/`lockExpiresAt`.
- Typed getters replacing several `getExtra()`-only fields: `Schedule` (`title`, `timezone`,
  `isExclusive`, `description`, `createdAt`, `modifiedAt`, `nextRunAt`, `lastRunAt`, `actions`,
  `notifications`), `Webhook` (`condition`, `ignoreSslErrors`, `doNotRetry`, `payloadTemplate`,
  `headersTemplate`, `isAdHoc`, `stats`, `description`, `createdAt`, `modifiedAt`,
  `shouldInterpolateStrings`, `lastDispatch`), `Task` (`description`, `stats`, `options`, `input`,
  `actorStandby`), `ActorRun` (`generalAccess`, `chargedEventCounts`, `pricingInfo`, `usage`,
  `usageUsd`, `stats`, `options`, `meta`, `usageTotalUsd`, `buildNumber`, `exitCode`,
  `isContainerServerReady`, `gitBranchName`, `storageIds`).
- `ActorRunStats.getMigrationCount()`/`getRebootCount()`, `ActorRunMeta.getScheduleId()`/
  `getScheduledAt()`, `BuildStats.getImageSizeBytes()`.
- Further typed getters resolving the remaining thin-DTO gaps against the JS reference client:
  `WebhookDispatch` (`status`, `eventType`, `userId`, `createdAt`, `calls`, `webhook`, `eventData`);
  `Actor` (`actorStandby`, `stats`, `versions`, `pricingInfos`, `defaultRunOptions`, `taggedBuilds`,
  `actorPermissionLevel`, `categories`, `isDeprecated`, `deploymentKey`, `seoTitle`,
  `seoDescription`); `Build` (`userId`, `meta`, `stats`, `options`, `usage`, `usageUsd`,
  `usageTotalUsd`); `User` (`profile`, `email`, `proxy`, `plan`, `effectivePlatformFeatures`,
  `createdAt`, `isPaying`); `ActorStoreListItem` (`description`, `stats`, `currentPricingInfo`,
  `pictureUrl`, `userPictureUrl`, `url`, `readmeSummary`). `getExtra()` remains available on every
  touched model for any field still not individually typed.

### Fixed

- `RequestQueueClient.batchAddRequests` now additionally splits chunks by cumulative JSON-encoded
  byte size (matching the reference client's `MAX_PAYLOAD_SIZE_BYTES`), not just the 25-request
  count limit, so a batch of individually large requests (e.g. sizeable `userData`) can no longer
  413.
- `RequestQueueClient.batchAddRequests` no longer throws on a non-retryable 4xx; the affected
  requests are now reported via `BatchAddResult.getUnprocessedRequests()`, matching the reference
  client's never-throws contract.
- `ApifyApiException` now extends `ApifyClientException` (previously `RuntimeException` directly),
  so `catch (ApifyClientException)` catches API errors as documented.
- `PaginationList.getItems()` no longer throws `NullPointerException` when the API response
  contains an explicit `"items": null`.
- `PaginationList.setItems` now defensively copies its input.
- `ApifyClient`'s class javadoc no longer duplicates the "official, but experimental" disclaimer;
  it appears only once, in the top-level README, as required.
- `ApifyClientBuilder.timeout(Duration)` now rejects `Duration.ZERO`/a negative duration from the
  setter itself, at call time, instead of building a client whose first request fails deep inside
  the transport.
- `RequestQueueRequest.getUserData()`/`setUserData()` now defensively deep-copy the `JsonNode`,
  matching `getHeaders()`/`getErrorMessages()`, so external mutation of the passed-in/returned value
  can no longer corrupt the request's stored state.
- `RequestQueueClient.paginateRequests(...)` no longer yields more than the requested `totalLimit`
  when a single page overshoots it, matching `PaginatedIterator`'s equivalent guard.
- `Webhook.isShouldInterpolateStrings()` renamed to `getShouldInterpolateStrings()`, following the
  JavaBeans convention for a boxed `Boolean` accessor (`is`-prefixed getters are for primitive
  `boolean`). The underlying field name, `shouldInterpolateStrings`, is unchanged, so this has no
  effect on the JSON wire format.
- `AbstractCollectionClient.list(options)` no longer throws `NullPointerException` on a `null`
  `options` argument (now defaults it, matching `iterate(options)`'s existing tolerance).
- `BatchAddResult.getProcessedRequests()`/`getUnprocessedRequests()` no longer throw
  `NullPointerException` on an explicit JSON `null` for either field.
- `RequestQueueClient.batchAddChunkWithRetries` now also catches `ApifyTransportException` (not
  just `ApifyApiException`), so a persistent transport failure (connection error, timeout) is
  reported via `BatchAddResult.getUnprocessedRequests()` instead of escaping as an exception,
  matching `batchAddRequests`' documented never-throws contract.
- `RunClient.metamorph` now rejects a `null`/empty `targetActorId` with
  `IllegalArgumentException`, matching `charge`'s `eventName` validation.
- `RequestsList.getItems()`, `RequestQueueHead.getItems()`, `LockedRequestQueueHead.getItems()`,
  `KeyValueStoreKeysPage.getItems()`, `Schedule.getActions()` and `Webhook.getEventTypes()` no
  longer throw `NullPointerException` when the API response contains an explicit `null` for that
  field.
- `RequestQueueClient`'s chunk-by-byte-size slicing now accounts for the inter-element commas in
  its incremental size estimate, matching the exact full-array measurement.
- `BatchDeleteResult.getProcessedRequests()`/`getUnprocessedRequests()` and
  `RequestQueueRequest.getErrorMessages()` no longer throw `NullPointerException` on an explicit
  JSON `null` for either field, mirroring `BatchAddResult`'s existing guard.
- `RunClient.metamorph`/`resurrect` and `ActorClient.build` now throw a clear
  `IllegalArgumentException` when called with a `null` required options argument, instead of a
  `NullPointerException` deep inside the method.
- `RunClient`'s default log-redirection prefix now uses the run's resolved real id instead of the
  client's own `id` field, which is the literal string `"last"` for a `runs/last`-scoped client.
- Every nested value DTO (`ActorRunStats`, `ActorRunMeta`, `ActorRunUsage`, `ActorRunOptions`,
  `BuildMeta`, `BuildStats`, `BuildOptions`, `BuildUsage`, `ActorStandby`, `ActorStats`,
  `ActorDefaultRunOptions`, `TaskStats`, `TaskOptions`, `ScheduleNotifications`, `WebhookStats`,
  `WebhookLastDispatch`, `WebhookDispatchCall`, `WebhookDispatchWebhookInfo`,
  `WebhookDispatchEventData`, `UserProfile`, `UserProxy`, `UserPlan`, `ProxyGroup`, `PricingInfo`,
  `PaginationList`, `BatchAddResult`, `BatchDeleteResult`, `DeletedRequestInfo`, `RequestLockInfo`,
  `RequestQueueOperationInfo`, `RequestsList`, `UnlockRequestsResult`, `KeyValueStoreKeysPage`) now
  extends `ApifyResource`, so any field the API returns without a matching typed getter is
  reachable via `getExtra()` instead of being silently discarded.

### Documentation

- Documented the newly added `ActorRun`/`Webhook` fields above, `ActorRunOptions`/`ActorRunUsage`'s
  getters, and the per-scope support for `RunListOptions.startedAfter`/`startedBefore`; added a
  request-queue lock/unlock worked example (`withClientKey`/`listAndLockHead`/
  `prolongRequestLock`/`deleteRequestLock`/`unlockRequests`); added the missing
  `DownloadItemsFormat` import to the package table and fixed the Quick Start "fragment"
  contradiction; documented `ApifyApiException`'s accessor return types and the
  `HttpTimeoutException` naming collision with `java.net.http.HttpTimeoutException`; added
  `setStatusMessage` to the README resources table; noted `getExtra()` on every thin response model.
- Fixed a contradiction in `README.md`/`docs/README.md`: both described `docs/examples.md` as
  "complete, runnable programs," but its own snippets are fragments in the same style as the
  resource pages; the complete, runnable programs live under
  `src/test/java/com/apify/client/examples/`. Reworded both to match.
  Added the missing `WebhookLastDispatch` import to the `com.apify.client.webhook` package-table row.
  Corrected the "one raw-JSON field" framing in `docs/README.md`'s "Raw JSON values" section:
  `ActorRun` actually carries two (`getPricingInfo()`, `getStorageIds()`), and `Task.getInput()` (the
  model field) is a third, distinct from the live-fetching `task(id).getInput()` client call.
  Clarified in `docs/storages.md` that request queues, unlike datasets/key-value stores, have no
  `getOrCreate(String, Object schema)` overload. Noted that
  `SetStatusMessageOptions.isStatusMessageTerminal(boolean)` intentionally takes a primitive
  `boolean`, not boxed `Boolean` like this client's other optional option fields. Documented the
  `DefaultHttpTransport(Duration)` constructor in the README's transport section, and disclosed
  `Duration`'s package (`java.time.Duration`) next to the Configuration snippet for consistency with
  how other fragments disclose the types they use. Added a javadoc caveat on
  `RequestQueueClient.batchAddRequests`/`RequestQueueRequest.getUniqueKey()`: retry reconciliation
  matches by `uniqueKey`, so a request that omits it can be falsely reported unprocessed after
  retries even though it succeeded server-side.
- Removed a stale `docs/actors.md` cross-package import note for `ValidateInputOptions`, now moot
  since it moved to `com.apify.client.actor`; updated `docs/README.md`'s package table to match.
  Documented `ActorStandby`'s fields in `docs/tasks.md`, added the standard `getExtra()` note to
  `WebhookDispatch` (`docs/webhooks.md`) and `ActorStoreListItem` (`docs/misc.md`), added a
  `ListKeysOptions` field list to `docs/storages.md`, and made `ActorRunStats`'s field list in
  `docs/runs.md` exhaustive. Reworded `ApiResponse`'s
  javadoc (it is a plain public data carrier used across resource clients, not internal plumbing)
  and corrected `spotbugs-exclude.xml`'s header to accurately explain why its former `ApiResponse`
  EI_EXPOSE exclusion stopped reproducing (the no-copy contract never changed; the tool simply
  stopped flagging it) rather than implying the exposure was defensively fixed.
- `docs/storages.md` now spells out `RequestQueueRequest`'s getters by name (`getUrl`,
  `getUniqueKey`, ...) next to their setters, and adds argument types to the `DatasetListItemsOptions`
  /`DatasetDownloadOptions`/`SetRecordOptions` field lists (`docs/actors.md` likewise for
  `ValidateInputOptions`). The top-level README's Configuration section gained an
  `ApifyClientBuilder` setter reference table (default + valid range for every setter) and an
  `HttpTransport` contract table (`send`/`sendStreamingResponse` signatures and behavior a
  custom-transport implementer must satisfy). Trimmed `PaginationList`'s ~10-line public-setter
  justification comment to two sentences and made `StreamedLog`'s internal `(see below)` comment
  reference the `finally` block explicitly.
- `docs/runs.md`/`docs/builds.md` field lists updated for `ActorRunStats.getMigrationCount()`/
  `getRebootCount()`, `ActorRunMeta.getScheduleId()`/`getScheduledAt()`, and
  `BuildStats.getImageSizeBytes()`; `docs/README.md`'s "What `ApifyResource` is" / "Model fields and
  unmodeled data" sections now state that nested value DTOs, not only top-level resources, extend
  `ApifyResource` and expose `getExtra()`.
- Added a `list()` step to the Actor/Dataset/RequestQueue/KeyValueStore/Webhook/Task CRUD-flow
  integration tests, verifying the just-created resource's id appears in its top-level collection
  listing (polled for eventual consistency via a new shared `IntegrationBase.LIST_FIND_ATTEMPTS`/
  `LIST_FIND_BACKOFF_MILLIS`), matching the pattern the run-collection and Schedule flows already
  used.

## [0.3.1] - 2026-07-14

### Added

- Build-time version-drift guard test asserting the Maven project `<version>` (read from a filtered
  build resource) equals `Version.CLIENT_VERSION`, so the two can no longer diverge on a release bump.

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-07-13T092445Z`.

### Fixed

- Integration tests: create-then-iterate collection assertions now tolerate collection LIST-endpoint
  eventual consistency via a bounded retry that rebuilds the iterator between attempts, fixing an
  intermittent `IterationIntegrationTest.iterateRequestQueues` failure.
- Documentation: `docs/examples.md` fragments now match their standalone example files (Store
  iteration output, the named-storage suffix scheme, and the account example's email line).

## [0.3.0] - 2026-07-11

### Added

- `StreamedLog` log-redirection helper (matching the reference client's `getStreamedLog`):
  `RunClient.getStreamedLog()` / `getStreamedLog(StreamedLogOptions)` return a `StreamedLog` that
  follows the run's live log in a background thread and redirects each complete, timestamped message
  to a destination. `StreamedLog` is `AutoCloseable` with `start()`/`stop()` lifecycle. Options:
  `toLog(Consumer<String>)` (custom destination; default is a per-run prefixed `java.util.logging`
  logger), `prefix(String)`, and `fromStart(boolean)` (skip pre-redirection log lines when false).

### Changed

- **Breaking:** `RunClient.getStreamedLog()` now returns a `StreamedLog` redirection helper instead
  of a raw `InputStream`, aligning its public interface with the reference client. For raw stream
  access use `run(id).log().stream(new LogOptions().raw(true))`.
- Standardized the "official, but experimental" disclaimer wording across the README and all
  documentation pages.

### Fixed

- `StreamedLog`: the last complete log message is no longer dropped when stopping a live stream.
  The final flush now runs in a `finally` block, so a stop that unblocks a blocked read with an
  `IOException` still delivers the retained message.
- `StreamedLog`: `stop()`/`close()` can no longer hang. The log stream is now opened in `start()`
  before the reader thread is launched, eliminating a startup race where `stop()` closed a
  still-null stream and then waited forever on a read that never returned.
- Documentation: added `java.util.ArrayList` and `java.util.function.Consumer` to the stated
  snippet import list in `docs/README.md` so the streamed-log example compiles as written.
- `StreamedLog.close()` is now fully idempotent: the running-check and stop happen atomically under
  the monitor, so a double or concurrent `close()` can no longer throw `IllegalStateException`.
- Documentation: `docs/runs.md` streamed-log snippet now uses the `RUN_ID` placeholder, matching the
  convention used across the other snippets.
- `StreamedLog`: a destination consumer that throws no longer escapes as an uncaught exception on the
  background daemon thread. Matching the reference client, the failure is caught, redirection stops,
  and a warning is logged.
- `StreamedLog`: the pending-message buffer is now local to each reader run instead of a shared
  field, so a `start()` racing a still-draining reader can no longer corrupt shared parsing state.
- Documentation: `docs/README.md` now lists `dataset(id).getStatistics()` as returning
  `Optional<JsonNode>`, matching the method table in `docs/storages.md`.

## [0.2.0] - 2026-07-10

### Added

- Lazy iteration helpers over every paginated collection, matching the reference JS client's
  iterable `list()`: `iterate(options, chunkSize)` on the Actor, build, run, dataset,
  key-value-store, request-queue, task, schedule, webhook, and webhook-dispatch collection clients;
  and `DatasetClient.iterateItems(...)` for dataset items and `KeyValueStoreClient.iterateKeys(...)`
  for store keys. The options' `limit` caps the total number of items yielded and `chunkSize` sets
  the per-request page size. The non-paginated collections, `ActorVersionCollectionClient.iterate(options)`
  and `ActorEnvVarCollectionClient.iterate()`, return the full list in a single fetch (no page size
  to tune).

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-07-10T105921Z`.
- **Breaking:** `StoreCollectionClient.iterate` now takes `iterate(StoreListOptions, Long chunkSize)`,
  where the options' `limit` is the total-items cap and `chunkSize` is the page size. Previously
  `limit` was the per-page size. This aligns Store iteration with the reference client and the new
  collection iterators.

## [0.1.3] - 2026-07-10

### Added

- Request-body compression now prefers brotli (`Content-Encoding: br`), matching the reference JS
  client, via the `brotli4j` native codec. Gzip (`Content-Encoding: gzip`) remains the fallback when
  no brotli native binary is available for the running platform.

### Changed

- Extended the `User-Agent` OS-token mapping test to assert the emitted token exactly matches the
  reference JS client's `os.platform()` value for every platform the JVM can run on (`sunos`,
  `freebsd`, `openbsd`, `aix`, in addition to `linux`, `darwin`, `win32`, `android`).

## [0.1.2] - 2026-07-09

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-07-08T143931Z`.
- Aligned the `User-Agent` OS token with the reference JS client's `os.platform()` token: it now
  uses the short, lowercase platform identifier (`linux`, `darwin`, `win32`, `android`, …) instead
  of the human-readable `os.name` value.

### Added

- Request bodies of 1024 bytes or more are now gzip-compressed and sent with
  `Content-Encoding: gzip`.

## [0.1.1] - 2026-07-07

### Changed

- Bumped `Version.API_SPEC_VERSION` to `v2-2026-07-07T132551Z`.
- Corrected the `LastRunOptions` documentation: `origin` is now a spec-declared query parameter on
  the `runs/last` endpoints (behaviour unchanged).

## [0.1.0] - 2026-07-03

Initial release of the Java client for the Apify API, targeting OpenAPI specification version
`v2-2026-07-02T131926Z`.

### Added

- Resource-oriented `ApifyClient` mirroring the JavaScript reference client, with accessors for
  Actors, Actor versions and environment variables, builds, runs,
  datasets, key-value stores, request queues, tasks, schedules, webhooks, webhook dispatches, the
  Apify Store, users, and logs.
- Replaceable HTTP transport via the `HttpBackend` interface (default `DefaultHttpBackend`, backed
  by the JDK `java.net.http.HttpClient`), configurable through `ApifyClient.builder().httpBackend(...)`.
- Cross-cutting request behaviour applied to every call: bearer-token authentication, the mandated
  `User-Agent` header, exponential-backoff-with-jitter retries (429, 5xx and network errors), and a
  growing-but-capped per-attempt timeout.
- Convenience helpers matching the reference client: `actor(...).call` / `task(...).call` (start and
  wait), `run(...).waitForFinish` / `build(...).waitForFinish`, `actor(...).defaultBuild`,
  `run(...).metamorph`/`reboot`/`resurrect`/`charge`, run-nested default storages, lazy
  `store().iterate()` and `requestQueue(...).paginateRequests()` iterators, dataset
  `downloadItems`/`getStatistics`/`createItemsPublicUrl`, key-value-store record and key-list public
  URLs with HMAC-SHA256 signing, the request-queue lock lifecycle, and `setStatusMessage`.
- `setRecord` write options (`SetRecordOptions`: `timeoutSecs`, `doNotRetryTimeouts`),
  `createKeysPublicUrl(ListKeysOptions, ...)` key-listing filters, and `batchAddRequests`
  tuning (`BatchAddRequestsOptions`: `maxUnprocessedRequestsRetries`, `maxParallel`,
  `minDelayBetweenUnprocessedRequestsRetriesMillis`) with automatic retry of unprocessed requests,
  all matching the reference client. `downloadItems` forwards the full set of item-selection
  parameters via `DatasetDownloadOptions.items(...)`.
- `actor(...).validateInput(input[, ValidateInputOptions])` to validate an input against an Actor's
  input schema, matching the reference client.
- `datasets()`/`keyValueStores()` `getOrCreate(name, schema)` overloads that send a creation schema,
  matching the reference client.
- `batchAddRequests` surfaces a non-retryable client error (a 4xx other than 429) as an
  `ApifyApiException`; persistent rate-limit/server failures are returned as `unprocessedRequests`.
- Read-only nested webhook collections (`actor(id).webhooks()`, `task(id).webhooks()`); `create(...)`
  is exposed only on the account-wide `client.webhooks()`, matching the GET-only nested API.
- Single-resource getters return an empty `Optional` when the API responds `200` with `{"data": null}`.
- Public version constants `Version.CLIENT_VERSION` and `Version.API_SPEC_VERSION`.
- Forward-compatible models that capture unmodelled API fields in an `extra` map.
- Offline unit tests (mock HTTP backend) and an integration test suite (one simple GET plus one
  CRUD/complex flow per resource), with runnable, CI-tested documentation examples.
- Language-specific GitHub Actions workflows: `Java integration tests` (Spotless, SpotBugs, build,
  unit, integration, and a standalone `Test examples` step) and a manually triggered `Publish Java
  client` workflow that releases to Maven Central via the Sonatype Central Publisher Portal,
  authenticating with the Maven Central repository credentials from the protected `Publishing`
  GitHub environment, and creates a tagged GitHub release.
