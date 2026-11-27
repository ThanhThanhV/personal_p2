package com.xdp.inv.handler.transaction.adjust;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
@Component
public class AdjustTransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    private final AdjustTransactionHandler handler;

    @Autowired
    public AdjustTransactionBusiness(AdjustTransactionHandler handler) {
        this.handler = handler;
    }

    protected LotService lotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    protected InvAccountingService invAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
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
        // Catalog lô thủ công chỉ dành cho GR; ADJ vẫn chọn LotMaster qua lotCode/lotMasterDTOs.
        // Không để cờ Item do FE gửi kèm làm hỏng cả tạo mới lẫn cập nhật điều chỉnh.
        record.setUseManualLot(false);
        record.setSelectedLotCatalogId(null);
        record.setSelectedLotCatalogCode(null);

        // co the lay configWarehouse tu record neu can
        String configWarehouse = "";
        Long id = record.getId();
        Long checkId = record.getCheckId();
        String itemCode = record.getItemCode();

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
        record.setPricingMethod(itemDTO.getPricingMethod());
        record.setStandardCost(itemDTO.getStandardCost());

        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService().resolve(header.getTransaction(), record, refResponse.getPackagingSnapshot());
        if (packagingError != null) {
            handleInfoMessages(showError, infoMessages, checkId, "itemPackagingId", packagingError);
            return;
        }

        boolean ignoreUpdateLot = false;

        // Resolve location and warehouse
        ValidateUtils.resolveWarehouseOrLocation(context, record, refResponse, showError, infoMessages, checkId, "location", null);
        entityReferenceResolver().resolve(record, refResponse);

        // Dong tao moi khong co ID; ConcurrentHashMap runtime khong cho phep get(null).
        // Chi tra snapshot cu khi co ID, con lai tao transaction moi theo DTO.create.
        InvTransactionDTO transaction = id == null ? null : refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(transaction)) {
            record.setInvHeaderId(header.getId());
            transaction = InvTransactionDTO.create(context, header.getTransaction(), record);
        } else {
            String oldKey = buildTransactionKey(transaction);
            String newKey = buildTransactionKey(record);
            ignoreUpdateLot = oldKey.equals(newKey) && Objects.equals(transaction.getLotCode(), record.getLotCode()) && Objects.equals(transaction.getQuantity(), record.getQuantity());

            transaction.update(context, header.getTransaction(), record);
        }

        transaction.setRefHeaderCode(record.getRefHeaderCode());
        // Lien ket dong kiem ke phai duoc giu ca khi sua dong, vi DTO.update khong cap nhat refId.
        if (ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(header.getType())) {
            transaction.setRefType(AdjustAuditTransactionBusiness.AUDIT_REFERENCE);
            transaction.setRefCode(record.getRefCode());
            transaction.setRefId(record.getRefId());
        }
        transaction.setCheckId(checkId);

        boolean manualSpecificCost = ApplicationConstants.PricingMethod.isManualSpecificCost(
                transaction.getPricingMethod());
        boolean linkedAudit = ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(header.getType())
                && record.getRefId() != null && record.getRefHeaderCode() != null;
        if (linkedAudit) ignoreUpdateLot = false;
        if (manualSpecificCost && ObjectUtils.isNotEmpty(record.getLotMasterDTOs())) {
            // Giá tùy chỉnh nằm trên lô UI chọn; bắt buộc xử lý lại dù các khóa dòng không đổi.
            ignoreUpdateLot = false;
        }

        // Neu chi thay doi don gia ma khong doi so luong thi k can xu ly
        if (!linkedAudit && !manualSpecificCost
                && Objects.equals(record.getQuantity(), transaction.getQuantity())
                && !Objects.equals(record.getUnitCost(), transaction.getUnitCost())) {
            return;
        }

        // Quy doi sang don vi co ban
        BigDecimal baseQuantity = Optional.ofNullable(record.getQuantity()).orElse(BigDecimal.ZERO);
        String baseUnit = record.getUnit();
        if (!Objects.equals(record.getUnit(), itemDTO.getUnit()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = mdItemExchangeService()
                    .convertQuantity(context, itemDTO.getCode(), record.getUnit(), itemDTO.getUnit(), record.getQuantity(), itemDTO);
            baseUnit = itemDTO.getUnit();
        }
        transaction.setUnitBase(baseUnit);
        transaction.setBaseQuantity(baseQuantity);

        boolean standardCostMethod = ApplicationConstants.PricingMethod.isStandardCost(
                transaction.getPricingMethod());

        if (baseQuantity == null || baseQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            handleInfoMessages(showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity);
            return;
        }

        // Ghi nhan id de thuc hien xoa lot transaction (Khi cap nhap)
        if (!transaction.isNew() && !ignoreUpdateLot) {
            refResponse.getDeleteTransactionIds().add(transaction.getId());
            // Thuc hien tru vao kho
            // ItemWarehouseService.adjustItemWarehouseDTO(refResponse.getItemWarehouseDTOMap(), refResponse.getLotAvailableKeyByMap());
        }

        if (linkedAudit) {
            // Movement kiem ke dung dung lo va snapshot gia da validate; khong chay chon lo/gia cua DIRECT.
            // Khong doi ton o buoc luu, va van cho phep tang lai lo da het ton.
            BigDecimal baseCost = record.getTotalAmount().divide(baseQuantity, MathContext.DECIMAL128);
            LotMasterDTO source = LotMasterDTO.builder().id(record.getLotId()).code(record.getLotCode())
                    .unit(baseUnit).unitCost(baseCost).build();
            com.xdp.scm_inv.sdk.dto.LotTransactionDTO movement = com.xdp.scm_inv.sdk.dto.LotTransactionDTO.create(
                    context, header.getId(), header.getTransCode(), header.getTransaction(), transaction, source, baseQuantity);
            movement.setUnitBase(baseUnit);
            movement.setUnitCost(baseCost);
            movement.setUnitCostAtTime(baseCost);
            movement.setTotalAmount(record.getTotalAmount());
            movement.setRefType(AdjustAuditTransactionBusiness.AUDIT_REFERENCE);
            movement.setRefCode(record.getRefCode());
            movement.setRefId(record.getRefId());
            movement.setRefHeaderCode(record.getRefHeaderCode());
            refResponse.getLotTransactionDTOMap().put(movement.getId(), movement);
            transaction.setLotId(record.getLotId());
            transaction.setTotalAmount(record.getTotalAmount());
        } else if (!ignoreUpdateLot) {
            if (!manualSpecificCost || ObjectUtils.isEmpty(record.getLotMasterDTOs())) {
                // Ma lo co the chua duoc gan khi tao moi; de policy lo validate tiep.
                LotMasterDTO existingLot = record.getLotCode() == null ? null
                        : refResponse.getLotMasterDTOMap().get(record.getLotCode());
                Long lotId = existingLot != null ? existingLot.getId() : null;
                LotMasterDTO lotMasterDTO = LotMasterDTO.builder()
                        .id(lotId)
                        .code(record.getLotCode())
                        .quantity(baseQuantity)
                        .unitCost(record.getUnitCost())
                        .status(ApplicationConstants.STATUS_ACTIVE)
                        .build();
                record.getLotMasterDTOs().add(lotMasterDTO);
            }
            // Dieu chinh so luong va don gia
            lotService().processUpdateLot(context, showError, infoMessages, baseQuantity, baseUnit,
                    header, transaction, record.getLotMasterDTOs(), refResponse);
        }

        // unitCost/totalAmount vẫn là giá thực tế; standardCost chỉ là snapshot độc lập.
        if (standardCostMethod) {
            CalculationBusiness.validateStandardCostSnapshot(transaction);
        }

        // Xu ly tai khoan
        if (!invAccountingService().processInvAccounting(
                context, header, transaction, refResponse, showError, infoMessages)) {
            return;
        }

        // Xu lu so tien
        // LotMasterDTO currentLotMasterDTO = refResponse.getLotMasterDTOMap().get(record.getLotCode());
        // calculateAmounts(header, transaction, currentLotMasterDTO, showError, infoMessages);
        // Do khong dung 2 ham ben tren de tinh toan ---> Nen se nhan du lieu FE truyen vao
        if (!manualSpecificCost) {
            transaction.setTotalAmount(record.getTotalAmount());
        }

        // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
        refResponse.getInvTransactionDTOMap().put(transaction.getId(), transaction);

        // Cong lai so tien
        BigDecimal totalAmount = Optional.ofNullable(transaction.getTotalAmount()).orElse(BigDecimal.ZERO);
        refResponse.setTotalAmount(refResponse.getTotalAmount().add(totalAmount));
    }

    public static void calculateAmounts(
            InvHeader header,
            InvTransactionDTO transaction,
            LotMasterDTO lotMasterDTO,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(transaction) || ObjectUtils.isEmpty(lotMasterDTO)) {
            return;
        }

        // Lay adjustType tu transaction
        String adjustType = ApplicationConstants.AdjustmentType.fromCode(header.getTransaction())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Dieu chinh Tang/Giam
        boolean increase = adjustType.equals(ApplicationConstants.Command.INCREASE.name());

        // Thong tin nhap
        BigDecimal inputQuantity = Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal inputUnitCost = Optional.ofNullable(transaction.getUnitCost()).orElse(BigDecimal.ZERO);

        // Lay thong tin goc
        BigDecimal lotAvailable = Optional.ofNullable(lotMasterDTO.getOldAvailable()).orElse(lotMasterDTO.getAvailable()); // So luong ton
        BigDecimal lotUnitCost = lotMasterDTO.getUnitCost();   // Don gia goc

        boolean invalid = (increase && inputUnitCost.compareTo(BigDecimal.ZERO) != 0)
                ? inputUnitCost.compareTo(lotUnitCost) <= 0   // Tang ---> Phai lon hon
                : inputUnitCost.compareTo(lotUnitCost) >= 0;  // Giam ---> Phai nho hon

        // Don gia tang phai lon hon don gia goc, don gia giam phai nho hon don gia goc
        if (invalid) {
            ApplicationConstants.ValidationCode validationCode = increase
                    ? ApplicationConstants.ValidationCode.transaction_validate_check_adjust_unit_cost_bigger_origin
                    : ApplicationConstants.ValidationCode.transaction_validate_check_adjust_unit_cost_smaller_origin;

            handleInfoMessages(showError, infoMessages, transaction.getCheckId(), "unitCost", validationCode);
            return;
        }

        // Gia tri dieu chinh tu so luong
        BigDecimal valueAdjustQuantity = lotUnitCost.multiply(inputQuantity);

        // Don gia dieu chinh ---> Neu inputUnitCost = 0 thì thi lay lotUnitCost
        BigDecimal adjustUnitCost = inputUnitCost.compareTo(BigDecimal.ZERO) == 0 ? lotUnitCost : inputUnitCost;

        // Don gia moi chenh lech
        BigDecimal newUnitCost = adjustUnitCost.subtract(lotUnitCost).abs();

        // So luong nhap moi
        BigDecimal operand = increase ? inputQuantity : inputQuantity.negate();
        BigDecimal newQuantity = lotAvailable.add(operand);

        // Gia tri dieu chinh
        BigDecimal adjustDiffAmount = transaction.getAdjustDiffAmount();
        if (ObjectUtils.isNotEmpty(adjustDiffAmount)) {
            // Don gia sau dieu chinh:
            // DC Tang: lotUnitCost + (adjustDiffAmount / (lotAvailable + inputQuantity))
            // DC Giam: lotUnitCost - (adjustDiffAmount / (lotAvailable - inputQuantity))

            // Dieu kien tang giam
            BigDecimal adjustFactor = increase ? BigDecimal.ONE : BigDecimal.ONE.negate();

            BigDecimal totalAvailable = lotAvailable
                    .add(inputQuantity.multiply(adjustFactor));

            BigDecimal costPerUnit = adjustDiffAmount
                    .divide(totalAvailable, MathContext.DECIMAL128);

            BigDecimal unitCostAfterAdjust =
                    lotUnitCost.add(costPerUnit.multiply(adjustFactor));

            transaction.setUnitCost(unitCostAfterAdjust);
        } else {
            adjustDiffAmount = newUnitCost.multiply(newQuantity).abs();
        }

        // Tong gia tri
        BigDecimal totalAmount = valueAdjustQuantity.add(adjustDiffAmount);

        // Gan vao transaction
        transaction.setAdjustDiffAmount(adjustDiffAmount);
        transaction.setTotalAmount(totalAmount);
    }

}
