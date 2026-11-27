package com.xdp.inv.handler.transaction.gi;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class BaseGITransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    protected abstract void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO inputDTO,
            InvTransactionDTO outputDTO,
            RefTransactionResponse refResponse,
            boolean ignoreUpdate,
            BigDecimal baseQuantity,
            String baseUnit,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    protected ItemWarehouseService itemWarehouseService() {
        return StaticContextAccessor.getBean(ItemWarehouseService.class);
    }

    protected InvAccountingService invAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
    }

    protected LotService lotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    protected MdItemExchangeService mdItemExchangeService() {
        return StaticContextAccessor.getBean(MdItemExchangeService.class);
    }

    protected PackagingResolverService packagingResolverService() {
        return StaticContextAccessor.getBean(PackagingResolverService.class);
    }

    protected EntityReferenceResolver entityReferenceResolver() {
        return StaticContextAccessor.getBean(EntityReferenceResolver.class);
    }

    @Override
    protected void processRecord(
            RequestContext context,
            InvHeader header,
            InvTransactionDTO record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Co the lay configWarehouse tu record neu can
        String configWarehouse;
        Long id = record.getId();
        Long checkId = record.getCheckId();
        String itemCode = record.getItemCode();
        String locationCode = record.getLocationCode();
        BigDecimal quantity = record.getQuantity();

        BigDecimal oldQuantity = BigDecimal.ZERO;
        String oldUnit = null;
        String oldItemCode = null;

        ItemDTO itemDTO = ValidateUtils.resolveByCodeThenId(
                itemCode, record.getItemId(),
                refResponse.getItemDTOMap(), refResponse.getItemDTOByIdMap());
        if (itemDTO == null || ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found_detail,
                    ValidateUtils.referenceValue(itemCode, record.getItemId()));
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_check_with_stock);
            return;
        }
        record.setItemId(itemDTO.getId());
        record.setItemCode(itemDTO.getCode());

        String pricingMethod = itemDTO.getPricingMethod();
        record.setPricingMethod(pricingMethod);
        record.setStandardCost(itemDTO.getStandardCost());

        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService().resolve(header.getTransaction(), record, refResponse.getPackagingSnapshot());
        if (packagingError != null) {
            handleInfoMessages(showError, infoMessages, checkId, "itemPackagingId", packagingError);
            return;
        }

        // Resolve siteCode and lotCode
        // Cho phep chi truyen siteId; khong tra map bang ma null.
        SiteDTO siteDTO = ValidateUtils.resolveByCodeThenId(
                record.getSiteCode(), record.getSiteId(),
                refResponse.getSiteDTOMap(), refResponse.getSiteDTOByIdMap());
        if (siteDTO != null) {
            record.setSiteCode(siteDTO.getCode());
        }

        if (record.getLotCode() != null) {
            LotMasterDTO lotDTO = refResponse.getLotMasterDTOMap().get(record.getLotCode());
            if (lotDTO != null) {
                record.setLotCode(lotDTO.getCode());
            }
        }

        boolean isMethodLot = ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod);
        boolean isManualSpecificCost = ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod);
        boolean ignoreUpdateLot = false;

        ValidateUtils.resolveWarehouseOrLocation(context, record, refResponse, showError, infoMessages, checkId, "location", null);
        entityReferenceResolver().resolve(record, refResponse);

        // Dong tao moi khong co ID; snapshot runtime khong cho phep get(null).
        InvTransactionDTO transaction = id == null ? null : refResponse.getInvTransactionDTOMap().get(id);

        // Ap gia = 0 cho case trung binh thang
        if (ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue()
                .equals(pricingMethod)) {
            record.setUnitCost(BigDecimal.ZERO);
            record.setTotalAmount(BigDecimal.ZERO);
        }

        if (ObjectUtils.isEmpty(transaction)) {
            // record.setCode(generateCode(context, header));
            record.setInvHeaderId(header.getId());
            transaction = InvTransactionDTO.create(context, header.getTransaction(), record);
        } else {
            String oldKey = buildGITransactionKey(transaction);
            String newKey = buildGITransactionKey(record);
            ignoreUpdateLot = oldKey.equals(newKey) && ObjectUtils.isEmpty(record.getLotMasterDTOs());

            oldQuantity = transaction.getQuantity();
            oldUnit = transaction.getUnit();
            oldItemCode = transaction.getItemCode();
            transaction.update(context, header.getTransaction(), record);
        }

        transaction.setCheckId(checkId);

        // Neu chi thay doi don gia ma khong doi so luong thi k can xu ly
        if (!isManualSpecificCost
                && Objects.equals(record.getQuantity(), transaction.getQuantity())
                && !Objects.equals(record.getUnitCost(), transaction.getUnitCost())) {
            return;
        }

        // Quy doi sang don vi co ban
        BigDecimal baseQuantity = Optional.ofNullable(record.getQuantity()).orElse(BigDecimal.ZERO);
        String baseUnit = record.getUnit();
        if (!Objects.equals(record.getUnit(), itemDTO.getUnit()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = mdItemExchangeService()
                    .convertQuantity(context, record.getItemCode(), record.getUnit(), itemDTO.getUnit(), record.getQuantity(), itemDTO);
            baseUnit = itemDTO.getUnit();
        }
        transaction.setUnitBase(baseUnit);
        transaction.setBaseQuantity(baseQuantity);

        if (refResponse.getStockLimitCheck() != null && baseQuantity.signum() > 0) {
            refResponse.getStockLimitCheck().minimum(transaction, itemDTO, baseQuantity);
        }

        if (ObjectUtils.isNotEmpty(quantity)
                && (ObjectUtils.isEmpty(baseQuantity)
                || baseQuantity.compareTo(BigDecimal.ZERO) <= 0)) {

            handleInfoMessages(
                    showError,
                    infoMessages,
                    checkId,
                    "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity
            );
        }

        // Ghi nhan id de thuc hien xoa lot transaction (Khi cap nhap)
        if (!transaction.isNew() && !ignoreUpdateLot) {
            refResponse.getDeleteTransactionIds().add(transaction.getId());
            // Thuc hien tru vao kho
            // ItemWarehouseService.adjustItemWarehouseDTO(refResponse.getItemWarehouseDTOMap(), refResponse.getLotAvailableKeyByMap());
        }

        // GI tham chiếu Picking đã được kiểm tồn vật lý tại item_location.
        // Ở bước lưu chỉ dựng lot transaction/giá để sinh tài khoản, không kiểm lại
        // availability của LotMaster hoặc ItemWarehouse như GI trực tiếp.
        boolean pickingReference = header.isWmsRequestSource()
                && record.getPickingExecutionId() != null;
        if (pickingReference) {
            processPickedLot(
                    context, showError, infoMessages,
                    transaction, record, baseQuantity, baseUnit, header, refResponse
            );
        } else if (isMethodLot) {
            if (!ignoreUpdateLot) {
                lotService().processUpdateLot(context, showError, infoMessages, baseQuantity, baseUnit,
                        header, transaction, record.getLotMasterDTOs(), refResponse);
            }
        } else {
            BigDecimal remainQuantity = lotService().processUpdateLot(context, showError, infoMessages,
                    transaction, pricingMethod, baseQuantity, header, refResponse);
            if (remainQuantity.compareTo(BigDecimal.ZERO) > 0) {
                handleInfoMessages(showError, infoMessages, checkId, "remainQuantity",
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }
        }

        // Xu ly tai khoan
        if (!invAccountingService().processInvAccounting(
                context, header, transaction, refResponse, showError, infoMessages)) {
            return;
        }

        // Goi hook de lop con xu ly them
        afterProcess(
                context, showError, record, transaction, refResponse, ignoreUpdateLot, baseQuantity, baseUnit,
                oldQuantity, oldUnit, oldItemCode, infoMessages
        );

        // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
        refResponse.getInvTransactionDTOMap().put(transaction.getId(), transaction);

        // Cong lai so tien
        BigDecimal totalAmount = Optional.ofNullable(transaction.getTotalAmount()).orElse(BigDecimal.ZERO);
        refResponse.setTotalAmount(refResponse.getTotalAmount().add(totalAmount));
    }

    private void processPickedLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            InvTransactionDTO transaction,
            InvTransactionDTO record,
            BigDecimal baseQuantity,
            String baseUnit,
            InvHeader header,
            RefTransactionResponse refResponse
    ) {
        LotMasterDTO lot = refResponse.getLotMasterDTOs().stream()
                .filter(candidate -> Objects.equals(candidate.getId(), record.getLotId())
                        || Objects.equals(candidate.getCode(), record.getLotCode()))
                .findFirst()
                .orElse(null);
        if (lot == null) {
            handleInfoMessages(
                    showError, infoMessages, record.getCheckId(), "lotId",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found
            );
            return;
        }

        // Ap gia = 0 cho trung binh thang
        boolean isAveragePeriod = ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue()
                        .equals(transaction.getPricingMethod())
                && "GI".equals(header.getTransaction());

        BigDecimal quantity = Optional.ofNullable(baseQuantity).orElse(BigDecimal.ZERO);
        BigDecimal unitCost = isAveragePeriod
                ? BigDecimal.ZERO
                : Optional.ofNullable(lot.getUnitCost())
                .orElse(BigDecimal.ZERO);
        transaction.setLotId(lot.getId());
        transaction.setUnitCost(unitCost);
        transaction.setTotalAmount(unitCost.multiply(quantity));

        LotTransactionDTO lotTransaction = LotTransactionDTO.create(
                context,
                header.getId(),
                header.getTransCode(),
                header.getTransaction(),
                transaction,
                lot,
                quantity
        );
        lotTransaction.setUnitBase(baseUnit);
        lotTransaction.setTotalAmount(transaction.getTotalAmount());
        refResponse.getLotTransactionDTOMap().put(lotTransaction.getId(), lotTransaction);
    }

    protected abstract String generateCode(RequestContext context, InvHeader header);

}
