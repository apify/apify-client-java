package com.apify.client.keyvalue;

import com.apify.client.http.Timeout;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.Extras;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.HttpHeaders;
import com.apify.client.internal.Json;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import com.apify.client.internal.Signatures;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** A client for a specific key-value store (and run-nested variants). */
public final class KeyValueStoreClient {
  private final ResourceContext ctx;

  /**
   * Creates a client for a store addressed by ID or name, reached only through the API host.
   *
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public KeyValueStoreClient(HttpClientCore http, String baseUrl, String id) {
    this(ResourceContext.single(http, baseUrl, ApiPaths.KEY_VALUE_STORES, id));
  }

  /**
   * Creates a client for a store addressed by ID or name, whose public record/list URLs are built
   * against {@code publicBaseUrl} instead of {@code baseUrl}.
   *
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public KeyValueStoreClient(HttpClientCore http, String baseUrl, String id, String publicBaseUrl) {
    this(
        ResourceContext.single(http, baseUrl, ApiPaths.KEY_VALUE_STORES, id)
            .withPublicOrigin(publicBaseUrl));
  }

  private KeyValueStoreClient(ResourceContext ctx) {
    this.ctx = ctx;
  }

  /**
   * Creates a client for a run's default key-value store (nested path only, no ID).
   *
   * @deprecated Internal factory that takes a type outside the public API; obtain clients from the
   *     parent client instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public static KeyValueStoreClient nested(HttpClientCore http, String base, String subPath) {
    return nested(http, base, subPath, null);
  }

  /**
   * As {@link #nested(HttpClientCore, String, String)} but inheriting parent query params.
   *
   * @deprecated Internal factory that takes a type outside the public API; obtain clients from the
   *     parent client instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public static KeyValueStoreClient nested(
      HttpClientCore http, String base, String subPath, QueryParams inherited) {
    return new KeyValueStoreClient(
        ResourceContext.nestedCollection(http, base, subPath, inherited));
  }

  /**
   * Fetches the store metadata, or empty if it does not exist.
   *
   * <p>On a client reached through a run/task without an explicit store id (e.g. {@code
   * run.keyValueStore()}), a 404 is ambiguous between "the run is gone" and "the run has no store",
   * so it throws {@link com.apify.client.http.NotFoundError} instead of resolving to empty.
   */
  public CompletableFuture<Optional<KeyValueStore>> get() {
    return ctx.getResourceUnlessAmbiguous("", new QueryParams(), KeyValueStore.class);
  }

  /** Updates the store metadata (e.g. name) and returns the updated object. */
  public CompletableFuture<KeyValueStore> update(Object newFields) {
    return ctx.updateResource("", newFields, KeyValueStore.class, Timeout.LONG);
  }

  /**
   * Deletes the store. See {@link #get()} for why a client without an explicit store id throws on a
   * 404 instead of treating it as a no-op.
   */
  public CompletableFuture<Void> delete() {
    return ctx.deleteResourceUnlessAmbiguous("");
  }

  /** Lists the keys stored in this key-value store. */
  public CompletableFuture<KeyValueStoreKeysPage> listKeys(ListKeysOptions options) {
    QueryParams params = new QueryParams();
    options.apply(params);
    return ctx.getResourceRequired("keys", params, KeyValueStoreKeysPage.class, Timeout.MEDIUM);
  }

  /**
   * Returns a lazy, backpressure-aware publisher over this store's keys, fetching pages on demand
   * via the cursor-based ({@code exclusiveStartKey}) listing endpoint. The options' {@code limit}
   * caps the total number of keys yielded ({@code null} or non-positive = all); any {@code
   * exclusiveStartKey} sets the starting point. The per-request page size is left to the server
   * (bounded by any {@code limit} cap); use {@link #iterateKeys(ListKeysOptions, Long)} to set it
   * explicitly.
   */
  public Flow.Publisher<KeyValueStoreKey> iterateKeys(ListKeysOptions options) {
    return iterateKeys(options, null);
  }

  /**
   * As {@link #iterateKeys(ListKeysOptions)}, but {@code chunkSize} sets the per-request page size
   * ({@code null} = server default). Provided for consistency with the collection {@code iterate}
   * helpers; key listing is cursor-based, so the options' {@code limit} remains a total-items cap.
   */
  public Flow.Publisher<KeyValueStoreKey> iterateKeys(ListKeysOptions options, Long chunkSize) {
    return new KeysPublisher(options != null ? options : new ListKeysOptions(), chunkSize);
  }

  /**
   * Publishes the store's keys page by page through the cursor-based ({@code exclusiveStartKey})
   * listing, as the subscriber signals demand. Like {@link
   * com.apify.client.internal.AsyncPaginatedPublisher}, it supports a single subscriber.
   */
  private final class KeysPublisher implements Flow.Publisher<KeyValueStoreKey> {
    private final Long chunkSize;
    private final QueryParams filters;
    private final String initialCursor;
    private final Long initialRemaining;
    private final AtomicBoolean subscribed = new AtomicBoolean();

    KeysPublisher(ListKeysOptions options, Long chunkSize) {
      this.chunkSize = chunkSize != null && chunkSize > 0 ? chunkSize : null;
      this.initialCursor = options.exclusiveStartKeyValue();
      Long limit = options.limitValue();
      this.initialRemaining = limit != null && limit > 0 ? limit : null;
      this.filters = new QueryParams();
      options.applyFilters(this.filters);
    }

    @Override
    public void subscribe(Flow.Subscriber<? super KeyValueStoreKey> subscriber) {
      if (!subscribed.compareAndSet(false, true)) {
        subscriber.onSubscribe(
            new Flow.Subscription() {
              @Override
              public void request(long n) {}

              @Override
              public void cancel() {}
            });
        subscriber.onError(
            new IllegalStateException(
                "This publisher supports only a single subscriber (already subscribed)"));
        return;
      }
      subscriber.onSubscribe(new Session(subscriber));
    }

    private final class Session implements Flow.Subscription {
      private final Flow.Subscriber<? super KeyValueStoreKey> subscriber;
      private final AtomicLong requested = new AtomicLong();
      private final AtomicBoolean draining = new AtomicBoolean();
      private final AtomicBoolean cancelled = new AtomicBoolean();
      private volatile CompletableFuture<?> inFlight;
      private final AtomicBoolean terminated = new AtomicBoolean();

      // Only touched from within the draining-guarded section; see AsyncPaginatedPublisher.Session.
      private List<KeyValueStoreKey> buffer = List.of();
      private int pos;
      private String cursor;
      private Long remaining;
      private boolean exhausted;

      Session(Flow.Subscriber<? super KeyValueStoreKey> subscriber) {
        this.subscriber = subscriber;
        this.cursor = initialCursor;
        this.remaining = initialRemaining;
      }

      @Override
      public void request(long n) {
        if (n <= 0) {
          if (terminated.compareAndSet(false, true)) {
            subscriber.onError(
                new IllegalArgumentException(
                    "Reactive Streams violation: requested amount must be positive, was " + n));
          }
          return;
        }
        requested.updateAndGet(current -> current + n < 0 ? Long.MAX_VALUE : current + n);
        drain();
      }

      @Override
      public void cancel() {
        cancelled.set(true);
        CompletableFuture<?> fetch = inFlight;
        if (fetch != null) {
          fetch.cancel(true);
        }
      }

      private void drain() {
        if (draining.compareAndSet(false, true)) {
          drainLoop();
        }
      }

      private void drainLoop() {
        while (!cancelled.get() && requested.get() > 0 && pos < buffer.size()) {
          KeyValueStoreKey item = buffer.get(pos++);
          requested.decrementAndGet();
          subscriber.onNext(item);
        }
        if (cancelled.get()) {
          draining.set(false);
          return;
        }
        if (pos < buffer.size()) {
          draining.set(false);
          if (requested.get() > 0 && pos < buffer.size()) {
            drain();
          }
          return;
        }
        if (exhausted) {
          if (terminated.compareAndSet(false, true)) {
            subscriber.onComplete();
          }
          draining.set(false);
          return;
        }
        fetchPage();
      }

      private void fetchPage() {
        QueryParams params = new QueryParams();
        // Request the smaller of the remaining cap and the page size, so the last page never
        // overshoots the caller's total cap; a null limit lets the server choose its default page.
        Long pageLimit = remaining;
        if (chunkSize != null && (pageLimit == null || chunkSize < pageLimit)) {
          pageLimit = chunkSize;
        }
        params.addLong("limit", pageLimit);
        params.addString("exclusiveStartKey", cursor);
        params.extend(filters);
        CompletableFuture<KeyValueStoreKeysPage> fetch =
            ctx.getResourceRequired("keys", params, KeyValueStoreKeysPage.class, Timeout.MEDIUM);
        inFlight = fetch;
        fetch.whenComplete(
            (page, error) -> {
              if (cancelled.get()) {
                draining.set(false);
                return;
              }
              if (error != null) {
                if (terminated.compareAndSet(false, true)) {
                  subscriber.onError(HttpClientCore.unwrapCompletion(error));
                }
                draining.set(false);
                return;
              }
              applyPage(page);
              drainLoop();
            });
      }

      private void applyPage(KeyValueStoreKeysPage page) {
        buffer = page.getItems();
        pos = 0;
        cursor = page.getNextExclusiveStartKey();
        boolean truncated = page.isTruncated();
        if (remaining != null) {
          // Defensively trim the last page to the cap in case the server returned more than
          // requested.
          if (buffer.size() > remaining) {
            buffer = buffer.subList(0, remaining.intValue());
          }
          remaining -= buffer.size();
        }
        // Stop when the API reports the listing is not truncated (no more keys), there is no next
        // cursor, the page is empty, or the total cap is reached.
        if (!truncated
            || cursor == null
            || cursor.isEmpty()
            || buffer.isEmpty()
            || (remaining != null && remaining <= 0)) {
          exhausted = true;
        }
      }
    }
  }

  /** Reports whether a record with the given key exists. */
  public CompletableFuture<Boolean> recordExists(String key) {
    return ctx.headExists(
        "records/" + ResourceContext.encodePathSegment(key), new QueryParams(), Timeout.LONG);
  }

  /**
   * Fetches a record by key, or empty if it does not exist. The record is requested as an
   * attachment, so the API returns the raw bytes instead of redirecting.
   */
  public CompletableFuture<Optional<KeyValueStoreRecord>> getRecord(String key) {
    return getRecord(key, new GetRecordOptions().attachment(true));
  }

  /** Fetches a record with explicit options (attachment, signature). */
  public CompletableFuture<Optional<KeyValueStoreRecord>> getRecord(
      String key, GetRecordOptions options) {
    QueryParams params = new QueryParams();
    options.apply(params);
    return ctx.getRaw("records/" + ResourceContext.encodePathSegment(key), params, Timeout.LONG)
        .thenApply(
            resp -> {
              if (resp == null) {
                return Optional.empty();
              }
              String contentType = resp.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse(null);
              return Optional.of(new KeyValueStoreRecord(key, resp.body(), contentType));
            });
  }

  /**
   * As {@link #getRecord(String)}, but completes with the record's body as a live {@link
   * InputStream} instead of buffering it, so a large record can be processed in chunks or passed on
   * to {@link #setRecord(String, InputStream, String)} without being held in memory. Completes with
   * empty if the record does not exist. The caller closes the returned record, or reads its stream
   * to the end. The request is retried like any other, until the response headers arrive; an error
   * status that is not retried, or the last one once the retries run out, is thrown as an {@link
   * com.apify.client.http.ApifyApiException}. A failure while reading the body is not retried.
   */
  public CompletableFuture<Optional<KeyValueStoreRecordStream>> getRecordStream(String key) {
    return getRecordStream(key, new GetRecordOptions().attachment(true));
  }

  /** As {@link #getRecordStream(String)}, with explicit options (attachment, signature). */
  public CompletableFuture<Optional<KeyValueStoreRecordStream>> getRecordStream(
      String key, GetRecordOptions options) {
    QueryParams params = new QueryParams();
    options.apply(params);
    return ctx.getStream("records/" + ResourceContext.encodePathSegment(key), params)
        .thenApply(
            resp -> {
              if (resp == null) {
                return Optional.empty();
              }
              String contentType = resp.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse(null);
              return Optional.of(new KeyValueStoreRecordStream(key, resp.body(), contentType));
            });
  }

  /** Stores a record with raw bytes and the given content type. */
  public CompletableFuture<Void> setRecord(String key, byte[] value, String contentType) {
    return setRecord(key, value, contentType, new SetRecordOptions());
  }

  /**
   * Stores a record with raw bytes and the given content type, honoring the given write options
   * ({@code timeoutSecs}, {@code doNotRetryTimeouts}, {@code contentEncoding}).
   *
   * @throws IllegalArgumentException if {@code options.contentEncoding()} is set but blank
   */
  public CompletableFuture<Void> setRecord(
      String key, byte[] value, String contentType, SetRecordOptions options) {
    return ctx.putRaw(
        "records/" + ResourceContext.encodePathSegment(key),
        new QueryParams(),
        value,
        contentType,
        contentEncodingHeader(options),
        timeoutOf(options),
        options.doNotRetryTimeoutsValue());
  }

  /**
   * The {@code Content-Encoding} header of a record upload, or {@code null} for none. The trimmed
   * value is validated and sent.
   */
  private static Map<String, String> contentEncodingHeader(SetRecordOptions options) {
    String contentEncoding = options.contentEncodingValue();
    if (contentEncoding == null) {
      return null;
    }
    contentEncoding = contentEncoding.trim();
    if (contentEncoding.isEmpty()) {
      throw new IllegalArgumentException("contentEncoding must not be blank");
    }
    return Map.of(HttpHeaders.CONTENT_ENCODING, contentEncoding);
  }

  /** The timeout of a record upload: the option, or the long tier. */
  private static Timeout timeoutOf(SetRecordOptions options) {
    return options.timeoutValue() != null ? options.timeoutValue() : Timeout.LONG;
  }

  /**
   * Stores a record whose bytes are read from {@code value}, never held in memory whole, so a large
   * file can be uploaded. The stream is closed when the call completes. It can be read once, so the
   * upload is sent once: it is not retried on failure, compressed, or sent again to follow a
   * redirect. To upload a file with retries, read it into a {@code byte[]} and use {@link
   * #setRecord(String, byte[], String)} instead.
   */
  public CompletableFuture<Void> setRecord(String key, InputStream value, String contentType) {
    return setRecord(key, value, contentType, new SetRecordOptions());
  }

  /**
   * As {@link #setRecord(String, InputStream, String)}, honoring the given write options ({@code
   * timeoutSecs} and {@code contentEncoding}; {@code doNotRetryTimeouts} has no effect, since a
   * stream is never retried).
   *
   * @throws IllegalArgumentException if {@code options.contentEncoding()} is set but blank
   */
  public CompletableFuture<Void> setRecord(
      String key, InputStream value, String contentType, SetRecordOptions options) {
    return ctx.putStream(
        "records/" + ResourceContext.encodePathSegment(key),
        new QueryParams(),
        value,
        contentType,
        contentEncodingHeader(options),
        timeoutOf(options));
  }

  /** Stores a record holding the JSON serialization of {@code value}. */
  public CompletableFuture<Void> setRecordJson(String key, Object value) {
    return setRecord(key, Json.toBytes(value), ResourceContext.CONTENT_TYPE_JSON_CHARSET);
  }

  /** Deletes a record by key. */
  public CompletableFuture<Void> deleteRecord(String key) {
    return ctx.deleteResource("records/" + ResourceContext.encodePathSegment(key));
  }

  /**
   * Builds a public URL for fetching the given record. It fetches the store, and if the store
   * exposes a URL-signing secret key (i.e. it is private), appends an HMAC-SHA256 signature so the
   * URL grants access without an API token. The URL is built from the configured public base URL.
   */
  public CompletableFuture<String> getRecordPublicUrl(String key) {
    QueryParams params = new QueryParams();
    return get()
        .thenApply(
            store -> {
              if (store.isPresent()) {
                String secret = Extras.extractString(store.get().getExtra(), "urlSigningSecretKey");
                if (secret != null) {
                  params.addString("signature", Signatures.createHmacSignature(secret, key));
                }
              }
              // The public URL is the resource path plus the signature. Seeded filters are not
              // carried; see docs/storages.md for the last-run caveat.
              return params.applyToUrl(
                  ctx.publicUrl("records/" + ResourceContext.encodePathSegment(key)));
            });
  }

  /**
   * Builds a public URL for listing this store's keys. As with {@link #getRecordPublicUrl}, a
   * signature is appended for private stores. {@code expiresInSecs} optionally bounds the validity
   * of a signed URL ({@code null} for non-expiring); it must be positive and at most
   * 4611686018427387. The URL grants read access to the full key list until it expires.
   *
   * @throws IllegalArgumentException before any request is sent, if {@code expiresInSecs} is not
   *     {@code null} and is not positive or exceeds that maximum
   */
  public CompletableFuture<String> createKeysPublicUrl(Long expiresInSecs) {
    return createKeysPublicUrl(new ListKeysOptions(), expiresInSecs);
  }

  /**
   * Builds a public URL for listing this store's keys, forwarding the given key-listing filters
   * ({@code limit}, {@code prefix}, {@code collection}, {@code exclusiveStartKey}) into the URL. As
   * with {@link #getRecordPublicUrl}, a signature is appended for private stores unless the caller
   * already supplied one. {@code expiresInSecs} optionally bounds the validity of a signed URL
   * ({@code null} for non-expiring); it must be positive and at most 4611686018427387.
   *
   * <p>The URL grants read access to the full key list until it expires. The signature covers only
   * the store, not {@code options}: they set the default shape of the response, and anyone holding
   * the URL can change or drop them.
   *
   * @throws IllegalArgumentException before any request is sent, if {@code expiresInSecs} is not
   *     {@code null} and is not positive or exceeds that maximum
   */
  public CompletableFuture<String> createKeysPublicUrl(
      ListKeysOptions options, Long expiresInSecs) {
    Signatures.requireValidExpiresInSecs(expiresInSecs);
    QueryParams params = new QueryParams();
    options.apply(params);
    if (options.signatureValue() != null) {
      return CompletableFuture.completedFuture(params.applyToUrl(ctx.publicUrl("keys")));
    }
    return get()
        .thenApply(
            store -> {
              if (store.isPresent()) {
                String secret = Extras.extractString(store.get().getExtra(), "urlSigningSecretKey");
                if (secret != null) {
                  params.addString(
                      "signature",
                      Signatures.signStorageContent(secret, store.get().getId(), expiresInSecs));
                }
              }
              // The public URL is the resource path, the explicit options and the signature (see
              // the last-run caveat in docs/storages.md).
              return params.applyToUrl(ctx.publicUrl("keys"));
            });
  }
}
