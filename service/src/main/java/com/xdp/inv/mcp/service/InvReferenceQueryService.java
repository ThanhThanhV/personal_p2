package com.xdp.inv.mcp.service;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatDocument.Execution;
import com.xdp.inv.mcp.dto.InvChatDocument.Summary;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvChatReference;
import com.xdp.inv.mcp.dto.InvChatReference.Receipt;
import com.xdp.inv.mcp.repository.InvReferenceQueryRepository;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvMfeLinkBuilder;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.utils.InvDocumentUtils;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Adapter chỉ đọc cho câu hỏi một GR đã phát sinh phiếu Kho nào, không retry/sync hoặc tính số dư PO.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvReferenceQueryService {
    private final InvQueryScope scopes;
    private final InvReferenceQueryRepository references;
    private final InvMfeLinkBuilder links;

    @Transactional(readOnly = true)
    public InvChatReference receipts(RequestContext context, Set<String> siteCodes, Set<String> warehouseCodes,
                                     String grCode, Integer page, Integer size) {
        String code = InvToolInputUtils.code(grCode);
        PageRequest paging = InvToolInputUtils.page(page, size);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        Page<InvHeader> result = references.receipts(context.getCompanyId(), code, scope.siteIds(),
                scope.warehouseIds().isEmpty() ? Set.of(0L) : scope.warehouseIds(),
                scope.warehouseIds().isEmpty(), paging);
        return new InvChatReference(context.getRequestTime(), code, scope.siteCodes(), scope.warehouseCodes(),
                InvChatPage.of(result.getContent().stream().map(header -> new Receipt(
                                new Summary(header.getCode(), header.getTransaction(), header.getTransType(),
                                        header.getDocumentNo(), header.getDocumentDate(), header.getTransDate(),
                                        header.getStatus(),
                                        links.build(header.getTransaction(), header.getId(), header.getCode())),
                                new Execution(InvDocumentUtils.postingState(header), Boolean.TRUE.equals(header.getCanceled()),
                                        header.getRequestSourceType()))).toList(),
                        result.getNumber(), result.getSize(), result.getTotalElements()));
    }
}
