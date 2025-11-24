package com.xdp.inv.event;


import io.vertx.core.json.JsonObject;

public interface MDSync {
    void process(JsonObject payload);

    String getEntity();
}
