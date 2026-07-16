package com.xdp.inv.service.pos;

import com.xdp.inv.model.Category;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.pos.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service xử lý luồng tạo/hủy phiếu kho từ POS events (Kafka consumer).
 * <p>
 * Cập nhật trạng thái DoHeader qua Spring ApplicationEvent (PosStatusEvent):
 * - Publish event TRONG transaction → @TransactionalEventListener(AFTER_COMPLETION)
 * fire SAU khi TX commit/rollback → không double-connection pool.
 * - SUCCESS event publish cuối try block → fire sau commit.
 * - ERROR event publish trong catch block → fire sau rollback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PosInvService {

    private final InvHeaderService invHeaderService;
    private final InvHeaderRepo invHeaderRepo;
    private final WarehouseRepo warehouseRepo;
    private final CategoryRepo categoryRepo;
    private final ItemRepo itemRepo;
    private final ApplicationEventPublisher eventPublisher;

    // ==================== CREATE ====================

    @Transactional
    public void processCreate(Long companyId, String userId, DoHeaderDTO doHeaderDTO) {
        String billId = doHeaderDTO.getBillId();
        boolean warehouse = PosEventConstants.INTEGRATION_STATUS_SUCCESS.equals(doHeaderDTO.getWarehouseStatus());
        if (warehouse) {
            log.info("---> PosInvService.processCreate() ---> warehouse already SUCCESS, skip. billId={}", billId);
            return;
        }

        boolean exists = invHeaderRepo.existsByCompanyIdAndBillId(companyId, billId);
        if (exists) {
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_ERROR, "Kho đã tồn tại với billId: " + billId);
            log.warn("---> PosInvService.processCreate() ---> Phiếu đã tồn tại, skip. billId={}", billId);
            return;
        }

        try {
            RequestContext context = RequestContext.of(companyId, userId);

            List<InvTransactionDTO> transactionDTOs = buildInvTransactions(companyId, doHeaderDTO);

            InvHeaderDTO headerDTO = buildInvHeaderDTO(context, doHeaderDTO);

            if (transactionDTOs.isEmpty()) {
                log.info("---> PosInvService.processCreate() ---> All items ignored goods types, skip. billId={}", billId);
                // Publish event - sẽ fire sau khi TX commit
                publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_SUCCESS, null);
                return;
            }

            TransactionRequest<InvTransactionDTO> transactionRequest = new TransactionRequest<>();
            transactionRequest.setTransactions(transactionDTOs);

            InvHeader invHeader = invHeaderService.createInvHeaderForPos(context, headerDTO, transactionRequest);

            InvHeaderDTO approvedDTO = invHeaderService.getById(context, invHeader.getId());
            invHeaderService.processSyncForPos(context, approvedDTO, ApplicationConstants.STATUS_NEW);

            log.info("---> PosInvService.processCreate() ---> APPROVED + GL synced. invHeaderId={}, billId={}", invHeader.getId(), billId);

            // Publish SUCCESS — fire sau khi TX commit
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_SUCCESS, null);

        } catch (Exception e) {
            log.error("---> PosInvService.processCreate() ---> Error: {}", e.getMessage(), e);
            // Publish ERROR — fire sau khi TX rollback
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_ERROR, e.getMessage());
            throw e;
        }
    }

    // ==================== CANCEL ====================

    @Transactional
    public void processCancel(PosEventMessage message) {
        List<DoHeaderDTO> payloads = message.getPayloads();
        if (payloads == null || payloads.isEmpty()) {
            log.warn("---> PosInvService.processCancel() ---> payloads null/rỗng, skip. traceId={}", message.getTraceId());
            return;
        }
        DoHeaderDTO doHeaderDTO = payloads.get(0);
        Long companyId = message.getCompanyId();
        String userId = message.getUserId();
        String billId = doHeaderDTO.getBillId();

        log.info("---> PosInvService.processCancel() ---> billId={}, traceId={}", billId, message.getTraceId());

        try {
            Optional<InvHeader> invHeaderOpt = invHeaderRepo.findActiveByCompanyIdAndBillId(companyId, billId, PosEventConstants.GI_POS_TRANS_CODE, ApplicationConstants.STATUS_APPROVED);
            if (!invHeaderOpt.isPresent()) {
                log.info("---> PosInvService.processCancel() ---> No active warehouse slip found, skip. billId={}", billId);
                return;
            }
            InvHeader invHeader = invHeaderOpt.get();

            if (!ApplicationConstants.STATUS_APPROVED.equals(invHeader.getStatus())) {
                throw new BusinessException(
                        "Phiếu xuất kho chưa được duyệt, không thể hủy. billId=" + billId
                                + ", status=" + invHeader.getStatus());
            }

            RequestContext context = RequestContext.of(companyId, userId);
            invHeaderService.createAndApproveCancelDocumentForPos(context, invHeader);

            log.info("---> PosInvService.processCancel() ---> Cancel done. billId={}, code={}", billId, invHeader.getCode());

            // Publish CANCELLED — fire sau khi TX commit
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_CANCELLED, null);

        } catch (Exception e) {
            log.error("---> PosInvService.processCancel() ---> Error: {}", e.getMessage(), e);
            // Publish ERROR — fire sau khi TX rollback
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_ERROR, e.getMessage());
            throw e;
        }
    }

    // ==================== Mapping helpers ====================

    /**
     * Map DoHeaderDTO → InvHeaderDTO cho loại giao dịch GI-POS.
     */
    private InvHeaderDTO buildInvHeaderDTO(RequestContext context, DoHeaderDTO doHeaderDTO) {
        InvHeaderDTO dto = new InvHeaderDTO();
        dto.setTransType(PosEventConstants.GI_POS_TRANS_TYPE);   // "GI-POS"
        dto.setTransaction(PosEventConstants.GI_TRANSACTION);     // "GI"
        dto.setTransCode(PosEventConstants.GI_POS_TRANS_CODE);
        dto.setTransDate(doHeaderDTO.getDeliDate() != null ? doHeaderDTO.getDeliDate().toInstant() : null);
        dto.setDocumentDate(doHeaderDTO.getDeliDate() != null ? doHeaderDTO.getDeliDate().toInstant() : null);
        dto.setCurrency("VND");

        // code = POS-{4RANDOM}-{billId} để đảm bảo unique; tra cứu dùng billId field
        dto.setCode(buildInvCode(doHeaderDTO.getBillId()));
        dto.setInvoiceNo(doHeaderDTO.getBillId()); // số hóa đơn tham chiếu
        dto.setBillId(doHeaderDTO.getBillId()); // Bill ID tham chiếu
        dto.setDescription(doHeaderDTO.getBillId());
        dto.setApplication(PosEventConstants.POS_APPLICATION);
        return dto;
    }

    private List<InvTransactionDTO> buildInvTransactions(Long companyId, DoHeaderDTO doHeaderDTO) {
        List<DoDetailsDTO> items = doHeaderDTO.getDetails();

        if (ObjectUtils.isEmpty(items)) {
            throw new BusinessException(
                    "Danh sách chi tiết phiếu POS không được để trống. billId=" + doHeaderDTO.getBillId());
        }

        // Loại hàng hóa thuộc 4 loại này  FG001, FG002, TPDU001, TPDV001;  thì ko tính kho
        Set<Long> ignoredGoodsTypeIds = categoryRepo.findByCompanyIdAndType(companyId, "goods-type")
                .stream()
                .filter(c -> c.getCode() != null && PosEventConstants.IGNORED_GOODS_TYPE_CODES.contains(c.getCode()))
                .map(Category::getId)
                .collect(Collectors.toSet());

        Set<Long> itemIds = items.stream().map(DoDetailsDTO::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Item> itemMap = itemRepo.findAllById(itemIds)
                .stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));

        Set<Long> warehouseIds = items.stream().map(DoDetailsDTO::getInvOrganizationId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Warehouse> warehouseMap = warehouseRepo.findAllById(warehouseIds)
                .stream()
                .collect(Collectors.toMap(Warehouse::getId, Function.identity()));

        Set<Long> goodsGroupIds = itemMap.values().stream()
                .map(Item::getGoodsGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, Category> goodsGroupCategoryMap = goodsGroupIds.isEmpty() ? Map.of() :
                categoryRepo.findAllByIdInAndCompanyIdAndTypeIn(goodsGroupIds, companyId, List.of("goods-group"))
                .stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));

        // Validate toàn bộ trước khi map — gom hết lỗi cùng lúc
        validateGoodsGroupAccounts(items, itemMap, goodsGroupCategoryMap, ignoredGoodsTypeIds, doHeaderDTO.getBillId());

        return items.stream()
                .filter(detail -> !Boolean.TRUE.equals(detail.getGift())) // bỏ quà tặng (không tính kho)
                .filter(detail -> {
                    Item item = itemMap.get(detail.getItemId());
                    Long goodsTypeId = item != null ? item.getGoodsTypeId() : null;
                    return goodsTypeId == null || !ignoredGoodsTypeIds.contains(goodsTypeId);
                })
                .map(detail -> {
                    InvTransactionDTO txDTO = new InvTransactionDTO();
                    txDTO.setCompanyId(companyId);
                    txDTO.setId(SnowflakeId.getInstance().nextId());

                    Item item = itemMap.get(detail.getItemId());
                    if (item != null) {
                        txDTO.setItemId(item.getId());
                        txDTO.setItemCode(item.getCode());
                    }

                    txDTO.setQuantity(detail.getQuantity());

                    Warehouse warehouse = warehouseMap.get(detail.getInvOrganizationId());
                    if (warehouse != null) {
                        txDTO.setWarehouseId(warehouse.getId());
                        txDTO.setSiteId(warehouse.getSiteId());
                        txDTO.setWarehouseCode(warehouse.getCode());
                        txDTO.setLocationCode(warehouse.getCode());
                    }

                    Category goodsGroupCategory = goodsGroupCategoryMap.get(item.getGoodsGroupId());
                    txDTO.setDebit(goodsGroupCategory.getCogsAccount()); // Nợ Tài khoản giá vốn
                    txDTO.setCredit(goodsGroupCategory.getAccountId()); // Có Tài khoản kho

                    txDTO.setUnit(detail.getConvertUnitCode());
                    txDTO.setUnitCost(detail.getUnitPrice() != null ? detail.getUnitPrice() : BigDecimal.ZERO);
                    txDTO.setTotalAmount(detail.getTotalPrice());

                    return txDTO;
                })
                .collect(Collectors.toList());
    }

    /**
     * Validate tài khoản kế toán cho toàn bộ item trước khi xử lý.
     * Gom tất cả lỗi của mọi item/nhóm hàng rồi ném một lần — không dừng sớm.
     */
    private void validateGoodsGroupAccounts(
            List<DoDetailsDTO> details,
            Map<Long, Item> itemMap,
            Map<Long, Category> goodsGroupCategoryMap,
            Set<Long> ignoredGoodsTypeIds,
            String billId
    ) {
        StringBuilder errors = new StringBuilder();
        int line = 0;

        for (DoDetailsDTO detail : details) {
            line++;
            if (Boolean.TRUE.equals(detail.getGift())) continue;

            Long itemId = detail.getItemId();
            Item item = itemMap.get(itemId);

            if (item == null) {
                errors.append(String.format("[Dòng %d] Không tìm thấy hàng hóa itemId=%s trong hệ thống kho.%n", line, itemId));
                continue;
            }

            Long goodsTypeId = item.getGoodsTypeId();
            if (goodsTypeId != null && ignoredGoodsTypeIds.contains(goodsTypeId)) continue; // loại hàng bỏ qua kho

            Long goodsGroupId = item.getGoodsGroupId();
            if (goodsGroupId == null) {
                errors.append(String.format("[Dòng %d] Hàng hóa itemId=%s chưa được gán nhóm hàng hóa (goodsGroup) — không xác định được tài khoản kế toán.%n", line, itemId));
                continue;
            }

            Category goodsGroup = goodsGroupCategoryMap.get(goodsGroupId);
            if (goodsGroup == null) {
                errors.append(String.format("[Dòng %d] Không tìm thấy nhóm hàng hóa goodsGroupId=%s của hàng hóa itemId=%s.%n", line, goodsGroupId, itemId));
                continue;
            }

            String groupLabel = "Nhóm hàng '" + goodsGroup.getCode() + "' (id=" + goodsGroupId + ")";
            if (goodsGroup.getCogsAccount() == null) {
                errors.append(String.format("[Dòng %d] %s chưa cấu hình tài khoản giá vốn (cogsAccount). itemId=%s.%n", line, groupLabel, itemId));
            }
            if (goodsGroup.getAccountId() == null) {
                errors.append(String.format("[Dòng %d] %s chưa cấu hình tài khoản kho (accountId). itemId=%s.%n", line, groupLabel, itemId));
            }
        }

        if (!errors.isEmpty()) {
            throw new BusinessException("Phiếu POS billId=" + billId + " có lỗi cấu hình tài khoản kế toán:\n" + errors.toString().stripTrailing());
        }
    }

    /**
     * Tạo mã phiếu InvHeader cho luồng POS.
     * Format: POS-{4RANDOM}-{billId} — đảm bảo code unique trên hệ thống.
     */
    private String buildInvCode(String billId) {
        String random = UUID.randomUUID().toString().replace("-", "").substring(0, 4).toUpperCase();
        return "POS-" + random + "-" + billId;
    }

    private void publishStatus(Long companyId, String billId, DoField field, String status, String errorMessage) {
        eventPublisher.publishEvent(new PosStatusEvent(this, companyId, billId, field, status, errorMessage));
    }
}
