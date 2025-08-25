package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotAdjustRequest;
import com.xdp.inv.dto.request.LotMergeRequest;
import com.xdp.inv.dto.request.LotSplitRequest;
import com.xdp.inv.dto.response.LotAdjustResponse;
import com.xdp.inv.dto.response.LotMasterRequest;
import com.xdp.inv.dto.response.LotMergeResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotDetail;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotDetailRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;
    private final InvTransactionRepo itemTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final LotDetailRepo lotDetailRepo;
    private final CodeGeneratorService codeGeneratorService;


    @Transactional
    public void createLotsFromInvHeader(RequestContext context, InvHeader invHeader) {
//        if (!invHeader.getStatus().equals(ApplicationConstants.ENTITY_DRAFT)) {
//            throw new BusinessException(ApplicationConstants.ValidationCode.header_approve_not_create_lot);
//        }
        //todo test thì remove all lot
        removeAllLot(context, invHeader.getId());
        List<LotMasterRequest> itemTransactions = itemTransactionRepo.findItemTransactionsWithItemForLot(context.getCompanyId(), invHeader.getId());
        if (itemTransactions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_item_not_found);
        }
        List<LotMaster> lotMasters = new ArrayList<>();
        itemTransactions.forEach(transaction -> {
            String lotCode = generateCode(context, transaction);
            lotMasters.add(LotMaster.createLotMaster(context, transaction, lotCode));
        });
        lotMasterRepo.saveAll(lotMasters);
    }

    @Transactional
    public void createLotsFromInvHeader(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        createLotsFromInvHeader(context, invHeader);
    }


    public void removeAllLot(RequestContext context, Long invHeaderId) {
        lotMasterRepo.deleteByHeaderId(context.getCompanyId(), invHeaderId);
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, LotMasterRequest request) {
        try {
            return generateCode(context, Map.of("TRANSACTION", request.getCode()));
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    public String generateCode(RequestContext context, LotMaster request) {
        try {
            return generateCode(context, Map.of("TRANSACTION", request.getCode()));
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    protected String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return codeGeneratorService.generateCode(context, "Lot", null, request);
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    /**
     * Tách lot thành nhiều lot nhỏ hơn từ nhiều nguồn
     */
    @Transactional
    public Map<String, Object> splitLot(RequestContext context, List<LotSplitRequest> requests) {
        // Validate split sources
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_split_sources_required);
        }
        Map<Long, Object> error = new HashMap<>();
        Map<Long, LotSplitRequest> splitRequestMap = requests.stream().collect(Collectors.toMap(LotSplitRequest::getId, item -> item));
        List<LotMaster> lotMasters = new ArrayList<>();
        lotMasterRepo.getAllLotBy(context.getCompanyId(), splitRequestMap.keySet()).forEach(lotMaster -> {
            LotSplitRequest splitRequest = splitRequestMap.get(lotMaster.getId());
            splitRequest.setQuantity(lotMaster.getQuantity());
            if (splitRequest.getRemainder() < 0) {
                error.put(lotMaster.getId(), Map.of("quantity", MessageContext.getMessage(ApplicationConstants.ValidationCode.lot_insufficient_quantity.getMsg())));
            } else if (splitRequest.getRemainder() > 0) {
                lotMaster.setAvailable(splitRequest.getRemainder());
                lotMasters.add(lotMaster);
            } else if (splitRequest.getRemainder() == 0) {
                lotMaster.setAvailable(splitRequest.getRemainder());
                lotMaster.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            }
            lotMasters.addAll(splitLotMaster(context, lotMaster, splitRequest));
        });
        if (!error.isEmpty()) {
            return Map.of("errors", error);
        }
        lotMasterRepo.saveAll(lotMasters);
        return Map.of();
    }

    public List<LotMaster> splitLotMaster(RequestContext context, LotMaster master, LotSplitRequest request) {
        List<LotMaster> lotMasters = new ArrayList<>();
        request.calculateQuantities();
        AtomicLong index = new AtomicLong(master.getIndex());
        request.getItems().forEach(item -> {
            LotMaster lotSplit = LotMaster.splitLotMaster(context, master, item, index.addAndGet(1L));
            String code = generateCode(context, lotSplit);
            lotSplit.setCode(code);
            lotMasters.add(lotSplit);
        });
        return lotMasters;
    }

    /**
     * Merge nhiều lot thành một lot duy nhất
     */
    @Transactional
    public LotMergeResponse mergeLots(RequestContext context, LotMergeRequest request) {
        if (request.getSourceLotIds().size() < 2) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_minimum_required);
        }
        // Validate và lấy thông tin các source lots
        List<LotMaster> sourceLots = lotMasterRepo.findAllById(request.getSourceLotIds());
        if (sourceLots.size() != request.getSourceLotIds().size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        // Validate company ID
        sourceLots.forEach(lot -> {
            if (!lot.getCompanyId().equals(context.getCompanyId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
            }
        });

        // Validate compatibility (same item, unit, site, warehouse)
        LotMaster firstLot = sourceLots.get(0);
        for (LotMaster lot : sourceLots) {
            if (!lot.getItemId().equals(firstLot.getItemId()) ||
                    !lot.getUnit().equals(firstLot.getUnit()) ||
                    !lot.getSiteId().equals(firstLot.getSiteId()) ||
                    !lot.getWarehouseId().equals(firstLot.getWarehouseId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_incompatible);
            }
        }

        // Calculate total quantity
        Double totalQuantity = sourceLots.stream()
                .mapToDouble(LotMaster::getAvailable)
                .sum();

        // Generate target lot code
        String targetLotCode = request.getTargetLotCode() != null ?
                request.getTargetLotCode() :
                generateCode(context, createLotMasterRequestFromMerge(firstLot));

        // Create target lot
        LotMaster targetLot = LotMaster.builder()
                .id(com.xdp.lib.utils.SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(targetLotCode)
                .invTransactionId(firstLot.getInvTransactionId())
                .index(firstLot.getIndex())
                .itemCode(firstLot.getItemCode())
                .itemId(firstLot.getItemId())
                .receiverDate(request.getMergeDate() != null ? request.getMergeDate() : new Date())
                .siteId(request.getTargetSiteId() != null ? request.getTargetSiteId() : firstLot.getSiteId())
                .warehouseId(request.getTargetWarehouseId() != null ? request.getTargetWarehouseId() : firstLot.getWarehouseId())
                .expiredDate(firstLot.getExpiredDate())
                .quantity(totalQuantity)
                .available(totalQuantity)
                .unit(firstLot.getUnit())
                .unitCost(calculateAverageUnitCost(sourceLots))
                .totalAmount(calculateTotalAmount(calculateAverageUnitCost(sourceLots), totalQuantity))
                .build();

        LotMaster savedTargetLot = lotMasterRepo.save(targetLot);

        // Create lot detail for merge transaction
        createLotDetail(context, savedTargetLot.getId(), "MERGE", totalQuantity,
                "Merge from multiple lots", firstLot.getUnit());

        // Update source lots and create lot details
        List<LotMergeResponse.MergedLotInfo> mergedLotInfos = new ArrayList<>();
        for (LotMaster sourceLot : sourceLots) {
            // Create lot detail for source lot
            createLotDetail(context, sourceLot.getId(), "MERGE_OUT", -sourceLot.getAvailable(),
                    "Merged into lot " + targetLotCode, sourceLot.getUnit());

            // Update source lot status to inactive
            sourceLot.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            sourceLot.setAvailable(0.0);
            sourceLot.setModifiedDate(context.getRequestTime());
            sourceLot.setUpdateBy(context.getRequester());
            lotMasterRepo.save(sourceLot);

            mergedLotInfos.add(LotMergeResponse.MergedLotInfo.builder()
                    .lotId(sourceLot.getId())
                    .lotCode(sourceLot.getCode())
                    .quantity(sourceLot.getQuantity())
                    .note(request.getNote())
                    .build());
        }

        return LotMergeResponse.builder()
                .targetLotId(savedTargetLot.getId())
                .targetLotCode(savedTargetLot.getCode())
                .totalQuantity(savedTargetLot.getQuantity())
                .unit(savedTargetLot.getUnit())
                .siteId(savedTargetLot.getSiteId())
                .warehouseId(savedTargetLot.getWarehouseId())
                .mergeDate(request.getMergeDate() != null ? request.getMergeDate() : new Date())
                .sourceLots(mergedLotInfos)
                .build();
    }

    /**
     * Điều chỉnh số lượng của lot
     */
    @Transactional
    public LotAdjustResponse adjustLot(RequestContext context, LotAdjustRequest request) {
        // Validate lot
        LotMaster lot = lotMasterRepo.findById(request.getLotId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.lot_not_found));

        if (!lot.getCompanyId().equals(context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        Double previousQuantity = lot.getAvailable();
        Double newQuantity;
        String adjustmentType = request.getAdjustmentType();

        // Calculate new quantity based on adjustment type
        switch (adjustmentType) {
            case "INCREASE":
                newQuantity = previousQuantity + request.getQuantityAdjustment();
                break;
            case "DECREASE":
                if (request.getQuantityAdjustment() > previousQuantity) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.lot_insufficient_quantity);
                }
                newQuantity = previousQuantity - request.getQuantityAdjustment();
                break;
            case "CORRECT":
                newQuantity = request.getQuantityAdjustment();
                break;
            default:
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_invalid_adjustment_type);
        }

        // Update lot
        lot.setAvailable(newQuantity);
        lot.setModifiedDate(context.getRequestTime());
        lot.setUpdateBy(context.getRequester());
        lotMasterRepo.save(lot);

        // Create lot detail for adjustment
        createLotDetail(context, lot.getId(), "ADJUST",
                newQuantity - previousQuantity,
                request.getReason(),
                request.getUnit() != null ? request.getUnit() : lot.getUnit());

        return LotAdjustResponse.builder()
                .lotId(lot.getId())
                .lotCode(lot.getCode())
                .previousQuantity(previousQuantity)
                .newQuantity(newQuantity)
                .adjustmentAmount(request.getQuantityAdjustment())
                .unit(lot.getUnit())
                .adjustmentType(adjustmentType)
                .reason(request.getReason())
                .adjustDate(request.getAdjustDate() != null ? request.getAdjustDate() : new Date())
                .note(request.getNote())
                .build();
    }


    /**
     * Helper method để tạo LotMasterRequest từ merge operation
     */
    private LotMasterRequest createLotMasterRequestFromMerge(LotMaster sourceLot) {
        return LotMasterRequest.builder()
                .id(sourceLot.getInvTransactionId())
                .code(sourceLot.getCode())
                .itemId(sourceLot.getItemId())
                .itemCode(sourceLot.getItemCode())
                .siteId(sourceLot.getSiteId())
                .warehouseId(sourceLot.getWarehouseId())
                .quantity(sourceLot.getQuantity())
                .unit(sourceLot.getUnit())
                .cost(sourceLot.getUnitCost())
                .totalAmount(sourceLot.getTotalAmount())
                .transDate(new Date())
                .build();
    }

    /**
     * Helper method để tạo LotDetail
     */
    private void createLotDetail(RequestContext context, Long lotMasterId, String type,
                                 Double quality, String note, String unit) {
        LotDetail lotDetail = LotDetail.builder()
                .id(com.xdp.lib.utils.SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lotMasterId(lotMasterId)
                .itemId(null) // Will be set from LotMaster
                .transDate(new Date())
                .type(type)
                .quality(quality)
                .invoiceNo(note)
                .unit(unit)
                .build();

        lotDetailRepo.save(lotDetail);
    }

    /**
     * Helper method để tính tổng amount
     */
    private BigDecimal calculateTotalAmount(Double unitCost, Double quantity) {
        if (unitCost == null || quantity == null) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(unitCost * quantity);
    }

    /**
     * Tìm kiếm tất cả lot theo invHeader
     */
    public Page<LotMaster> findLotsByInvHeader(RequestContext context, Long invHeaderId, Pageable pageable) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        return lotMasterRepo.findAllByInvHeader(context.getCompanyId(), invHeader.getId(), pageable);
    }

    /**
     * Đếm số lượng lot theo invHeader
     */
    public Long countLotsByInvHeader(RequestContext context, Long invHeaderId) {
        // Validate invHeader tồn tại
        invHeaderService.findById(context, invHeaderId);

        return lotMasterRepo.countByInvHeader(context.getCompanyId(), invHeaderId);
    }

    /**
     * Helper method để tính average unit cost
     */
    private Double calculateAverageUnitCost(List<LotMaster> lots) {
        if (lots.isEmpty()) {
            return 0.0;
        }

        double totalCost = lots.stream()
                .mapToDouble(lot -> lot.getUnitCost() != null ? lot.getUnitCost() * lot.getAvailable() : 0.0)
                .sum();

        double totalQuantity = lots.stream()
                .mapToDouble(LotMaster::getAvailable)
                .sum();

        return totalQuantity > 0 ? totalCost / totalQuantity : 0.0;
    }
}
