package com.xdp.inv.handler.transaction.transfer;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

/**
 * Xây dựng một InvTransaction và N cặp lot SOURCE/TARGET cho TRANSFER V2.
 */
@Component
@RequiredArgsConstructor
public class TransferV2TransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final LotMasterRepo lotMasterRepo;
    private final PackagingResolverService packagingResolverService;
    private final MasterDataService masterDataService;
    private final ItemWarehouseService itemWarehouseService;
    private final LotTransactionRepo lotTransactionRepo;

    @Override
    protected void processRecord(
            RequestContext context,
            InvHeader header,
            InvTransactionDTO request,
            RefTransactionResponse refs,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long checkId = Optional.ofNullable(request.getCheckId())
                .orElseGet(() -> Optional.ofNullable(request.getId())
                        .orElseGet(() -> SnowflakeId.getInstance().nextId()));
        request.setCheckId(checkId);
        if (!ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(header.getTransaction())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_not_equals_transaction);
        }

        // Chọn REQ-TRANSFER trên màn hình phải tự định tuyến chứng từ sang WMS.
        // refId của dòng vẫn bắt buộc để claim đúng allocation dưới khóa lúc gửi duyệt.
        if (header.getRefCode() != null
                && header.getRefCode().startsWith(
                ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode())) {
            header.setRequestSourceType(
                    ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode());
            header.setRefType(ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode());
            if (request.getRefHeaderCode() == null || request.getRefHeaderCode().isBlank()) {
                request.setRefHeaderCode(header.getRefCode());
            }
        }

        ItemDTO item = ValidateUtils.resolveByCodeThenId(
                request.getItemCode(), request.getItemId(),
                refs.getItemDTOMap(), refs.getItemDTOByIdMap());
        if (item == null || item.getId() == null || Boolean.FALSE.equals(item.getStock())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found_detail,
                    ValidateUtils.referenceValue(request.getItemCode(), request.getItemId()));
            return;
        }

        request.setItemId(item.getId());
        request.setItemCode(item.getCode());
        request.setItemName(item.getName());
        request.setPricingMethod(ApplicationConstants.PricingMethod.canonicalValue(item.getPricingMethod()));
        request.setStandardCost(item.getStandardCost());

        // TRANSFER không sử dụng cơ chế cấp lô thủ công của GR. Cờ này chỉ là
        // snapshot dành cho lot catalog của nhập kho; nếu giữ nguyên giá trị từ
        // payload FE, useManualLot=true nhưng thiếu selectedLotCatalogId sẽ vi
        // phạm CHECK constraint của inv_transaction trước khi Transfer được xử
        // lý theo lotManaged/pricingMethod.
        request.setUseManualLot(false);
        request.setSelectedLotCatalogId(null);

        String baseUnit;
        try {
            baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        } catch (BusinessException error) {
            handleInfoMessages(showError, infoMessages, checkId, "unit",
                    ApplicationConstants.ValidationCode.item_validate_not_found_unit_base);
            return;
        }
        if (ObjectUtils.isEmpty(request.getUnit())) {
            handleInfoMessages(showError, infoMessages, checkId, "unit",
                    ApplicationConstants.ValidationCode.not_blank_unit);
            return;
        }
        // validateCommon da ghi message quantity theo format inv_transaction.
        // Dung tai day de khong ghi them loi unit khi quantity null/zero/am.
        if (request.getQuantity() == null
                || request.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        UnitConversion conversion = convertToBase(item, request.getUnit(), request.getQuantity());
        if (conversion == null) {
            handleInfoMessages(showError, infoMessages, checkId, "unit",
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_unit);
            return;
        }

        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService.resolve(header.getTransaction(), request, refs.getPackagingSnapshot());
        if (packagingError != null) {
            handleInfoMessages(showError, infoMessages, checkId, "itemPackagingId",
                    packagingError);
            return;
        }

        ValidateUtils.resolveWarehouseOrLocation(
                context, request, refs, showError, infoMessages, checkId, "location", null);
        InvTransactionDTO target = targetStorage(request);
        ValidateUtils.resolveWarehouseOrLocation(
                context, target, refs, showError, infoMessages, checkId, "toLocation", null);
        if (infoMessages.containsKey(checkId)) {
            return;
        }
        applyTargetStorage(request, target);

        // Hai vế của một điều chuyển phải cùng phạm vi lưu kho. Resolver phía
        // trên đã chuẩn hóa warehouse-level thành locationId=null và bắt buộc
        // location leaf cho site quản lý vị trí, nên chỉ cần so sánh hai mode.
        if (!sameStorageLevel(request.getLocationId(), request.getToLocationId())) {
            handleInfoMessages(showError, infoMessages, checkId, "toLocation",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
            return;
        }

        if (request.getSiteId() == null || request.getWarehouseId() == null) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_code_required);
            return;
        }
        if (request.getToSiteId() == null || request.getToWarehouseId() == null) {
            handleInfoMessages(showError, infoMessages, checkId, "toWarehouse",
                    ApplicationConstants.ValidationCode.warehouse_code_required);
            return;
        }
        if (sameStorage(request)) {
            handleInfoMessages(showError, infoMessages, checkId, "toLocation",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_same_storage);
            return;
        }

        BigDecimal baseQuantity = conversion.baseQuantity();
        if (baseQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            handleInfoMessages(showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
            return;
        }
        request.setTransaction(header.getTransaction());
        request.setBaseQuantity(baseQuantity);
        request.setRate(conversion.rate());
        request.setUnitBase(baseUnit);
        request.setQuantity(baseQuantity);
        request.setUnit(baseUnit);

        boolean diffWarehouse = !Objects.equals(request.getWarehouseId(), request.getToWarehouseId())
                || !Objects.equals(request.getSiteId(), request.getToSiteId());
        if (refs.getStockLimitCheck() != null && diffWarehouse && baseQuantity.signum() > 0) {
            refs.getStockLimitCheck().minimum(request, item, baseQuantity);
        }

        // Item quản lý lô luôn phải chọn lô nguồn. Phương pháp giá chỉ quyết định
        // thứ tự phân bổ tự động khi item không quản lý lô.
        boolean specific = requiresSpecificLot(
                Boolean.TRUE.equals(item.getLotManaged()),
                request.getPricingMethod()
        );

        List<Allocation> allocations = specific
                ? allocateSpecific(context, header, request, baseQuantity, refs, checkId, showError, infoMessages)
                : allocateAutomatically(context, header, request, item, baseQuantity, refs, checkId, showError,
                infoMessages);
        if (allocations.isEmpty() || infoMessages.containsKey(checkId)) {
            return;
        }
        if (!hasWarehouseAvailability(context, request, baseQuantity, refs)) {
            handleInfoMessages(showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough_detail);
            return;
        }

        // Dòng create chưa có id. Map tham chiếu là ConcurrentHashMap nên không
        // chấp nhận null key; chỉ lookup khi đây thực sự là dòng update.
        InvTransactionDTO transaction = findExistingTransaction(
                refs.getInvTransactionDTOMap(), request.getId());
        if (transaction == null) {
            request.setInvHeaderId(header.getId());
            transaction = InvTransactionDTO.create(context, header.getTransaction(), request);
        } else {
            transaction.update(context, header.getTransaction(), request);
        }
        transaction.setCheckId(checkId);
        transaction.setUnitBase(baseUnit);
        transaction.setBaseQuantity(baseQuantity);
        transaction.setRate(conversion.rate());
        transaction.setLotId(specific ? allocations.getFirst().lot().getId() : null);

        /*
         * ĐỊNH GIÁ TRANSFER V2 (backend tự tính, không tin unitCost/totalAmount từ FE)
         *
         * Nguồn giá: unit_cost hiện tại của từng lot nguồn đã được phân bổ.
         *   amount_i        = allocated_quantity_i * source_lot_i.unit_cost
         *   totalAmount     = SUM(amount_i)
         *   unitCost        = totalAmount / baseQuantity
         *
         * Vì một dòng inv_transaction có thể lấy từ nhiều lot với giá khác nhau,
         * unitCost trên inv_transaction là giá bình quân gia quyền; còn từng cặp
         * lot_transaction SOURCE/TARGET giữ nguyên unitCost và unitCostAtTime của
         * lot nguồn tương ứng để truy vết. Khi nguồn/đích khác nhà máy, hai dòng
         * inv_accounting DEBIT/CREDIT dùng transaction.totalAmount và phải cân
         * nhau; cùng nhà máy chỉ dịch chuyển kho/vị trí nên không hạch toán GL.
         *
         * Ví dụ: 1 lot x 800.000 + 2 lot x 1.100.000 => totalAmount=3.000.000,
         * baseQuantity=3 và unitCost=1.000.000.
         */
        BigDecimal totalAmount = allocations.stream()
                .map(allocation -> allocation.quantity().multiply(costOf(allocation.lot())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        transaction.setTotalAmount(totalAmount);
        transaction.setUnitCost(totalAmount.divide(baseQuantity, MathContext.DECIMAL128));

        // Luôn đánh dấu transaction để xóa cặp accounting/lot cũ khi cập nhật.
        // Với dòng đổi từ khác site về cùng site, thao tác này bảo đảm không để
        // lại bút toán cũ dù payload FE vẫn còn debit/credit.
        refs.getDeleteTransactionIds().add(transaction.getId());
        if (TransferAccountingPolicy.requiresPosting(
                transaction.getSiteId(), transaction.getToSiteId())) {
            String inventoryAccount = ObjectUtils.isNotEmpty(item.getAccountId())
                    ? item.getAccountId() : request.getDebit();
            String debit = ObjectUtils.isNotEmpty(request.getDebit()) ? request.getDebit() : inventoryAccount;
            String credit = ObjectUtils.isNotEmpty(request.getCredit()) ? request.getCredit() : inventoryAccount;
            if (ObjectUtils.isEmpty(debit) || ObjectUtils.isEmpty(credit)) {
                handleInfoMessages(showError, infoMessages, checkId,
                        ObjectUtils.isEmpty(debit) ? "debit" : "credit",
                        ObjectUtils.isEmpty(debit)
                                ? ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit
                                : ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit);
                return;
            }
            if (!accountExists(context, debit)) {
                handleInfoMessages(showError, infoMessages, checkId, "debit",
                        ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_code,
                        debit, ApplicationConstants.AccountType.DEBIT.name());
                return;
            }
            if (!accountExists(context, credit)) {
                handleInfoMessages(showError, infoMessages, checkId, "credit",
                        ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_code,
                        credit, ApplicationConstants.AccountType.CREDIT.name());
                return;
            }
            transaction.setDebit(debit);
            transaction.setCredit(credit);
            refs.getInvAccountingDTOs().add(InvAccountingDTO.create(
                    context, transaction, ApplicationConstants.AccountType.DEBIT.name(), debit,
                    "TRANSFER V2 debit for transaction " + transaction.getId()));
            refs.getInvAccountingDTOs().add(InvAccountingDTO.create(
                    context, transaction, ApplicationConstants.AccountType.CREDIT.name(), credit,
                    "TRANSFER V2 credit for transaction " + transaction.getId()));
        } else {
            transaction.setDebit(null);
            transaction.setCredit(null);
        }

        // Một dòng nghiệp vụ có thể lấy từ nhiều lot. Mỗi phần phân bổ luôn tạo
        // một cặp SOURCE/TARGET cùng refCode để calculation post nguyên tử hai vế.
        int sequence = 0;
        for (Allocation allocation : allocations) {
            String pairCode = "TRANSFER_V2_" + transaction.getId() + "_" + (++sequence);
            LotTransactionDTO source = lotRow(
                    context, header, transaction, allocation.lot(), allocation.quantity(),
                    pairCode, ApplicationConstants.TransferType.SOURCE.getValue(), false,
                    target.getLocationType());
            LotTransactionDTO targetRow = lotRow(
                    context, header, transaction, allocation.lot(), allocation.quantity(),
                    pairCode, ApplicationConstants.TransferType.TARGET.getValue(), true,
                    target.getLocationType());
            refs.getLotTransactionDTOMap().put(source.getId(), source);
            refs.getLotTransactionDTOMap().put(targetRow.getId(), targetRow);
        }

        refs.getInvTransactionDTOMap().put(transaction.getId(), transaction);
        refs.setTotalAmount(refs.getTotalAmount().add(totalAmount));
    }

    static InvTransactionDTO findExistingTransaction(
            Map<Long, InvTransactionDTO> transactions,
            Long transactionId
    ) {
        return transactionId == null || transactions == null
                ? null
                : transactions.get(transactionId);
    }

    private List<Allocation> allocateSpecific(
            RequestContext context, InvHeader header, InvTransactionDTO request, BigDecimal quantity,
            RefTransactionResponse refs,
            Long checkId, boolean showError, Map<Long, List<InfoMessageDTO>> errors
    ) {
        if (request.getLotId() == null && ObjectUtils.isEmpty(request.getLotCode())) {
            handleInfoMessages(showError, errors, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            return List.of();
        }
        LotMaster lot = request.getLotId() != null
                ? lotMasterRepo.getById(context.getCompanyId(), request.getLotId()).orElse(null)
                : lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getLotCode()).orElse(null);
        if (lot == null || !matchesSource(request, lot)) {
            handleInfoMessages(showError, errors, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_transfer_location_mismatch);
            return List.of();
        }
        Instant businessTime = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        if (!LotService.isNotExpired(lot.getExpiredDate(), businessTime)) {
            handleInfoMessages(showError, errors, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_expired_not_allowed);
            return List.of();
        }
        loadPendingQuantities(context, header, refs, List.of(lot));
        if (remainingAvailability(refs, lot).compareTo(quantity) < 0) {
            reportInsufficientAvailability(context, header, request, refs, List.of(lot), quantity,
                    checkId, showError, errors);
            return List.of();
        }
        request.setLotId(lot.getId());
        request.setLotCode(lot.getCode());
        return List.of(new Allocation(lot, quantity));
    }

    private List<Allocation> allocateAutomatically(
            RequestContext context, InvHeader header, InvTransactionDTO request, ItemDTO item,
            BigDecimal quantity, RefTransactionResponse refs, Long checkId, boolean showError,
            Map<Long, List<InfoMessageDTO>> errors
    ) {
        // Khi AUTO, lot trên request không được dùng làm kết quả vì một dòng có
        // thể lấy nhiều lot. Thứ tự ổn định còn giúp retry tạo cùng cách phân bổ.
        request.setLotId(null);
        request.setLotCode(null);
        List<LotMaster> candidates = lotMasterRepo.findAvailableLotsForTransferV2(
                context.getCompanyId(), item.getId(), item.getUnit(), request.getSiteId(),
                request.getWarehouseId(), request.getLocationId(), ApplicationConstants.STATUS_ACTIVE);
        Instant businessTime = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        candidates = candidates.stream()
                .filter(lot -> LotService.isNotExpired(lot.getExpiredDate(), businessTime))
                .toList();
        candidates = sort(candidates, request.getPricingMethod());
        loadPendingQuantities(context, header, refs, candidates);

        BigDecimal remaining = quantity;
        List<Allocation> result = new ArrayList<>();
        for (LotMaster lot : candidates) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal effectiveAvailable = remainingAvailability(refs, lot).max(BigDecimal.ZERO);
            BigDecimal picked = effectiveAvailable.min(remaining);
            if (picked.compareTo(BigDecimal.ZERO) > 0) {
                result.add(new Allocation(lot, picked));
                remaining = remaining.subtract(picked);
            }
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            reportInsufficientAvailability(context, header, request, refs, candidates, quantity,
                    checkId, showError, errors);
            return List.of();
        }
        return result;
    }

    static List<LotMaster> sort(List<LotMaster> lots, String pricingMethod) {
        // FEFO ưu tiên hạn dùng; LIFO đảo ngày nhận/tạo; các phương pháp giá khác
        // không quy định lot cụ thể nên dùng FIFO làm chiến lược xuất ổn định.
        Comparator<Instant> asc = Comparator.nullsLast(Comparator.naturalOrder());
        Comparator<Instant> desc = Comparator.nullsLast(Comparator.reverseOrder());
        Comparator<LotMaster> fifo = Comparator.comparing(LotMaster::getReceiverDate, asc)
                .thenComparing(LotMaster::getCreateDate, asc)
                .thenComparing(LotMaster::getId, Comparator.nullsLast(Comparator.naturalOrder()));
        Comparator<LotMaster> comparator;
        String method = ApplicationConstants.PricingMethod.canonicalValue(pricingMethod);
        if (ApplicationConstants.PricingMethod.FEFO.getValue().equals(method)) {
            comparator = Comparator.comparing(LotMaster::getExpiredDate, asc).thenComparing(fifo);
        } else if (ApplicationConstants.PricingMethod.LIFO.getValue().equals(method)) {
            comparator = Comparator.comparing(LotMaster::getReceiverDate, desc)
                    .thenComparing(LotMaster::getCreateDate, desc)
                    .thenComparing(LotMaster::getId, Comparator.nullsLast(Comparator.reverseOrder()));
        } else {
            comparator = fifo;
        }
        return lots.stream().sorted(comparator).toList();
    }

    static boolean requiresSpecificLot(boolean lotManaged, String ignoredPricingMethod) {
        return lotManaged;
    }

    private LotTransactionDTO lotRow(
            RequestContext context, InvHeader header, InvTransactionDTO transaction,
            LotMaster sourceLot, BigDecimal quantity, String pairCode,
            String refType, boolean target, String targetLocationType
    ) {
        LotTransactionDTO row = LotTransactionDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(header.getId())
                .invTransactionId(transaction.getId())
                .lotId(target ? 0L : sourceLot.getId())
                .lotCode(sourceLot.getCode())
                .itemId(transaction.getItemId())
                .itemCode(transaction.getItemCode())
                .itemName(transaction.getItemName())
                .siteId(target ? transaction.getToSiteId() : transaction.getSiteId())
                .siteCode(target ? transaction.getToSiteCode() : transaction.getSiteCode())
                .warehouseId(target ? transaction.getToWarehouseId() : transaction.getWarehouseId())
                .warehouseCode(target ? transaction.getToWarehouseCode() : transaction.getWarehouseCode())
                .locationId(target ? transaction.getToLocationId() : transaction.getLocationId())
                .locationCode(target ? transaction.getToLocationCode() : transaction.getLocationCode())
                .locationType(target ? targetLocationType : transaction.getLocationType())
                .refCode(pairCode)
                .refType(refType)
                // Cặp lot phải giữ tham chiếu dòng yêu cầu để bước gửi duyệt
                // claim đúng allocation REQ-TRANSFER thay vì giữ thêm lần hai.
                .refId(transaction.getRefId())
                .refHeaderCode(transaction.getRefHeaderCode())
                .unit(transaction.getUnit())
                .unitBase(transaction.getUnit())
                .quantity(quantity)
                .unitCost(costOf(sourceLot))
                .unitCostAtTime(costOf(sourceLot))
                .standardCost(transaction.getStandardCost())
                .pricingMethod(transaction.getPricingMethod())
                .transCode(header.getTransCode())
                .action(ApplicationConstants.LotAction.TRANSFER.name())
                .credit(transaction.getCredit())
                .debit(transaction.getDebit())
                .coaId(transaction.getCoaId())
                .sobId(transaction.getSobId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .isNew(true)
                .build();
        row.updateTotalAmount();
        return row;
    }

    static UnitConversion convertToBase(ItemDTO item, String selectedUnit, BigDecimal quantity) {
        if (item == null || ObjectUtils.isEmpty(item.getUnit())
                || ObjectUtils.isEmpty(selectedUnit) || quantity == null
                || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        String baseUnit = CodeValidator.normalizeUnit(item.getUnit());
        String requestedUnit = CodeValidator.normalizeUnit(selectedUnit);
        if (baseUnit.equals(requestedUnit)) {
            return new UnitConversion(quantity, BigDecimal.ONE);
        }

        Map<String, List<UnitEdge>> graph = new HashMap<>();
        for (ItemExchangeDTO exchange : Optional.ofNullable(item.getExchanges()).orElse(List.of())) {
            if (exchange == null || Objects.equals(exchange.getStatus(), ApplicationConstants.STATUS_INACTIVE)
                    || exchange.getRate() == null || exchange.getRate().compareTo(BigDecimal.ZERO) <= 0
                    || ObjectUtils.isEmpty(exchange.getFromUnit()) || ObjectUtils.isEmpty(exchange.getToUnit())) {
                continue;
            }
            String fromUnit = CodeValidator.normalizeUnit(exchange.getFromUnit());
            String toUnit = CodeValidator.normalizeUnit(exchange.getToUnit());
            graph.computeIfAbsent(fromUnit, ignored -> new ArrayList<>())
                    .add(new UnitEdge(toUnit, exchange.getRate()));
        }

        Map<String, BigDecimal> converted = new HashMap<>();
        converted.put(requestedUnit, quantity);
        Deque<String> pending = new ArrayDeque<>();
        pending.add(requestedUnit);
        while (!pending.isEmpty() && !converted.containsKey(baseUnit)) {
            String currentUnit = pending.removeFirst();
            BigDecimal currentQuantity = converted.get(currentUnit);
            for (UnitEdge edge : graph.getOrDefault(currentUnit, List.of())) {
                if (converted.putIfAbsent(
                        edge.unit(), currentQuantity.multiply(edge.rate(), MathContext.DECIMAL128)) == null) {
                    pending.addLast(edge.unit());
                }
            }
        }
        BigDecimal baseQuantity = converted.get(baseUnit);
        if (baseQuantity == null || baseQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        return new UnitConversion(
                baseQuantity,
                baseQuantity.divide(quantity, MathContext.DECIMAL128));
    }

    private boolean hasWarehouseAvailability(
            RequestContext context,
            InvTransactionDTO request,
            BigDecimal quantity,
            RefTransactionResponse refs
    ) {
        String key = itemWarehouseService.buildItemWarehouseKey(
                request.getUnitBase(), request.getItemId(), request.getSiteId(),
                request.getWarehouseId(), request.getLocationId());
        ItemWarehouseDTO warehouse = refs.getItemWarehouseDTOMap().get(key);
        if (warehouse == null) {
            Set<Long> locations = request.getLocationId() == null
                    ? Set.of() : Set.of(request.getLocationId());
            refs.getItemWarehouseDTOMap().putAll(itemWarehouseService.getItemWarehouseDTOByIdsMap(
                    context,
                    Set.of(request.getSiteId()),
                    Set.of(request.getWarehouseId()),
                    locations,
                    Set.of(request.getItemId())));
            warehouse = refs.getItemWarehouseDTOMap().get(key);
        }
        if (warehouse == null) {
            return false;
        }
        BigDecimal alreadyRequested = refs.getLotTransactionDTOMap().values().stream()
                .filter(row -> ApplicationConstants.TransferType.SOURCE.getValue().equals(row.getRefType()))
                .filter(row -> Objects.equals(request.getItemId(), row.getItemId()))
                .filter(row -> Objects.equals(request.getSiteId(), row.getSiteId()))
                .filter(row -> Objects.equals(request.getWarehouseId(), row.getWarehouseId()))
                .filter(row -> Objects.equals(normalizeLocation(request.getLocationId()),
                        normalizeLocation(row.getLocationId())))
                .map(row -> Optional.ofNullable(row.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal available = Optional.ofNullable(warehouse.getAvailable()).orElse(BigDecimal.ZERO);
        return hasSufficientWarehouseAvailability(available, quantity, alreadyRequested);
    }

    static boolean hasSufficientWarehouseAvailability(
            BigDecimal available,
            BigDecimal requested,
            BigDecimal alreadyRequested
    ) {
        return available != null && requested != null
                && requested.compareTo(BigDecimal.ZERO) > 0
                && requested.add(Optional.ofNullable(alreadyRequested).orElse(BigDecimal.ZERO))
                .compareTo(available) <= 0;
    }

    private InvTransactionDTO targetStorage(InvTransactionDTO source) {
        return InvTransactionDTO.builder()
                .siteCode(source.getToSiteCode()).siteId(source.getToSiteId())
                .warehouseCode(source.getToWarehouseCode()).warehouseId(source.getToWarehouseId())
                .locationCode(source.getToLocationCode()).locationId(source.getToLocationId())
                .build();
    }

    private void applyTargetStorage(InvTransactionDTO transaction, InvTransactionDTO target) {
        transaction.setToSiteCode(target.getSiteCode());
        transaction.setToSiteId(target.getSiteId());
        transaction.setToWarehouseCode(target.getWarehouseCode());
        transaction.setToWarehouseId(target.getWarehouseId());
        transaction.setToLocationCode(target.getLocationCode());
        transaction.setToLocationId(target.getLocationId());
    }

    private boolean sameStorage(InvTransactionDTO transaction) {
        return Objects.equals(transaction.getSiteId(), transaction.getToSiteId())
                && Objects.equals(transaction.getWarehouseId(), transaction.getToWarehouseId())
                && Objects.equals(normalizeLocation(transaction.getLocationId()),
                normalizeLocation(transaction.getToLocationId()));
    }

    private boolean matchesSource(InvTransactionDTO transaction, LotMaster lot) {
        return Objects.equals(transaction.getItemId(), lot.getItemId())
                && Objects.equals(transaction.getSiteId(), lot.getSiteId())
                && Objects.equals(transaction.getWarehouseId(), lot.getWarehouseId())
                && Objects.equals(normalizeLocation(transaction.getLocationId()),
                normalizeLocation(lot.getLocationId()))
                && Objects.equals(transaction.getUnit(), lot.getUnit())
                && Objects.equals(ApplicationConstants.STATUS_ACTIVE, lot.getStatus());
    }

    private Long normalizeLocation(Long id) {
        return id == null || id == 0L ? null : id;
    }

    static boolean sameStorageLevel(Long sourceLocationId, Long targetLocationId) {
        return (normalizeStorageLocation(sourceLocationId) == null)
                == (normalizeStorageLocation(targetLocationId) == null);
    }

    private static Long normalizeStorageLocation(Long id) {
        return id == null || id == 0L ? null : id;
    }

    private BigDecimal availableOf(LotMaster lot) {
        return Optional.ofNullable(lot.getAvailable()).orElse(BigDecimal.ZERO);
    }

    /**
     * Dùng cùng query với gửi duyệt để không lưu cặp lô vượt phần tồn còn có thể dùng.
     * Loại chính phiếu đang sửa; gom các lô chưa đọc trong một query và cache trong
     * context của lần lưu, tránh query riêng cho từng lô/dòng cùng nguồn.
     */
    private void loadPendingQuantities(
            RequestContext context, InvHeader header, RefTransactionResponse refs,
            List<LotMaster> lots
    ) {
        Set<Long> missingLotIds = new HashSet<>();
        for (LotMaster lot : lots) {
            if (!refs.getTransferPendingQuantityByLot().containsKey(lot.getId())) {
                missingLotIds.add(lot.getId());
            }
        }
        if (missingLotIds.isEmpty()) {
            return;
        }
        List<Object[]> pendingRows = lotTransactionRepo.sumPendingQuantities(
                context.getCompanyId(), missingLotIds,
                header.getId() == null ? 0L : header.getId());
        missingLotIds.forEach(id -> refs.getTransferPendingQuantityByLot().put(id, BigDecimal.ZERO));
        for (Object[] row : pendingRows) {
            refs.getTransferPendingQuantityByLot().merge(
                    (Long) row[0], (BigDecimal) row[1], BigDecimal::add);
        }
    }

    private BigDecimal remainingAvailability(RefTransactionResponse refs, LotMaster lot) {
        return availableOf(lot)
                .subtract(refs.getTransferPendingQuantityByLot().getOrDefault(lot.getId(), BigDecimal.ZERO))
                .subtract(alreadyAllocated(refs, lot.getId()));
    }

    /**
     * Giữ lỗi theo checkId của dòng; log cùng mã phiếu/lô để đối soát ở backend.
     */
    private void reportInsufficientAvailability(
            RequestContext context, InvHeader header, InvTransactionDTO request, RefTransactionResponse refs,
            List<LotMaster> lots, BigDecimal quantity, Long checkId,
            boolean showError, Map<Long, List<InfoMessageDTO>> errors
    ) {
        Map<Long, BigDecimal> used = new HashMap<>();
        lots.forEach(lot -> used.put(lot.getId(), alreadyAllocated(refs, lot.getId())));
        Object[] args = TransferAvailabilityDiagnostics.describe(context, header, "SAVE", checkId,
                lots, refs.getTransferPendingQuantityByLot(), used, quantity, lotTransactionRepo, false, request);
        handleInfoMessages(showError, errors, checkId, "quantity",
                ApplicationConstants.ValidationCode.lot_transaction_validate_transfer_availability_conflicts, args);
    }

    private BigDecimal costOf(LotMaster lot) {
        return Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO);
    }

    private BigDecimal alreadyAllocated(RefTransactionResponse refs, Long lotId) {
        return refs.getLotTransactionDTOMap().values().stream()
                .filter(row -> ApplicationConstants.TransferType.SOURCE.getValue()
                        .equals(row.getRefType()))
                .filter(row -> Objects.equals(lotId, row.getLotId()))
                .map(row -> Optional.ofNullable(row.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Fail closed nếu Master Data không xác nhận được mã tài khoản.
     */
    boolean accountExists(RequestContext context, String accountCode) {
        try {
            return masterDataService.getAccounting(context, accountCode) != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private record Allocation(LotMaster lot, BigDecimal quantity) {
    }

    record UnitConversion(BigDecimal baseQuantity, BigDecimal rate) {
    }

    private record UnitEdge(String unit, BigDecimal rate) {
    }

    @Override
    public void processDelete(
            RequestContext context, InvHeader header, Set<Long> deleteIds,
            RefTransactionResponse response,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        response.getDeleteTransactionIds().addAll(deleteIds);
    }
}
