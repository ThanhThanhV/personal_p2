package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.request.GrPoRefRequest;
import com.xdp.inv.dto.response.GrPoLineResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.PageResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.service.support.MdUnitConverter;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrInvLineDTO;
import com.xdp.scm_po.sdk.dto.GrInvRefSearch;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageImpl;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;

/**
 * Kho xac dinh scope/nhap; PO query nguon/usage va phan trang truoc khi tra du lieu.
 */
@Service
@RequiredArgsConstructor
public class GrPoRefQueryService {

    private static final int MAX_REFERENCE_PAGE_SIZE = 200;
    private static final int MAX_LINE_PAGE_SIZE = 1000;

    private final InvHeaderRepo localHeaders;
    private final SharedGrHeaderAPI headers;
    private final SharedGrTransactionAPI transactions;
    private final GrPoRefService references;
    private final MdInventoryCatalog mdCatalog;
    private final DataSource dataSource;

    @Transactional(readOnly = true)
    public Page<GrHeaderDTO> refs(RequestContext context, GrPoRefRequest request, Pageable pageable) {
        checkPage(pageable, MAX_REFERENCE_PAGE_SIZE);

        InvHeader receipt = resolve(context, request.getReceiptCode());
        String bound = receipt == null ? null : references.sourceCode(receipt);
        GrInvRefSearch search = snapshot(context, receipt, request, bound);
        PageResponse<GrHeaderDTO> result = headers.inventoryReferencePage(
                context, search, pageable.getPageNumber(), pageable.getPageSize());

        List<GrHeaderDTO> content = result.getContent();
        if (request.getVendorCode() != null && !request.getVendorCode().isBlank()) {
            String target = request.getVendorCode().trim();
            content = content.stream()
                    .filter(h -> target.equalsIgnoreCase(h.getVendorCode()))
                    .toList();
        }

        // PO da loc kha dung truoc COUNT/phan trang; kho giu nguyen content va total.
        return new PageImpl<>(content, pageable, result.getTotal());
    }

    @Transactional(readOnly = true)
    public Page<GrPoLineResponse> lines(RequestContext context, GrPoRefRequest request, Pageable pageable) {
        checkPage(pageable, MAX_LINE_PAGE_SIZE);

        InvHeader receipt = resolve(context, request.getReceiptCode());
        String bound = receipt == null ? null : references.sourceCode(receipt);
        String code = request.getGrCode() == null ? null : request.getGrCode().trim();
        if (code == null || code.isBlank() || "#".equals(code)) {
            throw new BusinessException(ValidationCode.gr_po_reference_invalid);
        }

        // Scope lay tu phieu kho da luu; client khong duoc doi sang GR khac cua phieu PO day.
        if (bound != null && !bound.equals(code)) {
            throw new BusinessException(ValidationCode.gr_po_reference_scope, bound);
        }

        GrInvRefSearch search = snapshot(context, receipt, request, code);
        PageResponse<GrInvLineDTO> result = transactions.inventoryLinePage(
                context, search, pageable.getPageNumber(), pageable.getPageSize());

        // Available da loai usage/nhap cua chinh phieu. Own chi de hien thi, khong tru lan nua.
        Map<Long, List<RefUsagePoDTO>> ownBySource = own(context, receipt).stream()
                .collect(Collectors.groupingBy(RefUsagePoDTO::getSourceTransId));
        Set<Long> convertedIds = new HashSet<>();
        Map<Long, GrTransactionDTO> sources = new HashMap<>();
        for (GrInvLineDTO line : result.getContent()) {
            GrTransactionDTO source = line.source();
            convertedIds.add(source.getItemId());
            if (source.getHeaderCode() == null || source.getHeaderCode().isBlank()) {
                source.setHeaderCode(code);
            }
            sources.put(source.getId(), source);
        }
        Map<Long, ItemDTO> itemMap = mdCatalog.itemsWithExchangesByIds(context, convertedIds);
        Map<Long, BigDecimal> receiptQuantities = references.receiptOrderQuantities(context,
                receipt == null ? null : receipt.getId(), sources, itemMap);
        List<GrPoLineResponse> rows = result.getContent().stream()
                .map(line -> new GrPoLineResponse(
                        line.source(),
                        line.usedQuantity(),
                        line.draftQuantity(),
                        ownQuantity(itemMap.get(line.source().getItemId()), line.source(),
                                ownBySource.getOrDefault(line.source().getId(), List.of())),
                        line.availableQuantity(), receiptQuantities.get(line.source().getId())))
                .toList();

        return new PageImpl<>(rows, pageable, result.getTotal());
    }

    private GrInvRefSearch snapshot(
            RequestContext context,
            InvHeader receipt,
            GrPoRefRequest request,
            String sourceCode
    ) {
        GrInvRefSearch search = new GrInvRefSearch();
        search.setReceiptCode(receipt == null ? null : receipt.getCode());
        search.setGrCode(sourceCode);
        search.setKeyword(sourceCode == null ? request.getKeyword() : null);
        search.setSiteId(request.getSiteId());

        Set<String> reserved = new HashSet<>();
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            // Chi doc nhap tai kho. PO tinh usage/available theo snapshot qua API, khong query cheo DB.
            search.setDrafts(references.otherDrafts(connection, context, receipt == null ? null : receipt.getId(),
                    sourceCode == null ? null : Set.of(sourceCode), reserved, false));
            search.setReservedCodes(reserved);
        } catch (SQLException error) {
            throw new DataAccessResourceFailureException("GR-PO draft snapshot query failed", error);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return search;
    }

    private List<RefUsagePoDTO> own(RequestContext context, InvHeader receipt) {
        if (receipt == null) {
            return List.of();
        }

        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return references.toUsages(references.receiptLines(connection, context, receipt.getId()));
        } catch (SQLException error) {
            throw new DataAccessResourceFailureException("GR-PO own quantity query failed", error);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private BigDecimal ownQuantity(ItemDTO item, GrTransactionDTO source, List<RefUsagePoDTO> own) {
        BigDecimal total = BigDecimal.ZERO;
        for (RefUsagePoDTO ref : own) {
            BigDecimal quantity = Objects.equals(ref.getUnit(), source.getUnit()) ? ref.getQuantity()
                    : MdUnitConverter.convertAll(item, ref.getUnit(), ref.getQuantity()).get(source.getUnit());
            if (quantity == null) {
                throw new BusinessException(ValidationCode.transaction_validate_not_found_quantity_exchange);
            }
            total = total.add(quantity);
        }
        return total;
    }

    private InvHeader resolve(RequestContext context, String code) {
        if (code == null || code.isBlank() || "#".equals(code.trim())) {
            return null;
        }

        InvHeader receipt = localHeaders.findByCompanyIdAndCode(context.getCompanyId(), code.trim())
                .orElseThrow(() -> new BusinessException(ValidationCode.inv_header_validate_not_found));
        if (!references.supports(receipt)) {
            throw new BusinessException(ValidationCode.gr_po_reference_invalid);
        }
        return receipt;
    }

    /**
     * Preflight cho PO thu hồi GR: đọc DB active và kiểm mã phiếu, không lọc trạng thái.
     * Transaction ghi (dù chỉ SELECT) tránh replica trễ trả rỗng và cho phép PO hủy sai.
     */
    @Transactional
    public Set<String> existingSources(Long companyId, Set<String> codes) {
        if (companyId == null || companyId <= 0 || codes == null || codes.isEmpty() || codes.size() > 200
                || codes.stream().anyMatch(code -> code == null || code.isBlank() || code.length() > 50)) {
            throw new BusinessException(MessageContext.getMessage("gr_po.migration.scope_invalid"));
        }
        // GrSyncHandler giữ nguyên mã GR làm mã phiếu Kho; dùng lại repository kiểm mã có sẵn.
        // codes đã được kiểm không null/rỗng nên không đưa IN () xuống DB.
        Set<String> normalizedCodes = codes.stream().map(String::trim).collect(Collectors.toSet());
        return localHeaders.findAllByCompanyIdAndCodeIn(companyId, normalizedCodes).stream()
                .map(InvHeader::getCode).collect(Collectors.toSet());
    }

    private void checkPage(Pageable page, int maxSize) {
        if (page.isUnpaged() || page.getPageSize() > maxSize || page.getOffset() > Integer.MAX_VALUE) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
    }
}
