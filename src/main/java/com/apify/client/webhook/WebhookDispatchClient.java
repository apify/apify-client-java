package com.apify.client.webhook;

import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** A client for a specific webhook dispatch ({@code /v2/webhook-dispatches/{dispatchId}}). */
public final class WebhookDispatchClient {
  private final ResourceContext ctx;

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public WebhookDispatchClient(HttpClientCore http, String baseUrl, String id) {
    this.ctx = ResourceContext.single(http, baseUrl, ApiPaths.WEBHOOK_DISPATCHES, id);
  }

  /** Fetches the dispatch, or empty if it does not exist. */
  public CompletableFuture<Optional<WebhookDispatch>> get() {
    return ctx.getResource("", new QueryParams(), WebhookDispatch.class);
  }
}
