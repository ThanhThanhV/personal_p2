package com.xdp.inv.wms.request.service;

import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class WmsRequestTransitionService {

    private final List<WmsRequestWorkflowHandler> handlers;
    private final WmsRequestHeaderRepo requestHeaderRepo;

    @Transactional
    public WmsRequestHeader approve(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onApprove(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public WmsRequestHeader reject(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onReject(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public WmsRequestHeader close(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onClose(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    private WmsRequestWorkflowHandler getHandler(WmsRequestHeader header) {
        return handlers.stream()
                .filter(h -> h.supports(header))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_handler,
                        header.getCode(), header.getType()));
    }
}
