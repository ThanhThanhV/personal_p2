package com.xdp.inv.handler.transaction.gr;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.AbstractBusinessHandler;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

    protected LotAssignmentPolicyService lotAssignmentPolicyService() {
        return StaticContextAccessor.getBean(LotAssignmentPolicyService.class);
    }

    @Override
    public void processBusiness(
            RequestContext context,
            InvHeader header,
            TransactionRequest<InvTransactionDTO> request,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (header != null && request != null && refResponse != null && request.getTransactions() != null) {
            refResponse.setReceiptCatalogs(lotAssignmentPolicyService().prepareDraftCatalogs(context,
                    request.getTransactions(), refResponse.getItemDTOByIdMap().values(), false));
        }
        super.processBusiness(context, header, request, refResponse, infoMessages);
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

        ItemDTO itemDTO = ValidateUtils.resolveByCodeThenId(
                itemCode, record.getItemId(),
                refResponse.getItemDTOMap(), refResponse.getItemDTOByIdMap());
        if (itemDTO == null || ObjectUtils.isEmpty(itemDTO.getId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.item_validate_not_found_detail,
                    ValidateUtils.referenceValue(itemCode, record.getItemId())
            );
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

        // Resolve siteCode
        // Cho phep chi truyen siteId; khong tra map bang ma null.
        SiteDTO siteDTO = ValidateUtils.resolveByCodeThenId(
                record.getSiteCode(), record.getSiteId(),
                refResponse.getSiteDTOMap(), refResponse.getSiteDTOByIdMap());
        if (siteDTO != null) {
            record.setSiteCode(siteDTO.getCode());
        }
        ValidateUtils.resolveWarehouseOrLocation(context, record, refResponse, showError, infoMessages, checkId, "location", null);
        entityReferenceResolver().resolve(record, refResponse);

        BigDecimal baseQuantity = BaseTransactionHandler.convertToBaseQuantity(itemDTO, record.getUnit(), record.getQuantity());
        if (refResponse.getStockLimitCheck() != null && baseQuantity.signum() > 0) {
            refResponse.getStockLimitCheck().maximum(record, itemDTO, baseQuantity);
        }

        BusinessException lotPolicyError = lotAssignmentPolicyService()
                .applyDraftPolicy(itemDTO, header.getTransDate(), record, refResponse.getReceiptCatalogs());
        if (lotPolicyError != null) {
            if (!showError) {
                throw lotPolicyError;
            }
            ValidateUtils.handleInfoMessageText(true, infoMessages, checkId, "selectedLotCatalogId",
                    MessageContext.getMessage(lotPolicyError.getMessage(), lotPolicyError.getArgs()));
            return;
        }

        // Dong tao moi khong co ID; snapshot runtime khong cho phep get(null).
        InvTransactionDTO transaction = id == null ? null : refResponse.getInvTransactionDTOMap().get(id);
        try {
            ReceiptExpiryPolicy.capture(record, transaction, itemDTO, header.getTransDate());
            refResponse.getReceiptCatalogs().validateDates(record, header.getTransDate());
            ReceiptExpiryPolicy.validateDates(record, header.getTransDate(), context.getRequestTime());
        } catch (BusinessException exception) {
            if (!showError)
                throw exception;
            ValidateUtils.handleInfoMessageText(true, infoMessages, checkId, "expiredAt",
                    MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
            return;
        }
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
        if (!invAccountingService().processInvAccounting(
                context, header, transaction, refResponse, showError, infoMessages)) {
            return;
        }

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
