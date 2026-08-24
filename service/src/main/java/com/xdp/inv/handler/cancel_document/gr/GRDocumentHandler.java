package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.AbstractDocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.RefUsageProjection;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @deprecated Luồng hủy GR cũ tính theo snapshot/code. Dùng {@link GRDocumentHandlerV2}.
 */
@Slf4j
@Deprecated
public class GRDocumentHandler extends AbstractDocumentHandler {

    @Autowired
    private WmsConfigService wmsConfigService;

    @Autowired
    private WmsTaskService wmsTaskService;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    protected boolean isIncrease() {
        // Huy nhap thi ghi nhan Giam di
        return false;
    }

    @Override
    protected void validateRow(
            RequestContext context,
            int count,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        // Validate giao dich
        validateTransaction(context, count, header, transaction, resp);

        // Validate thong tin Hoa don
        validateTransactionInvoice(count, transaction, resp);
    }

    @Override
    protected void afterBuildTransaction(RequestContext context,
                                         InvHeaderDTO headerDTO,
                                         InvTransactionDTO transaction,
                                         InvHeader cancelHeader,
                                         InvTransaction newInvTransaction,
                                         BasicInfoResponse resp,
                                         DocumentResult result
    ) {

    }

    protected void validateTransaction(RequestContext context,
                                       int count,
                                       InvHeaderDTO invHeaderDTO,
                                       InvTransactionDTO invTransactionDTO,
                                       BasicInfoResponse resp
    ) {
        LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(invTransactionDTO.getLotCode()))
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot
                ));

        if (ObjectUtils.isEmpty(lot.getStatus())
                || Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_INACTIVE)) {
            throw new BusinessException(ValidationCode.inv_transaction_validate_not_found_check_row_lot_status, lot.getCode());
        }

        ItemDTO itemDTO = resp.getItemMap().getOrDefault(invTransactionDTO.getItemCode(), new ItemDTO());
        if (ObjectUtils.isEmpty(itemDTO.getUnit())) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_item_unit_base,
                    count, invTransactionDTO.getHeaderCode()
            );
        }

        BigDecimal baseQty = Objects.equals(itemDTO.getUnit(), invTransactionDTO.getUnit())
                ? invTransactionDTO.getQuantity()
                : getItemExchangeService()
                .convertQuantity(
                        context, invTransactionDTO.getItemCode(), invTransactionDTO.getUnit(),
                        itemDTO.getUnit(), invTransactionDTO.getQuantity()
                );

        if (MapUtils.safe(lot.getAvailable()).compareTo(baseQty) < 0) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                    lot.getCode()
            );
        }

        List<LotTransactionDTO> lotTransactionDTOs = resp.getLotTransactionGroupMap().get(invTransactionDTO.getId());
        if (ObjectUtils.isNotEmpty(lotTransactionDTOs)) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_header_used,
                    invHeaderDTO.getCode()
            );
        }

        String key = buildKeyItemWarehouse(invTransactionDTO);
        resp.getRestoreQtyByMap().merge(key, baseQty, BigDecimal::add);
        BigDecimal restoreQty = resp.getRestoreQtyByMap().get(key);

        ItemWarehouseDTO itemWarehouseDTO = resp.getItemWarehouseMap().get(key);
        if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
            logMissingItemWarehouse(context, invTransactionDTO, resp, key, "validate-gr");
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_warehouse,
                    invTransactionDTO.getWarehouseCode()
            );
        }

        logItemWarehouseLookup(context, invTransactionDTO, itemWarehouseDTO, key, "validate-gr");

        if (MapUtils.safe(itemWarehouseDTO.getAvailable()).compareTo(restoreQty) < 0) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_warehouse_enough_available,
                    itemWarehouseDTO.getWarehouseCode()
            );
        }
    }

    @Override
    @Transactional
    public void approved(RequestContext context, List<InvHeaderDTO> headers) {
        log.info("---> GRDocumentHandler.approved() ---> Start | companyId={} headers={}",
                context.getCompanyId(), headers.stream().map(InvHeaderDTO::getCode).toList());

        // Validate
        validateHeaders(headers);

        // Lay thong tin du lieu
        BasicInfoResponse resp = buildBasicInfoResponse(context, headers);

        // Load them thong tin
        // buildBasicInfoResponse(context, resp);

        // Xu ly phe duyet
        DocumentResult result = processApproved(context, resp);

        log.info("---> GRDocumentHandler.approved() ---> Calculated | companyId={} lots={} " +
                        "itemWarehouses={} itemSites={} lotHistories={} itemWarehouseHistories={} itemSiteHistories={}",
                context.getCompanyId(), result.getLotMasters().size(), result.getItemWarehouses().size(),
                result.getItemSites().size(), result.getLotHistories().size(),
                result.getItemWarehouseHistories().size(), result.getItemSiteHistories().size());

        // Chỉ tác động workflow/vị trí sau khi toàn bộ nghiệp vụ hủy GR đã validate thành công.
        prepareWarehouseLogisticsCancellation(context, headers, resp);

        log.info("---> GRDocumentHandler.approved() ---> Calculated | companyId={} lots={} " +
                        "itemWarehouses={} itemSites={} lotHistories={} itemWarehouseHistories={} itemSiteHistories={}",
                context.getCompanyId(), result.getLotMasters().size(), result.getItemWarehouses().size(),
                result.getItemSites().size(), result.getLotHistories().size(),
                result.getItemWarehouseHistories().size(), result.getItemSiteHistories().size());

        // Chỉ tác động workflow/vị trí sau khi toàn bộ nghiệp vụ hủy GR đã validate thành công.
        prepareWarehouseLogisticsCancellation(context, headers, resp);

        // Xu ly luu
        saveBatchAll(context, resp.getHeaderIds(), headers, result);

        log.info("---> GRDocumentHandler.approved() ---> Success | companyId={} headerIds={}",
                context.getCompanyId(), resp.getHeaderIds());
    }

    /**
     * Hủy GR ở Layer 2 chỉ hợp lệ khi chưa cất hàng. Task chưa thực hiện được đóng
     * trước, sau đó hoàn tồn tại vị trí nhận bằng đúng các dòng của phiếu hủy.
     */
    private void prepareWarehouseLogisticsCancellation(
            RequestContext context,
            List<InvHeaderDTO> headers,
            BasicInfoResponse response
    ) {
        InvHeaderDTO firstHeader = headers.stream()
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        TenantWmsConfig config = firstHeader != null
                && firstHeader.getData() != null
                && firstHeader.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)
                ? wmsConfigService.getWmsConfig(
                        context,
                        firstHeader.getData(),
                        firstHeader.getDocumentDate()
                )
                : wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            return;
        }

        for (InvHeaderDTO cancelHeader : headers) {
            if (cancelHeader == null || StringUtils.isBlank(cancelHeader.getRefCode())) {
                continue;
            }

            wmsTaskService.cancelUnexecutedPutAwayForGr(context, cancelHeader.getRefCode());

        }
    }

    @Override
    protected void buildBasicInfoResponse(
            RequestContext context,
            BasicInfoResponse resp
    ) {
        boolean isCompany = resp.isCompany();
        Set<String> siteCodes = isCompany ? Set.of("#") : resp.getSiteCodes();

        // Phieu tham chieu Ref
        Map<Long, InvHeaderDTO> headerRefMap = invHeaderRepo
                .getRefByIds(context.getCompanyId(), resp.getHeaderIds())
                .collect(Collectors.toMap(
                        InvHeaderDTO::getId,
                        Function.identity()
                ));
        resp.setHeaderRefMap(headerRefMap);

        // Load history theo item + site
        Map<String, List<ItemSiteHistoryDTO>> itemSiteHistoryGroupMap =
                itemSiteHistoryRepo
                        .getItemSiteHistoryDTOsBy(
                                context.getCompanyId(),
                                siteCodes,
                                resp.getItemCodes()
                        )
                        .collect(Collectors.groupingBy(
                                h -> buildKeyItemSite(isCompany, h)
                        ));
        resp.setItemSiteHistoryGroupMap(itemSiteHistoryGroupMap);

        List<RefUsageProjection> refUsageProjections = invTransactionRepo
                .getInfoCancelDocumentByRefUsageGRPO(context.getCompanyId(), resp.getRefHeaderCodes()).toList();
        resp.setRefUsageProjections(refUsageProjections);

        // Extract headerIds thuc te tu history
        /*Set<Long> historyHeaderIds =
                itemSiteHistoryGroupMap.values().stream()
                        .flatMap(List::stream)
                        .map(ItemSiteHistoryDTO::getInvHeaderId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());*/

        // Chi query khi thuc su co du lieu
        /*List<InvTransactionDTO> refTransactions = ObjectUtils.isNotEmpty(historyHeaderIds)
                ? invTransactionRepo
                .findByHeaderIds(context.getCompanyId(), historyHeaderIds)
                .toList()
                : Collections.emptyList();*/

        /*Map<Long, List<LotTransactionDTO>> lotTransactionGroupMap =
                lotTransactionRepo.findTransactionByLotIds(context.getCompanyId(), resp.getLotIds())
                        .collect(Collectors.groupingBy(
                                LotTransactionDTO::getInvTransactionId
                        ));*/


        // resp.setRefTransactions(refTransactions);
        // resp.setLotTransactionGroupMap(lotTransactionGroupMap);
    }

    @Override
    public void saveBatchOtherAll(RequestContext context, Set<Long> headerIds, List<InvHeaderDTO> headers, DocumentResult result) {
        // Thuc hien huy giao dich da su dung ben PO
        if (ObjectUtils.isNotEmpty(result.getPoRefUsages())) {
            sharedRefUsagePoAPI.processCancelOther(context, result.getPoRefUsages());

            // Huy du lieu ben GR-PO & FM
            Set<String> grHeaderCodes = headers.stream().map(InvHeaderDTO::getRefCode).collect(Collectors.toSet());
            sharedGrHeaderAPI.cancelDataWithInvAndFM(context, grHeaderCodes);

            // Xu ly dong bo du lieu PO con lai ton kho
            poReceivingBalanceService.syncFromGrHeaderCodes(context, grHeaderCodes);
        }
    }

    private DocumentResult processApproved(
            RequestContext context,
            BasicInfoResponse resp
    ) {
        DocumentResult result = new DocumentResult();

        resp.getTransactionGroupMap().forEach((headerId, transactions) -> {
            InvHeaderDTO headerDTO = resp.getHeaderMap().get(headerId);

            for (InvTransactionDTO transaction : transactions) {
                processTransaction(context, headerDTO, transaction, resp, result);
            }
        });

        // Xu ly du lieu huy GR-PO
        buildPoRefUsage(resp, result);

        // Xu ly tinh toan ItemSite
        recalculateItemSite(context, resp, result);

        result.setLotMasters(resp.getLotMasterMap().values().stream().toList());
        result.setItemSites(resp.getItemSiteMap().values().stream().toList());
        result.setItemWarehouses(resp.getItemWarehouseMap().values().stream().toList());

        return result;
    }

    private void processTransaction(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        ItemDTO itemDTO = resp.getItemMap().get(transaction.getItemCode());

        BigDecimal restoreQty = convertToBase(context, transaction, itemDTO);
        transaction.setBaseQuantity(restoreQty);

        updateLot(context, headerDTO, transaction, restoreQty, resp, result);

        updateItemWarehouse(context, headerDTO, transaction, restoreQty, resp, result);
    }

    private void updateLot(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            BigDecimal qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        updateLotBase(
                context, headerDTO, transaction, qty,
                resp, result, ApplicationConstants.Command.DECREASE
        );
    }

    private void updateItemWarehouse(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            BigDecimal qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        ItemWarehouseDTO oldItemWarehouseDTO = updateItemWarehouseBase(context, transaction, qty, resp);

        ItemWarehouseDTO currentItemWarehouse =
                resp.getItemWarehouseMap()
                        .get(buildKeyItemWarehouse(transaction));

        result.getItemWarehouseHistories().add(
                ItemWarehouseHistoryDTO.buildHistoryCancelGR(
                        headerDTO,
                        transaction,
                        currentItemWarehouse,
                        oldItemWarehouseDTO
                )
        );
    }

    private void buildPoRefUsage(BasicInfoResponse resp, DocumentResult result) {
        List<RefUsageProjection> refUsageProjections = resp.getRefUsageProjections();

        if (ObjectUtils.isNotEmpty(refUsageProjections)) {
            for (RefUsageProjection refUsage : refUsageProjections) {
                RefUsagePoDTO refUsagePoDTO = buildPORefUsage(resp, refUsage);
                result.getPoRefUsages().add(refUsagePoDTO);
            }
        }
    }

    private RefUsagePoDTO buildPORefUsage(BasicInfoResponse resp, RefUsageProjection p) {
        return RefUsagePoDTO.builder()
                // Nguon du lieu
                .sourceType(p.getSourceType())
                .sourceCode(p.getSourceCode())
                .sourceTransId(p.getSourceTransId())
                // Dich du lieu
                .targetType(p.getTargetType())
                .targetCode(p.getTargetCode())
                .targetTransId(p.getTargetTransId())
                .targetItemId(p.getTargetItemId())
                // Thong tin du lieu Dich
                .quantity(p.getQuantity())
                .unit(p.getUnit())
                .build();
    }

    /*protected void recalculateItemSite(
            RequestContext context,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        List<InvHeaderDTO> headerDTOs = resp.getHeaderMap().values()
                .stream()
                .sorted(Comparator.comparing(InvHeaderDTO::getCreateDate))
                .toList();

        if (ObjectUtils.isEmpty(headerDTOs)) {
            return;
        }

        // Group 1 lan duy nhat
        Map<String, List<InvTransactionDTO>> txGroup =
                resp.getRefTransactions().stream()
                        .collect(Collectors.groupingBy(
                                tx -> buildKeyItemSite(resp.isCompany(), tx)
                        ));

        for (InvHeaderDTO cancelHeader : headerDTOs) {
            for (Map.Entry<String, List<InvTransactionDTO>> entry : txGroup.entrySet()) {
                String key = entry.getKey();
                List<InvTransactionDTO> transactions = entry.getValue();

                BigDecimal quantity = BigDecimal.ZERO;
                BigDecimal available = BigDecimal.ZERO;
                BigDecimal totalAmount = BigDecimal.ZERO;
                List<Long> transactionIds = new ArrayList<>();

                for (InvTransactionDTO tx : transactions) {
                    // Neu la la header reference ---> xu ly rieng
                    if (resp.getHeaderRefMap().containsKey(tx.getInvHeaderId())) {
                        List<InvTransactionDTO> transactionDTOs =
                                resp.getTransactionGroupMap()
                                        .getOrDefault(cancelHeader.getId(), Collections.emptyList());

                        for (InvTransactionDTO refTx : transactionDTOs) {
                            transactionIds.add(refTx.getId());

                            BigDecimal baseQty = getBaseQuantity(context, resp, refTx);
                            quantity = quantity.add(baseQty);
                        }

                        continue;
                    }

                    if (!isIncrease(tx)) {
                        continue;
                    }

                    BigDecimal baseQty = getBaseQuantity(context, resp, tx);
                    BigDecimal unitCost = BigDecimal.valueOf(
                            Optional.ofNullable(tx.getUnitCost()).orElse(0D)
                    );

                    available = available.add(baseQty);
                    totalAmount = totalAmount.add(unitCost.multiply(baseQty));
                }

                BigDecimal avgCost = BigDecimal.ZERO;
                if (available.compareTo(BigDecimal.ZERO) > 0) {
                    avgCost = totalAmount.divide(available, MathContext.DECIMAL128);
                }

                ItemSiteDTO current = resp.getItemSiteMap().get(key);
                if (current == null) {
                    log.warn("---> GRDocumentHandler.recalculateItemSite() ---> ItemSite not found, skip recalculation | " +
                                    "companyId={} headerId={} headerCode={} itemSiteKey={} transactionCount={}",
                            context.getCompanyId(), cancelHeader.getId(), cancelHeader.getCode(),
                            key, transactionDTOs.size());
                    continue;
                }

                ItemSiteDTO old = MapperUtils.copy(current, new ItemSiteDTO());

                current.setAvailable(current.getAvailable() - quantity.doubleValue());
                current.setAverageCost(avgCost.doubleValue());
                current.setStandardCost(avgCost.doubleValue());
                current.setUpdateBy(context.getRequester());

                resp.getItemSiteMap().put(key, current);

                ItemSiteHistoryDTO history =
                        ItemSiteHistoryDTO.buildHistoryCancelGR(cancelHeader, current, old);

                history.setTransactionIds(transactionIds);
                history.setQuantity(quantity.doubleValue());

                result.getItemSiteHistories().add(history);
            }
        }
    }*/

    protected void recalculateItemSite(
            RequestContext context,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        List<InvHeaderDTO> cancelHeaders = resp.getHeaderMap().values()
                .stream()
                .sorted(Comparator.comparing(InvHeaderDTO::getCreateDate))
                .toList();

        if (ObjectUtils.isEmpty(cancelHeaders)) return;

        // BUILD STATE: warehouse → item_site (item + site)
        Map<String, BigDecimal> availableMap =
                resp.getItemWarehouseMap().values().stream()
                        .collect(Collectors.groupingBy(
                                x -> buildKeyItemSite(resp.isCompany(), x),
                                Collectors.mapping(
                                        iw -> Optional.ofNullable(iw.getAvailable()).orElse(BigDecimal.ZERO),
                                        Collectors.reducing(BigDecimal.ZERO, BigDecimal::add)
                                )
                        ));

        // PROCESS từng cancel header
        for (InvHeaderDTO cancelHeader : cancelHeaders) {
            List<InvTransactionDTO> transactionDTOs =
                    resp.getTransactionGroupMap()
                            .getOrDefault(cancelHeader.getId(), Collections.emptyList());

            if (transactionDTOs.isEmpty()) continue;

            // BUILD DELTA từ transaction (O(n))
            Map<String, BigDecimal> cancelAmountMap = new HashMap<>();
            Map<String, BigDecimal> cancelQtyMap = new HashMap<>();

            for (InvTransactionDTO tx : transactionDTOs) {
                String key = buildKeyItemSite(resp.isCompany(), tx);

                BigDecimal qty = getBaseQuantity(context, resp, tx);
                BigDecimal cost = Optional.ofNullable(tx.getUnitCost()).orElse(BigDecimal.ZERO);

                BigDecimal amount = qty.multiply(cost);

                cancelAmountMap.merge(key, amount, BigDecimal::add);
                cancelQtyMap.merge(key, qty, BigDecimal::add);
            }

            // UPDATE item_site
            for (String key : cancelAmountMap.keySet()) {
                ItemSiteDTO current = resp.getItemSiteMap().get(key);
                if (current == null) continue;

                ItemSiteDTO old = MapperUtils.copy(current, new ItemSiteDTO());

                BigDecimal cancelAmount = cancelAmountMap.getOrDefault(key, BigDecimal.ZERO);
                BigDecimal cancelQty = cancelQtyMap.getOrDefault(key, BigDecimal.ZERO);

                // Lay ton kho tu Warehouse
                BigDecimal newAvailable = availableMap.getOrDefault(key, BigDecimal.ZERO);

                BigDecimal currentAvgCost = Optional.ofNullable(current.getAverageCost()).orElse(BigDecimal.ZERO);

                // Tinh lai amount dua tren state
                BigDecimal oldAmount = (cancelQty.add(newAvailable)).multiply(currentAvgCost);
                BigDecimal newAmount = oldAmount.subtract(cancelAmount);

                BigDecimal newAvgCost = BigDecimal.ZERO;
                if (newAvailable.compareTo(BigDecimal.ZERO) > 0) {
                    newAvgCost = newAmount.divide(newAvailable, MathContext.DECIMAL128);
                }

                if (newAvgCost.compareTo(BigDecimal.ZERO) < 0) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.inv_transaction_validate_invalid_avg_cost_negative);
                }

                // Update
                current.setAvailable(current.getAvailable().subtract(cancelQty));
                current.setAverageCost(newAvgCost);
                current.setStandardCost(newAvgCost);
                current.setUpdateBy(context.getRequester());

                resp.getItemSiteMap().put(key, current);

                // History
                ItemSiteHistoryDTO history =
                        ItemSiteHistoryDTO.buildHistoryCancelGR(cancelHeader, current, old);

                history.setQuantity(cancelQty);

                history.setTransactionIds(
                        transactionDTOs.stream()
                                .filter(tx -> key.equals(buildKeyItemSite(resp.isCompany(), tx)))
                                .map(InvTransactionDTO::getId)
                                .toList()
                );

                result.getItemSiteHistories().add(history);
            }
        }
    }

    private boolean isIncrease(InvTransactionDTO dto) {
        return Objects.equals(dto.getTransaction(), ApplicationConstants.TransactionType.GR.name())
                || Objects.equals(dto.getTransaction(), ApplicationConstants.TransactionType.ADJ_IN.name());
    }

}
