package com.xdp.inv.service;

import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotBindingRepo;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Ghi nhận một receipt MANUAL khi duyệt GR.
 *
 * <p>Service kiểm tra lại catalog, resolve đúng một binding độc lập theo cấp
 * Warehouse hoặc Warehouse–Location, tạo LotMaster nếu
 * chưa có hoặc cộng đúng receipt delta vào LotMaster dùng chung. Map batch giúp
 * nhiều dòng cùng binding trong một GR được cộng dồn tuần tự nhưng chỉ lưu một
 * trạng thái cuối của master.</p>
 */
@Service
@RequiredArgsConstructor
public class ManualLotReceiptResolver {

    private final LotCatalogRepo catalogRepo;
    private final LotBindingRepo bindingRepo;
    private final LotMasterRepo lotMasterRepo;

    /**
     * Resolve catalog/binding và trả đồng thời master sau cập nhật, master trước
     * cập nhật và movement riêng của dòng để caller tạo history/transaction đúng delta.
     */
    @Transactional
    public ResolvedReceipt resolve(RequestContext context, InvHeaderDTO header,
                                   InvTransactionDTO transaction, LotMasterDTO movement,
                                   Map<Long, LotMasterDTO> batchMastersByBinding,
                                   Map<Long, PendingBinding> batchBindingsByCatalog) {
        LotCatalog catalog = validateCatalog(context, header, transaction);
        LotBinding binding = resolveBinding(context, header, transaction, catalog, batchBindingsByCatalog);

        LotMasterDTO master = batchMastersByBinding.get(binding.getId());
        if (master == null) {
            master = lotMasterRepo.findByCompanyIdAndLotBindingId(context.getCompanyId(), binding.getId())
                    .map(entity -> MapperUtils.copy(entity, new LotMasterDTO()))
                    .orElse(null);
        }
        LotMasterDTO previous = master == null ? null : LotMasterDTO.copy(master);
        if (master == null) {
            master = createMaster(context, header, transaction, movement, catalog, binding);
        } else {
            mergeIntoExisting(context, master, movement);
        }
        batchMastersByBinding.put(binding.getId(), master);

        movement.setId(master.getId());
        movement.setCode(master.getCode());
        movement.setLotCatalogId(catalog.getId());
        movement.setLotBindingId(binding.getId());
        movement.setInvTransactionId(transaction.getId());
        movement.setExpiredDate(master.getExpiredDate());
        transaction.setLotId(master.getId());
        transaction.setLotCode(master.getCode());
        return new ResolvedReceipt(master, previous, movement);
    }

    private LotCatalog validateCatalog(RequestContext context, InvHeaderDTO header,
                                       InvTransactionDTO transaction) {
        if (!Boolean.TRUE.equals(transaction.getUseManualLot())
                || transaction.getSelectedLotCatalogId() == null
                || header.getTransDate() == null) {
            throw notEligible();
        }
        LotCatalog catalog = catalogRepo.findByCompanyIdAndId(
                        context.getCompanyId(), transaction.getSelectedLotCatalogId())
                .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                .orElseThrow(ManualLotReceiptResolver::notEligible);
        Instant businessTime = header.getTransDate();
        if (businessTime.isBefore(catalog.getValidFrom()) || !businessTime.isBefore(catalog.getValidTo())) {
            throw notEligible();
        }
        List<EligibleLotCatalogResponse> eligible = catalogRepo.findEligible(
                context.getCompanyId(), transaction.getItemId(), transaction.getSiteId(),
                transaction.getWarehouseId(), transaction.getLocationId(), businessTime);
        if (eligible.stream().noneMatch(value -> Objects.equals(value.catalogId(), catalog.getId()))) {
            throw notEligible();
        }
        return catalog;
    }

    private LotBinding resolveBinding(RequestContext context, InvHeaderDTO header,
                                      InvTransactionDTO transaction, LotCatalog catalog,
                                      Map<Long, PendingBinding> batchBindingsByCatalog) {
        Instant now = now(context);
        String level = transaction.getLocationId() == null
                ? ApplicationConstants.LotBindingLevel.WAREHOUSE.name()
                : ApplicationConstants.LotBindingLevel.LOCATION.name();
        PendingBinding pending = batchBindingsByCatalog.get(catalog.getId());
        if (pending != null) {
            LotBinding value = pending.binding();
            // Binding chưa ghi DB cũng phải giữ đúng phạm vi; không dùng chung catalog
            // cho hai Item/kho/vị trí khác nhau trong cùng phiếu.
            if (!Objects.equals(value.getItemId(), transaction.getItemId())
                    || !Objects.equals(value.getSiteId(), transaction.getSiteId())
                    || !Objects.equals(value.getWarehouseId(), transaction.getWarehouseId())
                    || !Objects.equals(value.getLocationId(), transaction.getLocationId())
                    || !Objects.equals(value.getBindingLevel(), level)) {
                throw notEligible();
            }
            return value;
        }
        Optional<LotBinding> existing = bindingRepo
                .findExactActive(
                        context.getCompanyId(), catalog.getId(), transaction.getItemId(), transaction.getSiteId(),
                        transaction.getWarehouseId(), transaction.getLocationId(), level);
        // Không sửa entity đang managed: mọi write được gom và ghi bằng JDBC batch.
        LotBinding binding = existing.map(value -> MapperUtils.copy(value, new LotBinding()))
                .orElseGet(() -> LotBinding.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .companyId(context.getCompanyId())
                        .lotCatalogId(catalog.getId())
                        .itemId(transaction.getItemId())
                        .siteId(transaction.getSiteId())
                        .warehouseId(transaction.getWarehouseId())
                        .bindingLevel(level)
                        .locationId(transaction.getLocationId())
                        .firstSourceType(ApplicationConstants.TransactionType.GR.name())
                        .firstHeaderId(header.getId())
                        .firstTransactionId(transaction.getId())
                        .firstUsedAt(now)
                        .state(ApplicationConstants.LotCatalogState.ACTIVE.name())
                        .status(Constants.ENTITY_ACTIVE)
                        .createBy(context.getRequester())
                        .createDate(now)
                        .build());
        binding.setLastUsedAt(now);
        binding.setUpdateBy(context.getRequester());
        binding.setModifiedDate(now);
        batchBindingsByCatalog.put(catalog.getId(), new PendingBinding(binding, existing.isEmpty()));
        return binding;
    }

    private static LotMasterDTO createMaster(RequestContext context, InvHeaderDTO header,
                                              InvTransactionDTO transaction, LotMasterDTO movement,
                                              LotCatalog catalog, LotBinding binding) {
        LotMasterDTO master = LotMasterDTO.copy(movement);
        master.setId(SnowflakeId.getInstance().nextId());
        master.setCode(catalog.getCode());
        master.setLotCatalogId(catalog.getId());
        master.setLotBindingId(binding.getId());
        master.setInvHeaderId(header.getId());
        master.setInvTransactionId(transaction.getId());
        master.setExpiredDate(catalog.getExpiredAt());
        master.setQuantity(zero(movement.getQuantity()));
        master.setAvailable(zero(movement.getAvailable()));
        master.setTotalAmount(receiptAmount(movement));
        master.setStatus(Constants.ENTITY_ACTIVE);
        master.setCompanyId(context.getCompanyId());
        master.setCreateBy(context.getRequester());
        master.setUpdateBy(context.getRequester());
        master.setCreateDate(now(context));
        master.setModifiedDate(now(context));
        master.setVersion(0L);
        master.setNew(true);
        return master;
    }

    static void mergeIntoExisting(RequestContext context, LotMasterDTO master, LotMasterDTO movement) {
        if (!Objects.equals(master.getUnit(), movement.getUnit())
                || !Objects.equals(master.getItemId(), movement.getItemId())
                || !Objects.equals(master.getSiteId(), movement.getSiteId())
                || !Objects.equals(master.getWarehouseId(), movement.getWarehouseId())) {
            throw notEligible();
        }
        BigDecimal oldAvailable = zero(master.getAvailable());
        BigDecimal receiptQuantity = zero(movement.getAvailable());
        BigDecimal newAvailable = oldAvailable.add(receiptQuantity);
        BigDecimal remainingValue = oldAvailable.multiply(zero(master.getUnitCost()));
        BigDecimal newValue = remainingValue.add(receiptAmount(movement));

        master.setQuantity(zero(master.getQuantity()).add(zero(movement.getQuantity())));
        master.setAvailable(newAvailable);
        master.setUnitCost(newAvailable.signum() == 0 ? BigDecimal.ZERO
                : newValue.divide(newAvailable, MathContext.DECIMAL128));
        master.setTotalAmount(newValue);
        master.setStatus(Constants.ENTITY_ACTIVE);
        master.setUpdateBy(context.getRequester());
        master.setModifiedDate(now(context));
        // Giữ isNew khi cộng dồn nhiều dòng vào master chưa insert trong cùng batch.
        // Master đã có trong DB vẫn giữ isNew=false như snapshot ban đầu.
    }

    private static BigDecimal receiptAmount(LotMasterDTO movement) {
        return Optional.ofNullable(movement.getTotalAmount())
                .orElseGet(() -> zero(movement.getAvailable()).multiply(zero(movement.getUnitCost())));
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static Instant now(RequestContext context) {
        return context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
    }

    private static BusinessException notEligible() {
        return new BusinessException(ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible);
    }

    public record PendingBinding(LotBinding binding, boolean insert) {
    }

    public record ResolvedReceipt(LotMasterDTO master, LotMasterDTO previous, LotMasterDTO movement) {
    }
}
