package com.planmyevtrip.live;

import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;

/** One class per live source. Calling, caching, back-off and expiry are handled by {@link LiveFeed}. */
public interface LiveAdapter {
    record Plug(String type, LiveStatus status) {}

    record Reading(LiveStatus status, List<Plug> plugs) {}

    /** Must equal the source's name in data/sources.json. */
    String sourceName();

    default HttpRequest.Builder prepare(HttpRequest.Builder request) {
        return request.GET();
    }

    /** Charger id to reading. Must throw if the answer does not have the expected shape. */
    Map<String, Reading> parse(byte[] body);
}
