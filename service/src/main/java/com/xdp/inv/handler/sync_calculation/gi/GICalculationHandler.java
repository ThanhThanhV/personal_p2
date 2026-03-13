package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.inv.handler.ref_usage.RefUsageSoProcessor;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.repository.custom.ItemWarehouseReservationCustomRepo;
import com.xdp.inv.service.ItemWarehouseReservationService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ReservationState;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua So luong LotMaster theo Pricing method (AVG, FIFO, LIFO , FEFO)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GICalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Autowired
    private RefUsageSoProcessor refUsageSoProcessor;

    @Autowired
    private ItemWarehouseReservationService itemWarehouseReservationService;

    @Autowired
    private ItemWarehouseReservationCustomRepo itemWarehouseReservationCustomRepo;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    private CalculationResult initReservation(
            RequestContext context,
            List<InvTransactionDTO> invTransactions
    ) {
        Set<Long> transactionIds = invTransactions.stream()
                .map(InvTransactionDTO::getId)
                .collect(Collectors.toSet());

        Set<Long> doTransactionIds = invTransactions.stream()
                .map(InvTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseReservationDTO> giReservationMap =
                itemWarehouseReservationService.getReservationDTOByMap(
                        context,
                        transactionIds,
                        ApplicationConstants.ReservationType.GI.getValue()
                );

        Map<Long, ItemWarehouseReservationDTO> doReservationMap =
                itemWarehouseReservationService.getReservationDTOByMap(
                        context,
                        doTransactionIds,
                        ApplicationConstants.ReservationType.DO.getValue()
                );

        Set<Long> soReservationIds = doReservationMap.values()
                .stream()
                .map(ItemWarehouseReservationDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseReservationDTO> soReservationMap =
                itemWarehouseReservationService.getReservationDTOByMap(context, soReservationIds);

        return CalculationResult.builder()
                .giReservationMap(giReservationMap)
                .doReservationMap(doReservationMap)
                .soReservationMap(soReservationMap)
                .build();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu InvTransaction
        List<InvTransactionDTO> invTransactions = invTransactionRepo
                .getInvTransactionDTOsBy(context.getCompanyId(), header.getId(), true)
                .toList();

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId())
                .toList();

        CalculationResult result = initReservation(context, invTransactions);
        result.setValidate(validate);
        result.setInvTransactions(invTransactions);
        result.setLotTransactions(lotTransactions);
        result.setValidate(validate);

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, false, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        super.saveBatchAll(context, header, result, false);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request)) return null;

        InvHeaderDTO header = request.getHeader();
        List<InvTransactionDTO> invTransactions = request.getInvTransactions();
        List<InvAccountingDTO> invAccountings = request.getInvAccountings();
        List<LotTransactionDTO> lotTransactions = request.getLotTransactions();

        Map<String, Object> validate = CalculationValidator.validate(
                header, ApplicationConstants.STATUS_NEW, getType(), checkApprovedStatuses, isThrow
        );

        CalculationResult result = initReservation(context, invTransactions);
        result.setValidate(validate);
        result.setInvTransactions(invTransactions);
        result.setInvAccountings(invAccountings);
        result.setLotTransactions(lotTransactions);
        result.setValidate(validate);

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, true, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        super.saveBatchAll(context, header, result, true);

        return validate;
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSync,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();

        Map<Long, ItemWarehouseReservationDTO> giReservationMap = result.getGiReservationMap();
        Map<Long, ItemWarehouseReservationDTO> doReservationMap = result.getDoReservationMap();
        Map<Long, ItemWarehouseReservationDTO> soReservationMap = result.getSoReservationMap();

        List<InvTransactionDTO> invTransactions = result.getInvTransactions();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();

        if (ObjectUtils.isEmpty(lotTransactions) || ObjectUtils.isEmpty(invTransactions)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
            result.setValidate(validate);
            return;
        }

        Map<Long, InvTransactionDTO> invTransactionMap =
                invTransactions.stream()
                        .collect(Collectors.toMap(
                                InvTransactionDTO::getId,
                                Function.identity()
                        ));

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        // INIT DATA
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> transactionIds = new HashSet<>();

        // Lay danh sach va Map Item tu LotTransaction
        Map<String, List<LotTransactionDTO>> lotTransactionDTOSiteGroupByMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionDTOWareshouseGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionDTOByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<Long, String> pricingMethodItemByMap = new HashMap<>();
        Map<Long, Double> qtyByLotTransaction = new HashMap<>();

        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(tranDTO.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(tranDTO.getInvTransactionId()).ifPresent(transactionIds::add);

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                // Gan cho TransactionDTO
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            }

            String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(tranDTO);

            // Gom group theo key
            lotTransactionDTOWareshouseGroupByMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Group by unit + itemId + siteId
            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, tranDTO);

            // Gom group theo key
            lotTransactionDTOSiteGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());
            pricingMethodItemByMap.put(tranDTO.getItemId(), tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionDTOByMap.put(itemSiteKey, tranDTO);

            // Tong hop so luong theo transactionId de tinh toan reservation
            long tranId = tranDTO.getInvTransactionId();
            double qty = tranDTO.getQuantity() == null ? 0D : tranDTO.getQuantity();
            qtyByLotTransaction.merge(tranId, qty, Double::sum);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);

        // Neu nguon la app scm_po_service thi check theo kieu khac
        boolean checkApp = false;
        if (ObjectUtils.isNotEmpty(header.getApplication())) {
            ApplicationConstants.Application app =
                    ApplicationConstants.Application.fromValue(header.getApplication());

            checkApp = app == ApplicationConstants.Application.scm_po_service;
        }

        // Map thong tin LotMasterDTO theo key: unit + itemId + siteId + warehouseId
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = checkApp
                ? lotService.getLotMasterDTOGroupByMap(context, lotIds)
                : lotService.getLotMasterDTOGroupByMap(context, Set.of(-1L), itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasterDTOGroupByMap)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow);
            result.setValidate(validate);
            return;
        }

        // Xu ly InvTransaction de tinh gia trung binh
        lotTransactionDTOSiteGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = CalculationBusiness.processItemSiteForGI(
                    context,
                    itemSiteKey,
                    header,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastLotTransactionDTOByMap,
                    list,
                    processItemSiteHistories,
                    LotTransactionDTO::getQuantity,
                    LotTransactionDTO::getUnitCost,
                    LotTransactionDTO::getStandardCost,
                    LotTransactionDTO::getInvTransactionId
            );
            processItemSites.add(itemSiteDTO);
        });

        Map<Long, LotMasterDTO> updateLotMasterDTOByMap = new HashMap<>();
        lotTransactionDTOWareshouseGroupByMap.forEach((itemWarehouseKey, listDTO) -> {
            List<LotMasterDTO> listLotMasterDTO =
                    lotMasterDTOGroupByMap.getOrDefault(itemWarehouseKey, new ArrayList<>());

            if (ObjectUtils.isEmpty(listLotMasterDTO)) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.lot_master_validate_not_found,
                        isThrow);
                return;
            }

            ItemWarehouseDTO itemWarehouseDTO = itemWareHouseDTOByMap.get(itemWarehouseKey);
            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_found,
                        isThrow);
                return;
            }

            ItemWarehouseDTO oldItemWarehouseDTO = MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());

            for (LotTransactionDTO dto : listDTO) {
                /* Xu ly Lot va Lich su */
                CalculationBusiness.processTransactionDTO(
                        dto,
                        listLotMasterDTO,
                        header,
                        itemWarehouseKey,
                        isSync,
                        processLotHistories,
                        pricingMethodItemByMap,
                        updateLotMasterDTOByMap
                );
            }

            double totalQtyWarehouse = 0D;
            for (Long tranId : transactionIds) {
                double qty = qtyByLotTransaction.getOrDefault(tranId, 0D);
                if (qty == 0D) continue;

                totalQtyWarehouse += qty;

                InvTransactionDTO tran = invTransactionMap.get(tranId);

                if (tran == null) continue;

                Long refId = tran.getRefId();

                // Process GI Reservation
                ItemWarehouseReservationDTO giReservation = giReservationMap.get(tranId);
                if (giReservation != null) {
                    updateReservationQuantity(giReservation, qty);

                    double allocatedGi = itemWarehouseDTO.getAllocatedGi() == null
                            ? 0D
                            : itemWarehouseDTO.getAllocatedGi();

                    itemWarehouseDTO.setAllocatedGi(allocatedGi - qty);
                }

                // Process DO ---> SO Reservation
                if (refId != null) {
                    ItemWarehouseReservationDTO doReservation = doReservationMap.get(refId);

                    if (doReservation != null) {
                        updateReservationQuantity(doReservation, qty);

                        Long soRefId = doReservation.getRefId();

                        if (soRefId != null) {
                            ItemWarehouseReservationDTO soReservation = soReservationMap.get(soRefId);
                            if (soReservation != null) {
                                updateReservationQuantity(soReservation, qty);
                            }
                        }
                    }

                    double allocatedSo = itemWarehouseDTO.getAllocatedSo() == null
                            ? 0D
                            : itemWarehouseDTO.getAllocatedSo();

                    itemWarehouseDTO.setAllocatedSo(allocatedSo - qty);
                }
            }

            // UPDATE WAREHOUSE 1 lan
            updateItemWarehouseQuantity(itemWarehouseDTO, totalQtyWarehouse);

            processItemWarehouseHistories.add(
                    ItemWarehouseHistoryDTO.buildHistory(
                            header,
                            listDTO.getFirst(),
                            itemWarehouseDTO,
                            oldItemWarehouseDTO
                    )
            );

            if (!isSync) {
                itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
            }
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

        // Du lieu LotMaster can xu ly
        List<LotMasterDTO> processLotMasters = new ArrayList<>(updateLotMasterDTOByMap.values());

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Du lieu ghi nhan giu hang dat truoc
        List<ItemWarehouseReservationDTO> itemWarehouseReservations = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(giReservationMap)) {
            itemWarehouseReservations.addAll(giReservationMap.values());
        }
        if (ObjectUtils.isNotEmpty(soReservationMap)) {
            itemWarehouseReservations.addAll(soReservationMap.values());
        }
        if (ObjectUtils.isNotEmpty(doReservationMap)) {
            itemWarehouseReservations.addAll(doReservationMap.values());
        }

        result.setValidate(validate);
        result.setItemWarehouses(processItemWarehouses);
        result.setItemWarehouseReservations(itemWarehouseReservations);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(processLotMasters);
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(lotTransactions);
    }

    private void processQuantityGIDO(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<InvTransactionDTO> DTOs
    ) {
        processRefUsage(
                context,
                headerDTO,
                DTOs,
                ApplicationConstants.Application.scm_so_service,
                this::validRefUsage,
                this::buildGIDORefUsage,
                refUsageSoProcessor,
                false
        );
    }

    private void updateItemWarehouseQuantity(
            ItemWarehouseDTO itemWarehouseDTO,
            double totalQtyWarehouse
    ) {
        if (totalQtyWarehouse <= 0) {
            return;
        }

        double onHand = itemWarehouseDTO.getOnHand() == null
                ? 0D
                : itemWarehouseDTO.getOnHand();

        double allocatedSo = itemWarehouseDTO.getAllocatedSo() == null
                ? 0D
                : itemWarehouseDTO.getAllocatedSo();

        double allocatedGi = itemWarehouseDTO.getAllocatedGi() == null
                ? 0D
                : itemWarehouseDTO.getAllocatedGi();

        onHand -= totalQtyWarehouse;

        double allocated = allocatedSo + allocatedGi;

        itemWarehouseDTO.setOnHand(onHand);
        itemWarehouseDTO.setAllocated(allocated);
        itemWarehouseDTO.setAvailable(onHand - allocated);
    }

    private void updateReservationQuantity(
            ItemWarehouseReservationDTO reservation,
            double executeQty
    ) {
        double reserved = reservation.getReservedQuantity() == null
                ? 0D
                : reservation.getReservedQuantity();

        double executed = reservation.getExecutedQuantity() == null
                ? 0D
                : reservation.getExecutedQuantity();

        executed += executeQty;

        reservation.setExecutedQuantity(executed);

        double remain = reserved - executed;

        if (remain < 0) {
            remain = 0D;
        }

        reservation.setRemainingQuantity(remain);

        // Cap nhap trang thai
        updateReservationState(reservation);
    }

    private void updateReservationState(ItemWarehouseReservationDTO reservation) {
        double reserved = reservation.getReservedQuantity() == null
                ? 0D
                : reservation.getReservedQuantity();

        double executed = reservation.getExecutedQuantity() == null
                ? 0D
                : reservation.getExecutedQuantity();

        if (executed == 0) {
            reservation.setState(ReservationState.HOLD.name());
            return;
        }

        if (executed < reserved) {
            reservation.setState(ReservationState.CONFIRMED.name());
            return;
        }

        reservation.setState(ReservationState.RELEASED.name());
    }

    private RefUsageSoDTO buildGIDORefUsage(InvTransactionDTO dto) {
        return RefUsageSoDTO.builder()
                // Nguon du lieu
                .sourceType(ApplicationConstants.TransactionType.DO.getValue())
                .sourceCode(dto.getRefHeaderCode())
                .sourceTransId(dto.getRefId())
                // Dich du lieu
                .targetType(ApplicationConstants.TransactionType.INV_GI.getValue())
                .targetCode(dto.getHeaderCode())
                .targetTransId(dto.getId())
                .targetItemId(dto.getItemId())
                // Thong tin du lieu Dich
                .quantity(dto.getQuantity())
                .unit(dto.getUnit())
                .build();
    }

    @Override
    public void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult rs,
            boolean isSync
    ) {
        if (isSync) {
            // Luu du lieu Giao dich
            invTransactionCustomRepo.processSaveAll(connection, context, rs.getInvTransactions());

            // Luu du lieu Giao dich Lot
            lotTransactionCustomRepo.processSaveAll(connection, context, rs.getLotTransactions());

            // Luu du lieu Tai khoan
            invAccountingCustomRepo.processSaveAll(connection, context, rs.getInvAccountings());

            // Tong tien
            BigDecimal totalAmount = rs.getInvTransactions().stream()
                    .map(InvTransactionDTO::getTotalAmount)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            header.setTotalAmount(totalAmount.doubleValue());

            invHeaderCustomRepo.processSave(connection, context, header);
        } else {
            // Cap nhap du lieu Ton kho
            itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

            // Cap nhap du lieu dat hang truoc
            itemWarehouseReservationCustomRepo.processSaveAll(connection, context, rs.getItemWarehouseReservations());

            invHeaderCustomRepo.updateStatus(connection, context, header);
        }

        // Luu du lieu ghi nhan So luong
        processQuantityGIDO(context, header, rs.getInvTransactions());
    }

}
