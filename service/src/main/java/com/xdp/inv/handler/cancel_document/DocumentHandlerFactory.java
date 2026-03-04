package com.xdp.inv.handler.cancel_document;

import com.xdp.lib.exceptions.BusinessException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class DocumentHandlerFactory {

    private final Map<String, DocumentHandler> handlerMap;

    public DocumentHandlerFactory(List<DocumentHandler> handlers) {
        this.handlerMap = handlers.stream()
                .collect(Collectors.toMap(
                        h -> h.getType().toUpperCase(),
                        Function.identity()
                ));
    }

    public DocumentHandler get(String type) {
        DocumentHandler handler = handlerMap.get(type.toUpperCase());
        if (handler == null) {
            throw new BusinessException("---> Unsupported transaction type: " + type);
        }
        return handler;
    }

}