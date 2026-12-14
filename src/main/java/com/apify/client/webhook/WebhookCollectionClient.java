package com.apify.client.webhook;

import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.QueryParams;
import java.util.concurrent.CompletableFuture;

/**
 * A client for the account-wide webhook collection ({@code GET/POST /v2/webhooks}), supporting both
 * listing and creation. Webhooks nested under an Actor or task are read-only and use {@link
 * NestedWebhookCollectionClient} instead.
 */
public final class WebhookCollectionClient extends AbstractWebhookCollectionClient {
  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public WebhookCollectionClient(HttpClientCore http, String baseUrl) {
    super(http, baseUrl);
  }

  /** Creates a new webhook. {@code webhook} is any JSON-serializable webhook definition. */
  public CompletableFuture<Webhook> create(Object webhook) {
    return ctx.createResource(new QueryParams(), webhook, Webhook.class);
  }
}
