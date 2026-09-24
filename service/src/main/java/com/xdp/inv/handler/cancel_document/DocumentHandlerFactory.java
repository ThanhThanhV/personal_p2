package com.xdp.inv.handler.cancel_document;

import com.xdp.inv.handler.cancel_document.process.AbstractDocumentHandlerV2;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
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
                // Chi handler V2 duoc phep tham gia runtime cancel document.
                .filter(AbstractDocumentHandlerV2.class::isInstance)
                .collect(Collectors.toMap(
                        h -> h.getType().toUpperCase(),
                        Function.identity(),
                        (first, duplicate) -> {
                            throw new IllegalStateException(
                                    "Trung handler cancel document V2: " + first.getType());
                        }
                ));
    }

    public DocumentHandler get(String type) {
        if (type == null || type.isBlank()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        DocumentHandler handler = handlerMap.get(type.toUpperCase());
        if (handler == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.unsupported_type,
                    type);
        }
        return handler;
    }

}
