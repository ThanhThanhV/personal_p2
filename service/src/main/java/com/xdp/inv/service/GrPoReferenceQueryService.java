package com.xdp.inv.service;

import com.xdp.inv.dto.request.GrPoReferenceRequest;
import com.xdp.inv.dto.response.GrPoLineResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;

/** Scope luon resolve tu phieu kho; UI khong duoc tu truyen co khoa nguon. */
@Service
@RequiredArgsConstructor
public class GrPoReferenceQueryService {
    private final InvHeaderRepo localHeaders;
    private final SharedGrHeaderAPI headers;
    private final SharedGrTransactionAPI transactions;
    private final SharedRefUsagePoAPI usages;
    private final GrPoReferenceService references;
    private final ItemService items;
    private final DataSource dataSource;

    @Transactional(readOnly = true)
    public Page<GrHeaderDTO> refs(RequestContext context, GrPoReferenceRequest request, Pageable pageable) {
        checkPage(pageable);
        InvHeader receipt = resolve(context, request.getReceiptCode());
        String bound = receipt == null ? null : references.sourceCode(receipt);
        List<GrHeaderDTO> eligible = new ArrayList<>();
        if (bound != null) {
            GrHeaderDTO source = headers.getByCode(context, bound);
            if (source != null && Objects.equals(source.getStatus(), STATUS_APPROVED)
                    && !available(context, receipt, Set.of(bound), request.getSiteId()).isEmpty()) eligible.add(source);
        } else {
            int page = 0;
            List<GrHeaderDTO> candidates;
            do {
                candidates = headers.inventoryReferences(context, request.getKeyword(), request.getSiteId(), page++, 200);
                Set<String> codes = candidates.stream().map(GrHeaderDTO::getCode).collect(Collectors.toSet());
                Set<String> usable = available(context, receipt, codes, request.getSiteId()).stream()
                        .map(line -> line.source().getHeaderCode()).collect(Collectors.toSet());
                candidates.stream().filter(h -> usable.contains(h.getCode())).forEach(eligible::add);
            } while (candidates.size() == 200);
        }
        return page(eligible, pageable);
    }

    @Transactional(readOnly = true)
    public Page<GrPoLineResponse> lines(RequestContext context, GrPoReferenceRequest request, Pageable pageable) {
        checkPage(pageable);
        InvHeader receipt = resolve(context, request.getReceiptCode());
        String bound = receipt == null ? null : references.sourceCode(receipt);
        String code = request.getGrCode();
        if (code == null || code.isBlank() || "#".equals(code)) throw new BusinessException(ValidationCode.gr_po_reference_invalid);
        if (bound != null && !bound.equals(code)) throw new BusinessException(ValidationCode.gr_po_reference_scope, bound);
        return page(available(context, receipt, Set.of(code), request.getSiteId()), pageable);
    }

    private InvHeader resolve(RequestContext context, String code) {
        if (code == null || code.isBlank() || "#".equals(code.trim())) return null;
        InvHeader receipt = localHeaders.findByCompanyIdAndCode(context.getCompanyId(), code.trim())
                .orElseThrow(() -> new BusinessException(ValidationCode.inv_header_validate_not_found));
        if (!references.supports(receipt)) throw new BusinessException(ValidationCode.gr_po_reference_invalid);
        return receipt;
    }

    private List<GrPoLineResponse> available(RequestContext context, InvHeader receipt, Set<String> codes, Long siteId) {
        if (codes.isEmpty()) return List.of();
        List<GrTransactionDTO> sources = transactions.inventoryLines(context, codes);
        List<RefUsagePoDTO> official = usages.inventoryUsages(context, codes);
        Set<String> reserved = new HashSet<>();
        List<RefUsagePoDTO> drafts;
        List<RefUsagePoDTO> own;
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            drafts = references.otherDrafts(connection, context, receipt == null ? null : receipt.getId(), codes, reserved, false);
            own = receipt == null ? List.of() : references.toUsages(references.receiptLines(connection, context, receipt.getId()));
        } catch (SQLException e) {
            throw new org.springframework.dao.DataAccessResourceFailureException("GR-PO availability query failed", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
        Map<Long, ItemDTO> itemMap = items.getMapByIds(context, sources.stream().map(GrTransactionDTO::getItemId).collect(Collectors.toSet()));
        Map<Long, List<RefUsagePoDTO>> usedByLine = group(official.stream()
                .filter(u -> receipt == null || !receipt.getCode().equals(u.getTargetCode())).toList());
        Map<Long, List<RefUsagePoDTO>> draftByLine = group(drafts);
        Map<Long, List<RefUsagePoDTO>> ownByLine = group(own);
        List<GrPoLineResponse> result = new ArrayList<>();
        for (GrTransactionDTO source : sources) {
            if (reserved.contains(source.getHeaderCode()) || (siteId != null && siteId != -1L && !siteId.equals(source.getSiteId()))) continue;
            ItemDTO item = itemMap.get(source.getItemId());
            BigDecimal used = quantity(item, source, usedByLine);
            BigDecimal draft = quantity(item, source, draftByLine);
            BigDecimal ownQuantity = quantity(item, source, ownByLine);
            BigDecimal available = source.getQuantity().subtract(used).subtract(draft);
            if (available.signum() > 0) result.add(new GrPoLineResponse(source, used, draft, ownQuantity, available));
        }
        return result;
    }

    private Map<Long, List<RefUsagePoDTO>> group(List<RefUsagePoDTO> refs) {
        return refs.stream().collect(Collectors.groupingBy(RefUsagePoDTO::getSourceTransId));
    }

    private BigDecimal quantity(ItemDTO item, GrTransactionDTO source, Map<Long, List<RefUsagePoDTO>> refs) {
        BigDecimal total = BigDecimal.ZERO;
        for (RefUsagePoDTO ref : refs.getOrDefault(source.getId(), List.of())) {
            BigDecimal converted = Objects.equals(source.getUnit(), ref.getUnit()) ? ref.getQuantity()
                    : UnitConverter.convertAll(item, ref.getUnit(), ref.getQuantity()).get(source.getUnit());
            if (converted == null) throw new BusinessException(ValidationCode.transaction_validate_not_found_quantity_exchange);
            total = total.add(converted);
        }
        return total;
    }

    private void checkPage(Pageable pageable) {
        if (pageable.isUnpaged() || pageable.getPageSize() > 200) throw new BusinessException(ValidationCode.invalid_request);
    }

    private <T> Page<T> page(List<T> rows, Pageable pageable) {
        int from = (int) Math.min(pageable.getOffset(), rows.size());
        return new PageImpl<>(rows.subList(from, Math.min(from + pageable.getPageSize(), rows.size())), pageable, rows.size());
    }
}
