package com.xdp.inv.handler.import_data.transfer;

import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.AbstractImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.transaction.transfer.TransferLotSourceResolver;
import com.xdp.inv.handler.transaction.transfer.TransferV2InvariantValidator;
import com.xdp.inv.handler.transaction.transfer.TransferV2TransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/** Import riêng cho TRANSFER V2; payload dùng InvHeaderDTO.transactions. */
@Component
public class TransferV2ImportHandler extends AbstractImportHandler {

    private final TransferV2TransactionBusiness business;
    private final TransferLotSourceResolver lotSourceResolver;

    public TransferV2ImportHandler(
            TransferV2TransactionBusiness business,
            TransferLotSourceResolver lotSourceResolver
    ) {
        this.business = business;
        this.lotSourceResolver = lotSourceResolver;
    }

    @Override
    protected void preprocessImportRecords(
            RequestContext context, List<InvHeaderDTO> headers, ImportErrors errors
    ) {
        Map<Long, List<InfoMessageDTO>> messages = new LinkedHashMap<>();
        List<InvTransactionDTO> rows = headers.stream()
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .toList();
        lotSourceResolver.resolveBatch(context, rows, true, messages);
        errors.addTransactionErrors(messages);
    }

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.TRANSFER;
    }

    @Override
    protected void validateImportStructure(InvHeaderDTO header, ImportErrors errors) {
        if (ObjectUtils.isNotEmpty(header.getLotTransactions())) {
            errors.addHeader(
                    header.getCheckId(),
                    "lotTransactions",
                    ApplicationConstants.ValidationCode.inv_header_validate_legacy_transfer_not_supported
            );
        }
    }

    @Override
    protected boolean supportsImportTransaction(String transactionType) {
        if (transactionType == null) return false;
        String normalized = transactionType.toUpperCase();
        return ApplicationConstants.TransactionType.TRANSFER.getValue().equals(normalized)
                || normalized.startsWith(ApplicationConstants.TransactionType.INV_TRN.name())
                || normalized.startsWith(ApplicationConstants.TransactionType.INV_TRN.getValue());
    }

    @Override
    protected String resolveImportTransaction(String transType) {
        // INV_TRN/INV-TRN chỉ là mã cấu hình Master Data, route nghiệp vụ luôn là TRANSFER.
        return ApplicationConstants.TransactionType.TRANSFER.getValue();
    }

    @Override
    protected void enrichReferences(
            RequestContext context,
            List<InvHeaderDTO> headers,
            IdCollector ignored,
            RefTransactionResponse response
    ) {
        List<InvTransactionDTO> lines = headers.stream()
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .toList();

        Set<String> locationCodes = lines.stream().map(InvTransactionDTO::getToLocationCode)
                .filter(ObjectUtils::isNotEmpty).collect(Collectors.toSet());
        Set<Long> locationIds = lines.stream().map(InvTransactionDTO::getToLocationId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, WarehouseLocationDTO> locations = new HashMap<>(response.getWarehouseLocationDTOMap());
        locations.putAll(mdCatalog.locationsByCodes(context, locationCodes));
        mdCatalog.locationsByIds(context, locationIds).values().forEach(location ->
                locations.put(location.getCode(), location));
        response.setWarehouseLocationDTOMap(locations);

        Set<String> warehouseCodes = lines.stream().map(InvTransactionDTO::getToWarehouseCode)
                .filter(ObjectUtils::isNotEmpty).collect(Collectors.toSet());
        Set<Long> warehouseIds = lines.stream().map(InvTransactionDTO::getToWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        locations.values().forEach(location -> {
            if (ObjectUtils.isNotEmpty(location.getWarehouseCode())) warehouseCodes.add(location.getWarehouseCode());
            if (location.getWarehouseId() != null) warehouseIds.add(location.getWarehouseId());
        });
        Map<String, WarehouseDTO> warehouses = new HashMap<>(response.getWarehouseDTOMap());
        warehouses.putAll(mdCatalog.warehousesByCodes(context, warehouseCodes));
        mdCatalog.warehousesByIds(context, warehouseIds).values().forEach(warehouse ->
                warehouses.put(warehouse.getCode(), warehouse));
        response.setWarehouseDTOMap(warehouses);

        Set<String> siteCodes = lines.stream().map(InvTransactionDTO::getToSiteCode)
                .filter(ObjectUtils::isNotEmpty).collect(Collectors.toSet());
        Set<Long> siteIds = lines.stream().map(InvTransactionDTO::getToSiteId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        warehouses.values().forEach(warehouse -> {
            if (ObjectUtils.isNotEmpty(warehouse.getSiteCode())) siteCodes.add(warehouse.getSiteCode());
            if (warehouse.getSiteId() != null) siteIds.add(warehouse.getSiteId());
        });
        Map<String, SiteDTO> sites = new HashMap<>(response.getSiteDTOMap());
        sites.putAll(mdCatalog.sitesByCodes(context, siteCodes));
        mdCatalog.sitesByIds(context, siteIds).values().forEach(site ->
                sites.put(site.getCode(), site));
        response.setSiteDTOMap(sites);
    }

    @Override
    protected void validateImportRecord(
            InvHeaderDTO header,
            BaseTransactionDTO record,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        super.validateImportRecord(header, record, response, errors);
        InvTransactionDTO line = (InvTransactionDTO) record;
        Long checkId = line.getCheckId();
        boolean hasTarget = line.getToLocationId() != null
                || ObjectUtils.isNotEmpty(line.getToLocationCode())
                || line.getToWarehouseId() != null
                || ObjectUtils.isNotEmpty(line.getToWarehouseCode());
        if (!hasTarget) {
            errors.addTransaction(checkId, "toWarehouse",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_warehouse_code);
        }
    }

    @Override
    protected void processImportRecord(
            RequestContext context,
            InvHeaderDTO header,
            BaseTransactionDTO record,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        InvTransactionDTO line = (InvTransactionDTO) record;
        Map<Long, List<InfoMessageDTO>> messages = new HashMap<>();
        business.processBusiness(
                context,
                headerEntity(header),
                TransactionRequest.<InvTransactionDTO>builder()
                        .showError(true)
                        .transactions(List.of(line))
                        .build(),
                response,
                messages
        );
        if (!messages.isEmpty()) {
            errors.addTransactionErrors(messages);
        }
    }

    @Override
    protected void storeImportRecord(
            RefTransactionResponse response,
            BaseTransactionDTO record
    ) {
        // TransferV2TransactionBusiness đã lưu dòng chuẩn hóa vào response.
    }

    @Override
    protected void saveBatchOtherAll(
            Connection connection,
            RequestContext context,
            RefTransactionResponse response
    ) {
        TransferV2InvariantValidator.validate(
                response,
                new ArrayList<>(response.getLotTransactionDTOMap().values())
        );
        if (ObjectUtils.isNotEmpty(response.getInvAccountingDTOs())) {
            invAccountingCustomRepo.processSaveAll(
                    connection, context, response.getInvAccountingDTOs());
        }
        if (ObjectUtils.isNotEmpty(response.getLotTransactionDTOMap())) {
            lotTransactionCustomRepo.processSaveAll(
                    connection, context,
                    new ArrayList<>(response.getLotTransactionDTOMap().values()));
        }
    }

    private InvHeader headerEntity(InvHeaderDTO dto) {
        return InvHeader.builder()
                .id(dto.getId())
                .companyId(dto.getCompanyId())
                .code(dto.getCode())
                .transCode(dto.getTransCode())
                .transType(dto.getTransType())
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .transDate(dto.getTransDate())
                .documentDate(dto.getDocumentDate())
                .currency(dto.getCurrency())
                .status(dto.getStatus())
                .build();
    }
}
