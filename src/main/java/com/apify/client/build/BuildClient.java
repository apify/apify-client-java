package com.apify.client.build;

import com.apify.client.http.Timeout;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.Internals;
import com.apify.client.internal.Json;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import com.apify.client.log.LogClient;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import tools.jackson.databind.JsonNode;

/** A client for a specific Actor build ({@code /v2/actor-builds/{buildId}}). */
public final class BuildClient {
  private final HttpClientCore http;
  private final ResourceContext ctx;

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public BuildClient(HttpClientCore http, String baseUrl, String id) {
    this.http = http;
    this.ctx = ResourceContext.single(http, baseUrl, ApiPaths.ACTOR_BUILDS, id);
  }

  /** Fetches the build object, or empty if it does not exist. */
  public CompletableFuture<Optional<Build>> get() {
    return getWithWait(null);
  }

  /**
   * Fetches the build, optionally asking the API to wait up to {@code waitForFinishSecs} seconds
   * for the build to finish before responding; the API itself caps server-side waiting at 60
   * seconds, and the request timeout is extended by that hold. Pass {@code null} for an immediate
   * fetch.
   */
  public CompletableFuture<Optional<Build>> getWithWait(Long waitForFinishSecs) {
    QueryParams params = new QueryParams();
    HttpClientCore.WaitHold hold = ctx.http.waitHold(Timeout.SHORT, waitForFinishSecs);
    params.addLong("waitForFinish", hold.waitForFinishSecs());
    return ctx.getResource("", params, Build.class, hold.timeout());
  }

  /** Aborts the build and returns its updated state. */
  public CompletableFuture<Build> abort() {
    return ctx.postWithBody("abort", new QueryParams(), null, "", Build.class, Timeout.SHORT);
  }

  /** Deletes the build. */
  public CompletableFuture<Void> delete() {
    return ctx.deleteResource("");
  }

  /**
   * Polls until the build reaches a terminal state or {@code waitSecs} elapses ({@code null} waits
   * indefinitely). Returns the latest build.
   */
  public CompletableFuture<Build> waitForFinish(Long waitSecs) {
    return ctx.waitForFinish(waitSecs, "build", Json.type(Build.class), Build::isTerminal);
  }

  /**
   * Returns the OpenAPI definition generated for the build, or empty if it is not available. The
   * result is the raw OpenAPI document.
   *
   * <p>The request needs an API token with access to the build, unless the Actor is public or the
   * build's owner has general resource access set to "Anyone with ID can read". Otherwise the API
   * answers {@code 401} or {@code 403}, and the future completes exceptionally.
   */
  public CompletableFuture<Optional<JsonNode>> getOpenApiDefinition() {
    return ctx.getRaw("openapi.json", new QueryParams(), Timeout.MEDIUM)
        .thenApply(
            resp ->
                resp == null
                    ? Optional.empty()
                    : Optional.of(Json.parse(resp.body(), JsonNode.class)));
  }

  /** A client for accessing this build's log. */
  public LogClient log() {
    return Internals.nestedLog(http, ctx.subUrl(""));
  }
}
