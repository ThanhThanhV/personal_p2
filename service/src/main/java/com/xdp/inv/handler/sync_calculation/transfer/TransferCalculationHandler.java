package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.handler.transaction.transfer.TransferPairValidator;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.GenCodeType;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Calculation engine dùng chung cho điều chuyển nguyên tử.
 *
 * <p>Class này chỉ là calculation engine dùng lại bởi
 * {@link TransferV2CalculationHandler}. Luồng điều chuyển V1 đã ngừng hỗ trợ và không
 * còn adapter đăng ký runtime.</p>
 */
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public abstract class TransferCalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Autowired
    private SerialFacade serialFacade;

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header,
                                         boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionCustomRepo.getListBy(
                context, Set.of(header.getId()), ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L)
        );

        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .lotTransactions(lotTransactions)
                .build();

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, false, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) {
            return validate;
        }

        // Save
        super.saveBatchAll(context, header, result, false);

        serialFacade.approve(context, header);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request) || ObjectUtils.isEmpty(request.getHeader())) {
            return Map.of();
        }

        InvHeaderDTO header = request.getHeader();
        Map<String, Object> validate = CalculationValidator.validate(
                header, ApplicationConstants.STATUS_NEW, getType(), checkApprovedStatuses, isThrow
        );
        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .lotTransactions(request.getLotTransactions())
                .build();

        processCalculation(context, header, result, true, isThrow);
        validate = result.getValidate();
        if ("error".equals(validate.get("status"))) {
            return validate;
        }

        super.saveBatchAll(context, header, result, true);
        return validate;
    }

    void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSourceOther,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();

        if (ObjectUtils.isEmpty(lotTransactions)) {
            result.setValidate(ValidateUtils.handleError(
                    validate,
                    ApplicationConstants.ValidationCode.not_found_data,
                    isThrow
            ));
            return;
        }

        ApplicationConstants.ValidationCode pairValidation = validateTransferPairs(lotTransactions);
        if (pairValidation != null) {
            result.setValidate(ValidateUtils.handleError(validate, pairValidation, isThrow));
            return;
        }

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        Set<Long> lotIds = new HashSet<>();
        Set<Long> targetLotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        //
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Map<SiteTransferKey, SiteTransferAccumulator> siteTransfers = new LinkedHashMap<>();
        //
        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        List<LotTransactionDTO> processLotTransactions = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();

        Map<String, LotTransactionDTO> targetTransactionByRefCode = new HashMap<>();
        List<LotTransactionDTO> sourceTransactions = new ArrayList<>();
        for (LotTransactionDTO transaction : lotTransactions) {
            if (isTargetTransaction(transaction)) {
                targetTransactionByRefCode.put(transaction.getRefCode(), transaction);
            } else if (isSourceTransaction(transaction)) {
                sourceTransactions.add(transaction);
                LotTransactionTransferDTO target = transaction.getLotTransactionTransferDTO();
                if (target != null && target.getItemId() != null) {
                    itemIds.add(target.getItemId());
                }
            }
            if (transaction.getItemId() != null) {
                itemIds.add(transaction.getItemId());
            }
        }
        Map<Long, ItemDTO> items = mdCatalog.itemsWithExchangesByIds(context, itemIds);

        // Helper Xu ly Source va Target
        Function<LotTransactionDTO, String> putTransactionToMap = dto -> {
            String lotTransactionKey = CalculationBusiness.buildKeyLotTransaction(dto);
            lotTransactionMap.put(lotTransactionKey, dto);

            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(dto.getLocationId()).ifPresent(locationIds::add);

            return lotTransactionKey;
        };

        for (LotTransactionDTO sourceDTO : sourceTransactions) {
            ItemDTO item = items.get(sourceDTO.getItemId());
            ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(item);
            if (itemError != null) {
                result.setValidate(ValidateUtils.handleError(validate,
                        itemError, isThrow, item.getCode()));
                return;
            }
            // Projection/phiếu cũ có thể thiếu mã; tái dùng Item đã đọc batch, không lookup theo từng lô.
            if (StringUtils.isBlank(sourceDTO.getItemCode()) && item != null) {
                sourceDTO.setItemCode(item.getCode());
                sourceDTO.setItemName(item.getName());
            }
            Map<String, Object> unitValidation =
                    validateAndNormalizeCalculationUnit(sourceDTO, validate, isThrow);
            if ("error".equals(unitValidation.get("status"))) {
                result.setValidate(unitValidation);
                return;
            }

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(sourceDTO.getUnitBase(), sourceDTO.getUnit())) {
                // Gan cho TransactionDTO
                BigDecimal baseQuantity = mdItemExchangeService.convertQuantity(
                        sourceDTO.getItemId(), sourceDTO.getUnit(),
                        sourceDTO.getUnitBase(), sourceDTO.getQuantity(), item);
                sourceDTO.setUnit(sourceDTO.getUnitBase());
                sourceDTO.setQuantity(baseQuantity);
            } else if (sourceDTO.getUnitBase() != null && mdItemExchangeService != null) {
                mdItemExchangeService.convertQuantity(
                        sourceDTO.getItemId(), sourceDTO.getUnit(),
                        sourceDTO.getUnitBase(), sourceDTO.getQuantity(), item);
            }

            LotTransactionDTO targetDTO = resolveTargetTransaction(sourceDTO, targetTransactionByRefCode);

            if (ObjectUtils.isEmpty(targetDTO)) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
                continue;
            }

            ItemDTO targetItem = items.get(targetDTO.getItemId());
            itemError = ValidateUtils.inventoryItemError(targetItem);
            if (itemError != null) {
                result.setValidate(ValidateUtils.handleError(validate,
                        itemError, isThrow, targetItem.getCode()));
                return;
            }
            if (StringUtils.isBlank(targetDTO.getItemCode()) && targetItem != null) {
                targetDTO.setItemCode(targetItem.getCode());
                targetDTO.setItemName(targetItem.getName());
            }
            unitValidation = validateAndNormalizeCalculationUnit(targetDTO, validate, isThrow);
            if ("error".equals(unitValidation.get("status"))) {
                result.setValidate(unitValidation);
                return;
            }

            normalizeTargetTransaction(sourceDTO, targetDTO);
            // Thiếu cả snapshot và mã danh mục phải dừng trước thay đổi tồn/sinh mã, tránh Map.of nhận null.
            if (StringUtils.isBlank(sourceDTO.getItemCode()) || StringUtils.isBlank(targetDTO.getItemCode())) {
                result.setValidate(ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.lot_transaction_not_blank_item_code, isThrow));
                return;
            }
            if (targetDTO.getLotId() != null && targetDTO.getLotId() > 0) {
                targetLotIds.add(targetDTO.getLotId());
            }
            putTransactionToMap.apply(targetDTO);

            // Xu ly sourceDTO
            Optional.ofNullable(sourceDTO.getLotId()).ifPresent(lotIds::add);
            putTransactionToMap.apply(sourceDTO);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, locationIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap =
                itemSiteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds);

        Set<Long> lockedLotIds = new HashSet<>(lotIds);
        lockedLotIds.addAll(targetLotIds);
        lotService.lockLotDates(context, lockedLotIds);
        // Lay du lieu va Map LotMaster
        Map<String, LotMasterDTO> lotMasterDTOByMap = lotService
                .getLotMasterDTOByIds(context, lotIds)
                .values().stream()
                .collect(Collectors.toMap(
                        CalculationBusiness::buildKeyLotMaster,
                        Function.identity(),
                        (oldValue, newValue) -> oldValue
                ));
        lotService.getLotMasterDTOByIdsAnyStatus(context, targetLotIds)
                .values().forEach(targetLot -> lotMasterDTOByMap.put(
                        CalculationBusiness.buildKeyLotMaster(targetLot), targetLot));

        if (lotMasterDTOByMap.isEmpty()) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
            result.setValidate(validate);
            return;
        }

        // Kiem tra Transaction map co bi thieu Key nao khong
        boolean hasMissingTransaction = lotMasterDTOByMap.keySet().stream()
                .anyMatch(key -> !lotTransactionMap.containsKey(key));

        if (hasMissingTransaction) {
            ValidateUtils.handleError(validate,
                    ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot, isThrow);
            result.setValidate(validate);
            return;
        }

        // Xu ly dieu chinh LotMaster & LotHistory
        sourceTransactions.forEach(dto -> {
            LotTransactionDTO targetTransactionDTO = resolveTargetTransaction(dto, targetTransactionByRefCode);
            if (ObjectUtils.isEmpty(targetTransactionDTO)) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
                return;
            }
            normalizeTargetTransaction(dto, targetTransactionDTO);

            String targetKey = buildTargetLotTransactionKey(dto, targetTransactionDTO);

            String sourceKey = CalculationBusiness.buildKeyLotTransaction(dto);
            LotMasterDTO sourceDTO = lotMasterDTOByMap.get(sourceKey);
            if (ObjectUtils.isEmpty(sourceDTO)) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot_source, isThrow);
                return;
            }
            Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
            if (!LotService.isNotExpired(sourceDTO.getExpiredDate(), now)
                    || !LotService.isNotExpired(sourceDTO.getExpiredDate(),
                    header.getTransDate())) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.lot_master_expiry_expired,
                        isThrow,
                        sourceDTO.getCode());
                return;
            }
            LotMasterDTO existingTarget = lotMasterDTOByMap.get(targetKey);
            if (existingTarget != null && (!Objects.equals(sourceDTO.getExpiredDate(), existingTarget.getExpiredDate())
                    || !Objects.equals(
                    ExpiryDates.date(sourceDTO.getManufacturedAt()),
                    ExpiryDates.date(existingTarget.getManufacturedAt())))) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.lot_master_expiry_dates_mismatch,
                        isThrow, existingTarget.getCode());
                return;
            }

            BigDecimal transferQty = Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO);
            if (transferQty.compareTo(BigDecimal.ZERO) <= 0) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity, isThrow);
                return;
            }
            if (sourceDTO.getAvailable().compareTo(transferQty) < 0) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability,
                        isThrow);
                return;
            }

            // Source: Giam theo transferQty, Luu ban cu + Lich su
            LotMasterDTO oldSourceDTO = MapperUtils.copy(sourceDTO, new LotMasterDTO());
            // Dieu chinh Lot nguon
            adjustSourceLot(sourceDTO, transferQty);
            sourceDTO.setDescription(buildTransferDescription(
                    header, dto, targetTransactionDTO, transferQty, false));
            processLotMasters.add(sourceDTO);
            processLotHistories.add(LotHistoryDTO.buildHistory(
                    sourceDTO, oldSourceDTO, header, dto,
                    ApplicationConstants.Command.DECREASE.name())
            );

            // Target: Cong so luong, luu ban cu + Lich su
            LotMasterDTO targetDTO = lotMasterDTOByMap.get(targetKey);
            LotMasterDTO oldTargetDTO = null;
            if (ObjectUtils.isEmpty(targetDTO)) {
                // Tao lo dich
                targetDTO = MapperUtils.copy(sourceDTO, new LotMasterDTO());
                targetDTO.setItemId(targetTransactionDTO.getItemId());
                targetDTO.setItemCode(targetTransactionDTO.getItemCode());
                targetDTO.setItemName(targetTransactionDTO.getItemName());
                targetDTO.setUnit(targetTransactionDTO.getUnit());
                String code = generateCode(context, Map.of(GenCodeType.ITEM.getValue(), targetDTO.getItemCode()));
                targetDTO.setCode(code);
                targetDTO.setTransCode(header.getTransCode());
                targetDTO.setId(snowflakeId.nextId());
                targetDTO.setSiteCode(targetTransactionDTO.getSiteCode());
                targetDTO.setWarehouseCode(targetTransactionDTO.getWarehouseCode());
                targetDTO.setLocationCode(targetTransactionDTO.getLocationCode());
                targetDTO.setSiteId(targetTransactionDTO.getSiteId());
                targetDTO.setWarehouseId(targetTransactionDTO.getWarehouseId());
                targetDTO.setLocationId(targetTransactionDTO.getLocationId());
                targetDTO.setAvailable(BigDecimal.ZERO);
                targetDTO.setQuantity(BigDecimal.ZERO);
                targetDTO.setTotalAmount(BigDecimal.ZERO);
                targetDTO.setStatus(ApplicationConstants.STATE_ACTIVE);
                targetDTO.setNew(true);
            } else {
                // Tao ra Lich su cho du lieu cu
                oldTargetDTO = MapperUtils.copy(targetDTO, new LotMasterDTO());
            }

            // Dieu chinh Lot dich
            BigDecimal sourceUnitCost = oldSourceDTO.getUnitCost();
            mergeLot(targetDTO, transferQty, sourceUnitCost);
            targetDTO.setDescription(buildTransferDescription(
                    header, dto, targetTransactionDTO, transferQty, true));
            processLotMasters.add(targetDTO);
            if (!Objects.equals(targetTransactionDTO.getLotId(), targetDTO.getId())) {
                targetTransactionDTO.setLotId(targetDTO.getId());
                targetTransactionDTO.setLotCode(targetDTO.getCode());
                targetTransactionDTO.setNew(false);
                processLotTransactions.add(targetTransactionDTO);
            }
            processLotHistories.add(LotHistoryDTO.buildHistory(
                    targetDTO, oldTargetDTO, header, dto, oldSourceDTO.getId(),
                    ApplicationConstants.Command.INCREASE.name())
            );

            // Xu ly Item Site & Item Site History
            String sourceItemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto);
            String targetItemSiteKey = buildItemSiteKey(isCompany, targetTransactionDTO);

            // Xu ly ItemWarehouse & ItemWarehouseHistory
            String sourceItemWarehouseKey = CalculationBusiness.buildKeyItemWarehouseSource(dto);
            String targetItemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(targetTransactionDTO);

            // 1. Process Source ItemWarehouse (decrease)
            ItemWarehouseDTO sourceItemWarehouseDTO = CalculationBusiness.processItemWarehouse(
                    sourceItemWarehouseKey, header, sourceDTO, dto, transferQty,
                    itemWareHouseDTOByMap, processItemWarehouseHistories, false
            );
            itemWareHouseDTOByMap.put(sourceItemWarehouseKey, sourceItemWarehouseDTO);

            // 2. Process Target ItemWarehouse (increase)
            ItemWarehouseDTO targetItemWarehouseDTO = CalculationBusiness.processItemWarehouse(
                    targetItemWarehouseKey, header, targetDTO, targetTransactionDTO, transferQty,
                    itemWareHouseDTOByMap, processItemWarehouseHistories, true
            );
            itemWareHouseDTOByMap.put(targetItemWarehouseKey, targetItemWarehouseDTO);

            // Một inv_transaction AUTO có thể được tách thành nhiều cặp lot.
            // Gom toàn bộ lượng và giá trị theo transaction trước khi cập nhật
            // item_site để chỉ sinh một history nguồn/đích và tính đúng WAC đích.
            SiteTransferKey siteTransferKey = new SiteTransferKey(
                    sourceItemSiteKey, targetItemSiteKey, dto.getInvTransactionId());
            siteTransfers.computeIfAbsent(siteTransferKey, ignored ->
                            new SiteTransferAccumulator(
                                    targetTransactionDTO.getPricingMethod(),
                                    targetTransactionDTO.getStandardCost()))
                    .add(transferQty, sourceUnitCost);
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

        processItemSiteTransfers(
                context, header, siteTransfers, itemSiteDTOByMap,
                processItemSiteHistories);

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Du lieu ItemSite can xu ly
        List<ItemSiteDTO> processItemSites = new ArrayList<>(itemSiteDTOByMap.values());

        result.setValidate(validate);
        result.setItemWarehouses(processItemWarehouses);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(processLotMasters);
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(processLotTransactions);
    }

    @Override
    protected void saveBatchOptionAll(Connection connection, RequestContext context, InvHeaderDTO invHeaderDTO,
                                      CalculationResult rs, boolean isSourceOther) {
        // Luu du lieu Ton kho
        itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

        if (isSourceOther) {
            // Chua can lam gi
        } else {
            if (ObjectUtils.isNotEmpty(rs.getLotTransactions())) {
                lotTransactionCustomRepo.processSaveAll(
                        connection, context, rs.getLotTransactions());
            }
            // Cap nhap Header
        }
    }

    private void adjustSourceLot(LotMasterDTO lot, BigDecimal qty) {
        BigDecimal unitCost = Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO);
        lot.setAvailable(lot.getAvailable().subtract(qty));
        lot.setQuantity(lot.getQuantity().subtract(qty));
        lot.setTotalAmount(unitCost.multiply(lot.getAvailable()));
        if (lot.getAvailable().compareTo(BigDecimal.ZERO) <= 0) {
            lot.setStatus(ApplicationConstants.STATUS_INACTIVE);
        }
    }

    static void mergeLot(LotMasterDTO target, BigDecimal qty, BigDecimal unitCost) {
        BigDecimal oldAvailable = Optional.ofNullable(target.getAvailable()).orElse(BigDecimal.ZERO);
        BigDecimal oldCost = Optional.ofNullable(target.getUnitCost()).orElse(BigDecimal.ZERO);
        BigDecimal incomingCost = Optional.ofNullable(unitCost).orElse(BigDecimal.ZERO);
        BigDecimal newAvailable = oldAvailable.add(qty);
        BigDecimal newValue = oldAvailable.multiply(oldCost).add(qty.multiply(incomingCost));
        BigDecimal newCost = newAvailable.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : newValue.divide(newAvailable, MathContext.DECIMAL128);

        target.setAvailable(newAvailable);
        target.setQuantity(Optional.ofNullable(target.getQuantity()).orElse(BigDecimal.ZERO).add(qty));
        target.setUnitCost(newCost);
        target.setTotalAmount(newValue);
        target.setStatus(ApplicationConstants.STATUS_ACTIVE);
    }

    static void processItemSiteTransfers(
            RequestContext context,
            InvHeaderDTO header,
            Map<SiteTransferKey, SiteTransferAccumulator> transfers,
            Map<String, ItemSiteDTO> itemSites,
            List<ItemSiteHistoryDTO> histories
    ) {
        transfers.forEach((key, transfer) -> CalculationBusiness.processItemSiteForTransfer(
                context,
                key.sourceItemSiteKey(),
                key.targetItemSiteKey(),
                header,
                Map.of(key.sourceItemSiteKey(), transfer.quantity()),
                Map.of(key.targetItemSiteKey(), transfer.quantity()),
                itemSites,
                histories,
                transfer.weightedUnitCost(),
                transfer.pricingMethod(),
                transfer.standardCost(),
                key.invTransactionId()
        ));
    }

    record SiteTransferKey(
            String sourceItemSiteKey,
            String targetItemSiteKey,
            Long invTransactionId
    ) {
    }

    static final class SiteTransferAccumulator {
        private BigDecimal quantity = BigDecimal.ZERO;
        private BigDecimal amount = BigDecimal.ZERO;
        private final String pricingMethod;
        private final BigDecimal standardCost;

        SiteTransferAccumulator(String pricingMethod, BigDecimal standardCost) {
            this.pricingMethod = pricingMethod;
            this.standardCost = standardCost;
        }

        void add(BigDecimal addedQuantity, BigDecimal unitCost) {
            BigDecimal safeQuantity = Optional.ofNullable(addedQuantity).orElse(BigDecimal.ZERO);
            BigDecimal safeCost = Optional.ofNullable(unitCost).orElse(BigDecimal.ZERO);
            quantity = quantity.add(safeQuantity);
            amount = amount.add(safeQuantity.multiply(safeCost));
        }

        BigDecimal quantity() {
            return quantity;
        }

        BigDecimal weightedUnitCost() {
            return quantity.compareTo(BigDecimal.ZERO) == 0
                    ? BigDecimal.ZERO
                    : amount.divide(quantity, MathContext.DECIMAL128);
        }

        String pricingMethod() {
            return pricingMethod;
        }

        BigDecimal standardCost() {
            return standardCost;
        }
    }

    private String buildTransferDescription(
            InvHeaderDTO header,
            LotTransactionDTO source,
            LotTransactionDTO target,
            BigDecimal quantity,
            boolean increase
    ) {
        String documentReference = ObjectUtils.isNotEmpty(header.getCode())
                ? header.getCode()
                : ObjectUtils.isNotEmpty(header.getDocumentNo())
                ? header.getDocumentNo()
                : String.valueOf(header.getId());
        String sourceStorage = ObjectUtils.isNotEmpty(source.getLocationCode())
                ? source.getLocationCode() : source.getWarehouseCode();
        String targetStorage = ObjectUtils.isNotEmpty(target.getLocationCode())
                ? target.getLocationCode() : target.getWarehouseCode();
        String direction = increase ? "nhập" : "xuất";

        return String.format(
                "Điều chuyển %s theo phiếu %s: hàng hóa %s, lô %s, từ %s đến %s, số lượng %s %s",
                direction,
                documentReference,
                source.getItemCode(),
                source.getLotCode(),
                sourceStorage,
                targetStorage,
                quantity,
                source.getUnit());
    }

    private boolean isSourceTransaction(LotTransactionDTO dto) {
        return Objects.equals(
                ApplicationConstants.TransferType.SOURCE.getValue(),
                Optional.ofNullable(dto.getRefType()).orElse("").toLowerCase()
        );
    }

    private boolean isTargetTransaction(LotTransactionDTO dto) {
        return Objects.equals(
                ApplicationConstants.TransferType.TARGET.getValue(),
                Optional.ofNullable(dto.getRefType()).orElse("").toLowerCase()
        );
    }

    /**
     * Một lần điều chuyển phải có đúng một vế nguồn và một vế đích cho mỗi refCode.
     * Luồng sync được phép truyền vế đích lồng trong vế nguồn, nhưng không được trộn
     * thêm một cặp trùng refCode hoặc truyền số lượng nguồn/đích khác nhau.
     */
    ApplicationConstants.ValidationCode validateTransferPairs(
            List<LotTransactionDTO> transactions
    ) {
        return TransferPairValidator.validateDTOs(transactions);
    }

    private LotTransactionDTO resolveTargetTransaction(
            LotTransactionDTO sourceDTO,
            Map<String, LotTransactionDTO> targetTransactionByRefCode
    ) {
        LotTransactionDTO targetDTO = targetTransactionByRefCode.get(sourceDTO.getRefCode());
        if (ObjectUtils.isNotEmpty(targetDTO)) {
            return targetDTO;
        }

        LotTransactionTransferDTO transferDTO = sourceDTO.getLotTransactionTransferDTO();
        if (ObjectUtils.isEmpty(transferDTO)) {
            return null;
        }

        targetDTO = MapperUtils.copy(sourceDTO, new LotTransactionDTO());
        targetDTO.setId(transferDTO.getId());
        targetDTO.setLotId(Optional.ofNullable(transferDTO.getLotId()).orElse(0L));
        targetDTO.setLotCode(transferDTO.getLotCode());
        targetDTO.setItemId(transferDTO.getItemId());
        targetDTO.setItemCode(transferDTO.getItemCode());
        targetDTO.setRefCode(transferDTO.getRefCode());
        targetDTO.setRefType(transferDTO.getRefType());
        targetDTO.setSiteCode(transferDTO.getSiteCode());
        targetDTO.setWarehouseCode(transferDTO.getWarehouseCode());
        targetDTO.setLocationCode(transferDTO.getLocationCode());
        targetDTO.setSiteId(transferDTO.getSiteId());
        targetDTO.setWarehouseId(transferDTO.getWarehouseId());
        targetDTO.setLocationId(transferDTO.getLocationId());
        targetDTO.setLocationType(transferDTO.getLocationType());
        targetDTO.setUnit(Optional.ofNullable(transferDTO.getUnit()).orElse(sourceDTO.getUnit()));
        targetDTO.setQuantity(Optional.ofNullable(transferDTO.getQuantity()).orElse(sourceDTO.getQuantity()));
        targetDTO.setUnitCost(Optional.ofNullable(transferDTO.getUnitCost()).orElse(sourceDTO.getUnitCost()));
        targetTransactionByRefCode.put(sourceDTO.getRefCode(), targetDTO);
        return targetDTO;
    }

    private void normalizeTargetTransaction(LotTransactionDTO sourceDTO, LotTransactionDTO targetDTO) {
        targetDTO.setLotId(Optional.ofNullable(targetDTO.getLotId()).orElse(0L));
        if (ObjectUtils.isEmpty(targetDTO.getLotCode())) {
            targetDTO.setLotCode(sourceDTO.getLotCode());
        }
        targetDTO.setItemId(Optional.ofNullable(targetDTO.getItemId()).orElse(sourceDTO.getItemId()));
        boolean sameItem = Objects.equals(sourceDTO.getItemId(), targetDTO.getItemId());
        if (sameItem) {
            targetDTO.setItemCode(ObjectUtils.isNotEmpty(targetDTO.getItemCode())
                    ? targetDTO.getItemCode() : sourceDTO.getItemCode());
            targetDTO.setItemName(ObjectUtils.isNotEmpty(targetDTO.getItemName())
                    ? targetDTO.getItemName() : sourceDTO.getItemName());
            targetDTO.setPricingMethod(ObjectUtils.isNotEmpty(targetDTO.getPricingMethod())
                    ? targetDTO.getPricingMethod() : sourceDTO.getPricingMethod());
            targetDTO.setStandardCost(Optional.ofNullable(targetDTO.getStandardCost())
                    .orElse(sourceDTO.getStandardCost()));
        }
        targetDTO.setUnitBase(ObjectUtils.isNotEmpty(targetDTO.getUnitBase())
                ? targetDTO.getUnitBase()
                : ObjectUtils.isNotEmpty(targetDTO.getUnit())
                ? targetDTO.getUnit() : sourceDTO.getUnitBase());
        targetDTO.setUnit(ObjectUtils.isNotEmpty(targetDTO.getUnit())
                ? targetDTO.getUnit() : targetDTO.getUnitBase());
        targetDTO.setQuantity(Optional.ofNullable(targetDTO.getQuantity()).orElse(sourceDTO.getQuantity()));
        targetDTO.setUnitCost(Optional.ofNullable(targetDTO.getUnitCost()).orElse(sourceDTO.getUnitCost()));
    }

    private String buildTargetLotTransactionKey(LotTransactionDTO sourceDTO, LotTransactionDTO targetDTO) {
        return StringUtils.buildKey(
                Optional.ofNullable(targetDTO.getLotId()).orElse(0L),
                targetDTO.getUnitBase(),
                targetDTO.getItemId(),
                targetDTO.getSiteId(),
                targetDTO.getWarehouseId(),
                targetDTO.getLocationId()
        );
    }

    private String buildItemSiteKey(boolean isCompany, LotTransactionDTO dto) {
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

}
