package com.apify.client.internal;

import com.apify.client.ApifyClient;
import com.apify.client.actor.ActorClient;
import com.apify.client.actor.ActorCollectionClient;
import com.apify.client.build.BuildClient;
import com.apify.client.build.BuildCollectionClient;
import com.apify.client.dataset.DatasetClient;
import com.apify.client.dataset.DatasetCollectionClient;
import com.apify.client.keyvalue.KeyValueStoreClient;
import com.apify.client.keyvalue.KeyValueStoreCollectionClient;
import com.apify.client.log.LogClient;
import com.apify.client.requestqueue.RequestQueueClient;
import com.apify.client.requestqueue.RequestQueueCollectionClient;
import com.apify.client.run.LastRunOptions;
import com.apify.client.run.RunClient;
import com.apify.client.run.RunCollectionClient;
import com.apify.client.schedule.ScheduleClient;
import com.apify.client.schedule.ScheduleCollectionClient;
import com.apify.client.store.StoreCollectionClient;
import com.apify.client.task.TaskClient;
import com.apify.client.task.TaskCollectionClient;
import com.apify.client.user.UserClient;
import com.apify.client.webhook.NestedWebhookCollectionClient;
import com.apify.client.webhook.WebhookClient;
import com.apify.client.webhook.WebhookCollectionClient;
import com.apify.client.webhook.WebhookDispatchClient;
import com.apify.client.webhook.WebhookDispatchCollectionClient;

/**
 * The library's own way to build resource clients and apply list options.
 *
 * <p>The public constructors and factories of the resource clients take internal types, so they are
 * deprecated for removal and callers outside this package are meant to use {@link ApifyClient}
 * instead. The client itself still has to call them across packages until they are made
 * package-private in a future major version. Routing those calls through this class keeps the one
 * {@code removal} suppression in a single place, instead of spreading it over every caller.
 * Internal to the client.
 */
@SuppressWarnings("removal")
public final class Internals {
  private Internals() {}

  /** Applies all of {@code options} to {@code q}, going through the non-deprecated interface. */
  public static void apply(ListOptionsLike options, QueryParams q) {
    options.apply(q);
  }

  /** Applies the filters of {@code options} to {@code q}, through the non-deprecated interface. */
  public static void applyFilters(ListOptionsLike options, QueryParams q) {
    options.applyFilters(q);
  }

  public static ActorCollectionClient newActorCollectionClient(HttpClientCore http, String base) {
    return new ActorCollectionClient(http, base);
  }

  public static ActorClient newActorClient(
      ApifyClient root, HttpClientCore http, String base, String id) {
    return new ActorClient(root, http, base, id);
  }

  public static BuildCollectionClient newBuildCollectionClient(
      HttpClientCore http, String base, String path) {
    return new BuildCollectionClient(http, base, path);
  }

  public static BuildClient newBuildClient(HttpClientCore http, String base, String id) {
    return new BuildClient(http, base, id);
  }

  public static RunCollectionClient newRunCollectionClient(
      HttpClientCore http, String base, String path) {
    return new RunCollectionClient(http, base, path);
  }

  public static RunClient newRunClient(
      ApifyClient root, HttpClientCore http, String base, String path, String id) {
    return new RunClient(root, http, base, path, id);
  }

  public static RunClient lastRun(
      ApifyClient root, HttpClientCore http, String parentUrl, LastRunOptions options) {
    return RunClient.lastRun(root, http, parentUrl, options);
  }

  public static DatasetCollectionClient newDatasetCollectionClient(
      HttpClientCore http, String base) {
    return new DatasetCollectionClient(http, base);
  }

  public static DatasetClient newDatasetClient(
      HttpClientCore http, String base, String id, String publicBase) {
    return new DatasetClient(http, base, id, publicBase);
  }

  public static DatasetClient nestedDataset(
      HttpClientCore http, String base, String subPath, QueryParams inherited) {
    return DatasetClient.nested(http, base, subPath, inherited);
  }

  public static KeyValueStoreCollectionClient newKeyValueStoreCollectionClient(
      HttpClientCore http, String base) {
    return new KeyValueStoreCollectionClient(http, base);
  }

  public static KeyValueStoreClient newKeyValueStoreClient(
      HttpClientCore http, String base, String id, String publicBase) {
    return new KeyValueStoreClient(http, base, id, publicBase);
  }

  public static KeyValueStoreClient nestedKeyValueStore(
      HttpClientCore http, String base, String subPath, QueryParams inherited) {
    return KeyValueStoreClient.nested(http, base, subPath, inherited);
  }

  public static RequestQueueCollectionClient newRequestQueueCollectionClient(
      HttpClientCore http, String base) {
    return new RequestQueueCollectionClient(http, base);
  }

  public static RequestQueueClient newRequestQueueClient(
      HttpClientCore http, String base, String id) {
    return new RequestQueueClient(http, base, id);
  }

  public static RequestQueueClient nestedRequestQueue(
      HttpClientCore http, String base, String subPath, QueryParams inherited) {
    return RequestQueueClient.nested(http, base, subPath, inherited);
  }

  public static TaskCollectionClient newTaskCollectionClient(HttpClientCore http, String base) {
    return new TaskCollectionClient(http, base);
  }

  public static TaskClient newTaskClient(
      ApifyClient root, HttpClientCore http, String base, String id) {
    return new TaskClient(root, http, base, id);
  }

  public static ScheduleCollectionClient newScheduleCollectionClient(
      HttpClientCore http, String base) {
    return new ScheduleCollectionClient(http, base);
  }

  public static ScheduleClient newScheduleClient(HttpClientCore http, String base, String id) {
    return new ScheduleClient(http, base, id);
  }

  public static WebhookCollectionClient newWebhookCollectionClient(
      HttpClientCore http, String base) {
    return new WebhookCollectionClient(http, base);
  }

  public static WebhookClient newWebhookClient(HttpClientCore http, String base, String id) {
    return new WebhookClient(http, base, id);
  }

  public static NestedWebhookCollectionClient newNestedWebhookCollectionClient(
      HttpClientCore http, String base) {
    return new NestedWebhookCollectionClient(http, base);
  }

  public static WebhookDispatchCollectionClient newWebhookDispatchCollectionClient(
      HttpClientCore http, String base, String path) {
    return new WebhookDispatchCollectionClient(http, base, path);
  }

  public static WebhookDispatchClient newWebhookDispatchClient(
      HttpClientCore http, String base, String id) {
    return new WebhookDispatchClient(http, base, id);
  }

  public static StoreCollectionClient newStoreCollectionClient(HttpClientCore http, String base) {
    return new StoreCollectionClient(http, base);
  }

  public static LogClient newLogClient(HttpClientCore http, String base, String id) {
    return new LogClient(http, base, id);
  }

  public static LogClient nestedLog(HttpClientCore http, String base) {
    return LogClient.nested(http, base);
  }

  public static LogClient nestedLog(HttpClientCore http, String base, QueryParams inherited) {
    return LogClient.nested(http, base, inherited);
  }

  public static UserClient newUserClient(HttpClientCore http, String base, String id) {
    return new UserClient(http, base, id);
  }
}
