package com.apify.client.webhook;

import com.apify.client.http.Timeout;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.Internals;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** A client for a specific webhook ({@code /v2/webhooks/{webhookId}}). */
public final class WebhookClient {
  private final HttpClientCore http;
  private final ResourceContext ctx;

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public WebhookClient(HttpClientCore http, String baseUrl, String id) {
    this.http = http;
    this.ctx = ResourceContext.single(http, baseUrl, ApiPaths.WEBHOOKS, id);
  }

  /** Fetches the webhook, or empty if it does not exist. */
  public CompletableFuture<Optional<Webhook>> get() {
    return ctx.getResource("", new QueryParams(), Webhook.class);
  }

  /** Updates the webhook with the given fields and returns the updated object. */
  public CompletableFuture<Webhook> update(Object newFields) {
    return ctx.updateResource("", newFields, Webhook.class);
  }

  /** Deletes the webhook. */
  public CompletableFuture<Void> delete() {
    return ctx.deleteResource("");
  }

  /** Dispatches the webhook immediately and completes with the resulting dispatch. */
  public CompletableFuture<WebhookDispatch> test() {
    return ctx.postWithBody(
        "test", new QueryParams(), null, "", WebhookDispatch.class, Timeout.MEDIUM);
  }

  /** A client for this webhook's dispatch collection. */
  public WebhookDispatchCollectionClient dispatches() {
    return Internals.newWebhookDispatchCollectionClient(http, ctx.subUrl(""), "dispatches");
  }
}
