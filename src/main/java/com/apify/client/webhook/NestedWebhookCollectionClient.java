package com.apify.client.webhook;

import com.apify.client.internal.HttpClientCore;

/**
 * A read-only client for the webhooks nested under an Actor ({@code GET /v2/actors/{id}/webhooks})
 * or a task ({@code GET /v2/actor-tasks/{id}/webhooks}). These endpoints only support listing;
 * webhooks are created through the account-wide {@link WebhookCollectionClient} (which targets an
 * Actor or task via the webhook's {@code condition}), so {@code create} is intentionally not
 * exposed here.
 */
public final class NestedWebhookCollectionClient extends AbstractWebhookCollectionClient {
  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public NestedWebhookCollectionClient(HttpClientCore http, String baseUrl) {
    super(http, baseUrl);
  }
}
