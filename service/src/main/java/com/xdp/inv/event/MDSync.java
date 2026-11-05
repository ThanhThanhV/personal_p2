package com.xdp.inv.event;


import io.vertx.core.json.JsonObject;

@Deprecated(forRemoval = true)
public interface MDSync {
    void process(JsonObject payload);

    String getEntity();
}
