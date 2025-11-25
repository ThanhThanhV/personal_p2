package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Component
public class GrSyncHandlerFactory {

    private final Map<ApplicationConstants.TransactionType, GrSyncHandler> handlerMap;

    public GrSyncHandlerFactory(List<GrSyncHandler> handlers) {
        this.handlerMap = handlers.stream().collect(Collectors.toMap(GrSyncHandler::getType, h -> h));
    }

    public GrSyncHandler getHandler(ApplicationConstants.TransactionType type) {
        return Optional.ofNullable(handlerMap.get(type))
                .orElseThrow(() -> new IllegalArgumentException("---> No handler found for type: " + type));
    }

}
