package com.xdp.inv.wms.request.service;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.inv.repository.InvRequestHeaderRepo;
import com.xdp.inv.wms.request.handler.WmsRequestTransitionHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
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

    private final List<WmsRequestTransitionHandler> handlers;
    private final InvRequestHeaderRepo requestHeaderRepo;

    @Transactional
    public InvRequestHeader approve(RequestContext context, Long id) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        WmsRequestTransitionHandler handler = getHandler(header);
        handler.onApprove(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public InvRequestHeader reject(RequestContext context, Long id) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        WmsRequestTransitionHandler handler = getHandler(header);
        handler.onReject(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public InvRequestHeader close(RequestContext context, Long id) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        WmsRequestTransitionHandler handler = getHandler(header);
        handler.onClose(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    private WmsRequestTransitionHandler getHandler(InvRequestHeader header) {
        return handlers.stream()
                .filter(h -> h.supports(header))
                .findFirst()
                .orElseThrow(() -> new BusinessException(String.format("No transition handler found for request: %s (Type: %s, RefType: %s)", header.getCode(), header.getType(), header.getRefType())));
    }
}
