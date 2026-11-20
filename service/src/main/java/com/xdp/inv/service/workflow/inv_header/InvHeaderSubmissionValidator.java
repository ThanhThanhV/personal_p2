package com.xdp.inv.service.workflow.inv_header;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.transaction.transfer.TransferAvailabilityDiagnostics;
import com.xdp.inv.handler.transaction.transfer.TransferPairValidator;
import com.xdp.inv.handler.transaction.transfer.TransferV2InvariantValidator;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.support.ItemExchangeConversionEngine;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.validateRequired;

/**
 * Kiểm tra dữ liệu thực tế trước gửi duyệt, tách khỏi phần đổi trạng thái và gọi workflow ngoài.
 * <p><b>Theo nhóm phiếu:</b> GR/GI cần dòng hàng và kho; Transfer cần cặp nguồn/đích và đối soát
 * dòng hàng/lô/hạch toán; ADJ dùng cấu trúc dòng phù hợp nguồn kiểm kê hoặc điều chỉnh thường.
 * Gom Item rồi kiểm hiện trạng theo batch, đồng thời kiểm nguồn nhập và phiếu đảo khi có.</p>
 * <p><b>Tồn Transfer:</b> chỉ cộng vế nguồn, quy đổi lượng của phiếu về đơn vị Item trước khi cộng
 * theo lotId; đối chiếu với available và lượng pending/hold liên quan. Hai dòng cùng một lô phải
 * được kiểm tổng, tránh từng dòng đều hợp lệ nhưng tổng phiếu vượt tồn.</p>
 * <p><b>Truy cập dữ liệu:</b> caller giữ transaction cho cursor JPA. Query tổng hợp collect thẳng
 * vào Map; try-with-resources đóng stream trước query kế tiếp và cả khi lỗi. Các vòng tính chỉ
 * tra dữ liệu đã tải, không query/API theo từng dòng. Class không ghi trạng thái hay save header.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderSubmissionValidator {

    private final LotTransactionRepo lotTransactionRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    private final WmsInboundRequestExecutionService inboundRequestExecutionService;
    private final InvHeaderDocumentReader documents;
    private final ObjectProvider<LotMasterRepo> lotMasterRepo;
    private final ObjectProvider<MdItemExchangeService> mdItemExchangeServiceProvider;
    private final ObjectProvider<InvTransactionService> invTransactionService;
    private final ObjectProvider<InvAccountingRepo> invAccountingRepo;
    private final ObjectProvider<MdInventoryCatalog> mdCatalog;
    private final ObjectProvider<DocumentHandlerFactory> documentHandlerFactory;
    private final ObjectProvider<SiteService> siteService;

    /**
     * Gom lượng vế nguồn theo lô và đơn vị chuẩn, đối chiếu pending/hold trước khi cho Transfer sang PENDING.
     */
    public void validatePendingLotAvailableForTransfer(RequestContext context, InvHeader invHeader) {
        List<LotTransaction> currentLotTransactions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeader.getId(), ApplicationConstants.STATUS_NEW
        );

        if (currentLotTransactions == null || currentLotTransactions.isEmpty()) {
            return;
        }

        // Chỉ vế nguồn cần kiểm lượng xuất; vế đích không tiêu thụ tồn của lô nguồn.
        Set<Long> lotIds = currentLotTransactions.stream()
                .filter(lt -> Objects.equals(lt.getRefType(), ApplicationConstants.TransferType.SOURCE.getValue()))
                .map(LotTransaction::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (lotIds.isEmpty()) {
            return;
        }

        // Đọc toàn bộ lô nguồn trong một query; đóng cursor trước các query tổng hợp tiếp theo.
        LotMasterRepo lotMasterRepo = this.lotMasterRepo.getObject();
        Map<Long, LotMaster> lotMasterMap;
        try (Stream<LotMaster> lotMasterStream = lotMasterRepo.findByCompanyIdAndIdInAndStatus(
                context.getCompanyId(), lotIds, ApplicationConstants.STATUS_ACTIVE)) {
            lotMasterMap = lotMasterStream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (a, b) -> a
            ));
        }

        // Hai query tổng hợp trả cursor theo batch, gom trực tiếp vào Map và đóng ngay;
        // chỉ đọc các lô của phiếu hiện tại, không nạp thêm List<Object[]> trung gian.
        Map<Long, BigDecimal> pendingQtyMap;
        try (Stream<Object[]> stream = lotTransactionRepo.streamSumPendingQuantities(
                context.getCompanyId(), lotIds, invHeader.getId())) {
            pendingQtyMap = stream.collect(Collectors.toMap(
                    row -> (Long) row[0], row -> (BigDecimal) row[1], (first, duplicate) -> first));
        }
        Map<Long, BigDecimal> requestHoldByLot;
        try (Stream<Object[]> stream = itemWarehouseAllocationRepo.streamSumActiveRemainingByLot(
                context.getCompanyId(), lotIds, ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                Set.of(ApplicationConstants.AllocationState.HOLD.name(),
                        ApplicationConstants.AllocationState.CONFIRMED.name()))) {
            requestHoldByLot = stream.collect(Collectors.toMap(
                    row -> (Long) row[0], row -> (BigDecimal) row[1], BigDecimal::add));
        }

        // 4. Cộng gộp toàn bộ vế nguồn của chính phiếu theo lô. Nếu kiểm tra từng
        // dòng riêng lẻ, hai dòng cùng lấy một lô có thể cùng vượt qua validation.
        Set<Long> sourceItemIds = currentLotTransactions.stream()
                .filter(transaction -> Objects.equals(
                        transaction.getRefType(),
                        ApplicationConstants.TransferType.SOURCE.getValue()
                ))
                .map(LotTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        MdItemExchangeService mdItemExchangeService = this.mdItemExchangeServiceProvider.getObject();
        Map<Long, ItemDTO> itemsById = mdItemExchangeService
                .loadMdItemsWithExchanges(context, sourceItemIds);

        Map<Long, BigDecimal> currentQuantityByLot = sumSourceQuantitiesByLot(
                currentLotTransactions,
                transaction -> {
                    ItemDTO item = itemsById.get(transaction.getItemId());
                    if (item == null) {
                        throw new BusinessException(ValidationCode.item_not_found_or_inactive);
                    }

                    return mdItemExchangeService.convertQuantity(
                            transaction.getItemId(),
                            transaction.getUnit(),
                            item.getUnit(),
                            Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO),
                            item
                    );
                }
        );

        Map<Long, BigDecimal> effectivePendingByLot = new HashMap<>(pendingQtyMap);
        requestHoldByLot.forEach((lotId, quantity) ->
                effectivePendingByLot.merge(lotId, quantity, BigDecimal::add));
        // Chỉ tải phiếu gây thiếu khi có lỗi; không thêm query vào đường gửi duyệt thành công.
        TransferAvailabilityDiagnostics.validateSubmission(
                context, invHeader, lotMasterMap, effectivePendingByLot,
                currentQuantityByLot, lotTransactionRepo,
                lot -> transferDetails(context, invHeader.getId()).stream()
                        .filter(row -> Objects.equals(row.getItemId(), lot.getItemId())
                                && Objects.equals(row.getSiteId(), lot.getSiteId())
                                && Objects.equals(row.getWarehouseId(), lot.getWarehouseId())
                                && Objects.equals(normalizeLocation(row.getLocationId()),
                                normalizeLocation(lot.getLocationId())))
                        .findFirst().orElse(null));
        validateAggregatedLotAvailability(
                lotMasterMap,
                effectivePendingByLot,
                currentQuantityByLot
        );
    }

    private static Long normalizeLocation(Long id) {
        return id == null || id == 0L ? null : id;
    }

    private List<InvTransactionDTO> transferDetails(RequestContext context, Long headerId) {
        try (Stream<InvTransactionDTO> rows = invTransactionRepo.findTransferByHeaderIds(
                context.getCompanyId(), Set.of(headerId), TransactionType.TRANSFER.getValue())) {
            return rows.toList();
        }
    }

    /**
     * Kiểm tổng lượng yêu cầu của mỗi lô cộng lượng pending; xử lý thuần trên Map, không query từng lô.
     */
    public static void validateAggregatedLotAvailability(
            Map<Long, LotMaster> lotMasterMap,
            Map<Long, BigDecimal> pendingQtyMap,
            Map<Long, BigDecimal> currentQtyMap
    ) {
        for (Map.Entry<Long, BigDecimal> entry : currentQtyMap.entrySet()) {
            Long lotId = entry.getKey();
            LotMaster lotMaster = lotMasterMap.get(lotId);
            if (lotMaster == null) {
                throw new BusinessException(ValidationCode.lot_transaction_validate_not_found_lot);
            }

            BigDecimal pendingQty = pendingQtyMap.getOrDefault(lotId, BigDecimal.ZERO);
            BigDecimal totalRequestedQty = pendingQty.add(entry.getValue());

            if (totalRequestedQty.compareTo(Optional.ofNullable(lotMaster.getAvailable()).orElse(BigDecimal.ZERO)) >
                    0) {
                throw new BusinessException(ValidationCode.lot_transaction_validate_insufficient_availability);
            }
        }
    }

    /**
     * Chỉ cộng vế nguồn có lotId; overload nhận quantityResolver để dùng quy đổi từ dữ liệu Item đã tải theo batch.
     */
    public static Map<Long, BigDecimal> sumSourceQuantitiesByLot(
            List<LotTransaction> transactions
    ) {
        return sumSourceQuantitiesByLot(
                transactions,
                transaction -> Optional.ofNullable(transaction.getQuantity())
                        .orElse(BigDecimal.ZERO)
        );
    }

    /**
     * Chỉ cộng vế nguồn có lotId; overload nhận quantityResolver để dùng quy đổi từ dữ liệu Item đã tải theo batch.
     */
    public static Map<Long, BigDecimal> sumSourceQuantitiesByLot(
            List<LotTransaction> transactions,
            Function<LotTransaction, BigDecimal> quantityResolver
    ) {
        return transactions.stream()
                .filter(transaction -> Objects.equals(
                        transaction.getRefType(),
                        ApplicationConstants.TransferType.SOURCE.getValue()
                ))
                .filter(transaction -> transaction.getLotId() != null)
                .collect(Collectors.toMap(
                        LotTransaction::getLotId,
                        quantityResolver,
                        BigDecimal::add
                ));
    }

    /**
     * Kiểm cấu trúc dòng theo loại chứng từ, gom Item trong các lượt đọc và kiểm hiện trạng Item một batch cuối.
     */
    public void validateTransaction(RequestContext context, InvHeader invHeader) {
        String trans = invHeader.getTransaction();
        String transType = invHeader.getTransType();
        Long cid = context.getCompanyId();
        Long headerId = invHeader.getId();
        Set<Long> itemIds = new HashSet<>();
        boolean validateQuantity = !ValidateUtils.isCancelDocument(trans, invHeader.getRefType());

        // Mỗi nhóm chứng từ có cấu trúc dòng khác nhau; gom Item để kiểm trạng thái một batch cuối.
        boolean isGRorGI =
                TransactionType.GR.name().equals(trans) ||
                        TransactionType.GI.name().equals(trans);

        boolean isTransfer = TransactionType.TRANSFER.getValue().equals(trans);

        boolean isAdj =
                TransactionType.ADJ_IN.getValue().equals(transType) ||
                        TransactionType.ADJ_OUT.getValue().equals(transType);

        // GR/GI bắt buộc có dòng hàng và đủ nhà máy/kho trước khi giữ tồn.
        if (isGRorGI) {
            List<InvTransaction> invTransactions = invTransactionService.getObject().findByHeaderId(context, headerId);
            if (ObjectUtils.isEmpty(invTransactions)) {
                throw new BusinessException(ValidationCode.inv_header_validate_required_transaction);
            }
            // Chỉ gom ID để nạp cấu hình một batch; kiểm số lượng ngay trong vòng xử lý dòng sẵn có.
            Set<Long> quantityItemIds = invTransactions.stream().map(InvTransaction::getItemId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            MdItemExchangeService mdItemExchangeService = validateQuantity ? mdItemExchangeServiceProvider.getObject() : null;
            Map<Long, ItemDTO> quantityItems = validateQuantity
                    ? mdItemExchangeService.loadMdItemsWithExchanges(context, quantityItemIds) : Map.of();
            invTransactions.forEach(tx -> {
                if (tx.getItemId() != null) {
                    itemIds.add(tx.getItemId());
                }
                if (ObjectUtils.isEmpty(tx.getItemId())
                        || ObjectUtils.isEmpty(tx.getSiteId())
                        || ObjectUtils.isEmpty(tx.getWarehouseId())) {
                    throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_code);
                }
                if (validateQuantity) {
                    ItemDTO item = quantityItems.get(tx.getItemId());
                    if (item == null) {
                        throw new BusinessException(ValidationCode.item_not_found_or_inactive);
                    }
                    String sourceUnit = tx.getUnit() == null ? item.getUnit() : tx.getUnit();
                    // Không ghi lại snapshot baseQuantity/baseUnit của giao dịch đã lưu.
                    mdItemExchangeService.convertQuantity(tx.getItemId(), sourceUnit, item.getUnit(), tx.getQuantity(), item);
                }
            });
        }

        // TRANSFER phải có đủ cặp nguồn/đích và đối soát dòng hàng, dòng lô, hạch toán.
        if (isTransfer) {
            List<InvTransaction> invTransactions = invTransactionService.getObject()
                    .findByHeaderId(context, headerId);
            if (TransactionType.TRANSFER.getValue().equals(trans)
                    && ObjectUtils.isEmpty(invTransactions)) {
                throw new BusinessException(
                        ValidationCode.inv_header_validate_required_transaction);
            }
            List<LotTransaction> transferTransactions = documents.findLotTransactions(
                    context,
                    headerId
            );
            if (transferTransactions.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.inv_header_validate_required_transaction
                );
            }

            ValidationCode pairValidation = TransferPairValidator.validateEntities(
                    transferTransactions
            );
            if (pairValidation != null) {
                throw new BusinessException(pairValidation);
            }
            if (TransactionType.TRANSFER.getValue().equals(trans)) {
                Map<Long, ItemDTO> quantityItems = loadQuantityItems(context, invTransactions.stream()
                        .map(InvTransaction::getItemId), invHeader.getTransaction(), invHeader.getRefType());
                Set<Long> transferSiteIds = new HashSet<>();
                Set<Long> transactionIds = invTransactions.stream()
                        .peek(tx -> {
                            if (tx.getSiteId() != null) {
                                transferSiteIds.add(tx.getSiteId());
                            }
                            if (tx.getToSiteId() != null) {
                                transferSiteIds.add(tx.getToSiteId());
                            }
                            if (tx.getItemId() != null) {
                                itemIds.add(tx.getItemId());
                            }
                            if (validateQuantity) {
                                validateQuantityPolicy(quantityItems, tx.getItemId(), tx.getUnit(), tx.getQuantity());
                            }
                        })
                        .map(InvTransaction::getId)
                        .collect(Collectors.toSet());
                List<InvAccounting> accountingRows;
                try (Stream<InvAccounting> stream = invAccountingRepo.getObject()
                        .getInvAccounting(cid, transactionIds)) {
                    accountingRows = stream.toList();
                }
                TransferV2InvariantValidator.validatePersisted(
                        invTransactions,
                        transferTransactions,
                        accountingRows,
                        siteService.getObject().findMapByIds(context, transferSiteIds),
                        transactionId -> transferDetails(context, headerId).stream()
                                .filter(row -> Objects.equals(row.getId(), transactionId))
                                .findFirst().orElse(null)
                );
            }
        }

        // Điều chỉnh từ kiểm kê dùng snapshot lô; điều chỉnh thường phải có số dòng hàng/lô tương ứng.
        if (isAdj) {
            if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(invHeader.getType())) {
                List<LotTransaction> lotTransactions;
                try (Stream<LotTransaction> stream = lotTransactionRepo.findByCompanyIdAndInvHeaderId(cid, headerId)) {
                    lotTransactions = stream.toList();
                }
                Map<Long, ItemDTO> quantityItems = loadQuantityItems(context, lotTransactions.stream()
                        .map(LotTransaction::getItemId), trans, invHeader.getRefType());
                long lotCount = lotTransactions.stream().mapToLong(tx -> {
                    if (tx.getItemId() != null) {
                        itemIds.add(tx.getItemId());
                    }
                    if (validateQuantity) {
                        validateQuantityPolicy(quantityItems, tx.getItemId(), tx.getUnit(), tx.getQuantity());
                    }
                    return 1L;
                }).sum();

                if (lotCount == 0) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_lot_transaction
                    );
                }
            } else {
                List<InvTransaction> invTransactions;
                try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(cid, headerId)) {
                    invTransactions = stream.toList();
                }
                List<LotTransaction> lotTransactions;
                try (Stream<LotTransaction> stream = lotTransactionRepo.findByCompanyIdAndInvHeaderId(cid, headerId)) {
                    lotTransactions = stream.toList();
                }
                Map<Long, ItemDTO> quantityItems = loadQuantityItems(context, Stream.concat(
                        invTransactions.stream().map(InvTransaction::getItemId),
                        lotTransactions.stream().map(LotTransaction::getItemId)), trans, invHeader.getRefType());
                long transactionCount = invTransactions.stream().mapToLong(tx -> {
                    if (tx.getItemId() != null) {
                        itemIds.add(tx.getItemId());
                    }
                    if (validateQuantity) {
                        validateQuantityPolicy(quantityItems, tx.getItemId(), tx.getUnit(), tx.getQuantity());
                    }
                    return 1L;
                }).sum();
                long lotCount = lotTransactions.stream().mapToLong(tx -> {
                    if (tx.getItemId() != null) {
                        itemIds.add(tx.getItemId());
                    }
                    if (validateQuantity) {
                        validateQuantityPolicy(quantityItems, tx.getItemId(), tx.getUnit(), tx.getQuantity());
                    }
                    return 1L;
                }).sum();

                if (transactionCount == 0) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_transaction
                    );
                }
                if (lotCount == 0) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_required_lot_transaction
                    );
                }
                if (transactionCount != lotCount) {
                    throw new BusinessException(
                            ValidationCode.inv_header_validate_not_equals_transaction
                    );
                }
            }
        }
        if (!itemIds.isEmpty()) {
            mdCatalog.getObject().validateActiveItems(context, itemIds);
        }
    }

    /**
     * Callback duyệt đọc lại policy một batch; không dùng baseQuantity để bỏ qua lượng/đơn vị người dùng nhập.
     * Chỉ chạy trong workflow PENDING → APPROVED, không tác động rebuild hoặc các lần callback đã hoàn tất.
     */
    public void validateQuantitiesForApproval(RequestContext context, InvHeaderDTO header) {
        boolean adjustment = TransactionType.ADJ_IN.getValue().equals(header.getTransaction())
                || TransactionType.ADJ_OUT.getValue().equals(header.getTransaction());
        boolean supported = adjustment || TransactionType.GR.getValue().equals(header.getTransaction())
                || TransactionType.GI.getValue().equals(header.getTransaction())
                || TransactionType.TRANSFER.getValue().equals(header.getTransaction());
        if (!supported || ValidateUtils.isCancelDocument(header.getTransaction(), header.getRefType())) {
            return;
        }
        List<InvTransaction> rows = invTransactionService.getObject().findByHeaderId(context, header.getId());
        if (rows.isEmpty() && adjustment) {
            // Điều chỉnh kiểm kê legacy có thể chỉ có dòng lô; đóng cursor trước khi nạp cấu hình Item.
            List<LotTransaction> lots;
            try (Stream<LotTransaction> stream = lotTransactionRepo.findByCompanyIdAndInvHeaderId(
                    context.getCompanyId(), header.getId())) {
                lots = stream.toList();
            }
            Map<Long, ItemDTO> items = loadQuantityItems(context, lots.stream().map(LotTransaction::getItemId),
                    header.getTransaction(), header.getRefType());
            lots.forEach(row -> validateQuantityPolicy(items, row.getItemId(), row.getUnit(), row.getQuantity()));
            return;
        }
        Map<Long, ItemDTO> items = loadQuantityItems(context, rows.stream().map(InvTransaction::getItemId),
                header.getTransaction(), header.getRefType());
        rows.forEach(row -> validateQuantityPolicy(items, row.getItemId(), row.getUnit(), row.getQuantity()));
    }

    private Map<Long, ItemDTO> loadQuantityItems(
            RequestContext context, Stream<Long> itemIds, String transaction, String refType) {
        Set<Long> ids = itemIds.filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty() || ValidateUtils.isCancelDocument(transaction, refType)) {
            return Map.of();
        }
        return mdItemExchangeServiceProvider.getObject().loadMdItemsWithExchanges(context, ids);
    }

    private void validateQuantityPolicy(Map<Long, ItemDTO> items, Long itemId, String unit, BigDecimal quantity) {
        if (quantity == null || quantity.stripTrailingZeros().scale() <= 0) {
            return;
        }
        ItemDTO item = items.get(itemId);
        if (item == null) {
            throw new BusinessException(ValidationCode.item_not_found_or_inactive);
        }
        ItemExchangeConversionEngine.validateQuantityPolicy(item, unit, quantity);
    }

    /**
     * Chỉ GR mới cần đọc DTO dòng và đối soát request nhập nguồn; cursor đóng trước khi gọi service kiểm nguồn.
     */
    public void validateInboundRequestReference(RequestContext context, InvHeader invHeader) {
        if (!Objects.equals(invHeader.getTransaction(), TransactionType.GR.getValue())) {
            return;
        }
        InvHeaderDTO headerDTO = documents.getById(context, invHeader.getId());
        List<InvTransactionDTO> transactions;
        try (Stream<InvTransactionDTO> stream = mdCatalog.getObject().readStockTransactions(context, invTransactionRepo.findStockCandidatesByHeaderId(context.getCompanyId(), invHeader.getId()), true).stream()) {
            transactions = stream.toList();
        }
        inboundRequestExecutionService.validateReference(context, headerDTO, transactions);
    }

    public void checkCancelDocument(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header) ||
                !ValidateUtils.isCancelDocument(header.getTransaction(), header.getRefType())) {
            return;
        }

        DocumentHandler handler = documentHandlerFactory.getObject().get(header.getTransaction());
        handler.checkValidate(context, header);
    }

    public void validateHeader(RequestContext context, InvHeader header) {
        validateRequired(context, header.getTransCode(), header.getTransDate(), header.getDocumentDate(),
                header.getCurrency(), header.getPeriod(), header.getInvoiceNo());
    }
}
