package com.xdp.inv.service;

import com.xdp.inv.dto.projection.InvReceiptDetailProjection;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.request.ActualReceiptQuantityRequest;
import com.xdp.inv.dto.response.ActualReceiptQuantityResponse;
import com.xdp.inv.dto.request.InvReceiptForInvoiceSearch;
import org.springframework.beans.factory.annotation.Value;
import com.xdp.inv.dto.request.InvRefUsageRequestDTO;
import com.xdp.inv.dto.response.InvReceiptForInvoiceDTO;
import com.xdp.inv.dto.response.InvReceiptTransactionDTO;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.RefUsage;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvReceiptReferenceService {

    final InvHeaderRepo invHeaderRepo;
    final InvTransactionRepo invTransactionRepo;
    final RefUsageRepo refUsageRepo;
    final MdInventoryCatalog mdCatalog;


    private static final BigDecimal EPSILON = new BigDecimal("0.0001");

    @Transactional(readOnly = true)
    public List<InvReceiptForInvoiceDTO> searchForInvoice(RequestContext context, InvReceiptForInvoiceSearch search) {
        Long companyId = context.getCompanyId();

        boolean hasCodes = search.getCodes() != null && !search.getCodes().isEmpty();
        Set<String> codes = hasCodes ? search.getCodes() : Collections.emptySet();

        String keyword = search.getKeyword() != null ? search.getKeyword().trim() : "";
        boolean hasKeyword = StringUtils.isNotBlank(keyword);

        List<InvHeader> headers = invHeaderRepo.findApprovedReceiptsForInvoice(
                companyId,
                search.getFromDocumentDate(),
                search.getToDocumentDate(),
                hasCodes,
                codes,
                hasKeyword,
                keyword
        );

        if (headers.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> headerIds = headers.stream().map(InvHeader::getId).toList();
        List<InvReceiptDetailProjection> lineProjections = invTransactionRepo.findReceiptDetailsForInvoice(companyId, headerIds);

        Map<Long, List<InvReceiptTransactionDTO>> transactionsByHeaderId = new LinkedHashMap<>();

        for (InvReceiptDetailProjection p : lineProjections) {
            BigDecimal rawQty = Optional.ofNullable(p.getQuantity()).orElse(BigDecimal.ZERO);
            BigDecimal usedQty = Optional.ofNullable(p.getInvoiceUsedQuantity()).orElse(BigDecimal.ZERO);
            BigDecimal remainQty = rawQty.subtract(usedQty);
            if (remainQty.compareTo(BigDecimal.ZERO) < 0) {
                remainQty = BigDecimal.ZERO;
            }

            if (search.isRemainingStock() && remainQty.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            if (search.getPoHeaderCodes() != null && !search.getPoHeaderCodes().isEmpty()) {
                String poCode = p.getRefHeaderCode();
                if (poCode == null || !search.getPoHeaderCodes().contains(poCode)) {
                    continue;
                }
            }

            InvReceiptTransactionDTO lineDTO = InvReceiptTransactionDTO.builder()
                    .id(p.getId())
                    .headerId(p.getHeaderId())
                    .headerCode(p.getHeaderCode())
                    .itemId(p.getItemId())
                    .itemCode(p.getItemCode())
                    .itemName(p.getItemName())
                    .unit(p.getUnit())
                    .quantity(rawQty)
                    .invoiceUsedQuantity(usedQty)
                    .remainQuantity(remainQty)
                    .unitCost(p.getUnitCost())
                    .totalAmount(p.getTotalAmount())
                    .warehouseId(p.getWarehouseId())
                    .siteId(p.getSiteId())
                    .poHeaderCode(p.getRefHeaderCode())
                    .grHeaderCode(p.getHeaderCode())
                    .description(p.getDescription())
                    .isDiscountItem(p.getIsDiscountItem())
                    .build();

            transactionsByHeaderId.computeIfAbsent(p.getHeaderId(), k -> new ArrayList<>()).add(lineDTO);
        }

        List<InvReceiptForInvoiceDTO> result = new ArrayList<>();
        for (InvHeader h : headers) {
            List<InvReceiptTransactionDTO> lines = transactionsByHeaderId.get(h.getId());
            if (lines == null || lines.isEmpty()) {
                continue;
            }

            Long vendorId = h.getVendorId();
            if (vendorId == null && h.getData() != null && h.getData().containsKey("vendorId")) {
                try {
                    vendorId = Long.valueOf(String.valueOf(h.getData().get("vendorId")));
                } catch (Exception ignored) {}
            }

            if (search.getVendorId() != null) {
                if (!Objects.equals(vendorId, search.getVendorId())) {
                    continue;
                }
            }

            InvReceiptForInvoiceDTO dto = InvReceiptForInvoiceDTO.builder()
                    .id(h.getId())
                    .code(h.getCode())
                    .documentNo(h.getDocumentNo())
                    .documentDate(h.getDocumentDate())
                    .transDate(h.getTransDate())
                    .transType(h.getTransType())
                    .currency(h.getCurrency())
                    .totalAmount(h.getTotalAmount())
                    .description(h.getDescription())
                    .vendorId(vendorId)
                    .transactions(lines)
                    .build();

            result.add(dto);
        }

        mdCatalog.enrichCatalogRows(context, result.stream()
                .flatMap(header -> header.getTransactions().stream()).toList());
        return result;
    }

    @Transactional(readOnly = true)
    public List<InvReceiptForInvoiceDTO> searchIssueForInvoice(RequestContext context, InvReceiptForInvoiceSearch search) {
        Long companyId = context.getCompanyId();

        boolean hasCodes = search.getCodes() != null && !search.getCodes().isEmpty();
        Set<String> codes = hasCodes ? search.getCodes() : Collections.emptySet();

        String keyword = search.getKeyword() != null ? search.getKeyword().trim() : "";
        boolean hasKeyword = StringUtils.isNotBlank(keyword);

        List<InvHeader> headers = invHeaderRepo.findApprovedIssuesForInvoice(
                companyId,
                search.getFromDocumentDate(),
                search.getToDocumentDate(),
                hasCodes,
                codes,
                hasKeyword,
                keyword
        );

        if (headers.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> headerIds = headers.stream().map(InvHeader::getId).toList();
        List<InvReceiptDetailProjection> lineProjections = invTransactionRepo.findIssueDetailsForInvoice(companyId, headerIds);

        Map<Long, List<InvReceiptTransactionDTO>> transactionsByHeaderId = new LinkedHashMap<>();

        for (InvReceiptDetailProjection p : lineProjections) {
            BigDecimal rawQty = Optional.ofNullable(p.getQuantity()).orElse(BigDecimal.ZERO);
            BigDecimal usedQty = Optional.ofNullable(p.getInvoiceUsedQuantity()).orElse(BigDecimal.ZERO);
            BigDecimal remainQty = rawQty.subtract(usedQty);
            if (remainQty.compareTo(BigDecimal.ZERO) < 0) {
                remainQty = BigDecimal.ZERO;
            }

            if (search.isRemainingStock() && remainQty.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            if (search.getSoHeaderCodes() != null && !search.getSoHeaderCodes().isEmpty()) {
                String soCode = p.getRefHeaderCode();
                if (soCode == null || !search.getSoHeaderCodes().contains(soCode)) {
                    continue;
                }
            }

            if (search.getDoHeaderCodes() != null && !search.getDoHeaderCodes().isEmpty()) {
                String doCode = p.getRefHeaderCode();
                if (doCode == null || !search.getDoHeaderCodes().contains(doCode)) {
                    continue;
                }
            }

            InvReceiptTransactionDTO lineDTO = InvReceiptTransactionDTO.builder()
                    .id(p.getId())
                    .headerId(p.getHeaderId())
                    .headerCode(p.getHeaderCode())
                    .itemId(p.getItemId())
                    .itemCode(p.getItemCode())
                    .itemName(p.getItemName())
                    .unit(p.getUnit())
                    .quantity(rawQty)
                    .invoiceUsedQuantity(usedQty)
                    .remainQuantity(remainQty)
                    .unitCost(p.getUnitCost())
                    .totalAmount(p.getTotalAmount())
                    .warehouseId(p.getWarehouseId())
                    .siteId(p.getSiteId())
                    .poHeaderCode(p.getRefHeaderCode())
                    .grHeaderCode(p.getHeaderCode())
                    .soHeaderCode(p.getRefHeaderCode())
                    .doHeaderCode(p.getRefHeaderCode())
                    .description(p.getDescription())
                    .build();

            transactionsByHeaderId.computeIfAbsent(p.getHeaderId(), k -> new ArrayList<>()).add(lineDTO);
        }

        List<InvReceiptForInvoiceDTO> result = new ArrayList<>();
        for (InvHeader h : headers) {
            List<InvReceiptTransactionDTO> lines = transactionsByHeaderId.get(h.getId());
            if (lines == null || lines.isEmpty()) {
                continue;
            }

            Long customerId = h.getCustomerId();
            if (customerId == null && h.getData() != null && h.getData().containsKey("customerId")) {
                try {
                    customerId = Long.valueOf(String.valueOf(h.getData().get("customerId")));
                } catch (Exception ignored) {}
            }

            if (search.getCustomerId() != null) {
                if (!Objects.equals(customerId, search.getCustomerId())) {
                    continue;
                }
            }

            InvReceiptForInvoiceDTO dto = InvReceiptForInvoiceDTO.builder()
                    .id(h.getId())
                    .code(h.getCode())
                    .documentNo(h.getDocumentNo())
                    .documentDate(h.getDocumentDate())
                    .transDate(h.getTransDate())
                    .transType(h.getTransType())
                    .currency(h.getCurrency())
                    .totalAmount(h.getTotalAmount())
                    .description(h.getDescription())
                    .customerId(customerId)
                    .transactions(lines)
                    .build();

            result.add(dto);
        }

        mdCatalog.enrichCatalogRows(context, result.stream()
                .flatMap(header -> header.getTransactions().stream()).toList());
        return result;
    }

    @Transactional
    public void processSaveUsage(RequestContext context, List<InvRefUsageRequestDTO> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }

        Long companyId = context.getCompanyId();
        Instant now = Instant.now();
        String requester = context.getRequester() != null ? context.getRequester() : "system";

        Map<Long, List<InvRefUsageRequestDTO>> grouped = requests.stream()
                .filter(r -> r.getSourceLineId() != null)
                .collect(Collectors.groupingBy(InvRefUsageRequestDTO::getSourceLineId));

        if (grouped.isEmpty()) {
            return;
        }

        List<InvTransaction> transactions = invTransactionRepo.findByCompanyIdAndIdIn(companyId, grouped.keySet());
        Map<Long, InvTransaction> txMap = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));

        List<RefUsage> existingUsages = refUsageRepo.findByCompanyIdAndSourceLineIdInAndStateNot(
                companyId, grouped.keySet(), "CANCELLED");

        List<RefUsage> toSave = new ArrayList<>();

        for (Map.Entry<Long, List<InvRefUsageRequestDTO>> entry : grouped.entrySet()) {
            Long sourceLineId = entry.getKey();
            List<InvRefUsageRequestDTO> lineRequests = entry.getValue();

            InvTransaction tx = txMap.get(sourceLineId);
            if (tx == null) {
                throw new BusinessException("Không tìm thấy dòng giao dịch kho có ID: " + sourceLineId);
            }

            BigDecimal lineMaxQty = Optional.ofNullable(tx.getQuantity()).orElse(BigDecimal.ZERO);

            for (InvRefUsageRequestDTO req : lineRequests) {
                BigDecimal otherUsed = existingUsages.stream()
                        .filter(u -> Objects.equals(u.getSourceLineId(), sourceLineId))
                        .filter(u -> !(Objects.equals(u.getTargetHeaderCode(), req.getTargetHeaderCode())
                                && Objects.equals(u.getTargetLineId(), req.getTargetLineId())))
                        .map(RefUsage::getQuantity)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                BigDecimal remain = lineMaxQty.subtract(otherUsed);
                if (remain.compareTo(BigDecimal.ZERO) < 0) {
                    remain = BigDecimal.ZERO;
                }

                BigDecimal requestQty = Optional.ofNullable(req.getQuantity()).orElse(BigDecimal.ZERO);

                if (requestQty.compareTo(remain.add(EPSILON)) > 0) {
                    throw new BusinessException(
                            String.format("Dòng hàng %s thuộc phiếu %s chỉ còn số lượng %s, không đủ để lập hóa đơn %s",
                                    Optional.ofNullable(tx.getItemId()).map(String::valueOf).orElse(""),
                                    Optional.ofNullable(req.getSourceHeaderCode()).orElse(""),
                                    remain.stripTrailingZeros().toPlainString(),
                                    requestQty.stripTrailingZeros().toPlainString())
                    );
                }

                Optional<RefUsage> existingSelf = existingUsages.stream()
                        .filter(u -> Objects.equals(u.getSourceLineId(), sourceLineId)
                                && Objects.equals(u.getTargetHeaderCode(), req.getTargetHeaderCode())
                                && Objects.equals(u.getTargetLineId(), req.getTargetLineId()))
                        .findFirst();

                if (existingSelf.isPresent()) {
                    RefUsage current = existingSelf.get();
                    current.setQuantity(requestQty);
                    current.setState("EXECUTED");
                    current.setModifiedDate(now);
                    current.setUpdateBy(requester);
                    toSave.add(current);
                } else {
                    RefUsage newUsage = RefUsage.builder()
                            .id(SnowflakeId.getInstance().nextId())
                            .companyId(companyId)
                            .sourceType(StringUtils.defaultIfBlank(req.getSourceType(), "INV_GR"))
                            .sourceHeaderCode(req.getSourceHeaderCode())
                            .sourceLineId(sourceLineId)
                            .targetType(StringUtils.defaultIfBlank(req.getTargetType(), "INVOICE_AP"))
                            .targetHeaderCode(req.getTargetHeaderCode())
                            .targetLineId(req.getTargetLineId())
                            .invTransactionId(sourceLineId)
                            .itemCode(StringUtils.isNotBlank(req.getItemCode()) ? req.getItemCode() : (tx.getItemId() != null ? String.valueOf(tx.getItemId()) : ""))
                            .quantity(requestQty)
                            .state("EXECUTED")
                            .createDate(now)
                            .createBy(requester)
                            .modifiedDate(now)
                            .updateBy(requester)
                            .build();
                    toSave.add(newUsage);
                }
            }
        }

        if (!toSave.isEmpty()) {
            refUsageRepo.saveAll(toSave);
        }
    }

    @Transactional
    public void processCancelUsage(RequestContext context, List<InvRefUsageRequestDTO> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }

        Long companyId = context.getCompanyId();
        Instant now = Instant.now();
        String requester = context.getRequester() != null ? context.getRequester() : "system";

        Map<String, String> headerToTargetType = new HashMap<>();
        for (InvRefUsageRequestDTO req : requests) {
            if (StringUtils.isNotBlank(req.getTargetHeaderCode())) {
                String targetType = StringUtils.defaultIfBlank(req.getTargetType(), "INVOICE_AP");
                headerToTargetType.put(req.getTargetHeaderCode(), targetType);
            }
        }

        List<RefUsage> toUpdate = new ArrayList<>();
        for (Map.Entry<String, String> entry : headerToTargetType.entrySet()) {
            String targetHeaderCode = entry.getKey();
            String targetType = entry.getValue();
            List<RefUsage> usages = refUsageRepo.findByCompanyIdAndTargetTypeAndTargetHeaderCodeAndStateNot(
                    companyId, targetType, targetHeaderCode, "CANCELLED");
            for (RefUsage u : usages) {
                u.setState("CANCELLED");
                u.setModifiedDate(now);
                u.setUpdateBy(requester);
                toUpdate.add(u);
            }
        }

        if (!toUpdate.isEmpty()) {
            refUsageRepo.saveAll(toUpdate);
        }
    }

    @Transactional
    public void processSaveIssueUsage(RequestContext context, List<InvRefUsageRequestDTO> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }

        Long companyId = context.getCompanyId();
        Instant now = Instant.now();
        String requester = context.getRequester() != null ? context.getRequester() : "system";

        Map<Long, List<InvRefUsageRequestDTO>> grouped = requests.stream()
                .filter(r -> r.getSourceLineId() != null)
                .collect(Collectors.groupingBy(InvRefUsageRequestDTO::getSourceLineId));

        if (grouped.isEmpty()) {
            return;
        }

        List<InvTransaction> transactions = invTransactionRepo.findByCompanyIdAndIdIn(companyId, grouped.keySet());
        Map<Long, InvTransaction> txMap = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));

        List<RefUsage> existingUsages = refUsageRepo.findByCompanyIdAndSourceLineIdInAndStateNot(
                companyId, grouped.keySet(), "CANCELLED");

        List<RefUsage> toSave = new ArrayList<>();

        for (Map.Entry<Long, List<InvRefUsageRequestDTO>> entry : grouped.entrySet()) {
            Long sourceLineId = entry.getKey();
            List<InvRefUsageRequestDTO> lineRequests = entry.getValue();

            InvTransaction tx = txMap.get(sourceLineId);
            if (tx == null) {
                throw new BusinessException("Không tìm thấy dòng giao dịch kho có ID: " + sourceLineId);
            }

            BigDecimal lineMaxQty = Optional.ofNullable(tx.getQuantity()).orElse(BigDecimal.ZERO);

            for (InvRefUsageRequestDTO req : lineRequests) {
                BigDecimal otherUsed = existingUsages.stream()
                        .filter(u -> Objects.equals(u.getSourceLineId(), sourceLineId))
                        .filter(u -> !(Objects.equals(u.getTargetHeaderCode(), req.getTargetHeaderCode())
                                && Objects.equals(u.getTargetLineId(), req.getTargetLineId())))
                        .map(RefUsage::getQuantity)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                BigDecimal remain = lineMaxQty.subtract(otherUsed);
                if (remain.compareTo(BigDecimal.ZERO) < 0) {
                    remain = BigDecimal.ZERO;
                }

                BigDecimal requestQty = Optional.ofNullable(req.getQuantity()).orElse(BigDecimal.ZERO);

                if (requestQty.compareTo(remain.add(EPSILON)) > 0) {
                    throw new BusinessException(
                            String.format("Dòng hàng %s thuộc phiếu %s chỉ còn số lượng %s, không đủ để lập hóa đơn %s",
                                    Optional.ofNullable(tx.getItemId()).map(String::valueOf).orElse(""),
                                    Optional.ofNullable(req.getSourceHeaderCode()).orElse(""),
                                    remain.stripTrailingZeros().toPlainString(),
                                    requestQty.stripTrailingZeros().toPlainString())
                    );
                }

                Optional<RefUsage> existingSelf = existingUsages.stream()
                        .filter(u -> Objects.equals(u.getSourceLineId(), sourceLineId)
                                && Objects.equals(u.getTargetHeaderCode(), req.getTargetHeaderCode())
                                && Objects.equals(u.getTargetLineId(), req.getTargetLineId()))
                        .findFirst();

                if (existingSelf.isPresent()) {
                    RefUsage current = existingSelf.get();
                    current.setQuantity(requestQty);
                    current.setState("EXECUTED");
                    current.setModifiedDate(now);
                    current.setUpdateBy(requester);
                    toSave.add(current);
                } else {
                    RefUsage newUsage = RefUsage.builder()
                            .id(SnowflakeId.getInstance().nextId())
                            .companyId(companyId)
                            .sourceType(StringUtils.defaultIfBlank(req.getSourceType(), "INV_GI"))
                            .sourceHeaderCode(req.getSourceHeaderCode())
                            .sourceLineId(sourceLineId)
                            .targetType(StringUtils.defaultIfBlank(req.getTargetType(), "INVOICE_AR"))
                            .targetHeaderCode(req.getTargetHeaderCode())
                            .targetLineId(req.getTargetLineId())
                            .invTransactionId(sourceLineId)
                            .itemCode(StringUtils.isNotBlank(req.getItemCode()) ? req.getItemCode() : (tx.getItemId() != null ? String.valueOf(tx.getItemId()) : ""))
                            .quantity(requestQty)
                            .state("EXECUTED")
                            .createDate(now)
                            .createBy(requester)
                            .modifiedDate(now)
                            .updateBy(requester)
                            .build();
                    toSave.add(newUsage);
                }
            }
        }

        if (!toSave.isEmpty()) {
            refUsageRepo.saveAll(toSave);
        }
    }

    @Transactional
    public void processCancelIssueUsage(RequestContext context, List<InvRefUsageRequestDTO> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }

        Long companyId = context.getCompanyId();
        Instant now = Instant.now();
        String requester = context.getRequester() != null ? context.getRequester() : "system";

        Map<String, String> headerToTargetType = new HashMap<>();
        for (InvRefUsageRequestDTO req : requests) {
            if (StringUtils.isNotBlank(req.getTargetHeaderCode())) {
                String targetType = StringUtils.defaultIfBlank(req.getTargetType(), "INVOICE_AR");
                headerToTargetType.put(req.getTargetHeaderCode(), targetType);
            }
        }

        List<RefUsage> toUpdate = new ArrayList<>();
        for (Map.Entry<String, String> entry : headerToTargetType.entrySet()) {
            String targetHeaderCode = entry.getKey();
            String targetType = entry.getValue();
            List<RefUsage> usages = refUsageRepo.findByCompanyIdAndTargetTypeAndTargetHeaderCodeAndStateNot(
                    companyId, targetType, targetHeaderCode, "CANCELLED");
            for (RefUsage u : usages) {
                u.setState("CANCELLED");
                u.setModifiedDate(now);
                u.setUpdateBy(requester);
                toUpdate.add(u);
            }
        }

        if (!toUpdate.isEmpty()) {
            refUsageRepo.saveAll(toUpdate);
        }
    }

    /**
     * Tra cứu số lượng nhập kho thực tế cho các dòng hóa đơn tham chiếu INV/GR/PO.
     * Chỉ lấy từ các phiếu nhập kho đã phê duyệt (status = 1) và không phải chứng từ hủy / không bị hủy.
     */
        @Transactional(readOnly = true)
    public ActualReceiptQuantityResponse getActualReceiptQuantities(RequestContext context, ActualReceiptQuantityRequest request) {
        if (request == null) {
            return new ActualReceiptQuantityResponse();
        }

        Long companyId = context.getCompanyId();
        Map<Long, Double> invQuantities = new HashMap<>();
        Map<Long, Double> grQuantities = new HashMap<>();

        if (!CollectionUtils.isEmpty(request.getInvTransactionIds())) {
            List<com.xdp.inv.dto.projection.ActualReceiptQtyProjection> invList =
                    invTransactionRepo.findActualQuantitiesByInvTransactionIds(companyId, request.getInvTransactionIds());
            if (invList != null) {
                for (var item : invList) {
                    if (item.getId() != null && item.getQuantity() != null) {
                        invQuantities.put(item.getId(), item.getQuantity().doubleValue());
                    }
                }
            }
        }

        if (!CollectionUtils.isEmpty(request.getGrTransactionIds())) {
            List<com.xdp.inv.dto.projection.ActualReceiptQtyProjection> grList =
                    invTransactionRepo.findActualQuantitiesByGrTransactionIds(companyId, request.getGrTransactionIds());
            if (grList != null) {
                for (var item : grList) {
                    if (item.getId() != null && item.getQuantity() != null) {
                        grQuantities.put(item.getId(), item.getQuantity().doubleValue());
                    }
                }
            }
        }

        return ActualReceiptQuantityResponse.builder()
                .invQuantities(invQuantities)
                .grQuantities(grQuantities)
                .build();
    }

    @Transactional(readOnly = true)
    public Map<String, List<String>> findInvoicesByInvCodes(RequestContext context, Set<String> invCodes) {
        if (ObjectUtils.isEmpty(invCodes)) {
            return Collections.emptyMap();
        }
        List<RefUsage> list = refUsageRepo.findInvoicesBySourceHeaderCodes(
                context.getCompanyId(), "INVOICE_AP", invCodes, "CANCELLED"
        );
        Map<String, List<String>> result = new HashMap<>();
        for (RefUsage u : list) {
            if (StringUtils.isNotBlank(u.getSourceHeaderCode()) && StringUtils.isNotBlank(u.getTargetHeaderCode())) {
                result.computeIfAbsent(u.getSourceHeaderCode(), k -> new ArrayList<>()).add(u.getTargetHeaderCode());
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, List<String>> findInvCodesByInvoices(RequestContext context, Set<String> invoiceCodes) {
        if (ObjectUtils.isEmpty(invoiceCodes)) {
            return Collections.emptyMap();
        }
        List<RefUsage> list = refUsageRepo.findInvCodesByInvoiceCodes(
                context.getCompanyId(), "INVOICE_AP", invoiceCodes, "CANCELLED"
        );
        Map<String, List<String>> result = new HashMap<>();
        for (RefUsage ru : list) {
            if (StringUtils.isNotBlank(ru.getTargetHeaderCode()) && StringUtils.isNotBlank(ru.getSourceHeaderCode())) {
                result.computeIfAbsent(ru.getTargetHeaderCode(), k -> new ArrayList<>()).add(ru.getSourceHeaderCode());
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<InvReceiptTransactionDTO> getReceiptTransactionsByIds(RequestContext context, Collection<Long> ids) {
        if (CollectionUtils.isEmpty(ids)) {
            return Collections.emptyList();
        }
        List<InvReceiptDetailProjection> lineProjections = invTransactionRepo.findReceiptDetailsByIds(context.getCompanyId(), ids);
        return lineProjections.stream().map(p -> InvReceiptTransactionDTO.builder()
                .id(p.getId())
                .headerId(p.getHeaderId())
                .headerCode(p.getHeaderCode())
                .itemId(p.getItemId())
                .itemCode(p.getItemCode())
                .itemName(p.getItemName())
                .unit(p.getUnit())
                .quantity(p.getQuantity())
                .unitCost(p.getUnitCost())
                .totalAmount(p.getTotalAmount())
                .warehouseId(p.getWarehouseId())
                .siteId(p.getSiteId())
                .poHeaderCode(p.getRefHeaderCode())
                .description(p.getDescription())
                .build()
        ).toList();
    }
}
