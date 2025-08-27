package com.xdp.inv.service;

import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.md.TransactionTypeDto;
import com.xdp.inv.dto.request.LotAdjustRequest;
import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.request.LotMergeRequest;
import com.xdp.inv.dto.request.LotSplitRequest;
import com.xdp.inv.dto.response.LotAdjustResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.search.LotSearch;
import com.xdp.inv.intergration.MasterDataService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotDetail;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotDetailRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;

    private final LotMasterRepo lotMasterRepo;
    private final LotDetailRepo lotDetailRepo;
    private final CodeGeneratorService codeGeneratorService;

    private final MasterDataService masterDataService;




    @Transactional
    public void createLotsFromInvHeader(RequestContext context, InvHeader invHeader) {
//        if (!invHeader.getStatus().equals(ApplicationConstants.ENTITY_DRAFT)) {
//            throw new BusinessException(ApplicationConstants.ValidationCode.header_approve_not_create_lot);
//        }
        //todo test thì remove all lot
        removeAllLot(context, invHeader.getId());
        List<LotMasterRequest> itemTransactions = lotMasterRepo.findItemTransactionsWithItemForLot(context.getCompanyId(), invHeader.getId());
        if (itemTransactions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_item_not_found);
        }
        List<LotMaster> lotMasters = new ArrayList<>();
        List<LotDetail> lotDetails = new ArrayList<>();
        LotActionInfo lotActionInfo=LotActionInfo.of(ApplicationConstants.TransactionType.LOT,ApplicationConstants.LotAction.CREATE,ApplicationConstants.Command.INCREASE);
        itemTransactions.forEach(transaction -> {
            String lotCode = generateCode(context, transaction);
            LotMaster lotMaster = LotMaster.createLotMaster(context, transaction, lotCode);
            LotDetail lotDetail = LotDetail.createFromMaster(context, lotActionInfo,InvTransaction.class.getSimpleName(),transaction.getId(), lotMaster);
            lotMasters.add(lotMaster);
            lotDetails.add(lotDetail);
        });
        lotMasterRepo.saveAll(lotMasters);
        lotDetailRepo.saveAll(lotDetails);
    }

    @Transactional
    public void createLotsFromInvHeader(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        createLotsFromInvHeader(context, invHeader);
    }

    /**
     * Tìm kiếm lots theo warehouse theo paging với các bộ lọc tùy chọn
     */
    @Transactional(readOnly = true)
    public Page<LotMasterResponse> search(RequestContext context,
                                                       LotSearch lotSearch,
                                                       Pageable pageable) {
        return lotMasterRepo.findByWarehouse(context.getCompanyId(),lotSearch.getSiteId(), lotSearch.getWarehouseId(),
                lotSearch.getCode(), lotSearch.getItemCode(), lotSearch.getFromExpired(), lotSearch.getToExpired(), lotSearch.getStatus(), pageable);
    }


    public void removeAllLot(RequestContext context, Long invHeaderId) {
        lotMasterRepo.deleteByHeaderId(context.getCompanyId(), invHeaderId);
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, LotMasterRequest request) {
        try {
            return generateCode(context, Map.of("ITEM", request.getItemCode()));
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    public String generateCode(RequestContext context, LotMaster request) {
        try {
            return generateCode(context, Map.of("ITEM", request.getItemCode()));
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
        List<LotDetail> lotDetails = new ArrayList<>();
        LotActionInfo lotActionInc=LotActionInfo.of(ApplicationConstants.TransactionType.LOT,ApplicationConstants.LotAction.SPLIT,ApplicationConstants.Command.INCREASE);
        LotActionInfo lotActionDec=LotActionInfo.of(ApplicationConstants.TransactionType.LOT,ApplicationConstants.LotAction.SPLIT,ApplicationConstants.Command.DECREASE);
        lotMasterRepo.getAllLotBy(context.getCompanyId(), splitRequestMap.keySet()).forEach(sourceLot -> {
            LotSplitRequest splitRequest = splitRequestMap.get(sourceLot.getId());
            splitRequest.setQuantity(sourceLot.getAvailable());
            splitRequest.calculateQuantities();
            if (splitRequest.getRemainder() < 0) {
                error.put(sourceLot.getId(), Map.of("quantity", MessageContext.getMessage(ApplicationConstants.ValidationCode.lot_insufficient_quantity.getMsg())));
            } else if (splitRequest.getRemainder() > 0) {
                sourceLot.setAvailable(splitRequest.getRemainder());
                lotMasters.add(sourceLot);
            } else if (splitRequest.getRemainder() == 0) {
                sourceLot.setAvailable(splitRequest.getRemainder());
                sourceLot.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            }
            LotDetail lotSourceDetail= LotDetail.createFromMaster(context,lotActionDec,sourceLot);
            lotDetails.add(lotSourceDetail);
            //create lot master
            List<LotMaster> splitLots = splitLotMaster(context, sourceLot, splitRequest);
            lotMasters.addAll(splitLots);
            //log split lot
            lotDetails.addAll(LotDetail.createFromMaster(context,lotActionInc,sourceLot, splitLots));
        });
        if (!error.isEmpty()) {
            return Map.of("errors", error);
        }
        lotMasterRepo.saveAll(lotMasters);
        lotDetailRepo.saveAll(lotDetails);
        return Map.of();
    }

    public List<LotMaster> splitLotMaster(RequestContext context, LotMaster master, LotSplitRequest request) {
        List<LotMaster> lotMasters = new ArrayList<>();
        AtomicLong index = new AtomicLong(master.getIndex());
        request.getItems().forEach(item -> {
            LotMaster lotMaster = LotMaster.splitLotMaster(context, master, item, index.incrementAndGet());
            String code= generateCode(context, lotMaster);
            lotMaster.setCode(code);
            lotMasters.add(lotMaster);
        });
        return lotMasters;
    }

    @Transactional(readOnly = true)
    public LotMaster getLotById(RequestContext context, Long id) throws BusinessException {
        return lotMasterRepo.getById(context.getCompanyId(), id).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.lot_not_found));
    }


    /**
     * Merge nhiều lot thành một lot duy nhất
     */
    @Transactional
    public void mergeLots(RequestContext context, LotMergeRequest request) {
        if (request.getSource().size() < 2) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_minimum_required);
        }
        // Validate và lấy thông tin các source lots
        List<LotMaster> sourceLots = new ArrayList<>();
        AtomicLong totalQuantity = new AtomicLong();
        Set<String> codes = new HashSet<>();
        LotActionInfo lotActionInc=LotActionInfo.of(ApplicationConstants.TransactionType.LOT,ApplicationConstants.LotAction.MERGE,ApplicationConstants.Command.INCREASE);
        LotActionInfo lotActionDec=LotActionInfo.of(ApplicationConstants.TransactionType.LOT,ApplicationConstants.LotAction.MERGE,ApplicationConstants.Command.DECREASE);

        lotMasterRepo.getAllLotBy(context.getCompanyId(), request.getSource()).forEach(lot -> {
            totalQuantity.getAndAdd(lot.getAvailable().longValue());
            codes.add(lot.getItemCode());
            sourceLots.add(lot);
        });
        if (codes.size() > 1) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_incompatible);
        }
        LotMaster lotTarget;
        if (request.getTarget() != null) {
            lotTarget = getLotById(context, request.getTarget());
        } else {
            LotMaster lotMaster=sourceLots.getFirst();
            String code = generateCode(context, lotMaster);
            lotTarget = LotMaster.createLotMaster(context, lotMaster, code);
        }
        lotTarget.setQuantity(totalQuantity.doubleValue());
        LotDetail lotDetailCreateOrIn = LotDetail.createFromMaster(context, lotTarget, lotTarget.getQuantity(), request.getTarget() != null ? "MERGE_IN" : "CREATE");
        lotMasterRepo.save(lotTarget);
        lotDetailRepo.save(lotDetailCreateOrIn);
        // record MERGE_OUT for each source
        sourceLots.forEach(src -> {
            lotDetailRepo.save(LotDetail.createFromMaster(context, src, -src.getAvailable(), "MERGE_OUT"));
        });
        lotMasterRepo.updateAvailable(context.getCompanyId(), 0L, ApplicationConstants.ENTITY_INACTIVE, request.getSource());
        //todo -> create lot detail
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
                .transType(sourceLot.getTransType())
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
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .lotMasterId(lotMasterId)
                .action(type)
                .quality(quality)
                .unit(unit)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(new Date())
                .modifiedDate(new Date())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
        lotDetailRepo.save(lotDetail);
    }

    /**
     * Tìm kiếm tất cả lot theo invHeader
     */
    public Page<LotMasterResponse> findLotsByInvHeader(RequestContext context, Long invHeaderId, LotSearch search, Pageable pageable) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        return lotMasterRepo.findAllByInvHeader(context.getCompanyId(), invHeader.getId(), search.getCode(),
                search.getItemCode(), search.getFromExpired(), search.getToExpired(), search.getStatus(), pageable);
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
     * Lấy toàn bộ lịch sử LotDetail theo lotMasterId (từ tạo đến đóng)
     */
    @Transactional(readOnly = true)
    public Page<LotDetail> getLotHistory(RequestContext context, Long lotMasterId, org.springframework.data.domain.Pageable pageable) {
        Pageable effectivePageable = pageable;
        if (effectivePageable.getSort().isUnsorted()) {
            effectivePageable = org.springframework.data.domain.PageRequest.of(
                    pageable.getPageNumber(), pageable.getPageSize(),
                    org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.ASC, "createDate")
            );
        }
        return lotDetailRepo.findByCompanyIdAndLotMasterId(context.getCompanyId(), lotMasterId, effectivePageable);
    }

}
