package com.xdp.inv.handler.sync;

import com.xdp.inv.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Component
public class SyncHandlerFactory {

    private final Map<ApplicationConstants.TransactionType, SyncHandler> handlerMap;

    public SyncHandlerFactory(List<SyncHandler> handlers) {
        this.handlerMap = new HashMap<>();
        for (SyncHandler handler : handlers) {
            for (ApplicationConstants.TransactionType type : handler.getTypes()) {
                if (handlerMap.containsKey(type)) {
                    throw new IllegalArgumentException("---> Duplicate handler for type: " + type);
                }
                handlerMap.put(type, handler);
            }
        }
    }

    public SyncHandler getHandler(ApplicationConstants.TransactionType type) {
        return Optional.ofNullable(handlerMap.get(type))
                .orElseThrow(() -> new IllegalArgumentException("---> No handler found for type: " + type));
    }

}
