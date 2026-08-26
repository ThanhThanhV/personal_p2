package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

/** Xây dựng một InvTransaction và N cặp lot SOURCE/TARGET cho TRANSFER V2. */
@Component
@RequiredArgsConstructor
public class TransferV2TransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final ItemRepo itemRepo;
    private final LotMasterRepo lotMasterRepo;
    private final PackagingResolverService packagingResolverService;
    private final MasterDataService masterDataService;

    @Override
    protected void processRecord(
            RequestContext context,
            InvHeader header,
            InvTransactionDTO request,
            RefTransactionResponse refs,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long checkId = Optional.ofNullable(request.getCheckId()).orElse(request.getId());
        if (!ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(header.getTransaction())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_not_equals_transaction);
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

        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService.resolve(context, header.getTransaction(), request);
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

        BigDecimal baseQuantity = toBaseQuantity(item, request);
        if (baseQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            handleInfoMessages(showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
            return;
        }
        request.setQuantity(baseQuantity);
        request.setUnit(item.getUnit());

        Item localItem = itemRepo.findByCompanyIdAndId(context.getCompanyId(), item.getId())
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        // Cờ quản lý lot là cổng quyết định đầu tiên. Pricing method chỉ được xét
        // khi item có quản lý lot, tránh bắt người dùng chọn lot cho item thường.
        boolean specific = requiresSpecificLot(
                Boolean.TRUE.equals(localItem.getLotManaged()),
                request.getPricingMethod()
        );

        List<Allocation> allocations = specific
                ? allocateSpecific(context, request, baseQuantity, refs, checkId, showError, infoMessages)
                : allocateAutomatically(context, request, item, baseQuantity, refs, checkId, showError, infoMessages);
        if (allocations.isEmpty() || infoMessages.containsKey(checkId)) {
            return;
        }

        InvTransactionDTO transaction = refs.getInvTransactionDTOMap().get(request.getId());
        if (transaction == null) {
            request.setInvHeaderId(header.getId());
            transaction = InvTransactionDTO.create(context, header.getTransaction(), request);
        } else {
            transaction.update(context, header.getTransaction(), request);
        }
        transaction.setCheckId(checkId);
        transaction.setLotId(specific ? allocations.getFirst().lot().getId() : null);

        BigDecimal totalAmount = allocations.stream()
                .map(allocation -> allocation.quantity().multiply(costOf(allocation.lot())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        transaction.setTotalAmount(totalAmount);
        transaction.setUnitCost(totalAmount.divide(baseQuantity, MathContext.DECIMAL128));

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

        refs.getDeleteTransactionIds().add(transaction.getId());
        refs.getInvAccountingDTOs().add(InvAccountingDTO.create(
                context, transaction, ApplicationConstants.AccountType.DEBIT.name(), debit,
                "TRANSFER V2 debit for transaction " + transaction.getId()));
        refs.getInvAccountingDTOs().add(InvAccountingDTO.create(
                context, transaction, ApplicationConstants.AccountType.CREDIT.name(), credit,
                "TRANSFER V2 credit for transaction " + transaction.getId()));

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

    private List<Allocation> allocateSpecific(
            RequestContext context, InvTransactionDTO request, BigDecimal quantity,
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
        if (availableOf(lot).subtract(alreadyAllocated(refs, lot.getId())).compareTo(quantity) < 0) {
            handleInfoMessages(showError, errors, checkId, "quantity",
                    ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability);
            return List.of();
        }
        request.setLotId(lot.getId());
        request.setLotCode(lot.getCode());
        return List.of(new Allocation(lot, quantity));
    }

    private List<Allocation> allocateAutomatically(
            RequestContext context, InvTransactionDTO request, ItemDTO item,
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
        candidates = sort(candidates, request.getPricingMethod());

        BigDecimal remaining = quantity;
        List<Allocation> result = new ArrayList<>();
        for (LotMaster lot : candidates) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal effectiveAvailable = availableOf(lot)
                    .subtract(alreadyAllocated(refs, lot.getId()))
                    .max(BigDecimal.ZERO);
            BigDecimal picked = effectiveAvailable.min(remaining);
            if (picked.compareTo(BigDecimal.ZERO) > 0) {
                result.add(new Allocation(lot, picked));
                remaining = remaining.subtract(picked);
            }
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            handleInfoMessages(showError, errors, checkId, "quantity",
                    ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability);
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

    static boolean requiresSpecificLot(boolean lotManaged, String pricingMethod) {
        return lotManaged
                && ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod);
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

    private BigDecimal toBaseQuantity(ItemDTO item, InvTransactionDTO request) {
        if (Objects.equals(item.getUnit(), request.getUnit())) {
            return Optional.ofNullable(request.getQuantity()).orElse(BigDecimal.ZERO);
        }
        return Optional.ofNullable(UnitConverter.convertAll(
                item, request.getUnit(), request.getQuantity()).get(item.getUnit()))
                .orElse(BigDecimal.ZERO);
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

    /** Fail closed nếu Master Data không xác nhận được mã tài khoản. */
    boolean accountExists(RequestContext context, String accountCode) {
        try {
            return masterDataService.getAccounting(context, accountCode) != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private record Allocation(LotMaster lot, BigDecimal quantity) {}

    @Override
    public void processDelete(
            RequestContext context, InvHeader header, Set<Long> deleteIds,
            RefTransactionResponse response,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        response.getDeleteTransactionIds().addAll(deleteIds);
    }
}
