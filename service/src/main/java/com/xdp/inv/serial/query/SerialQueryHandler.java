package com.xdp.inv.serial.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialTransactionResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialDetailsResponse;
import com.xdp.inv.dto.response.SerialInventoryResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.LatestActiveSerialTransaction;
import com.xdp.inv.repository.SerialDetailsView;
import com.xdp.inv.repository.custom.SerialQueryCustomRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.serial.domain.SerialLifecycleStatus;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dau moi chi doc cho cac API tra cuu serial.
 * Moi truy van deu nhan company tu context de khong doc cheo du lieu tenant.
 */
@Component
@RequiredArgsConstructor
public class SerialQueryHandler {

    private final SerialRepo serialRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialQueryCustomRepo serialQueryRepository;
    private final MdInventoryCatalog mdInventoryCatalog;

    /** Tim serial theo ma, item, lot, vi tri va trang thai trong mot company. */
    @Transactional(readOnly = true)
    public Page<SerialSummaryResponse> search(
            RequestContext context,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        Page<SerialSummaryResponse> result = serialQueryRepository.search(
                context.getCompanyId(), effectiveFilter, pageable);
        enrichLifecycle(context, result.getContent());
        mdInventoryCatalog.enrichDimensions(context, result.getContent());
        return result;
    }

    /** Tim serial gan voi mot header va cac transaction cua header do. */
    @Transactional(readOnly = true)
    public Page<SerialByHeaderResponse> searchByHeader(
            RequestContext context,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        Page<SerialByHeaderResponse> result = serialQueryRepository.searchByHeader(
                context.getCompanyId(), effectiveFilter, pageable);
        mdInventoryCatalog.enrichDimensions(context, result.getContent());
        return result;
    }

    /** Xuat danh sach serial theo dung filter cua man hinh, khong chay count query. */
    @Transactional(readOnly = true)
    public List<SerialSummaryResponse> export(RequestContext context, SerialFilter filter) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        List<SerialSummaryResponse> result = serialQueryRepository.export(
                context.getCompanyId(), effectiveFilter);
        enrichLifecycle(context, result);
        mdInventoryCatalog.enrichDimensions(context, result);
        return result;
    }

    /** Xuat lich su serial theo chung tu va giu nguyen bo loc tim kiem. */
    @Transactional(readOnly = true)
    public List<SerialByHeaderResponse> exportByHeader(
            RequestContext context,
            SerialFilter filter
    ) {
        SerialFilter effectiveFilter = filter != null ? filter : new SerialFilter();
        List<SerialByHeaderResponse> result = serialQueryRepository.exportByHeader(context.getCompanyId(), effectiveFilter);
        mdInventoryCatalog.enrichDimensions(context, result);
        return result;
    }

    /** Tra master, ton hien tai va toan bo history cua mot serial. */
    @Transactional(readOnly = true)
    public SerialDetailsResponse details(RequestContext context, Long serialId) {
        SerialDetailsView details = serialRepository
                .findDetailsView(context.getCompanyId(), serialId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.serial_validate_query_master_not_found,
                        serialId));
        SerialInventoryResponse inventory = toInventory(context, details);
        List<SerialTransactionResponse> transactionSerials = serialTransactionRepository
                .getTransactionBySerialId(context.getCompanyId(), serialId);
        // Một lần gom ID cho master, tồn hiện tại và toàn bộ lịch sử hai chiều.
        InventoryDimensionDTO master = InventoryDimensionDTO.builder().itemId(details.getItemId()).build();
        List<InventoryDimensionDTO> dimensions = new ArrayList<>(transactionSerials);
        dimensions.add(master);
        if (inventory != null) {
            dimensions.add(inventory);
        }
        mdInventoryCatalog.enrichDimensions(context, dimensions);
        boolean reserved = transactionSerials.stream().anyMatch(this::isOutboundDraft);
        String latestActiveTransaction = transactionSerials.stream()
                .filter(history -> ApplicationConstants.SerialState.ACTIVE.getValue()
                        .equals(history.getHistoryState()))
                .filter(history -> history.getTransaction() != null)
                .map(SerialTransactionResponse::getTransaction)
                .findFirst()
                .orElse(null);
        SerialLifecycleStatus lifecycleStatus = SerialLifecycleResolver.resolve(
                details.getMasterState(), details.getSourceTransactionId(), inventory != null,
                reserved, latestActiveTransaction);
        return SerialDetailsResponse.builder()
                .serialId(details.getSerialId())
                .serialCode(details.getSerialCode())
                .supplierSerialCode(details.getSupplierSerialCode())
                .itemId(details.getItemId())
                .itemCode(master.getItemCode())
                .itemName(master.getItemName())
                .sourceType(details.getSourceType())
                .masterState(details.getMasterState())
                .lifecycleStatus(lifecycleStatus.name())
                .inStock(inventory != null)
                .reserved(reserved)
                .dataValid(lifecycleStatus != SerialLifecycleStatus.INCONSISTENT)
                .inventory(inventory)
                .transactionSerials(transactionSerials)
                .build();
    }

    /** Map projection cung query sang contract ton hien tai; khong truy van bo sung. */
    private SerialInventoryResponse toInventory(
            RequestContext context,
            SerialDetailsView details
    ) {
        if (details.getInventoryId() == null) {
            return null;
        }
        return SerialInventoryResponse.builder()
                .id(details.getInventoryId())
                .companyId(context.getCompanyId())
                .serialId(details.getSerialId())
                .itemId(details.getItemId())
                .itemCode(details.getItemCode())
                .itemName(details.getItemName())
                .lotId(details.getLotId())
                .lotCode(details.getLotCode())
                .siteId(details.getSiteId())
                .siteCode(details.getSiteCode())
                .siteName(details.getSiteName())
                .warehouseId(details.getWarehouseId())
                .warehouseCode(details.getWarehouseCode())
                .warehouseName(details.getWarehouseName())
                .locationId(details.getLocationId())
                .locationCode(details.getLocationCode())
                .locationName(details.getLocationName())
                .state(details.getInventoryState())
                .quantity(details.getQuantity())
                .build();
    }

    private void enrichLifecycle(
            RequestContext context,
            List<SerialSummaryResponse> serials
    ) {
        if (serials.isEmpty()) {
            return;
        }
        Set<Long> serialIds = serials.stream()
                .map(SerialSummaryResponse::getId)
                .collect(Collectors.toSet());
        Map<Long, LatestActiveSerialTransaction> latestBySerial =
                serialTransactionRepository.findLatestActiveBySerialIds(
                                context.getCompanyId(), serialIds,
                                ApplicationConstants.SerialState.ACTIVE.getValue())
                        .stream().collect(Collectors.toMap(
                                LatestActiveSerialTransaction::getSerialId,
                                Function.identity()));
        for (SerialSummaryResponse serial : serials) {
            LatestActiveSerialTransaction latest = latestBySerial.get(serial.getId());
            SerialLifecycleStatus lifecycle = SerialLifecycleResolver.resolve(
                    serial.getState(), serial.getSourceTransactionId(),
                    Boolean.TRUE.equals(serial.getInStock()),
                    Boolean.TRUE.equals(serial.getReserved()),
                    latest != null ? latest.getTransaction() : null);
            serial.setLifecycleStatus(lifecycle.name());
        }
    }

    private boolean isOutboundDraft(SerialTransactionResponse history) {
        return ApplicationConstants.SerialState.DRAFT.getValue().equals(history.getHistoryState())
                && (isOutboundMovement(history)
                || ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equals(history.getTransaction()));
    }

    private boolean isOutboundMovement(SerialTransactionResponse history) {
        String transaction = history.getTransaction();
        return ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction);
    }
}
