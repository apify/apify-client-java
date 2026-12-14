package com.apify.client.actor;

import com.apify.client.http.Timeout;
import com.apify.client.internal.AbstractCollectionClient;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import java.util.concurrent.CompletableFuture;

/** A client for the Actor collection ({@code GET/POST /v2/actors}). */
public final class ActorCollectionClient extends AbstractCollectionClient<Actor, ActorListOptions> {

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public ActorCollectionClient(HttpClientCore http, String baseUrl) {
    super(
        ResourceContext.collection(http, baseUrl, ApiPaths.ACTORS),
        Actor.class,
        ActorListOptions::new);
  }

  /**
   * Creates a new Actor. {@code actor} is any JSON-serializable Actor definition. Fails with a
   * {@link com.apify.client.http.ConflictError} (409, {@code actor-name-not-unique}) if you already
   * have an Actor with the same name.
   */
  public CompletableFuture<Actor> create(Object actor) {
    return ctx.createResource(new QueryParams(), actor, Actor.class, Timeout.MEDIUM);
  }
}
