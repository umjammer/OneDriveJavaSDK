/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package de.tuberlin.onedrivesdk.common;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Map;

import com.google.gson.Gson;
import de.tuberlin.onedrivesdk.OneDriveException;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static java.lang.System.getLogger;


/**
 * Monitors an asynchronous copy (a long-running action) until it finishes.
 * <p>
 * the monitor url is pre-authenticated, so the token is not sent to it.
 * redirects are not followed, a "303 See Other" points to the new item and is returned to the caller.
 * every response that is not a progress report ends the monitoring, so it never loops forever.
 * <ul>
 * <li>202 w/ a status: in progress (a "failed" status is an error)</li>
 * <li>303: completed, {@link Result#location} is the new item url</li>
 * <li>200 w/ "status": "completed": completed, {@link Result#resourceId} is the new item id</li>
 * <li>200 w/ "id" but w/o "status": completed, {@link Result#itemJson} is the new item</li>
 * <li>429, 503: retried until the timeout</li>
 * <li>others: error</li>
 * </ul>
 *
 * @see "https://learn.microsoft.com/en-us/onedrive/developer/rest-api/concepts/long-running-actions"
 */
class CopyMonitor {

    private static final Logger logger = getLogger(CopyMonitor.class.getName());

    /** max time to monitor in milliseconds, system property "de.tuberlin.onedrivesdk.copyTimeout" in seconds */
    static final long DEFAULT_TIMEOUT = Long.getLong("de.tuberlin.onedrivesdk.copyTimeout", 60 * 60) * 1000;

    /** initial interval in milliseconds */
    private static final long MIN_INTERVAL = 250;

    /** max interval in milliseconds */
    private static final long MAX_INTERVAL = 8000;

    /** the result of the copy, only one of them is set */
    static class Result {
        /** the url of the new item (303) */
        String location;
        /** the id of the new item (200 w/ status) */
        String resourceId;
        /** the new item (200 w/o status) */
        String itemJson;
        @Override public String toString() {
            return "Result{location=" + location + ", resourceId=" + resourceId + ", itemJson=" + (itemJson != null) + "}";
        }
    }

    private final OkHttpClient client;
    private final Gson gson = new Gson();
    private final long timeout;
    private final long minInterval;

    /**
     * @param client the session client, redirects are disabled for monitoring
     */
    CopyMonitor(OkHttpClient client) {
        this(client, DEFAULT_TIMEOUT, MIN_INTERVAL);
    }

    /** for test */
    CopyMonitor(OkHttpClient client, long timeout, long minInterval) {
        this.client = client.newBuilder().followRedirects(false).followSslRedirects(false).build();
        this.timeout = timeout;
        this.minInterval = minInterval;
    }

    /**
     * @param monitorUrl the "Location" header of the "202 Accepted" response for the copy request
     * @return the result of the completed copy
     * @throws OneDriveException the copy failed, timed out or the server returned an unexpected response
     */
    Result monitor(String monitorUrl) throws IOException {
        if (monitorUrl == null) {
            throw new OneDriveException("no monitor url");
        }
        long deadline = System.currentTimeMillis() + timeout;
        long interval = minInterval;
        while (true) {
            try {
                Thread.sleep(interval);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new OneDriveException(e);
            }
            interval = Math.min(interval * 2, MAX_INTERVAL);

            Request request = new Request.Builder().url(monitorUrl).get().build();
            try (Response response = client.newCall(request).execute()) {
                int code = response.code();
                ResponseBody body = response.body();
                String json = body != null ? body.string() : "";
logger.log(Level.DEBUG, "copy monitor: " + code + ", " + json);
                Map<?, ?> status = parse(json);
                Object s = status != null ? status.get("status") : null;

                if (code == 303) {
                    Result result = new Result();
                    result.location = response.header("Location");
                    if (result.location == null) {
                        throw new OneDriveException("copy monitor: 303 w/o location");
                    }
                    return result;
                } else if (code == 200 || code == 201 || code == 202) {
                    if ("failed".equals(s) || "deleteFailed".equals(s)) {
                        throw new OneDriveException("copy failed: " + json);
                    } else if ("completed".equals(s) && status.get("resourceId") instanceof String id) {
                        Result result = new Result();
                        result.resourceId = id;
                        return result;
                    } else if (code != 202 && s == null && status != null && status.get("id") != null) {
                        Result result = new Result();
                        result.itemJson = json;
                        return result;
                    } else if (code != 202 && s == null) {
                        throw new OneDriveException("copy monitor: unexpected response: " + code + ", " + json);
                    }
                    // in progress
                } else if (code == 429 || code == 503) {
                    String retryAfter = response.header("Retry-After");
                    if (retryAfter != null && retryAfter.matches("\\d+")) {
                        interval = Math.min(Math.max(interval, Long.parseLong(retryAfter) * 1000), MAX_INTERVAL * 4);
                    }
                } else {
                    throw new OneDriveException("copy monitor: " + code + ", " + json);
                }
            }

            if (System.currentTimeMillis() > deadline) {
                throw new OneDriveException("copy monitor: timed out after " + timeout + " ms: " + monitorUrl);
            }
        }
    }

    /** @return null if not json object */
    private Map<?, ?> parse(String json) {
        try {
            return gson.fromJson(json, Map.class);
        } catch (Exception e) {
            return null;
        }
    }
}
