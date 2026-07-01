package com.xdp.inv.handler.transaction.adjust;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    protected ItemExchangeService itemExchangeService() {
        return StaticContextAccessor.getBean(ItemExchangeService.class);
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
        // co the lay configWarehouse tu record neu can
        String configWarehouse = "";
        Long id = record.getId();
        Long checkId = record.getCheckId();
        String itemCode = record.getItemCode();

        ItemDTO itemDTO = refResponse.getItemDTOMap().getOrDefault(itemCode, new ItemDTO());
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found);
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_check_with_stock);
            return;
        }
        record.setItemCode(itemDTO.getCode());
        record.setPricingMethod(itemDTO.getPricingMethod());

        boolean ignoreUpdateLot = false;

        // Resolve location and warehouse
        String locationCode = record.getLocationCode();
        String warehouseCode;
        String locationType;
        WarehouseLocationDTO location;

        if (ObjectUtils.isEmpty(locationCode)) {
            handleInfoMessages(showError, infoMessages, checkId, "location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
            return;
        } else {
            location = refResponse.getWarehouseLocationDTOMap().get(locationCode);
            if (ObjectUtils.isNotEmpty(location)) {
                warehouseCode = location.getWarehouseCode();
                if (location.getLevel() != null && location.getLevel() > 0) {
                    if (Boolean.FALSE.equals(location.getIsLeaf())) {
                        handleInfoMessages(showError, infoMessages, checkId, "location",
                                ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                    }
                }
                locationType = location.getType();
                locationCode = location.getCode();
            } else {
                WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().get(locationCode);
                if (ObjectUtils.isNotEmpty(warehouseDTO)) {
                    warehouseCode = warehouseDTO.getCode();
                    locationCode = warehouseDTO.getCode();
                    locationType = Optional.ofNullable(warehouseDTO.getType())
                            .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
                } else {
                    handleInfoMessages(showError, infoMessages, checkId, "location",
                            ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                    return;
                }
            }
            record.setWarehouseCode(warehouseCode);
            record.setLocationCode(locationCode);
            record.setLocationType(locationType);
        }

        WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().getOrDefault(warehouseCode, new WarehouseDTO());
        if (ObjectUtils.isEmpty(warehouseDTO.getCode())) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return;
        } else {
            record.setWarehouseCode(warehouseDTO.getCode());
        }

        record.setSiteCode(warehouseDTO.getSiteCode());
        configWarehouse = warehouseDTO.getMaxLocationType();

        if (ObjectUtils.isNotEmpty(configWarehouse) && location != null) {
            String targetType = location.getType();
            boolean isSameLocation = Objects.equals(location.getCode(), warehouseCode);
            String field = isSameLocation ? "warehouse" : "location";

            if (!configWarehouse.equalsIgnoreCase(targetType)) {
                handleInfoMessages(
                        showError, infoMessages, checkId, field,
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                        configWarehouse
                );
            }
        }

        InvTransactionDTO transaction = refResponse.getInvTransactionDTOMap().get(id);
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
        transaction.setCheckId(checkId);

        // Neu chi thay doi don gia ma khong doi so luong thi k can xu ly
        if (Objects.equals(record.getQuantity(), transaction.getQuantity())
                && !Objects.equals(record.getUnitCost(), transaction.getUnitCost())) {
            return;
        }

        // Quy doi sang don vi co ban
        BigDecimal baseQuantity = Optional.ofNullable(record.getQuantity()).orElse(BigDecimal.ZERO);
        String baseUnit = record.getUnit();
        if (!Objects.equals(record.getUnit(), itemDTO.getUnit()) && ObjectUtils.isNotEmpty(baseQuantity)) {
            baseQuantity = itemExchangeService()
                    .convertQuantity(context, itemDTO.getCode(), record.getUnit(), itemDTO.getUnit(), record.getQuantity());
            baseUnit = itemDTO.getUnit();
        }
        transaction.setUnitBase(baseUnit);
        transaction.setBaseQuantity(baseQuantity);

        if (ObjectUtils.isEmpty(baseQuantity) && baseQuantity.compareTo(BigDecimal.ZERO) < 0) {
            handleInfoMessages(showError, infoMessages, id, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_base_quantity);
        }

        // Ghi nhan id de thuc hien xoa lot transaction (Khi cap nhap)
        if (!transaction.isNew() && !ignoreUpdateLot) {
            refResponse.getDeleteTransactionIds().add(transaction.getId());
            // Thuc hien tru vao kho
            // ItemWarehouseService.adjustItemWarehouseDTO(refResponse.getItemWarehouseDTOMap(), refResponse.getLotAvailableKeyByMap());
        }

        if (!ignoreUpdateLot) {
            LotMasterDTO existingLot = refResponse.getLotMasterDTOMap().get(record.getLotCode());
            Long lotId = existingLot != null ? existingLot.getId() : null;
            LotMasterDTO lotMasterDTO = LotMasterDTO.builder()
                    .id(lotId)
                    .code(record.getLotCode())
                    .quantity(baseQuantity)
                    .unitCost(record.getUnitCost())
                    .status(ApplicationConstants.STATUS_ACTIVE)
                    .build();
            record.getLotMasterDTOs().add(lotMasterDTO);
            // Dieu chinh so luong va don gia
            lotService().processUpdateLot(context, showError, infoMessages, baseQuantity, baseUnit,
                    header, transaction, record.getLotMasterDTOs(), refResponse);
        }

        // Xu ly tai khoan
        invAccountingService().processInvAccounting(context, header, transaction, refResponse);

        // Xu lu so tien
        // LotMasterDTO currentLotMasterDTO = refResponse.getLotMasterDTOMap().get(record.getLotCode());
        // calculateAmounts(header, transaction, currentLotMasterDTO, showError, infoMessages);
        // Do khong dung 2 ham ben tren de tinh toan ---> Nen se nhan du lieu FE truyen vao
        transaction.setTotalAmount(record.getTotalAmount());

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
                    .divide(totalAvailable, 10, RoundingMode.HALF_UP);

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
