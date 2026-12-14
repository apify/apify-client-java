package com.apify.client;

import com.apify.client.actor.ActorClient;
import com.apify.client.actor.ActorCollectionClient;
import com.apify.client.build.BuildClient;
import com.apify.client.build.BuildCollectionClient;
import com.apify.client.dataset.DatasetClient;
import com.apify.client.dataset.DatasetCollectionClient;
import com.apify.client.http.DefaultHttpTransport;
import com.apify.client.http.Timeout;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.Internals;
import com.apify.client.keyvalue.KeyValueStoreClient;
import com.apify.client.keyvalue.KeyValueStoreCollectionClient;
import com.apify.client.log.LogClient;
import com.apify.client.requestqueue.RequestQueueClient;
import com.apify.client.requestqueue.RequestQueueCollectionClient;
import com.apify.client.run.ActorRun;
import com.apify.client.run.RunClient;
import com.apify.client.run.RunCollectionClient;
import com.apify.client.run.SetStatusMessageOptions;
import com.apify.client.schedule.ScheduleClient;
import com.apify.client.schedule.ScheduleCollectionClient;
import com.apify.client.store.StoreCollectionClient;
import com.apify.client.task.TaskClient;
import com.apify.client.task.TaskCollectionClient;
import com.apify.client.user.UserClient;
import com.apify.client.webhook.WebhookClient;
import com.apify.client.webhook.WebhookCollectionClient;
import com.apify.client.webhook.WebhookDispatchClient;
import com.apify.client.webhook.WebhookDispatchCollectionClient;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The entry point for interacting with the Apify API.
 *
 * <p>Construct it with {@link #create(String)} (token-only) or {@link #builder()}, then obtain
 * resource clients via the accessor methods, e.g. {@link #actor(String)}, {@link #dataset(String)},
 * {@link #run(String)}. It is safe for concurrent use.
 *
 * <p>Every network-calling method is non-blocking and returns a {@link CompletableFuture} (or a
 * {@link java.util.concurrent.Flow.Publisher} for lazy iteration of a collection).
 *
 * <h2>Quick start</h2>
 *
 * <pre>{@code
 * ApifyClient client = ApifyClient.create("my-api-token");
 * client.actor("apify/hello-world").call(null, new ActorStartOptions(), null)
 *     .thenCompose(run -> client.dataset(run.getDefaultDatasetId())
 *         .listItems(new DatasetListItemsOptions()))
 *     .thenAccept(items -> System.out.println(items.getItems()))
 *     .join();
 * }</pre>
 *
 * <p>The HTTP transport is replaceable with {@link ApifyClientBuilder#httpTransport}; the default
 * is {@link DefaultHttpTransport}. Authentication, the {@code User-Agent} header, retries and
 * timeouts apply to every request.
 *
 * <p>Obtain resource clients from this class or from another resource client's accessors, such as
 * {@link ActorClient#builds}. Their constructors are public only because they live in separate
 * packages, and are not meant to be called directly.
 */
public final class ApifyClient {

  /** Environment variable holding the run id of the Actor run the client is executing in. */
  private static final String ACTOR_RUN_ID_ENV_VAR = "ACTOR_RUN_ID";

  private final HttpClientCore http;
  private final String baseUrl;
  private final String publicBaseUrl;

  ApifyClient(HttpClientCore http, String baseUrl, String publicBaseUrl) {
    this.http = http;
    this.baseUrl = baseUrl;
    this.publicBaseUrl = publicBaseUrl;
  }

  /** Creates a client authenticated with the given API token and default settings. */
  public static ApifyClient create(String token) {
    return builder().token(token).build();
  }

  /** Returns a new {@link ApifyClientBuilder} for configuring a client. */
  public static ApifyClientBuilder builder() {
    return new ApifyClientBuilder();
  }

  /**
   * Returns a client that sends every request with the given {@link Timeout} instead of the tier
   * each method would pick, for a call that legitimately needs more (or less) time than its
   * default. The returned client shares this client's transport, token and retry policy, and so do
   * all the resource clients obtained from it:
   *
   * <pre>{@code
   * client.withTimeout(Timeout.ofSeconds(120)).dataset(id).listItems(options);
   * }</pre>
   *
   * A timeout above the builder's {@code timeoutMax} is capped at it. For a method that asks the
   * API to hold the response with {@code waitForFinish}, the given timeout is kept and the hold is
   * cut to what it covers, the timeout less 5 seconds, so the API answers before the client gives
   * up on the request. The polling of {@code waitForFinish}/{@code call} is not affected: it has no
   * timeout, and cancelling the returned future is the way to stop one that never answers.
   */
  public ApifyClient withTimeout(Timeout timeout) {
    return new ApifyClient(http.withTimeout(timeout), baseUrl, publicBaseUrl);
  }

  /** Returns the {@code User-Agent} header value this client sends. Package-private for tests. */
  String getUserAgent() {
    return http.userAgent();
  }

  /** Returns the API base URL this client targets, including {@code /v2}. For tests. */
  String getApiBaseUrl() {
    return baseUrl;
  }

  /**
   * Returns the public API base URL used to build shareable URLs, including {@code /v2}. For tests.
   */
  String getPublicApiBaseUrl() {
    return publicBaseUrl;
  }

  // ----- Actor accessors -----------------------------------------------------

  /** A client for the Actor collection (list &amp; create Actors). */
  public ActorCollectionClient actors() {
    return Internals.newActorCollectionClient(http, baseUrl);
  }

  /** A client for a specific Actor, addressed by ID or {@code username~name}. */
  public ActorClient actor(String id) {
    return Internals.newActorClient(this, http, baseUrl, id);
  }

  // ----- Build accessors -----------------------------------------------------

  /** A client for the Actor build collection (list builds). */
  public BuildCollectionClient builds() {
    return Internals.newBuildCollectionClient(http, baseUrl, ApiPaths.ACTOR_BUILDS);
  }

  /** A client for a specific Actor build. */
  public BuildClient build(String id) {
    return Internals.newBuildClient(http, baseUrl, id);
  }

  // ----- Run accessors -------------------------------------------------------

  /** A client for the Actor run collection (list runs). */
  public RunCollectionClient runs() {
    return Internals.newRunCollectionClient(http, baseUrl, ApiPaths.ACTOR_RUNS);
  }

  /** A client for a specific Actor run. */
  public RunClient run(String id) {
    return Internals.newRunClient(this, http, baseUrl, ApiPaths.ACTOR_RUNS, id);
  }

  // ----- Dataset accessors ---------------------------------------------------

  /** A client for the dataset collection (list &amp; get-or-create datasets). */
  public DatasetCollectionClient datasets() {
    return Internals.newDatasetCollectionClient(http, baseUrl);
  }

  /** A client for a specific dataset, addressed by ID or name. */
  public DatasetClient dataset(String id) {
    return Internals.newDatasetClient(http, baseUrl, id, publicBaseUrl);
  }

  // ----- Key-value store accessors -------------------------------------------

  /** A client for the key-value store collection. */
  public KeyValueStoreCollectionClient keyValueStores() {
    return Internals.newKeyValueStoreCollectionClient(http, baseUrl);
  }

  /** A client for a specific key-value store, addressed by ID or name. */
  public KeyValueStoreClient keyValueStore(String id) {
    return Internals.newKeyValueStoreClient(http, baseUrl, id, publicBaseUrl);
  }

  // ----- Request queue accessors ---------------------------------------------

  /** A client for the request queue collection. */
  public RequestQueueCollectionClient requestQueues() {
    return Internals.newRequestQueueCollectionClient(http, baseUrl);
  }

  /** A client for a specific request queue, addressed by ID or name. */
  public RequestQueueClient requestQueue(String id) {
    return Internals.newRequestQueueClient(http, baseUrl, id);
  }

  // ----- Task accessors ------------------------------------------------------

  /** A client for the Actor task collection (list &amp; create tasks). */
  public TaskCollectionClient tasks() {
    return Internals.newTaskCollectionClient(http, baseUrl);
  }

  /** A client for a specific Actor task. */
  public TaskClient task(String id) {
    return Internals.newTaskClient(this, http, baseUrl, id);
  }

  // ----- Schedule accessors --------------------------------------------------

  /** A client for the schedule collection (list &amp; create schedules). */
  public ScheduleCollectionClient schedules() {
    return Internals.newScheduleCollectionClient(http, baseUrl);
  }

  /** A client for a specific schedule. */
  public ScheduleClient schedule(String id) {
    return Internals.newScheduleClient(http, baseUrl, id);
  }

  // ----- Webhook accessors ---------------------------------------------------

  /** A client for the webhook collection (list &amp; create webhooks). */
  public WebhookCollectionClient webhooks() {
    return Internals.newWebhookCollectionClient(http, baseUrl);
  }

  /** A client for a specific webhook. */
  public WebhookClient webhook(String id) {
    return Internals.newWebhookClient(http, baseUrl, id);
  }

  /** A client for the webhook dispatch collection. */
  public WebhookDispatchCollectionClient webhookDispatches() {
    return Internals.newWebhookDispatchCollectionClient(http, baseUrl, ApiPaths.WEBHOOK_DISPATCHES);
  }

  /** A client for a specific webhook dispatch. */
  public WebhookDispatchClient webhookDispatch(String id) {
    return Internals.newWebhookDispatchClient(http, baseUrl, id);
  }

  // ----- Misc accessors ------------------------------------------------------

  /** A client for browsing Apify Store. */
  public StoreCollectionClient store() {
    return Internals.newStoreCollectionClient(http, baseUrl);
  }

  /** A client for accessing a build's or run's log. */
  public LogClient log(String buildOrRunId) {
    return Internals.newLogClient(http, baseUrl, buildOrRunId);
  }

  /** A client for the current user ({@code /users/me}). */
  public UserClient me() {
    return Internals.newUserClient(http, baseUrl, UserClient.ME);
  }

  /** A client for a specific user by ID or username. */
  public UserClient user(String id) {
    return Internals.newUserClient(http, baseUrl, id);
  }

  /**
   * Sets the status message of the current Actor run.
   *
   * <p>It updates the run identified by the {@code ACTOR_RUN_ID} environment variable, so it works
   * only inside an Actor run.
   *
   * @throws IllegalStateException if {@code ACTOR_RUN_ID} is not set
   */
  public CompletableFuture<ActorRun> setStatusMessage(
      String message, SetStatusMessageOptions options) {
    String runId = System.getenv(ACTOR_RUN_ID_ENV_VAR);
    if (runId == null || runId.isEmpty()) {
      throw new IllegalStateException(ACTOR_RUN_ID_ENV_VAR + " environment variable is not set");
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("statusMessage", message);
    if (options != null && options.isStatusMessageTerminal() != null) {
      body.put("isStatusMessageTerminal", options.isStatusMessageTerminal());
    }
    return run(runId).update(body);
  }
}
