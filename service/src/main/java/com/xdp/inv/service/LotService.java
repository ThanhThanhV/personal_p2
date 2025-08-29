package com.xdp.inv.service;

import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.search.LotSearch;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotDetail;
import com.xdp.inv.model.LotMaster;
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
        List<LotMasterRequest> itemTransactions = lotMasterRepo.findItemTransactionsWithItemForLot(context.getCompanyId(), invHeader.getId());
        if (itemTransactions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_item_not_found);
        }
        List<LotMaster> lotMasters = new ArrayList<>();
        List<LotDetail> lotDetails = new ArrayList<>();
        LotActionInfo lotActionInfo = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.CREATE, ApplicationConstants.Command.INCREASE);
        itemTransactions.forEach(transaction -> {
            String lotCode = generateCode(context, transaction);
            LotMaster lotMaster = LotMaster.createLotMaster(context, transaction, lotCode);
            LotDetail lotDetail = LotDetail.createFromMaster(context, lotActionInfo, InvTransaction.class.getSimpleName(), transaction.getId(), lotMaster);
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
        return lotMasterRepo.findByWarehouse(context.getCompanyId(), lotSearch.getSiteId(), lotSearch.getWarehouseId(),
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
        LotActionInfo lotActionInc = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.SPLIT, ApplicationConstants.Command.INCREASE);
        LotActionInfo lotActionDec = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.SPLIT, ApplicationConstants.Command.DECREASE);
        lotMasterRepo.getAllLotBy(context.getCompanyId(), splitRequestMap.keySet()).forEach(sourceLot -> {
            LotSplitRequest splitRequest = splitRequestMap.get(sourceLot.getId());
            splitRequest.setQuantity(sourceLot.getAvailable());
            splitRequest.calculateQuantities();
            if (splitRequest.getRemainder() < 0) {
                error.put(sourceLot.getId(), Map.of("quantity", MessageContext.getMessage(ApplicationConstants.ValidationCode.lot_insufficient_quantity.getMsg())));
            } else if (splitRequest.getRemainder() > 0) {
                sourceLot.setAvailable(splitRequest.getRemainder());
            } else if (splitRequest.getRemainder() == 0) {
                sourceLot.setAvailable(splitRequest.getRemainder());
                sourceLot.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            }
            lotMasters.add(sourceLot);
            LotDetail lotSourceDetail = LotDetail.createFromMaster(context, lotActionDec, sourceLot);
            lotDetails.add(lotSourceDetail);
            //create split lot master
            List<LotMaster> splitLots = splitLotMaster(context, sourceLot, splitRequest);
            lotMasters.addAll(splitLots);
            //log split lot
            lotDetails.addAll(LotDetail.createFromMaster(context, lotActionInc, sourceLot, splitLots));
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
            String code = generateCode(context, lotMaster);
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
        Set<Double> unitCosts = new HashSet<>();
        AtomicLong totalAmount = new AtomicLong();

        lotMasterRepo.getAllLotBy(context.getCompanyId(), request.getSource()).forEach(lot -> {
            totalQuantity.getAndAdd(lot.getAvailable().longValue());
            codes.add(lot.getItemCode());
            unitCosts.add(lot.getUnitCost());
            totalAmount.getAndAdd(lot.getTotalAmount().longValue());
            sourceLots.add(lot);
        });

        if (codes.size() > 1) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_incompatible);
        }
        // Tính toán giá mới theo priceMethod
        Double newUnitCost = calculateNewUnitCost(sourceLots, request.getPriceMethod());
        LotMaster lotTarget;
        if (request.getTarget() != null) {
            lotTarget = getLotById(context, request.getTarget());
            // Cập nhật giá cho lot đích nếu cần
            if (newUnitCost != null && !newUnitCost.equals(lotTarget.getUnitCost())) {
                lotTarget.setUnitCost(newUnitCost);
                lotTarget.setTotalAmount(BigDecimal.valueOf(lotTarget.getQuantity()).multiply(BigDecimal.valueOf(newUnitCost)));
            }
        } else {
            LotMaster lotMaster = sourceLots.getFirst();
            String code = generateCode(context, lotMaster);
            lotTarget = LotMaster.createLotMaster(context, lotMaster, code);
            // Cập nhật giá cho lot mới
            if (newUnitCost != null) {
                lotTarget.setUnitCost(newUnitCost);
                lotTarget.setTotalAmount(BigDecimal.valueOf(lotTarget.getQuantity()).multiply(BigDecimal.valueOf(newUnitCost)));
            }
        }
        lotTarget.setQuantity(totalQuantity.doubleValue());
        lotTarget.setAvailable(totalQuantity.doubleValue());
        // Lưu lot đích
        lotMasterRepo.save(lotTarget);

        // Tạo LotActionInfo cho merge operation
        LotActionInfo lotActionInc = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.MERGE, ApplicationConstants.Command.INCREASE);
        LotActionInfo lotActionDec = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.MERGE, ApplicationConstants.Command.DECREASE);

        // Tạo LotDetail cho lot đích (INCREASE command)
        LotDetail lotDetailCreateOrIn = LotDetail.createFromMaster(context, lotActionInc, lotTarget);
        lotDetailRepo.save(lotDetailCreateOrIn);
        // Tạo LotDetail cho từng lot nguồn (DECREASE command)
        List<LotDetail> mergeOutDetails = new ArrayList<>();
        sourceLots.forEach(src -> {
            LotDetail mergeOutDetail = LotDetail.createFromMaster(context, lotActionDec, src);
            mergeOutDetails.add(mergeOutDetail);
        });
        lotDetailRepo.saveAll(mergeOutDetails);
        if (request.getTarget() == null) {
            lotMasterRepo.updateAvailable(context.getCompanyId(), 0L, ApplicationConstants.ENTITY_INACTIVE, request.getSource());
        }
    }


    /**
     * Transfer nhiều lot với số lượng khác nhau về target lot
     */
    @Transactional
    public void transferLots(RequestContext context, LotTransferRequest request) {
        if (request.getSources().size() < 2) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_minimum_required);
        }
        // Validate và lấy thông tin các source lots
        List<LotMaster> sourceLots = new ArrayList<>();
        AtomicLong totalQuantity = new AtomicLong();
        Set<String> codes = new HashSet<>();
        Set<Double> unitCosts = new HashSet<>();
        AtomicLong totalAmount = new AtomicLong();
        List<LotDetail> lotDetails = new ArrayList<>();
        Map<Long, TransferItem> sourceMapping = request.getSources().stream().collect(Collectors.toMap(TransferItem::getId, item -> item));
        //nếu source là target thì bỏ qua
        if (request.getTarget() != null && sourceMapping.containsKey(request.getTarget())) {
            sourceMapping.remove(request.getTarget());
        }
        List<LotMaster> sources = new ArrayList<>();
        LotActionInfo lotActionDec = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.TRANSFER, ApplicationConstants.Command.DECREASE);
        //Tính toán các lot bị điều chuyển
        lotMasterRepo.getAllLotBy(context.getCompanyId(), sourceMapping.keySet()).forEach(lot -> {
            TransferItem transferItem = sourceMapping.get(lot.getId());
            // Tính toán số lượng transfer dựa trên type (UNIT hoặc PERCENT)
            long transferQuantity = calculateTransferQuantity(lot, transferItem);
            if (lot.getAvailable() < transferQuantity) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_transfer_not_enough);
            }
            totalQuantity.getAndAdd(transferQuantity);
            codes.add(lot.getItemCode());
            unitCosts.add(lot.getUnitCost());
            // Tính totalAmount dựa trên số lượng transfer thực tế
            totalAmount.getAndAdd(BigDecimal.valueOf(transferQuantity).multiply(BigDecimal.valueOf(lot.getUnitCost())).longValue());
            sourceLots.add(lot);
            lot.setAvailable(lot.getAvailable() - transferQuantity);
            //if Available =0 inactive lot
            if (lot.getAvailable().equals(0.0)) {
                lot.setStatus(ApplicationConstants.ENTITY_INACTIVE);
            }
            lot.setTotalAmount(BigDecimal.valueOf(lot.getAvailable()).multiply(BigDecimal.valueOf(lot.getUnitCost())));
            sources.add(lot);
            lotDetails.add(LotDetail.createFromMaster(context, lotActionDec, lot));
        });
        if (codes.size() > 1) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_incompatible);
        }


        // Tính toán giá mới theo priceMethod và số lượng transfer thực tế
        Double newUnitCost = calculateTransferUnitCost(sourceLots, sourceMapping, request.getPriceMethod());
        LotMaster lotTarget;
        if (request.getTarget() != null) {
            lotTarget = getLotById(context, request.getTarget());
        } else {
            //tạo lot mới
            LotMaster lotMaster = sourceLots.getFirst();
            String code = generateCode(context, lotMaster);
            lotTarget = LotMaster.createLotMaster(context, lotMaster, code);
        }
        if (newUnitCost != null && !newUnitCost.equals(lotTarget.getUnitCost())) {
            lotTarget.setUnitCost(newUnitCost);
        }
        totalQuantity.getAndAdd(lotTarget.getAvailable().longValue());
        lotTarget.setAvailable(totalQuantity.doubleValue());
        lotTarget.setTotalAmount(BigDecimal.valueOf(lotTarget.getQuantity()).multiply(BigDecimal.valueOf(lotTarget.getUnitCost())));
        // Lưu lot đích
        lotMasterRepo.save(lotTarget);
        //
        lotMasterRepo.saveAll(sources);
        // Tạo LotActionInfo cho transfer operation
        LotActionInfo lotActionInc = LotActionInfo.of(ApplicationConstants.TransactionType.LOT, ApplicationConstants.LotAction.TRANSFER, ApplicationConstants.Command.INCREASE);
        // Tạo LotDetail cho lot đích (INCREASE command)
        LotDetail lotDetailCreateOrIn = LotDetail.createFromMaster(context, lotActionInc, lotTarget);
        lotDetailRepo.save(lotDetailCreateOrIn);

        // Tạo LotDetail cho từng lot nguồn (DECREASE command) với số lượng transfer thực tế
        List<LotDetail> transferOutDetails = new ArrayList<>();
        sourceLots.forEach(src -> {
            TransferItem transferItem = sourceMapping.get(src.getId());
            long transferQuantity = calculateTransferQuantity(src, transferItem);

            // Tạo LotDetail với số lượng transfer thực tế
            LotDetail transferOutDetail = LotDetail.createFromMaster(context, lotActionDec, src);
            transferOutDetails.add(transferOutDetail);
        });
        lotDetailRepo.saveAll(transferOutDetails);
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

    /**
     * Tính toán số lượng transfer dựa trên type (UNIT hoặc PERCENT)
     */
    private long calculateTransferQuantity(LotMaster lot, TransferItem transferItem) {
        if (transferItem.getQuantity() == null) {
            return lot.getAvailable().longValue();
        }

        String type = transferItem.getType() != null ? transferItem.getType().toUpperCase() : "UNIT";

        switch (type) {
            case "UNIT":
                // Trường hợp UNIT: quantity là số lượng tuyệt đối
                long unitQuantity = transferItem.getQuantity().longValue();
                // Kiểm tra không vượt quá available
                return Math.min(unitQuantity, lot.getAvailable().longValue());

            case "PERCENT":
                // Trường hợp PERCENT: quantity là phần trăm (0-100)
                double percent = transferItem.getQuantity();
                if (percent <= 0 || percent > 100) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request, "Percent must be between 0 and 100");
                }
                // Tính số lượng dựa trên phần trăm của available
                long percentQuantity = Math.round(lot.getAvailable() * percent / 100.0);
                return Math.min(percentQuantity, lot.getAvailable().longValue());

            default:
                // Default to UNIT
                long defaultQuantity = transferItem.getQuantity().longValue();
                return Math.min(defaultQuantity, lot.getAvailable().longValue());
        }
    }

    /**
     * Tính toán giá mới khi merge lot theo priceMethod
     */
    private Double calculateNewUnitCost(List<LotMaster> sourceLots, String priceMethod) {
        if (priceMethod == null) {
            priceMethod = "AVG"; // Default to AVG if not specified
        }

        // Kiểm tra xem tất cả các lot có cùng giá không
        Set<Double> uniqueUnitCosts = sourceLots.stream()
                .map(LotMaster::getUnitCost)
                .collect(Collectors.toSet());

        // Nếu tất cả cùng giá thì không cần tính toán lại
        if (uniqueUnitCosts.size() == 1) {
            return null; // Return null để không thay đổi giá
        }

        switch (priceMethod.toUpperCase()) {
            case "AVG":
                // Tính giá trung bình theo trọng số (quantity)
                double totalWeightedCost = 0.0;
                double totalWeight = 0.0;

                for (LotMaster lot : sourceLots) {
                    double weight = lot.getAvailable();
                    totalWeightedCost += lot.getUnitCost() * weight;
                    totalWeight += weight;
                }

                return totalWeight > 0 ? totalWeightedCost / totalWeight : null;

            case "TARGET":
                // Lấy giá của lot đích (nếu có)
                // Trong trường hợp này, giá sẽ được giữ nguyên từ lot đích
                return null;

            default:
                // Default to AVG
                return calculateNewUnitCost(sourceLots, "AVG");
        }
    }

    /**
     * Tính toán giá mới khi transfer lot theo priceMethod và số lượng transfer thực tế
     */
    private Double calculateTransferUnitCost(List<LotMaster> sourceLots, Map<Long, TransferItem> sourceMapping, String priceMethod) {
        if (priceMethod == null) {
            priceMethod = "AVG"; // Default to AVG if not specified
        }
        // Kiểm tra xem tất cả các lot có cùng giá không
        Set<Double> uniqueUnitCosts = sourceLots.stream()
                .map(LotMaster::getUnitCost)
                .collect(Collectors.toSet());

        // Nếu tất cả cùng giá thì không cần tính toán lại
        if (uniqueUnitCosts.size() == 1) {
            return null; // Return null để không thay đổi giá
        }

        switch (priceMethod.toUpperCase()) {
            case "AVG":
                // Tính giá trung bình theo trọng số (số lượng transfer thực tế)
                double totalWeightedCost = 0.0;
                double totalWeight = 0.0;

                for (LotMaster lot : sourceLots) {
                    TransferItem transferItem = sourceMapping.get(lot.getId());
                    // Sử dụng số lượng transfer thực tế thay vì available
                    double weight = calculateTransferQuantity(lot, transferItem);
                    totalWeightedCost += lot.getUnitCost() * weight;
                    totalWeight += weight;
                }

                return totalWeight > 0 ? totalWeightedCost / totalWeight : null;

            case "TARGET":
                // Lấy giá của lot đích (nếu có)
                // Trong trường hợp này, giá sẽ được giữ nguyên từ lot đích
                return null;

            default:
                // Default to AVG
                return calculateTransferUnitCost(sourceLots, sourceMapping, "AVG");
        }
    }
}
