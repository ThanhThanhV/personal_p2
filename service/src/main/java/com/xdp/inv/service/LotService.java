package com.xdp.inv.service;

import com.xdp.inv.dto.LotActionInfo;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.response.ItemResponse;
import com.xdp.inv.dto.response.LotAllocationResponse;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.LotPickResponse;
import com.xdp.inv.dto.search.LotItemSearch;
import com.xdp.inv.dto.search.LotSearch;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.strategy.inv_header.InvHeaderRecord;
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
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;

    private final LotMasterRepo lotMasterRepo;
    private final LotHistoryRepo lotDetailRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final CodeGeneratorService codeGeneratorService;
    private final ItemExchangeService itemExchangeService;
    private final ItemWarehouseRepo itemWarehouseRepo;

    @Transactional
    public InvHeaderRecord createLotsFromInvHeader(RequestContext context, InvHeader invHeader) {
//        if (!invHeader.getStatus().equals(ApplicationConstants.ENTITY_DRAFT)) {
//            throw new BusinessException(ApplicationConstants.ValidationCode.header_approve_not_create_lot);
//        }

        if (Set.of(ApplicationConstants.TransactionType.INV.name(), ApplicationConstants.TransactionType.ADJ.name())
                .contains(invHeader.getTransaction())) {
            return new InvHeaderRecord(invHeader, List.of(), List.of());
        }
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
            if (!transaction.getBaseUnit().equals(transaction.getUnit())) {
                Double baseQuantity = itemExchangeService.convertQuantity(context, transaction.getItemId(), transaction.getUnit(), transaction.getBaseUnit(), transaction.getQuantity());
                lotMaster.setQuantity(baseQuantity);
                lotMaster.setUnit(transaction.getBaseUnit());
                Double amount = transaction.getTotalAmount().longValue() / baseQuantity;
                lotMaster.setUnitCost(amount);
            }
            histories.add(lotMaster.createHistory(context, InvTransaction.class.getSimpleName(), transaction.getId()));
            lotMasters.add(lotMaster);
        });

        // Luu du lieu
        lotMasterRepo.saveAll(lotMasters);
        lotDetailRepo.saveAll(histories);

        return new InvHeaderRecord(invHeader, lotMasters, histories);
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
            // Create split lot master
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
        LotActionInfo lotActionDec = LotActionInfo.createSplit(ApplicationConstants.Command.DECREASE);
        histories.add(LotHistory.createHistoryPrev(context, lotActionDec, sourceLot));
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
    /**
     * Tính toán giá mới khi merge lot theo priceMethod
     * @deprecated Use calculateTransferUnitCost instead
     * @param sourceLots List of source lots
     * @param priceMethod Pricing method to use
     * @return Calculated unit cost or null if no change needed
     */
    @Deprecated
    protected Double calculateNewUnitCost(List<LotMaster> sourceLots, String priceMethod) {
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
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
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
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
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
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
        }

        // Validate cùng warehouse
        if (validationRules.isSameWarehouseRequired()) {
            Set<Long> warehouseIds = lots.stream().map(LotMaster::getWarehouseId).collect(Collectors.toSet());
            if (warehouseIds.size() > 1) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
        }

        // Validate trạng thái
        if (validationRules.isActiveStatusRequired()) {
            boolean hasInactiveLot = lots.stream().anyMatch(lot -> lot.getStatus().equals(ApplicationConstants.ENTITY_INACTIVE));
            if (hasInactiveLot) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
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
        return lotMasterRepo.findByCompanyIdAndItemIdAndWarehouseId(context.getCompanyId(), search.getItemId(), search.getUnit(), search.getWarehouseId(),
                ApplicationConstants.ENTITY_ACTIVE);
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

        // Tính toán phân bổ
        return performLotAllocation(request, availableLots);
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
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_item_id_required);
        }
        if (request.getWarehouseId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (request.getRequiredQuantity() == null || request.getRequiredQuantity() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_quantity_required);
        }
        if (request.getAllocationMethod() == null) {
            request.setAllocationMethod("FIFO"); // Default to FIFO
        }
    }

    /**
     * Lấy danh sách lot khả dụng cho phân bổ
     */
    private List<LotMaster> getAvailableLotsForAllocation(RequestContext context, LotAllocationRequest request) {
        String method = request.getAllocationMethod() != null ? request.getAllocationMethod().toUpperCase() : "FIFO";
        if ("FEFO".equals(method)) {
            return lotMasterRepo.findAvailableLotsForAllocationFefo(
                    context.getCompanyId(),
                    request.getItemId(),
                    request.getUnit(),
                    request.getWarehouseId(),
                    request.getSiteId(),
                    ApplicationConstants.ENTITY_ACTIVE
            );
        }
        // Default FIFO (receiverDate ASC)
        return lotMasterRepo.findAvailableLotsForAllocation(
                context.getCompanyId(),
                request.getItemId(),
                request.getUnit(),
                request.getWarehouseId(),
                request.getSiteId(),
                ApplicationConstants.ENTITY_ACTIVE
        );
    }

    /**
     * Thực hiện tính toán phân bổ lot
     */
    private LotAllocationResponse performLotAllocation(LotAllocationRequest request, List<LotMaster> sortedLots) {
        List<LotAllocationItem> allocations = new ArrayList<>();
        double remainingQuantity = request.getRequiredQuantity();
        double totalAllocated = 0.0;
        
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
        // Tạo response
        LotAllocationResponse response = new LotAllocationResponse();
        response.setItemId(request.getItemId());
        response.setRequiredQuantity(request.getRequiredQuantity());
        response.setAllocatedQuantity(totalAllocated);
        response.setRemainingQuantity(remainingQuantity);
        response.setAllocationMethod(request.getAllocationMethod());
        response.setAllocations(allocations);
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
    public List<LotPickItem> calculateLotPick(RequestContext context, LotPickRequest request) {
        // Validate input
        validatePickRequest(request);

        // Convert quantity to base unit if needed
        LotPickRequest convertedRequest = convertQuantityToBaseUnit(context, request);

        // Lấy danh sách lot khả dụng cho item và warehouse (using base unit)
        List<LotMaster> availableLots = getAvailableLotsForPick(context, convertedRequest);
        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }
        // Tính toán PICK
        return performLotPick(context, convertedRequest, availableLots);
    }

    /**
     * Thực hiện PICK lot và cập nhật số lượng
     *
     * @param context RequestContext
     * @param request LotPickRequest
     * @return LotPickResponse
     */
    @Transactional
    public List<LotPickItem> executeLotPick(RequestContext context, LotPickRequest request) {
        // Convert quantity to base unit if needed
        LotPickRequest convertedRequest = convertQuantityToBaseUnit(context, request);

        // Tính toán PICK
        List<LotPickItem> items = calculateLotPick(context, convertedRequest);
        // Thực hiện cập nhật số lượng lot
        List<LotHistory> lotHistories = new ArrayList<>();
        for (LotPickItem pickItem : items) {
            if (pickItem.getQuantity() > 0) {
                LotMaster lot = getLotById(context, pickItem.getLotId());
                // Tạo LotActionInfo cho việc PICK
                LotActionInfo lotActionInfo = LotActionInfo.createPick(ApplicationConstants.Command.DECREASE);
                LotHistory history = lot.split(context, pickItem.getQuantity(), lotActionInfo, lot);
                lotHistories.add(history);
            }
        }
        // Lưu lịch sử
        if (!lotHistories.isEmpty()) {
            lotDetailRepo.saveAll(lotHistories);
        }
        return items;
    }

    /**
     * Convert quantity to base unit if the requested unit is different from base unit
     */
    private LotPickRequest convertQuantityToBaseUnit(RequestContext context, LotPickRequest request) {
        if (request.getUnit() == null || request.getQuantity() == null) {
            return request;
        }

        try {
            // Get item with exchanges from cache to find base unit
            Optional<ItemResponse> itemResponseOpt = itemExchangeService.getItemWithExchanges(context, request.getItemId());
            if (itemResponseOpt.isEmpty()) {
                log.warn("Item not found for unit conversion: {}", request.getItemId());
                return request;
            }

            ItemResponse itemResponse = itemResponseOpt.get();
            String baseUnit = itemResponse.getUnit();

            // If already in base unit, no conversion needed
            if (baseUnit != null && baseUnit.equals(request.getUnit())) {
                return request;
            }

            // Convert quantity to base unit
            Double convertedQuantity = itemExchangeService.convertQuantity(
                    context, request.getItemId(), request.getUnit(), baseUnit, request.getQuantity());

            if (convertedQuantity == null || convertedQuantity <= 0) {
                log.warn("Failed to convert quantity {} from {} to base unit {} for item {}",
                        request.getQuantity(), request.getUnit(), baseUnit, request.getItemId());
                return request;
            }

            // Create new request with converted quantity and base unit
            LotPickRequest convertedRequest = LotPickRequest.builder()
                    .invHeaderId(request.getInvHeaderId())
                    .invTransactionId(request.getInvTransactionId())
                    .itemId(request.getItemId())
                    .warehouseId(request.getWarehouseId())
                    .siteId(request.getSiteId())
                    .quantity(convertedQuantity) // Converted to base unit
                    .unitCost(request.getUnitCost())
                    .unit(baseUnit) // Base unit
                    .transCode(request.getTransCode())
                    .reason(request.getReason())
                    .pickItems(request.getPickItems())
                    .allocationMethod(request.getAllocationMethod())
                    .pickExpiredDate(request.getPickExpiredDate())
                    .build();

            log.debug("Converted quantity {} {} to {} {} for item {}",
                    request.getQuantity(), request.getUnit(), convertedQuantity, baseUnit, request.getItemId());

            return convertedRequest;

        } catch (Exception e) {
            log.error("Error converting quantity to base unit for item {}: {}", request.getItemId(), e.getMessage(), e);
            return request; // Return original request if conversion fails
        }
    }

    /**
     * Revert ItemWarehouse allocated quantities for existing reservations
     * (allocated = allocated - oldQuantity, available = available + oldQuantity)
     * Handles unit conversion to ensure quantities are properly adjusted
     */
    private void revertItemWarehouseAllocatedForReservations(RequestContext context, List<LotTransaction> existingReservations) {
        // Group reservations by item/warehouse/site/unit for efficient ItemWarehouse updates
        Map<String, Double> allocatedReductions = new HashMap<>();

        for (LotTransaction reservation : existingReservations) {
            // Only process active reservations
            if (!ApplicationConstants.STATUS_NEW.equals(reservation.getStatus())) {
                continue;
            }
            
            String key = reservation.getItemId() + ":" + reservation.getWarehouseId() + ":" +
                    reservation.getSiteId() + ":" + reservation.getUnit();
            allocatedReductions.merge(key, reservation.getQuantity(), Double::sum);
        }

        // Update ItemWarehouse for each group
        for (Map.Entry<String, Double> entry : allocatedReductions.entrySet()) {
            String[] parts = entry.getKey().split(":");
            Long itemId = Long.valueOf(parts[0]);
            Long warehouseId = Long.valueOf(parts[1]);
            Long siteId = Long.valueOf(parts[2]);
            String unit = parts[3];
            Double quantity = entry.getValue();

            LotPickRequest tempRequest = LotPickRequest.builder()
                    .itemId(itemId)
                    .warehouseId(warehouseId)
                    .siteId(siteId)
                    .unit(unit)
                    .build();

            log.debug("Reverting allocation for item={}, warehouse={}, site={}, unit={}, quantity={}",
                    itemId, warehouseId, siteId, unit, quantity);
                    
            // Revert: subtract from allocated, add to available
            // The updateItemWarehouseAllocated method will handle unit conversion
            updateItemWarehouseAllocated(context, tempRequest, quantity, false);
        }
    }

    /**
     * Update ItemWarehouse allocated quantity
     * Ensures the quantity is converted to the appropriate unit for the ItemWarehouse
     */
    private void updateItemWarehouseAllocated(RequestContext context, LotPickRequest request, Double quantity, boolean isAdd) {
        if (quantity == null || Math.abs(quantity) < 0.0001) {
            return;
        }

        try {
            // Get item information to determine base unit
            Optional<ItemResponse> itemResponseOpt = itemExchangeService.getItemWithExchanges(context, request.getItemId());
            if (itemResponseOpt.isEmpty()) {
                log.warn("Item not found for warehouse allocation update: {}", request.getItemId());
                return;
            }

            ItemResponse itemResponse = itemResponseOpt.get();
            String baseUnit = itemResponse.getUnit();
            String requestUnit = request.getUnit();
            
            // Determine which unit to use for ItemWarehouse lookup
            String warehouseUnit = baseUnit;
            Double adjustedQuantity = quantity;
            
            // Convert quantity if needed
            if (!Objects.equals(requestUnit, baseUnit)) {
                log.debug("Converting quantity {} from {} to base unit {} for item {}", 
                        quantity, requestUnit, baseUnit, request.getItemId());
                        
                adjustedQuantity = itemExchangeService.convertQuantity(
                        context, request.getItemId(), requestUnit, baseUnit, quantity);
                        
                if (adjustedQuantity == null || adjustedQuantity <= 0) {
                    log.warn("Failed to convert quantity for warehouse allocation. Using original quantity.");
                    adjustedQuantity = quantity;
                    warehouseUnit = requestUnit;
                } else {
                    log.debug("Converted quantity: {} {} = {} {}", 
                            quantity, requestUnit, adjustedQuantity, baseUnit);
                }
            }
            
            // Find ItemWarehouse record with the appropriate unit
            Optional<ItemWareHouse> itemWarehouseOpt = itemWarehouseRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                    context.getCompanyId(), request.getSiteId(), request.getWarehouseId(),
                    request.getItemId(), warehouseUnit);

            if (itemWarehouseOpt.isPresent()) {
                ItemWareHouse itemWarehouse = itemWarehouseOpt.get();
                double currentAllocated = itemWarehouse.getAllocated() != null ? itemWarehouse.getAllocated() : 0.0;
                double newAllocated = isAdd ? currentAllocated + adjustedQuantity : currentAllocated - adjustedQuantity;

                // Ensure allocated doesn't go below 0
                newAllocated = Math.max(0.0, newAllocated);

                itemWarehouse.setAllocated(newAllocated);
                itemWarehouse.setUpdateBy(context.getRequester());
                itemWarehouse.setModifiedDate(context.getRequestTime());

                // Recalculate available = onHand - allocated
                double onHand = itemWarehouse.getOnHand() != null ? itemWarehouse.getOnHand() : 0.0;
                itemWarehouse.setAvailable(onHand - newAllocated);

                itemWarehouseRepo.save(itemWarehouse);

                log.debug("Updated ItemWarehouse allocated for item {} in unit {}: {} {} (was: {}, now: {})",
                        request.getItemId(), warehouseUnit, isAdd ? "added" : "subtracted", 
                        adjustedQuantity, currentAllocated, newAllocated);
            } else {
                log.warn("ItemWarehouse not found for allocated update: companyId={}, siteId={}, warehouseId={}, itemId={}, unit={}",
                        context.getCompanyId(), request.getSiteId(), request.getWarehouseId(), request.getItemId(), warehouseUnit);
            }
        } catch (Exception e) {
            log.error("Error updating ItemWarehouse allocated quantity: {}", e.getMessage(), e);
        }
    }

    /**
     * Cancel lot reservation and update ItemWarehouse allocated quantity
     */
    @Transactional
    public Map<String, Object> cancelLotReservation(RequestContext context, Long invHeaderId, Long invTransactionId) {
        try {
            // Find existing reservations
            List<LotTransaction> existingReservations = lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                    context.getCompanyId(), invHeaderId, invTransactionId);

            if (existingReservations.isEmpty()) {
                return Map.of("message", "No reservations found to cancel", "cancelledCount", 0);
            }

            // Calculate total quantity to subtract from allocated
            double totalQuantity = existingReservations.stream()
                    .mapToDouble(LotTransaction::getQuantity)
                    .sum();

            // Get the first reservation to get request details for ItemWarehouse update
            LotTransaction firstReservation = existingReservations.get(0);

            // Create a temporary request for ItemWarehouse update
            LotPickRequest tempRequest = LotPickRequest.builder()
                    .itemId(firstReservation.getItemId())
                    .warehouseId(firstReservation.getWarehouseId())
                    .siteId(firstReservation.getSiteId())
                    .unit(firstReservation.getUnit())
                    .build();

            // Update ItemWarehouse allocated (subtract)
            updateItemWarehouseAllocated(context, tempRequest, totalQuantity, false);

            // Update status to CANCELLED instead of deleting
            for (LotTransaction reservation : existingReservations) {
                reservation.updateStatus(ApplicationConstants.STATUS_CANCELLED, "Reservation cancelled");
            }

            // Save updated reservations
            lotTransactionRepo.saveAll(existingReservations);

            log.info("Cancelled {} reservations for invHeaderId={}, invTransactionId={}, totalQuantity={}",
                    existingReservations.size(), invHeaderId, invTransactionId, totalQuantity);

            return Map.of(
                    "message", "Reservations cancelled successfully",
                    "cancelledCount", existingReservations.size(),
                    "totalQuantity", totalQuantity
            );

        } catch (Exception e) {
            log.error("Error cancelling lot reservations: {}", e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required, "Failed to cancel reservations: " + e.getMessage());
        }
    }

    /**
     * Validate yêu cầu PICK lot
     */
    private void validatePickRequest(LotPickRequest request) {
        if (request.getItemId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_item_id_required);
        }
        if (request.getWarehouseId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_quantity_required);
        }
        if (request.getTransCode() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.trans_code_required);
        }
        if (request.getAllocationMethod() == null) {
            request.setAllocationMethod(ApplicationConstants.PricingMethod.FIFO.name()); // Default to FIFO
        }
    }

    /**
     * Lấy danh sách lot khả dụng cho PICK
     */
    private List<LotMaster> getAvailableLotsForPick(RequestContext context, LotPickRequest request) {
        String method = request.getAllocationMethod() != null ? request.getAllocationMethod().toUpperCase() : "FIFO";

        if (ApplicationConstants.PricingMethod.FEFO.name().equals(method)) {
            return lotMasterRepo.findAvailableLotsForAllocationFefo(
                    context.getCompanyId(),
                    request.getItemId(),
                    request.getUnit(),
                    request.getWarehouseId(),
                    request.getSiteId(),
                    ApplicationConstants.ENTITY_ACTIVE
            );
        }
        // Default FIFO (receiverDate ASC)
        return lotMasterRepo.findAvailableLotsForAllocation(
                context.getCompanyId(),
                request.getItemId(),
                request.getUnit(),
                request.getWarehouseId(),
                request.getSiteId(),
                ApplicationConstants.ENTITY_ACTIVE
        );
    }

    /**
     * Thực hiện tính toán PICK lot
     */
    private List<LotPickItem> performLotPick(RequestContext context, LotPickRequest request, List<LotMaster> sortedLots) {
        List<LotPickItem> pickItems = new ArrayList<>();
        double remainingQuantity = request.getQuantity();
        
        for (LotMaster lot : sortedLots) {
            if (remainingQuantity <= 0) {
                break;
            }

            double availableQuantity = lot.getAvailable();
            if (availableQuantity <= 0) {
                continue;
            }
            double pickQuantity = Math.min(remainingQuantity, availableQuantity);
            pickItems.add(LotPickItem.of(lot, availableQuantity, pickQuantity));
            remainingQuantity -= pickQuantity;
        }
        return pickItems;
    }

    /**
     * Reserve lot (giữ lot để xuất nhưng chưa trừ thực tế)
     *
     * @param context RequestContext
     * @param request LotPickRequest
     * @return LotPickResponse
     */
    @Transactional
    public LotPickResponse reserveLotPick(RequestContext context, LotPickRequest request) {
        log.debug("Processing lot reservation for item: {}, quantity: {}", request.getItemId(), request.getQuantity());
        
        // 1. Validate and prepare request
        validatePickRequest(request);
        LotPickRequest convertedRequest = convertQuantityToBaseUnit(context, request);
        
        // 2. Check for existing reservations
        List<LotTransaction> existingReservations = findExistingReservations(context, convertedRequest);
        if (!existingReservations.isEmpty()) {
            log.debug("Found existing reservations, updating instead of creating new ones");
            return updateLotReservation(context, convertedRequest, existingReservations);
        }
        
        // 3. Get available lots and create reservation
        LotPickResponse response = createNewReservation(context, convertedRequest);
        
        log.debug("Reservation completed successfully. Total picked: {}, Remaining: {}", 
                response.getPickedQuantity(), response.getRemainingQuantity());
        
        return response;
    }
    
    /**
     * Find existing reservations for the given request
     */
    private List<LotTransaction> findExistingReservations(RequestContext context, LotPickRequest request) {
        return lotTransactionRepo.findByInvHeaderAndInvTransactionId(
                context.getCompanyId(), request.getInvHeaderId(), request.getInvTransactionId());
    }
    
    /**
     * Create a new lot reservation
     */
    private LotPickResponse createNewReservation(RequestContext context, LotPickRequest request) {
        // 1. Get available lots (accounting for existing reservations)
        List<LotMaster> availableLots = getAvailableLotsForPickWithReservation(context, request);
        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }
        
        // 2. Calculate reservation allocation
        LotPickResponse response = performLotReservation(context, request, availableLots);
        
        // 3. Save reservation records
        saveLotReservations(context, request, response);
        
        // 4. Update warehouse allocated quantities
        updateWarehouseAllocatedQuantities(context, request, response);
        
        return response;
    }
    
    /**
     * Save lot reservation records
     */
    private void saveLotReservations(RequestContext context, LotPickRequest request, LotPickResponse response) {
        List<LotTransaction> lotActions = new ArrayList<>();
        
        // Create reservation records for each picked lot
        for (LotPickItem pickItem : response.getPickItems()) {
            if (pickItem.getPick() > 0) {
                lotActions.add(LotTransaction.createReserve(context, request, pickItem));
            }
        }
        
        if (!lotActions.isEmpty()) {
            lotTransactionRepo.saveAll(lotActions);
            log.debug("Saved {} lot reservation records", lotActions.size());
        }
    }
    
    /**
     * Update warehouse allocated quantities for reservation
     */
    private void updateWarehouseAllocatedQuantities(RequestContext context, LotPickRequest request, LotPickResponse response) {
        double totalPick = response.getPickItems().stream()
                .mapToDouble(LotPickItem::getPick)
                .sum();
                
        if (totalPick > 0) {
            updateItemWarehouseAllocated(context, request, totalPick, true);
            log.debug("Updated warehouse allocated quantity: +{}", totalPick);
        }
    }

    /**
     * Cập nhật reservation đã tồn tại
     *
     * @param context              RequestContext
     * @param request              LotPickRequest
     * @param existingReservations Danh sách reservation hiện tại
     * @return LotPickResponse
     */
    @Transactional
    public LotPickResponse updateLotReservation(RequestContext context, LotPickRequest request, List<LotTransaction> existingReservations) {
        log.debug("Updating existing reservation for item: {}, quantity: {}", request.getItemId(), request.getQuantity());
        
        try {
            // 1. Revert old warehouse allocations
            revertExistingAllocations(context, existingReservations);
            
            // 2. Calculate new reservation
            LotPickResponse response = calculateNewReservation(context, request);
            
            // 3. Update database records
            updateReservationRecords(context, request, existingReservations, response);
            
            // 4. Apply new warehouse allocations
            applyNewAllocations(context, request, response);
            
            log.debug("Reservation update completed. Total picked: {}, Remaining: {}", 
                    response.getPickedQuantity(), response.getRemainingQuantity());
                    
            return response;
        } catch (Exception e) {
            log.error("Error updating lot reservation: {}", e.getMessage(), e);
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid, 
                    "Failed to update lot reservation: " + e.getMessage());
        }
    }
    
    /**
     * Revert existing warehouse allocations
     */
    private void revertExistingAllocations(RequestContext context, List<LotTransaction> existingReservations) {
        double oldTotalQuantity = existingReservations.stream()
                .mapToDouble(LotTransaction::getQuantity)
                .sum();
                
        if (oldTotalQuantity > 0) {
            log.debug("Reverting previous warehouse allocations: {}", oldTotalQuantity);
            revertItemWarehouseAllocatedForReservations(context, existingReservations);
        }
    }
    
    /**
     * Calculate new reservation based on current available lots
     */
    private LotPickResponse calculateNewReservation(RequestContext context, LotPickRequest request) {
        // Ensure we're working with base unit quantities
        LotPickRequest convertedRequest = convertQuantityToBaseUnit(context, request);
        
        // Get available lots (accounting for existing reservations)
        List<LotMaster> availableLots = getAvailableLotsForPickWithReservation(context, convertedRequest);
        if (availableLots.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }
        
        // Calculate new reservation allocation
        return performLotReservation(context, convertedRequest, availableLots);
    }
    
    /**
     * Update reservation records in the database
     */
    private void updateReservationRecords(RequestContext context, LotPickRequest request, 
                                         List<LotTransaction> existingReservations, 
                                         LotPickResponse response) {
        // Create map of new pick items by lot ID
        Map<Long, LotPickItem> newReservationsMap = response.getPickItems().stream()
                .filter(item -> item.getPick() > 0)
                .collect(Collectors.toMap(LotPickItem::getLotId, item -> item));
        
        // Sort existing reservations into update, delete categories
        List<LotTransaction> toUpdate = new ArrayList<>();
        List<LotTransaction> toDelete = new ArrayList<>();
        
        for (LotTransaction existing : existingReservations) {
            LotPickItem newItem = newReservationsMap.get(existing.getLotId());
            if (newItem != null) {
                // Update existing reservation
                existing.updateFrom(context, newItem);
                toUpdate.add(existing);
                newReservationsMap.remove(existing.getLotId());
            } else {
                // Delete reservation no longer needed
                toDelete.add(existing);
            }
        }
        
        // Create new reservations for remaining lots
        List<LotTransaction> toCreate = newReservationsMap.values().stream()
                .map(item -> LotTransaction.createReserve(context, request, item))
                .collect(Collectors.toList());
        
        // Execute database operations
        if (!toUpdate.isEmpty()) {
            lotTransactionRepo.saveAll(toUpdate);
            log.debug("Updated {} existing reservations", toUpdate.size());
        }
        
        if (!toDelete.isEmpty()) {
            lotTransactionRepo.deleteAll(toDelete);
            log.debug("Deleted {} obsolete reservations", toDelete.size());
        }
        
        if (!toCreate.isEmpty()) {
            lotTransactionRepo.saveAll(toCreate);
            log.debug("Created {} new reservations", toCreate.size());
        }
    }
    
    /**
     * Apply new warehouse allocations
     */
    private void applyNewAllocations(RequestContext context, LotPickRequest request, LotPickResponse response) {
        double newTotalQuantity = response.getPickItems().stream()
                .mapToDouble(LotPickItem::getPick)
                .sum();
                
        if (newTotalQuantity > 0) {
            log.debug("Applying new warehouse allocations: +{}", newTotalQuantity);
            updateItemWarehouseAllocated(context, request, newTotalQuantity, true);
        }
    }

    /**
     * Phê duyệt PICK - trừ thực tế số lượng lot
     *
     * @param context     RequestContext
     * @param invHeaderId ID của invHeader
     * @return Kết quả phê duyệt
     */
    @Transactional
    public Map<String, Object> approveLotPick(RequestContext context, Long invHeaderId) {
        // Lấy tất cả LotAction đã reserve cho invHeader này
        List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

        if (reservedActions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        List<LotHistory> lotHistories = new ArrayList<>();
        List<LotTransaction> updatedActions = new ArrayList<>();

        // Group by item/warehouse/site/unit for ItemWarehouse updates
        Map<String, Double> allocatedReductions = new HashMap<>();

        for (LotTransaction action : reservedActions) {
            // Phê duyệt action
            action.approve();
            updatedActions.add(action);

            // Trừ thực tế số lượng lot
            LotMaster lot = getLotById(context, action.getLotId());
            LotActionInfo lotActionInfo = LotActionInfo.createPick(ApplicationConstants.Command.DECREASE);

            LotHistory history = lot.split(context, action.getQuantity(), lotActionInfo, lot);
            lotHistories.add(history);

            // Track allocated quantity reduction for ItemWarehouse update
            String key = action.getItemId() + ":" + action.getWarehouseId() + ":" + action.getSiteId() + ":" + action.getUnit();
            allocatedReductions.merge(key, action.getQuantity(), Double::sum);
        }

        // Lưu tất cả thay đổi
        lotTransactionRepo.saveAll(updatedActions);
        if (!lotHistories.isEmpty()) {
            lotDetailRepo.saveAll(lotHistories);
        }

        // Update ItemWarehouse allocated quantities (subtract allocated since we're executing the pick)
        for (Map.Entry<String, Double> entry : allocatedReductions.entrySet()) {
            String[] parts = entry.getKey().split(":");
            Long itemId = Long.valueOf(parts[0]);
            Long warehouseId = Long.valueOf(parts[1]);
            Long siteId = Long.valueOf(parts[2]);
            String unit = parts[3];
            Double quantity = entry.getValue();

            LotPickRequest tempRequest = LotPickRequest.builder()
                    .itemId(itemId)
                    .warehouseId(warehouseId)
                    .siteId(siteId)
                    .unit(unit)
                    .build();

            log.debug("Approving pick: Updating warehouse allocation for item={}, warehouse={}, unit={}, quantity={}",
                    itemId, warehouseId, unit, quantity);
                    
            // The updateItemWarehouseAllocated method will handle unit conversion
            updateItemWarehouseAllocated(context, tempRequest, quantity, false);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("approvedCount", updatedActions.size());
        result.put("totalQuantity", updatedActions.stream().mapToDouble(LotTransaction::getQuantity).sum());

        return result;
    }

    /**
     * Hủy PICK - giải phóng lot đã reserve
     *
     * @param context     RequestContext
     * @param invHeaderId ID của invHeader
     * @param reason      Lý do hủy
     * @return Kết quả hủy
     */
    @Transactional
    public Map<String, Object> cancelLotPick(RequestContext context, Long invHeaderId, String reason) {
        // Lấy tất cả LotAction đã reserve cho invHeader này
        List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

        if (reservedActions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        // Group by item/warehouse/site/unit for ItemWarehouse updates
        Map<String, Double> allocatedReductions = new HashMap<>();

        // Cập nhật trạng thái thành CANCELLED
        for (LotTransaction action : reservedActions) {
            action.updateStatus(ApplicationConstants.STATUS_CANCELLED, reason);

            // Track allocated quantity reduction for ItemWarehouse update
            String key = action.getItemId() + ":" + action.getWarehouseId() + ":" + action.getSiteId() + ":" + action.getUnit();
            allocatedReductions.merge(key, action.getQuantity(), Double::sum);
        }

        lotTransactionRepo.saveAll(reservedActions);

        // Update ItemWarehouse allocated quantities (subtract allocated since we're cancelling)
        for (Map.Entry<String, Double> entry : allocatedReductions.entrySet()) {
            String[] parts = entry.getKey().split(":");
            Long itemId = Long.valueOf(parts[0]);
            Long warehouseId = Long.valueOf(parts[1]);
            Long siteId = Long.valueOf(parts[2]);
            String unit = parts[3];
            Double quantity = entry.getValue();

            LotPickRequest tempRequest = LotPickRequest.builder()
                    .itemId(itemId)
                    .warehouseId(warehouseId)
                    .siteId(siteId)
                    .unit(unit)
                    .build();

            log.debug("Cancelling pick: Updating warehouse allocation for item={}, warehouse={}, unit={}, quantity={}",
                    itemId, warehouseId, unit, quantity);
                    
            // The updateItemWarehouseAllocated method will handle unit conversion
            updateItemWarehouseAllocated(context, tempRequest, quantity, false);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("cancelledCount", reservedActions.size());
        result.put("totalQuantity", reservedActions.stream().mapToDouble(LotTransaction::getQuantity).sum());

        return result;
    }

    /**
     * Xử lý PICK hết hạn - tự động hủy các PICK đã hết hạn
     *
     * @param context RequestContext
     * @return Kết quả xử lý
     */
    @Transactional
    public Map<String, Object> processExpiredPicks(RequestContext context) {
        List<LotTransaction> expiredActions = lotTransactionRepo.findExpiredReservedActions(
                context.getCompanyId(), new java.util.Date());

        if (expiredActions.isEmpty()) {
            return Map.of("processedCount", 0, "message", "Không có PICK nào hết hạn");
        }

        // Cập nhật trạng thái thành EXPIRED
        for (LotTransaction action : expiredActions) {
            action.updateStatus(ApplicationConstants.STATUS_EXPIRED, "Tự động hủy do hết hạn");
        }

        lotTransactionRepo.saveAll(expiredActions);

        Map<String, Object> result = new HashMap<>();
        result.put("processedCount", expiredActions.size());
        result.put("totalQuantity", expiredActions.stream().mapToDouble(LotTransaction::getQuantity).sum());

        return result;
    }

    /**
     * Lấy danh sách lot khả dụng cho PICK (trừ đi số lượng đã reserve)
     */
    private List<LotMaster> getAvailableLotsForPickWithReservation(RequestContext context, LotPickRequest request) {
        // Lấy lot khả dụng
        List<LotMaster> availableLots = getAvailableLotsForPick(context, request);
        Map<Long, LotMaster> mapLot = availableLots.stream().collect(Collectors.toMap(LotMaster::getId, item -> item));
        // Tính số lượng đã reserve cho từng lot
        Map<Long, Double> reservedQuantities = new HashMap<>();

        List<Map<String, Object>> reservedExists = lotTransactionRepo.getTotalReservedQuantity(context.getCompanyId(), mapLot.keySet());
        reservedExists.forEach(item -> {
            reservedQuantities.put((Long) item.get("id"), (Double) item.get("quantity"));
        });

        // Lọc ra các lot có đủ số lượng (available - reserved > 0)
        return availableLots.stream()
                .filter(lot -> {
                    Double reserved = reservedQuantities.getOrDefault(lot.getId(), 0.0);
                    if (reserved == null) {
                        reserved = 0.0;
                    }
                    return lot.getAvailable() - reserved >= 0;
                })
                .collect(Collectors.toList());
    }

    /**
     * Thực hiện tính toán reserve lot
     * 
     * @param context RequestContext
     * @param request LotPickRequest
     * @param availableLots List of available lots for reservation
     * @return LotPickResponse with allocation results
     */
    private LotPickResponse performLotReservation(RequestContext context, LotPickRequest request, List<LotMaster> availableLots) {
        // Initialize calculation variables
        List<LotPickItem> pickItems = new ArrayList<>();
        double remainingQuantity = request.getQuantity();
        double totalAmount = 0.0;
        double totalPicked = 0.0;
        
        // Process each available lot
        for (LotMaster lot : availableLots) {
            // Stop if we've fulfilled the request
            if (remainingQuantity <= 0) {
                break;
            }

            // Calculate actual available quantity considering existing reservations
            double availableForReserve = calculateAvailableForReserve(context, lot);
            if (availableForReserve <= 0) {
                continue;
            }

            // Determine how much to pick from this lot
            double pickQuantity = Math.min(remainingQuantity, availableForReserve);
            
            // Create pick item and update totals
            LotPickItem pickItem = LotPickItem.of(lot, lot.getAvailable(), pickQuantity);
            pickItems.add(pickItem);
            
            // Update running totals
            totalAmount += pickQuantity * lot.getUnitCost();
            totalPicked += pickQuantity;
            remainingQuantity -= pickQuantity;
        }
        
        // Build and return response
        return buildLotPickResponse(request, pickItems, totalAmount, totalPicked, remainingQuantity);
    }
    
    /**
     * Calculate available quantity for reservation considering existing reservations
     */
    private double calculateAvailableForReserve(RequestContext context, LotMaster lot) {
        Double reserved = lotTransactionRepo.getTotalReservedQuantity(context.getCompanyId(), lot.getId());
        return lot.getAvailable() - (reserved != null ? reserved : 0.0);
    }
    
    /**
     * Build LotPickResponse from calculation results
     */
    private LotPickResponse buildLotPickResponse(LotPickRequest request, 
                                               List<LotPickItem> pickItems,
                                               double totalAmount,
                                               double totalPicked,
                                               double remainingQuantity) {
        LotPickResponse response = new LotPickResponse();
        
        // Set request-related fields
        response.setInvHeaderId(request.getInvHeaderId());
        response.setInvTransactionId(request.getInvTransactionId());
        response.setItemId(request.getItemId());
        response.setRequiredQuantity(request.getQuantity());
        response.setAllocationMethod(request.getAllocationMethod());
        
        // Set calculation results
        response.setTotalAmount(totalAmount);
        response.setPickedQuantity(totalPicked);
        response.setRemainingQuantity(remainingQuantity);
        response.setPickItems(pickItems);
        
        // Set status and empty warnings
        response.setStatus(ApplicationConstants.STATUS_NEW);
        response.setWarnings(new ArrayList<>());
        
        return response;
    }

    public List<LotMasterDTO> findDataForAdjustLot(RequestContext context,
                                                   Set<Long> lotIds,
                                                   Set<Long> itemIds,
                                                   Set<Long> siteIds,
                                                   Set<Long> warehouseIds) {
        return lotMasterRepo.findDataForAdjustLot(
                context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
        ).collect(Collectors.toList());
    }

}
