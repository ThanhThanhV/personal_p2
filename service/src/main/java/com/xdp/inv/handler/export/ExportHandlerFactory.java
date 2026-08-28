package com.xdp.inv.handler.export;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class ExportHandlerFactory {

    private final Map<ApplicationConstants.BusinessType, ExportHandler> handlerMap;

    public ExportHandlerFactory(List<ExportHandler> handlers) {
        this.handlerMap = new HashMap<>();
        for (ExportHandler handler : handlers) {
            if (handlerMap.containsKey(handler.getType())) {
                throw new IllegalArgumentException("---> Duplicate handler for type: " + handler.getType());
            }
            handlerMap.put(handler.getType(), handler);
        }
    }

    @Transactional
    public ExportResult exportData(RequestContext context, ExportRequest request) {
        if (request == null || ObjectUtils.isEmpty(request.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        ApplicationConstants.BusinessType type;
        try {
            type = ApplicationConstants.BusinessType.fromValue(request.getType());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.unsupported_type,
                    request.getType());
        }
        ExportHandler handler = handlerMap.get(type);
        if (ObjectUtils.isEmpty(handler)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.unsupported_type,
                    type.getValue());
        }
        return handler.process(context, request);
    }

}
