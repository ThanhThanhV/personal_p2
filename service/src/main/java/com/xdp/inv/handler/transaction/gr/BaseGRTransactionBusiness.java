package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.*;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class BaseGRTransactionBusiness extends AbstractBusinessHandler<InvTransactionDTO> {

    protected abstract void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO inputDTO,
            InvTransactionDTO outputDTO,
            RefTransactionResponse refResponse,
            ItemDTO itemDTO,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    protected InvAccountingService invAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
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

        if (ObjectUtils.isEmpty(quantity)) {
            return;
        }

        String oldItemCode = null;
        String oldUnit = null;
        BigDecimal oldQuantity = BigDecimal.ZERO;

        ItemDTO itemDTO = refResponse.getItemDTOMap().get(itemCode);
        if (ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found
            );
            return;
        }
        if (Boolean.FALSE.equals(itemDTO.getStock())) {
            handleInfoMessages(showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_check_with_stock);
            return;
        }
        record.setItemCode(itemDTO.getCode());
        record.setPricingMethod(itemDTO.getPricingMethod());

        ApplicationConstants.ValidationCode packagingError =
                packagingResolverService().resolve(context, header.getTransaction(), record);
        if (packagingError != null) {
            handleInfoMessages(showError, infoMessages, checkId, "itemPackagingId", packagingError);
            return;
        }

        // Resolve siteCode
        SiteDTO siteDTO = refResponse.getSiteDTOMap().get(record.getSiteCode());
        if (siteDTO != null) {
            record.setSiteCode(siteDTO.getCode());
        }

        // Site.lotRequired == true ma dong giao dich khong co lotCode -> loi business
        if (siteDTO != null
                && Boolean.TRUE.equals(siteDTO.getLotRequired())
                && ObjectUtils.isEmpty(record.getLotCode())) {
            handleInfoMessages(showError, infoMessages, checkId, "lotCode",
                    ApplicationConstants.ValidationCode.site_validate_lot_required);
            return;
        }

        ValidateUtils.resolveWarehouseOrLocation(context, record, refResponse, showError, infoMessages, checkId, "location", null);
        entityReferenceResolver().resolve(record, refResponse);

        InvTransactionDTO transaction = refResponse.getInvTransactionDTOMap().get(id);
        if (ObjectUtils.isEmpty(transaction)) {
            // record.setCode(generateCode(context, header));
            record.setInvHeaderId(header.getId());

            transaction = InvTransactionDTO.create(context, header.getTransaction(), record);
        } else {
            oldItemCode = transaction.getItemCode();
            oldQuantity = transaction.getQuantity();
            oldUnit = transaction.getUnit();

            transaction.update(context, header.getTransaction(), record);
        }
        transaction.setCheckId(checkId);

        if (ObjectUtils.isEmpty(transaction.getWarehouseCode())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_code_required
            );
        }

        // Xu ly tai khoan
        invAccountingService().processInvAccounting(context, header, transaction, refResponse);

        // Goi hook de lop con xu ly them
        afterProcess(
                context, showError, record, transaction, refResponse, itemDTO,
                oldQuantity, oldUnit, oldItemCode, infoMessages
        );

        // Thuc hien cap nhap vao DB du lieu thay doi, tao moi
        refResponse.getInvTransactionDTOMap().put(transaction.getId(), transaction);

        // Cong lai so tien
        BigDecimal totalAmount = Optional.ofNullable(transaction.getTotalAmount()).orElse(BigDecimal.ZERO);
        refResponse.setTotalAmount(refResponse.getTotalAmount().add(totalAmount));
    }

    protected abstract String generateCode(RequestContext context, InvHeader header);

}
