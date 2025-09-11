package com.xdp.inv.service;

import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.response.LotAllocationResponse;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.LotPickResponse;
import com.xdp.inv.dto.search.LotItemSearch;
import com.xdp.inv.dto.search.LotSearch;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotHistoryRepo;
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

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.Comparator;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;

    private final LotMasterRepo lotMasterRepo;
    private final LotHistoryRepo lotDetailRepo;
    private final CodeGeneratorService codeGeneratorService;

    @Transactional
    public void createLotsFromInvHeader(RequestContext context, InvHeader invHeader) {
//        if (!invHeader.getStatus().equals(ApplicationConstants.ENTITY_DRAFT)) {
//            throw new BusinessException(ApplicationConstants.ValidationCode.header_approve_not_create_lot);
//        }
        //todo test thì remove all lot
        removeAllLot(context, invHeader.getId());
        List<LotMasterRequest> itemTransactions = lotMasterRepo.findItemTransactionsWithItemForLot(context.getCompanyId(), invHeader.getId());
        List<LotHistory> histories = new ArrayList<>();
        if (itemTransactions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_item_not_found);
        }
        List<LotMaster> lotMasters = new ArrayList<>();
        itemTransactions.forEach(transaction -> {
            String lotCode = generateCode(context, transaction);
            LotMaster lotMaster = LotMaster.createLotMaster(context, transaction, lotCode);
            histories.add(lotMaster.createHistory(context, InvTransaction.class.getSimpleName(), transaction.getId()));
            lotMasters.add(lotMaster);
        });
        // Lưu tất cả lot masters trước
        lotMasterRepo.saveAll(lotMasters);
        lotDetailRepo.saveAll(histories);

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
        List<LotHistory> histories = new ArrayList<>();

        lotMasterRepo.getAllLotBy(context.getCompanyId(), splitRequestMap.keySet()).forEach(sourceLot -> {
            LotSplitRequest splitRequest = splitRequestMap.get(sourceLot.getId());
            splitRequest.setQuantity(sourceLot.getAvailable());
            splitRequest.calculateQuantities();
            if (splitRequest.getRemainder() < 0) {
                error.put(sourceLot.getId(), Map.of("quantity", MessageContext.getMessage(ApplicationConstants.ValidationCode.lot_insufficient_quantity.getMsg())));
            }
            //create split lot master
            List<LotMaster> splitLots = splitLotMaster(context, sourceLot, splitRequest, histories);
            lotMasters.addAll(splitLots);
            lotMasters.add(sourceLot);
        });

        if (!error.isEmpty()) {
            return Map.of("errors", error);
        }
        // Lưu tất cả lot masters trước
        lotMasterRepo.saveAll(lotMasters);
        lotDetailRepo.saveAll(histories);
        return Map.of();
    }

    public List<LotMaster> splitLotMaster(RequestContext context, LotMaster sourceLot, LotSplitRequest request, List<LotHistory> histories) {
        List<LotMaster> lotMasters = new ArrayList<>();
        AtomicLong index = new AtomicLong(sourceLot.getIndex());
        request.getItems().forEach(item -> {
            LotMaster targetLot = LotMaster.splitLotMaster(context, sourceLot, item, index.incrementAndGet());
            String code = generateCode(context, targetLot);
            targetLot.setCode(code);
            lotMasters.add(targetLot);
            histories.addAll(sourceLot.splitTo(context, targetLot, item));
        });
        return lotMasters;
    }

    @Transactional(readOnly = true)
    public LotMaster getLotById(RequestContext context, Long id) throws BusinessException {
        return lotMasterRepo.getById(context.getCompanyId(), id).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.lot_not_found));
    }

    @Transactional(readOnly = true)
    public List<LotMaster> getLotByIds(RequestContext context, Long warehouseId, Set<Long> ids) throws BusinessException {
        return lotMasterRepo.getByIds(context.getCompanyId(), warehouseId, ids);
    }

    @Transactional(readOnly = true)
    public Stream<LotMaster> findByIds(RequestContext context, Long warehouseId, Set<Long> ids) throws BusinessException {
        return lotMasterRepo.findByIds(context.getCompanyId(), warehouseId, ids);
    }

    /**
     * Transfer nhiều lot với số lượng khác nhau về target lot
     */
    @Transactional
    public void transferLots(RequestContext context, LotTransferRequest request) {
        if (request.getSources().size() < 2) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_minimum_required);
        }
        Set<String> codes = new HashSet<>();
        List<LotHistory> lotDetails = new ArrayList<>();

        Map<Long, TransferItem> sourceMapping = request.getSources().stream().collect(Collectors.toMap(TransferItem::getId, item -> item));
        //nếu source là target thì bỏ qua
        if (request.getTarget() != null && sourceMapping.containsKey(request.getTarget())) {
            sourceMapping.remove(request.getTarget());
        }
        //Tính toán các lot bị điều chuyển
        List<LotMaster> sources = lotMasterRepo.getAllLotBy(context.getCompanyId(), sourceMapping.keySet());

        //todo create LotValidationRules as config database or yaml
        validateLotsCompatibility(sources);
        LotMaster lotTarget = getOrCreateTargetLotForTransfer(context, request.getTarget(), sources);
        codes.add(lotTarget.getItemCode());
        //tạo giao dịch điều chuyển
        sources.forEach(source -> {
            TransferItem transferItem = sourceMapping.get(source.getId());
            // Tính toán số lượng transfer dựa trên type (UNIT hoặc PERCENT)
            Long transferQuantity = calculateTransferQuantity(source, transferItem);
            if (source.getAvailable() < transferQuantity) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_transfer_not_enough);
            }
            Double newUnitCost = calculateTransferUnitCost(sources, sourceMapping, request.getPriceMethod());
            if (newUnitCost == null) {
                newUnitCost = source.getUnitCost();
            }
            //giảm source cho lot target
            lotDetails.addAll(source.transferTo(context, Double.valueOf(transferQuantity), newUnitCost, lotTarget));
            codes.add(source.getItemCode());
        });
        if (codes.size() > 1) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_incompatible);
        }
        lotMasterRepo.save(lotTarget);
        lotMasterRepo.saveAll(sources);
        // Lưu các LotDetail đã tạo trước đó
        lotDetailRepo.saveAll(lotDetails);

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

    /**
     * Lấy lịch sử đầy đủ của một lot (sử dụng LotHistoryService)
     */
    @Transactional(readOnly = true)
    public Page<LotHistory> getLotFullHistory(RequestContext context, Long lotId, Pageable pageable) {
        LotMaster lotMaster = getLotById(context, lotId);
        return lotDetailRepo.findByLotMasterIdOrderByTransDateDesc(lotMaster.getId(), pageable);
    }

    /**
     * Điều chỉnh số lượng của lot
     *
     * @param context  RequestContext
     * @param lotId    ID của lot cần điều chỉnh
     * @param quantity Số lượng điều chỉnh (dương = tăng, âm = giảm)
     * @param reason   Lý do điều chỉnh
     */
    @Transactional
    public void adjustLotQuantity(RequestContext context, Long lotId, Double quantity, String reason) {
        LotMaster lot = getLotById(context, lotId);

        // Sử dụng method tự động tạo lịch sử từ LotMaster
        lot.adjustQuantity(context, quantity, reason);

        // Lưu thay đổi
        lotMasterRepo.save(lot);
    }

    /**
     * Đóng lot (set available = 0 và status = INACTIVE)
     *
     * @param context RequestContext
     * @param lotId   ID của lot cần đóng
     * @param reason  Lý do đóng lot
     */
    @Transactional
    public void closeLot(RequestContext context, Long lotId, String reason) {
        LotMaster lot = getLotById(context, lotId);

        // Sử dụng method tự động tạo lịch sử từ LotMaster
        LotHistory lotDetail = lot.close(context, reason);


        // Lưu thay đổi
        lotMasterRepo.save(lot);
        lotDetailRepo.save(lotDetail);
    }

    /**
     * Điều chỉnh số lượng cho nhiều lot cùng lúc
     *
     * @param context     RequestContext
     * @param adjustments Danh sách thông tin điều chỉnh
     */
    @Transactional
    public void adjustMultipleLots(RequestContext context, List<LotAdjustmentRequest> adjustments) {
        if (adjustments == null || adjustments.isEmpty()) {
            throw new BusinessException("Danh sách điều chỉnh không được để trống");
        }

        List<LotMaster> lotsToUpdate = new ArrayList<>();
        List<LotHistory> lotDetails = new ArrayList<>();

        for (LotAdjustmentRequest adjustment : adjustments) {
            LotMaster lot = getLotById(context, adjustment.getLotId());
            // Sử dụng method tự động tạo lịch sử từ LotMaster
            lotDetails.add(lot.adjustQuantity(context, adjustment.getQuantity(), adjustment.getReason()));

            lotsToUpdate.add(lot);
        }
        // Lưu tất cả thay đổi
        lotMasterRepo.saveAll(lotsToUpdate);

        log.info("Đã điều chỉnh {} lot thành công", adjustments.size());
    }

    /**
     * Đóng nhiều lot cùng lúc
     *
     * @param context       RequestContext
     * @param closeRequests Danh sách thông tin đóng lot
     */
    @Transactional
    public void closeMultipleLots(RequestContext context, List<LotCloseRequest> closeRequests) {
        if (closeRequests == null || closeRequests.isEmpty()) {
            throw new BusinessException("Danh sách đóng lot không được để trống");
        }

        List<LotMaster> lotsToClose = new ArrayList<>();

        for (LotCloseRequest closeRequest : closeRequests) {
            LotMaster lot = getLotById(context, closeRequest.getLotId());
            // Sử dụng method tự động tạo lịch sử từ LotMaster
            lot.close(context, closeRequest.getReason());
            lotsToClose.add(lot);
        }
        // Lưu tất cả thay đổi
        lotMasterRepo.saveAll(lotsToClose);

        log.info("Đã đóng {} lot thành công", closeRequests.size());
    }


    private void validateLotsCompatibility(List<LotMaster> lots) {
        validateLotsCompatibility(lots, null);
    }

    /**
     * Validate tính tương thích của các lot
     *
     * @param lots            Danh sách lot cần validate
     * @param validationRules Quy tắc validation
     */
    private void validateLotsCompatibility(List<LotMaster> lots, LotValidationRules validationRules) {
        if (validationRules == null) {
            validationRules = new LotValidationRules(); // Default rules
        }

        // Validate cùng item
        if (validationRules.isSameItemRequired()) {
            Set<Long> itemIds = lots.stream().map(LotMaster::getItemId).collect(Collectors.toSet());
            if (itemIds.size() > 1) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_merge_incompatible);
            }
        }

        // Validate cùng site
        if (validationRules.isSameSiteRequired()) {
            Set<Long> siteIds = lots.stream().map(LotMaster::getSiteId).collect(Collectors.toSet());
            if (siteIds.size() > 1) {
                throw new BusinessException("Các lot phải cùng site để thực hiện thao tác này");
            }
        }

        // Validate cùng warehouse
        if (validationRules.isSameWarehouseRequired()) {
            Set<Long> warehouseIds = lots.stream().map(LotMaster::getWarehouseId).collect(Collectors.toSet());
            if (warehouseIds.size() > 1) {
                throw new BusinessException("Các lot phải cùng warehouse để thực hiện thao tác này");
            }
        }

        // Validate trạng thái
        if (validationRules.isActiveStatusRequired()) {
            boolean hasInactiveLot = lots.stream().anyMatch(lot -> lot.getStatus().equals(ApplicationConstants.ENTITY_INACTIVE));
            if (hasInactiveLot) {
                throw new BusinessException("Không thể thực hiện thao tác với lot không hoạt động");
            }
        }
    }

    /**
     * Lấy hoặc tạo lot đích cho transfer
     *
     * @param context  RequestContext
     * @param targetId Thông tin transfer
     * @param sources  Danh sách lot nguồn
     * @return Lot đích
     */
    @Transactional(readOnly = true)
    protected LotMaster getOrCreateTargetLotForTransfer(RequestContext context, Long targetId,
                                                      List<LotMaster> sources) {
        if (targetId != null) {
            return getLotById(context, targetId);
        } else {
            // Tạo lot mới
            LotMaster lotMaster = sources.getFirst();
            String code = generateCode(context, lotMaster);
            return LotMaster.createLotMaster(context, lotMaster, code);
        }
    }

    /**
     * Lấy toàn bộ lot theo itemId và warehouseId
     *
     * @param context RequestContext
     * @return Danh sách lot
     */
    @Transactional(readOnly = true)
    public List<LotBasicResponse> getLotsByItemIdAndWarehouseId(RequestContext context, LotItemSearch search) {
        return lotMasterRepo.findByCompanyIdAndItemIdAndWarehouseId(context.getCompanyId(), search.getItemId(), search.getWarehouseId(), ApplicationConstants.ENTITY_ACTIVE);
    }

    /**
     * Tính toán phân bổ lot cho giao dịch xuất hàng
     * 
     * @param context RequestContext
     * @param request LotAllocationRequest
     * @return LotAllocationResponse
     */
    @Transactional(readOnly = true)
    public LotAllocationResponse calculateLotAllocation(RequestContext context, LotAllocationRequest request) {
        // Validate input
        validateAllocationRequest(request);
        
        // Lấy danh sách lot khả dụng cho item và warehouse
        List<LotMaster> availableLots = getAvailableLotsForAllocation(context, request);
        
        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }
        
        // Sắp xếp lot theo phương thức phân bổ
        List<LotMaster> sortedLots = sortLotsByAllocationMethod(availableLots, request.getAllocationMethod());
        
        // Tính toán phân bổ
        return performLotAllocation(request, sortedLots);
    }

    /**
     * Thực hiện phân bổ lot và cập nhật số lượng
     * 
     * @param context RequestContext
     * @param request LotAllocationRequest
     * @return LotAllocationResponse
     */
    @Transactional
    public LotAllocationResponse executeLotAllocation(RequestContext context, LotAllocationRequest request) {
        // Tính toán phân bổ
        LotAllocationResponse allocationResponse = calculateLotAllocation(context, request);
        
        if (!"SUCCESS".equals(allocationResponse.getStatus()) && !"PARTIAL".equals(allocationResponse.getStatus())) {
            return allocationResponse;
        }
        // Thực hiện cập nhật số lượng lot
        List<LotHistory> lotHistories = new ArrayList<>();
        
        for (LotAllocationItem allocation : allocationResponse.getAllocations()) {
            if (allocation.getAllocatedQuantity() > 0) {
                LotMaster lot = getLotById(context, allocation.getLotId());
                
                // Tạo LotActionInfo cho việc xuất hàng
                LotActionInfo lotActionInfo = LotActionInfo.createIssue(
                    ApplicationConstants.Command.DECREASE,
                    request.getTransType(),
                    request.getReason()
                );
                
                // Cập nhật số lượng lot
                LotHistory history = lot.split(context, allocation.getAllocatedQuantity(), lotActionInfo, lot);
                lotHistories.add(history);
            }
        }
        
        // Lưu lịch sử
        if (!lotHistories.isEmpty()) {
            lotDetailRepo.saveAll(lotHistories);
        }
        
        return allocationResponse;
    }

    /**
     * Validate yêu cầu phân bổ lot
     */
    private void validateAllocationRequest(LotAllocationRequest request) {
        if (request.getItemId() == null) {
            throw new BusinessException("ItemId không được để trống");
        }
        if (request.getWarehouseId() == null) {
            throw new BusinessException("WarehouseId không được để trống");
        }
        if (request.getRequiredQuantity() == null || request.getRequiredQuantity() <= 0) {
            throw new BusinessException("Số lượng yêu cầu phải lớn hơn 0");
        }
        if (request.getAllocationMethod() == null) {
            request.setAllocationMethod("FIFO"); // Default to FIFO
        }
    }

    /**
     * Lấy danh sách lot khả dụng cho phân bổ
     */
    private List<LotMaster> getAvailableLotsForAllocation(RequestContext context, LotAllocationRequest request) {
        return lotMasterRepo.findAvailableLotsForAllocation(
            context.getCompanyId(),
            request.getItemId(),
            request.getWarehouseId(),
            request.getSiteId(),
            ApplicationConstants.ENTITY_ACTIVE
        );
    }

    /**
     * Sắp xếp lot theo phương thức phân bổ
     */
    private List<LotMaster> sortLotsByAllocationMethod(List<LotMaster> lots, String allocationMethod) {
        if (allocationMethod == null) {
            allocationMethod = "FIFO";
        }
        
        switch (allocationMethod.toUpperCase()) {
            case "FIFO":
                // First In First Out - sắp xếp theo receiverDate tăng dần
                return lots.stream()
                    .sorted(Comparator.comparing(LotMaster::getReceiverDate))
                    .collect(Collectors.toList());
                    
            case "LIFO":
                // Last In First Out - sắp xếp theo receiverDate giảm dần
                return lots.stream()
                    .sorted(Comparator.comparing(LotMaster::getReceiverDate).reversed())
                    .collect(Collectors.toList());
                    
            case "FEFO":
                // First Expired First Out - sắp xếp theo expiredDate tăng dần
                return lots.stream()
                    .sorted(Comparator.comparing(LotMaster::getExpiredDate))
                    .collect(Collectors.toList());
                    
            case "AVERAGE":
                // Không cần sắp xếp đặc biệt, giữ nguyên thứ tự
                return lots;
                
            default:
                // Default to FIFO
                return sortLotsByAllocationMethod(lots, "FIFO");
        }
    }

    /**
     * Thực hiện tính toán phân bổ lot
     */
    private LotAllocationResponse performLotAllocation(LotAllocationRequest request, List<LotMaster> sortedLots) {
        List<LotAllocationItem> allocations = new ArrayList<>();
        double remainingQuantity = request.getRequiredQuantity();
        double totalAllocated = 0.0;
        List<String> warnings = new ArrayList<>();
        
        for (LotMaster lot : sortedLots) {
            if (remainingQuantity <= 0) {
                break;
            }
            
            double availableQuantity = lot.getAvailable();
            if (availableQuantity <= 0) {
                continue;
            }
            
            double allocatedQuantity = Math.min(remainingQuantity, availableQuantity);
            
            LotAllocationItem allocation = new LotAllocationItem();
            allocation.setLotId(lot.getId());
            allocation.setLotCode(lot.getCode());
            allocation.setAvailableQuantity(availableQuantity);
            allocation.setAllocatedQuantity(allocatedQuantity);
            allocation.setUnitCost(lot.getUnitCost());
            allocation.setExpiredDate(lot.getExpiredDate() != null ? lot.getExpiredDate().toString() : null);
            allocation.setReceiverDate(lot.getReceiverDate() != null ? lot.getReceiverDate().toString() : null);
            allocation.setPriority(1); // Có thể cải thiện logic priority sau
            
            allocations.add(allocation);
            totalAllocated += allocatedQuantity;
            remainingQuantity -= allocatedQuantity;
        }
        
        // Xác định trạng thái phân bổ
        String status;
        if (remainingQuantity <= 0) {
            status = "SUCCESS";
        } else if (totalAllocated > 0) {
            status = "PARTIAL";
            warnings.add("Chỉ phân bổ được " + totalAllocated + " / " + request.getRequiredQuantity());
        } else {
            status = "FAILED";
        }
        
        // Tạo response
        LotAllocationResponse response = new LotAllocationResponse();
        response.setItemId(request.getItemId());
        response.setItemCode(request.getItemCode());
        response.setRequiredQuantity(request.getRequiredQuantity());
        response.setAllocatedQuantity(totalAllocated);
        response.setRemainingQuantity(remainingQuantity);
        response.setAllocationMethod(request.getAllocationMethod());
        response.setStatus(status);
        response.setAllocations(allocations);
        response.setWarnings(warnings);
        
        // Tạo summary
        Map<String, Object> summary = new HashMap<>();
        summary.put("totalLotsUsed", allocations.size());
        summary.put("totalLotsAvailable", sortedLots.size());
        summary.put("allocationEfficiency", request.getRequiredQuantity() > 0 ? 
            (totalAllocated / request.getRequiredQuantity()) * 100 : 0);
        response.setSummary(summary);
        
        return response;
    }

    /**
     * Tính toán và thực hiện PICK lot cho đơn mua hàng
     * 
     * @param context RequestContext
     * @param request LotPickRequest
     * @return LotPickResponse
     */
    @Transactional(readOnly = true)
    public LotPickResponse calculateLotPick(RequestContext context, LotPickRequest request) {
        // Validate input
        validatePickRequest(request);
        
        // Lấy danh sách lot khả dụng cho item và warehouse
        List<LotMaster> availableLots = getAvailableLotsForPick(context, request);
        
        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }
        
        // Sắp xếp lot theo phương thức phân bổ
        List<LotMaster> sortedLots = sortLotsByAllocationMethod(availableLots, request.getAllocationMethod());
        
        // Tính toán PICK
        return performLotPick(request, sortedLots);
    }

    /**
     * Thực hiện PICK lot và cập nhật số lượng
     * 
     * @param context RequestContext
     * @param request LotPickRequest
     * @return LotPickResponse
     */
    @Transactional
    public LotPickResponse executeLotPick(RequestContext context, LotPickRequest request) {
        // Tính toán PICK
        LotPickResponse pickResponse = calculateLotPick(context, request);
        
        if (!"SUCCESS".equals(pickResponse.getStatus()) && !"PARTIAL".equals(pickResponse.getStatus())) {
            return pickResponse;
        }
        
        // Thực hiện cập nhật số lượng lot
        List<LotHistory> lotHistories = new ArrayList<>();
        
        for (LotPickItem pickItem : pickResponse.getPickItems()) {
            if (pickItem.getPickQuantity() > 0) {
                LotMaster lot = getLotById(context, pickItem.getLotId());
                
                // Tạo LotActionInfo cho việc PICK
                LotActionInfo lotActionInfo = LotActionInfo.createPick(ApplicationConstants.Command.DECREASE);
                lotActionInfo.setEntity(request.getTransType());
                
                // Cập nhật số lượng lot
                LotHistory history = lot.split(context, pickItem.getPickQuantity(), lotActionInfo, lot);
                lotHistories.add(history);
            }
        }
        
        // Lưu lịch sử
        if (!lotHistories.isEmpty()) {
            lotDetailRepo.saveAll(lotHistories);
        }
        
        return pickResponse;
    }

    /**
     * Validate yêu cầu PICK lot
     */
    private void validatePickRequest(LotPickRequest request) {
        if (request.getItemId() == null) {
            throw new BusinessException("ItemId không được để trống");
        }
        if (request.getWarehouseId() == null) {
            throw new BusinessException("WarehouseId không được để trống");
        }
        if (request.getRequiredQuantity() == null || request.getRequiredQuantity() <= 0) {
            throw new BusinessException("Số lượng yêu cầu phải lớn hơn 0");
        }
        if (request.getTransType() == null) {
            throw new BusinessException("TransType không được để trống");
        }
        if (request.getAllocationMethod() == null) {
            request.setAllocationMethod("FIFO"); // Default to FIFO
        }
    }

    /**
     * Lấy danh sách lot khả dụng cho PICK
     */
    private List<LotMaster> getAvailableLotsForPick(RequestContext context, LotPickRequest request) {
        return lotMasterRepo.findAvailableLotsForAllocation(
            context.getCompanyId(),
            request.getItemId(),
            request.getWarehouseId(),
            request.getSiteId(),
            ApplicationConstants.ENTITY_ACTIVE
        );
    }

    /**
     * Thực hiện tính toán PICK lot
     */
    private LotPickResponse performLotPick(LotPickRequest request, List<LotMaster> sortedLots) {
        List<LotPickItem> pickItems = new ArrayList<>();
        double remainingQuantity = request.getRequiredQuantity();
        double totalPicked = 0.0;
        List<String> warnings = new ArrayList<>();
        
        for (LotMaster lot : sortedLots) {
            if (remainingQuantity <= 0) {
                break;
            }
            
            double availableQuantity = lot.getAvailable();
            if (availableQuantity <= 0) {
                continue;
            }
            
            double pickQuantity = Math.min(remainingQuantity, availableQuantity);
            
            LotPickItem pickItem = new LotPickItem();
            pickItem.setLotId(lot.getId());
            pickItem.setLotCode(lot.getCode());
            pickItem.setAvailableQuantity(availableQuantity);
            pickItem.setPickQuantity(pickQuantity);
            pickItem.setUnitCost(lot.getUnitCost());
            pickItem.setExpiredDate(lot.getExpiredDate() != null ? lot.getExpiredDate().toString() : null);
            pickItem.setReceiverDate(lot.getReceiverDate() != null ? lot.getReceiverDate().toString() : null);
            pickItem.setPriority(1); // Có thể cải thiện logic priority sau
            
            pickItems.add(pickItem);
            totalPicked += pickQuantity;
            remainingQuantity -= pickQuantity;
        }
        
        // Xác định trạng thái PICK
        String status;
        if (remainingQuantity <= 0) {
            status = "SUCCESS";
        } else if (totalPicked > 0) {
            status = "PARTIAL";
            warnings.add("Chỉ PICK được " + totalPicked + " / " + request.getRequiredQuantity());
        } else {
            status = "FAILED";
        }
        
        // Tạo response
        LotPickResponse response = new LotPickResponse();
        response.setInvHeaderId(request.getInvHeaderId());
        response.setInvTransactionId(request.getInvTransactionId());
        response.setItemId(request.getItemId());
        response.setItemCode(request.getItemCode());
        response.setRequiredQuantity(request.getRequiredQuantity());
        response.setPickedQuantity(totalPicked);
        response.setRemainingQuantity(remainingQuantity);
        response.setAllocationMethod(request.getAllocationMethod());
        response.setStatus(status);
        response.setPickItems(pickItems);
        response.setWarnings(warnings);
        
        // Tạo summary
        Map<String, Object> summary = new HashMap<>();
        summary.put("totalLotsUsed", pickItems.size());
        summary.put("totalLotsAvailable", sortedLots.size());
        summary.put("pickEfficiency", request.getRequiredQuantity() > 0 ? 
            (totalPicked / request.getRequiredQuantity()) * 100 : 0);
        response.setSummary(summary);
        
        return response;
    }

}
