package com.apify.client.run;

import com.apify.client.ApifyClient;
import com.apify.client.dataset.DatasetClient;
import com.apify.client.dataset.DatasetListItemsOptions;
import com.apify.client.http.Timeout;
import com.apify.client.internal.AsyncPaginatedPublisher;
import com.apify.client.internal.CancellableFuture;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.Internals;
import com.apify.client.internal.Json;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import com.apify.client.keyvalue.KeyValueStoreClient;
import com.apify.client.log.LogClient;
import com.apify.client.log.StreamedLog;
import com.apify.client.log.StreamedLogOptions;
import com.apify.client.requestqueue.RequestQueueClient;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * A client for a specific Actor run.
 *
 * <p>It provides CRUD methods plus convenience helpers (abort, metamorph, reboot, resurrect,
 * charge, wait-for-finish) and accessors for the run's default storages and log.
 */
public final class RunClient {

  /** Header the API uses to deduplicate charge requests. */
  private static final String CHARGE_IDEMPOTENCY_HEADER = "idempotency-key";

  /**
   * Exclusive upper bound of the random suffix appended to an auto-generated idempotency key: it
   * only needs to be unique enough to avoid collisions within a single request, not
   * cryptographically secure, so six decimal digits' worth of entropy is ample.
   */
  private static final long IDEMPOTENCY_KEY_RANDOM_BOUND = 1_000_000;

  private final ApifyClient root;
  private final ResourceContext ctx;
  private final String id;

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public RunClient(
      ApifyClient root, HttpClientCore http, String baseUrl, String resourcePath, String id) {
    this(root, ResourceContext.single(http, baseUrl, resourcePath, id), id);
  }

  private RunClient(ApifyClient root, ResourceContext ctx, String id) {
    this.root = root;
    this.ctx = ctx;
    this.id = id;
  }

  /**
   * Builds a {@code RunClient} for a {@code runs/last} accessor of an Actor or task, with the
   * {@code status} and {@code origin} filters of {@code options} sent on every call.
   *
   * @deprecated Internal factory that takes a type outside the public API; obtain clients from the
   *     parent client instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public static RunClient lastRun(
      ApifyClient root, HttpClientCore http, String parentUrl, LastRunOptions options) {
    ResourceContext ctx = ResourceContext.single(http, parentUrl, "runs", "last");
    QueryParams filter = new QueryParams();
    if (options.statusValue() != null && !options.statusValue().isEmpty()) {
      filter.addRaw("status", options.statusValue());
    }
    if (options.originValue() != null && !options.originValue().isEmpty()) {
      filter.addRaw("origin", options.originValue());
    }
    return new RunClient(root, ctx.seedParams(filter), "last");
  }

  /** Fetches the run object, or empty if it does not exist. */
  public CompletableFuture<Optional<ActorRun>> get() {
    return getWithWait(null);
  }

  /**
   * Fetches the run, optionally asking the API to wait up to {@code waitForFinishSecs} seconds for
   * the run to reach a terminal state before responding; the API itself caps server-side waiting at
   * 60 seconds, and the request timeout is extended by that hold. Pass {@code null} for an
   * immediate fetch.
   */
  public CompletableFuture<Optional<ActorRun>> getWithWait(Long waitForFinishSecs) {
    QueryParams params = new QueryParams();
    HttpClientCore.WaitHold hold = ctx.http.waitHold(Timeout.SHORT, waitForFinishSecs);
    params.addLong("waitForFinish", hold.waitForFinishSecs());
    return ctx.getResource("", params, ActorRun.class, hold.timeout());
  }

  /** Updates the run with the given fields and returns the updated object. */
  public CompletableFuture<ActorRun> update(Object newFields) {
    return ctx.updateResource("", newFields, ActorRun.class);
  }

  /** Deletes the run. */
  public CompletableFuture<Void> delete() {
    return ctx.deleteResource("");
  }

  /**
   * Aborts the run. If {@code gracefully} is {@code true}, the run is signalled so it can finish
   * the current request before terminating; if {@code false} it is aborted immediately. Pass {@code
   * null} to omit the parameter and let the server apply its default (immediate abort).
   */
  public CompletableFuture<ActorRun> abort(Boolean gracefully) {
    QueryParams params = new QueryParams();
    params.addBool("gracefully", gracefully);
    return ctx.postWithBody("abort", params, null, "", ActorRun.class, Timeout.MEDIUM);
  }

  /**
   * Transforms the run into a run of another Actor with a new input. {@code targetActorId} is
   * {@code username/actor-name} or the plain Actor id; {@code username/actor-name} is sent as
   * {@code username~actor-name}. {@code input} is a JSON-serializable value, a {@code byte[]} or
   * {@link String} sent as it is, or {@code null} for none.
   */
  public CompletableFuture<ActorRun> metamorph(
      String targetActorId, Object input, MetamorphOptions options) {
    if (targetActorId == null || targetActorId.isEmpty()) {
      throw new IllegalArgumentException("targetActorId is required and must not be empty");
    }
    if (options == null) {
      throw new IllegalArgumentException("options is required and must not be null");
    }
    QueryParams params = new QueryParams();
    params.addString("targetActorId", ResourceContext.toSafeId(targetActorId));
    if (options.buildValue() != null && !options.buildValue().isEmpty()) {
      params.addString("build", options.buildValue());
    }
    byte[] body = Json.toRequestBody(input);
    return ctx.postWithBody(
        "metamorph", params, body, options.contentTypeOrDefault(), ActorRun.class, Timeout.MEDIUM);
  }

  /** Reboots the run (restarts its container while keeping the same run). */
  public CompletableFuture<ActorRun> reboot() {
    return ctx.postWithBody("reboot", new QueryParams(), null, "", ActorRun.class, Timeout.MEDIUM);
  }

  /**
   * Resurrects a finished run, starting it again from the beginning. Only runs with status {@code
   * SUCCEEDED}, {@code FAILED}, {@code ABORTED} or {@code TIMED-OUT} can be resurrected.
   */
  public CompletableFuture<ActorRun> resurrect(RunResurrectOptions options) {
    if (options == null) {
      throw new IllegalArgumentException("options is required and must not be null");
    }
    QueryParams params = new QueryParams();
    options.apply(params);
    return ctx.postWithBody("resurrect", params, null, "", ActorRun.class, Timeout.MEDIUM);
  }

  /**
   * Charges for a pay-per-event Actor run: records occurrences of a named event. Only meaningful
   * for runs of pay-per-event Actors. Call it from the Actor run itself, with the API token the run
   * received at startup in the {@code APIFY_TOKEN} environment variable.
   *
   * <p>To charge a request to a multi-tenant Server Actor, set {@link
   * RunChargeOptions#requestId(String)} to the {@code X-Actor-Request-ID} header value of the
   * request. See <a
   * href="https://docs.apify.com/platform/actors/monetize/server-actors#charge-for-a-request">Charge
   * for a request</a>.
   *
   * <p>An idempotency key is always sent (generated if not provided), so a retried charge is
   * applied at most once.
   */
  public CompletableFuture<Void> charge(RunChargeOptions options) {
    String eventName = options.eventNameValue();
    if (eventName == null || eventName.isEmpty()) {
      throw new IllegalArgumentException(
          "RunChargeOptions.eventName is required and must not be empty");
    }
    String idempotencyKey = options.idempotencyKeyValue();
    if (idempotencyKey == null || idempotencyKey.isEmpty()) {
      idempotencyKey = generateIdempotencyKey(eventName);
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("eventName", eventName);
    body.put("count", options.countValue());
    String requestId = options.requestIdValue();
    if (requestId != null && !requestId.isEmpty()) {
      body.put("requestId", requestId);
    }
    Map<String, String> headers = Map.of(CHARGE_IDEMPOTENCY_HEADER, idempotencyKey);
    // Kept consistent with the other actions; there is no runs/last/charge endpoint.
    String url = ctx.mergedParams(new QueryParams()).applyToUrl(ctx.subUrl("charge"));
    return ctx.http
        .call(
            "POST",
            url,
            Json.toBytes(body),
            ResourceContext.CONTENT_TYPE_JSON,
            headers,
            Timeout.SHORT)
        .thenApply(resp -> null);
  }

  /**
   * Builds a per-charge idempotency key of the form {@code
   * "{runId}-{eventName}-{timestampMillis}-{random}"}. It need not be cryptographically secure,
   * only unique enough to avoid collisions within a request.
   */
  private String generateIdempotencyKey(String eventName) {
    return id
        + "-"
        + eventName
        + "-"
        + System.currentTimeMillis()
        + "-"
        + ThreadLocalRandom.current().nextLong(IDEMPOTENCY_KEY_RANDOM_BOUND);
  }

  /**
   * Polls until the run reaches a terminal state or {@code waitSecs} elapses ({@code null} waits
   * indefinitely). Completes with the latest run fetched, terminal or not: if the wait runs out
   * first, it completes with the still-running run of the last poll. Check {@link
   * ActorRun#isTerminal()} on the result.
   */
  public CompletableFuture<ActorRun> waitForFinish(Long waitSecs) {
    return ctx.waitForFinish(waitSecs, "run", Json.type(ActorRun.class), ActorRun::isTerminal);
  }

  /** A client for this run's default dataset. */
  public DatasetClient dataset() {
    return Internals.nestedDataset(ctx.http, ctx.subUrl(""), "dataset", ctx.baseParams);
  }

  /** Default number of dataset rows requested per API call by {@link #iterateDatasetItems}. */
  private static final long DEFAULT_ITERATE_CHUNK_SIZE = 1000;

  /** Default number of seconds {@link #iterateDatasetItems} waits for the run between polls. */
  private static final long DEFAULT_ITERATE_POLL_INTERVAL_SECS = 5;

  /**
   * Iterates over the items of the run's default dataset while the run is still producing them,
   * decoding each into a generic {@link JsonNode}. See {@link #iterateDatasetItems(
   * DatasetListItemsOptions, Long, Long, Class)}.
   */
  public Flow.Publisher<JsonNode> iterateDatasetItems(DatasetListItemsOptions options) {
    return iterateDatasetItems(options, null, null, JsonNode.class);
  }

  /**
   * Iterates over the items of the run's default dataset while the run is still producing them,
   * decoding each item into {@code itemClass}: a lazy, backpressure-aware publisher that ends once
   * the run has finished and every item has been read.
   *
   * <p>While the run has not finished, each poll yields the rows below the dataset's {@code
   * itemCount} and then waits up to {@code pollIntervalSecs} for the run to finish, so the last
   * rows are read as soon as it does. Once the run is terminal, the rows past the (lagging) {@code
   * itemCount} are read a page at a time until none are left. On a client from {@code lastRun()},
   * the iteration sticks to the run that its first request resolves to.
   *
   * @param options the items options: {@code offset} (rows to skip) and {@code limit} (the maximum
   *     number of dataset <em>rows</em> to scan: fewer items are yielded when filters drop some,
   *     more when {@code unwind} splits a row into several), and the item filters ({@code clean},
   *     {@code fields}, {@code omit}, {@code unwind}, {@code skipEmpty}, {@code skipHidden}, ...).
   *     {@code desc} is ignored, since rows are read in the order they were pushed. May be {@code
   *     null}.
   * @param chunkSize the maximum number of dataset rows requested per API call; {@code null} means
   *     1000
   * @param pollIntervalSecs how long to wait for the run to finish between polls, in seconds;
   *     {@code null} means 5
   * @param itemClass the type each item is decoded into
   */
  public <T> Flow.Publisher<T> iterateDatasetItems(
      DatasetListItemsOptions options, Long chunkSize, Long pollIntervalSecs, Class<T> itemClass) {
    long pageSize = chunkSize != null && chunkSize > 0 ? chunkSize : DEFAULT_ITERATE_CHUNK_SIZE;
    long poll =
        pollIntervalSecs != null && pollIntervalSecs >= 0
            ? pollIntervalSecs
            : DEFAULT_ITERATE_POLL_INTERVAL_SECS;
    RunDatasetItems<T> items = new RunDatasetItems<>(this, options, pageSize, poll, itemClass);
    return new AsyncPaginatedPublisher<>(null, null, null, (offset, limit) -> items.next());
  }

  /** The client for {@code run}: this one, or a direct client for its id if this is a last-run. */
  RunClient pinned(ActorRun run) {
    return run.getId() == null || run.getId().equals(id) ? this : root.run(run.getId());
  }

  /** A client for this run's default key-value store. */
  public KeyValueStoreClient keyValueStore() {
    return Internals.nestedKeyValueStore(
        ctx.http, ctx.subUrl(""), "key-value-store", ctx.baseParams);
  }

  /** A client for this run's default request queue. */
  public RequestQueueClient requestQueue() {
    return Internals.nestedRequestQueue(ctx.http, ctx.subUrl(""), "request-queue", ctx.baseParams);
  }

  /** A client for accessing this run's log. */
  public LogClient log() {
    return Internals.nestedLog(ctx.http, ctx.subUrl(""), ctx.baseParams);
  }

  /** Logger name used by the default log-redirection destination. */
  private static final String REDIRECT_LOGGER_NAME = "com.apify.client.ActorRunLog";

  /**
   * Completes with a {@link StreamedLog} that redirects this run's live log to a default per-run
   * SLF4J logger.
   *
   * <p>The default destination is a {@link Logger} that receives each message at {@code INFO}
   * level, prefixed with the Actor name and run id (built by fetching the run and its Actor). Call
   * {@link StreamedLog#start()} to begin redirection and {@link StreamedLog#stop()} (or {@link
   * StreamedLog#close()}) to end it.
   *
   * <p>For a custom destination or to skip historical log lines, use {@link
   * #getStreamedLog(StreamedLogOptions)}. For raw stream access without redirection, use {@link
   * #log()}{@code .stream(...)}.
   */
  public CompletableFuture<StreamedLog> getStreamedLog() {
    return getStreamedLog(new StreamedLogOptions());
  }

  /**
   * Completes with a {@link StreamedLog} that redirects this run's live log according to {@code
   * options}.
   *
   * <p>If {@link StreamedLogOptions#toLog(Consumer)} is set, each complete log message is passed to
   * that consumer; otherwise a default {@link Logger} destination is used with a per-run prefix (an
   * explicit {@link StreamedLogOptions#prefix(String)} overrides the auto-built one, in which case
   * this completes without needing to fetch the run). {@link
   * StreamedLogOptions#since(java.time.Instant)} limits the redirection to the log lines logged at
   * that time or later.
   *
   * <p>When the log stream is cut off while the run is still going, it is reopened and the
   * redirection resumes after the last redirected message.
   */
  public CompletableFuture<StreamedLog> getStreamedLog(StreamedLogOptions options) {
    Consumer<String> destination = options.destination();
    if (destination != null) {
      return CancellableFuture.completed(new StreamedLog(log(), destination, options.sinceValue()));
    }
    if (options.prefixValue() != null) {
      return CancellableFuture.completed(
          new StreamedLog(
              log(), defaultLogDestination(options.prefixValue()), options.sinceValue()));
    }
    return buildDefaultLogPrefix()
        .thenApply(
            prefix -> new StreamedLog(log(), defaultLogDestination(prefix), options.sinceValue()));
  }

  /**
   * Builds the prefix of the default redirection destination: the Actor name, {@code runId:{id}},
   * and {@code " -> "}. Falls back to the run id alone when the Actor name is unavailable.
   */
  private CompletableFuture<String> buildDefaultLogPrefix() {
    // The field `id` is the literal "last" for a `runs/last` accessor; the resolved run's id
    // replaces it below once the fetch succeeds.
    return get()
        .thenCompose(
            run -> {
              if (run.isEmpty()) {
                return CompletableFuture.completedFuture(formatPrefix(id, ""));
              }
              String resolvedId = run.get().getId();
              String actId = run.get().getActId();
              if (actId == null || actId.isEmpty()) {
                return CompletableFuture.completedFuture(formatPrefix(resolvedId, ""));
              }
              return root.actor(actId)
                  .get()
                  .thenApply(
                      actor -> {
                        String actorName =
                            (actor.isPresent() && actor.get().getName() != null)
                                ? actor.get().getName()
                                : "";
                        return formatPrefix(resolvedId, actorName);
                      });
            })
        // The Actor-name lookup is cosmetic. The getters treat 404 as empty, but an auth (401/403),
        // transport, or 5xx-after-retries failure would otherwise fail getStreamedLog() and abort
        // helper creation even though streaming itself might have worked. Fall back to the
        // runId-only prefix so the helper is always created.
        .exceptionally(error -> formatPrefix(id, ""));
  }

  private static String formatPrefix(String resolvedId, String actorName) {
    String runPart = "runId:" + resolvedId;
    String name = actorName.isEmpty() ? runPart : actorName + " " + runPart;
    return name + " -> ";
  }

  /** A destination that logs each message at {@code INFO} level, prefixed with {@code prefix}. */
  private static Consumer<String> defaultLogDestination(String prefix) {
    Logger logger = LoggerFactory.getLogger(REDIRECT_LOGGER_NAME);
    return message -> logger.info(prefix + message);
  }
}
