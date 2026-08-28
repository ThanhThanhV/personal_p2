package com.xdp.inv.handler.import_data;

import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.commons.lang3.ObjectUtils;

@Component
public class ImportHandlerFactory {

    private final Map<ApplicationConstants.TransactionType, ImportHandler> handlerMap;

    public ImportHandlerFactory(List<ImportHandler> handlers) {
        this.handlerMap = new HashMap<>();
        for (ImportHandler handler : handlers) {
            if (handlerMap.containsKey(handler.getType())) {
                throw new IllegalArgumentException("---> Duplicate handler for type: " + handler.getType());
            }
            handlerMap.put(handler.getType(), handler);
        }
    }

    public ImportResult importData(RequestContext context, ImportRequest request) {
        if (request == null || ObjectUtils.isEmpty(request.getType())
                || ObjectUtils.isEmpty(request.getHeaders())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (request.getHeaders().stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        ApplicationConstants.TransactionType type;
        try {
            type = ApplicationConstants.TransactionType.fromValue(request.getType());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.unsupported_type,
                    request.getType());
        }
        ImportHandler handler = handlerMap.get(type);
        if (handler == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.unsupported_type,
                    type.getValue());
        }
        return handler.importData(context, request.getHeaders());
    }

}
