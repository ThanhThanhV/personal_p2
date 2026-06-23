package com.xdp.inv.service.pos;

import com.xdp.inv.dto.pos.DoDetailsDTO;
import com.xdp.inv.dto.pos.DoHeaderDTO;
import com.xdp.inv.dto.pos.PosEventConstants;
import com.xdp.inv.dto.pos.PosEventMessage;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.DoHeaderRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Service xử lý luồng tạo/hủy phiếu kho từ POS events (Kafka consumer).
 * <p>
 * Nhận PosEventMessage với payload là DoHeaderDTO
 * (bao gồm cả DoDetailsDTO và DoPaymentDTO).
 * <p>
 * Luồng CREATE:
 * 1. Map DoHeaderDTO → InvHeaderDTO (transType = GI-POS, transaction = GI)
 * 2. Map DoDetailsDTO → List<InvTransactionDTO>
 * 3. Tạo InvHeader + InvTransaction qua createInvHeaderForPos()
 * 4. Approved ngay: gọi processSyncForPos() (= đúng hàm processSync của finishRequest)
 * → GICalculationHandler + syncErpGL + saveLog
 * <p>
 * Luồng CANCEL:
 * 1. Tìm InvHeader theo code = POS-{billId}
 * 2. Validate trạng thái
 * 3. Tạo cancel document → reverse tồn kho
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
    private final DoHeaderRepo doHeaderRepo;

    // ==================== CREATE ====================

    /**
     * Xử lý CREATE event từ POS:
     * Tạo phiếu xuất kho GI + approved ngay (không qua workflow).
     */
    @Transactional
    public InvHeader processCreate(PosEventMessage message) {
        DoHeaderDTO doHeaderDTO = message.getPayload();
        Long companyId = message.getCompanyId();
        String userId = message.getUserId();

        // 0. Kiểm tra xem luồng warehouse có được yêu cầu xử lý không
        if (!message.isWarehouse()) {
            log.info("---> PosInvService.processCreate() ---> warehouse flag is false, skip processing. billId={}",
                    doHeaderDTO.getBillId());
            return null;
        }

        // 1. Kiểm tra đã tạo phiếu chưa (idempotency)
        boolean exists = invHeaderRepo
                .findByCompanyIdAndCode(companyId, buildInvCode(doHeaderDTO.getBillId()))
                .isPresent();
        if (exists) {
            log.warn("---> PosInvService.processCreate() ---> Phiếu đã tồn tại, skip. billId={}",
                    doHeaderDTO.getBillId());
            return null;
        }

        try {
            RequestContext context = RequestContext.of(companyId, userId);

            // 2. Build InvHeaderDTO từ DoHeaderDTO
            InvHeaderDTO headerDTO = buildInvHeaderDTO(context, doHeaderDTO);

            // 3. Build danh sách InvTransactionDTO từ DoDetailsDTO (resolve siteId từ Warehouse)
            List<InvTransactionDTO> transactionDTOs = buildInvTransactions(companyId, doHeaderDTO);
            if (!transactionDTOs.isEmpty() && transactionDTOs.get(0).getSiteId() != null) {
                headerDTO.setSiteId(transactionDTOs.get(0).getSiteId());
            }
            if (transactionDTOs.isEmpty()) {
                log.info("---> PosInvService.processCreate() ---> All items in the order belong to ignored goods types. Skip warehouse slip creation. billId={}",
                        doHeaderDTO.getBillId());
                // Cập nhật trạng thái thành công cho luồng kho vì đã chạy xong và đúng logic bỏ qua
                doHeaderRepo.findByCompanyIdAndBillId(companyId, doHeaderDTO.getBillId()).ifPresent(dh -> {
                    dh.setWarehouseStatus(PosEventConstants.INTEGRATION_STATUS_SUCCESS);
                    dh.setWarehouseErrors(null);
                    doHeaderRepo.save(dh);
                });
                return null;
            }

            TransactionRequest<InvTransactionDTO> transactionRequest = new TransactionRequest<>();
            transactionRequest.setTransactions(transactionDTOs);

            // 4. Tạo InvHeader + InvTransaction
            InvHeader invHeader = invHeaderService.createInvHeaderForPos(context, headerDTO, transactionRequest);

            // 5. Approved ngay — gọi processSyncForPos() (dùng ĐÚNG logic của finishRequest):
            //    - checkIsOpenPeriod
            //    - GICalculationHandler.calculate() → cập nhật ItemWarehouse, LotMaster, ItemSite
            //    - IntegrationService.syncErpGL()   → sync sang ERP GL kế toán
            //    - saveLog(LogSyncData)              → ghi log SUCCESS/ERROR
            InvHeaderDTO approvedDTO = invHeaderService.getById(context, invHeader.getId());
            invHeaderService.processSyncForPos(context, approvedDTO, ApplicationConstants.STATUS_NEW);

            log.info("---> PosInvService.processCreate() ---> APPROVED + GL synced. invHeaderId={}, billId={}",
                    invHeader.getId(), doHeaderDTO.getBillId());

            // Thành công: Cập nhật warehouseStatus = SUCCESS
            doHeaderRepo.findByCompanyIdAndBillId(companyId, doHeaderDTO.getBillId()).ifPresent(dh -> {
                dh.setWarehouseStatus(PosEventConstants.INTEGRATION_STATUS_SUCCESS);
                dh.setWarehouseErrors(null);
                doHeaderRepo.save(dh);
            });

            return invHeader;

        } catch (Exception e) {
            log.error("---> PosInvService.processCreate() ---> Error during processing create flow: {}", e.getMessage(), e);
            // Thất bại: Cập nhật warehouseStatus = ERROR
            doHeaderRepo.findByCompanyIdAndBillId(companyId, doHeaderDTO.getBillId()).ifPresent(dh -> {
                dh.setWarehouseStatus(PosEventConstants.INTEGRATION_STATUS_ERROR);
                dh.setWarehouseErrors(e.getMessage());
                doHeaderRepo.save(dh);
            });
            throw e;
        }
    }

    // ==================== CANCEL ====================

    /**
     * Xử lý CANCEL event từ POS:
     * Tìm phiếu GI theo billId → tạo cancel document → reverse tồn kho.
     */
    @Transactional
    public void processCancel(PosEventMessage message) {
        DoHeaderDTO doHeaderDTO = message.getPayload();
        Long companyId = message.getCompanyId();
        String userId = message.getUserId();
        String billId = doHeaderDTO.getBillId();

        log.info("---> PosInvService.processCancel() ---> billId={}, traceId={}",
                billId, message.getTraceId());

        // 1. Tìm InvHeader theo code = POS-{billId}
        String invCode = buildInvCode(billId);
        Optional<InvHeader> invHeaderOpt = invHeaderRepo.findByCompanyIdAndCode(companyId, invCode);
        if (!invHeaderOpt.isPresent()) {
            log.info("---> PosInvService.processCancel() ---> No corresponding warehouse slip found (might have been skipped during creation due to ignored goods types). Skip cancel. billId={}", billId);
            return;
        }
        InvHeader invHeader = invHeaderOpt.get();

        // 2. Validate trạng thái
        if (Boolean.TRUE.equals(invHeader.getCanceled())) {
            log.warn("---> PosInvService.processCancel() ---> Phiếu đã được hủy rồi. code={}", invCode);
            return;
        }

        if (!ApplicationConstants.STATUS_APPROVED.equals(invHeader.getStatus())) {
            throw new BusinessException(
                    "Phiếu xuất kho chưa được duyệt, không thể hủy. code=" + invCode
                            + ", status=" + invHeader.getStatus());
        }

        RequestContext context = RequestContext.of(companyId, userId);

        // 3. Tạo cancel document (đảo ngược GI → reverse tồn kho)
        invHeaderService.createCancelDocument(context, Set.of(invHeader.getId()));

        log.info("---> PosInvService.processCancel() ---> Cancel document created for billId={}, invCode={}",
                billId, invCode);
    }

    // ==================== Mapping helpers ====================

    /**
     * Map DoHeaderDTO → InvHeaderDTO cho loại giao dịch GI-POS.
     */
    private InvHeaderDTO buildInvHeaderDTO(RequestContext context, DoHeaderDTO doHeaderDTO) {
        Instant transDate = doHeaderDTO.getDeliDate() != null
                ? doHeaderDTO.getDeliDate().toInstant()
                : context.getRequestTime();

        InvHeaderDTO dto = new InvHeaderDTO();
        dto.setTransType(PosEventConstants.GI_POS_TRANS_TYPE);   // "GI-POS"
        dto.setTransaction(PosEventConstants.GI_TRANSACTION);     // "GI"
        dto.setTransCode(PosEventConstants.GI_POS_TRANS_TYPE);
        dto.setTransDate(transDate);
        dto.setDocumentDate(transDate);
        dto.setCurrency("VND");

        // Dùng billId làm code để dễ tìm lại sau này (idempotency + cancel lookup)
        dto.setCode(buildInvCode(doHeaderDTO.getBillId())); // mã giao dịch
        dto.setDocumentNo(doHeaderDTO.getBillId()); // số chứng từ
        dto.setInvoiceNo(doHeaderDTO.getBillId()); // số hóa đơn tham chiếu
        dto.setDescription(doHeaderDTO.getBillId());

        // application để biết phiếu này đến từ POS
        dto.setApplication(PosEventConstants.POS_APPLICATION);

        // refCode = billId để tìm ngược lại khi cancel
//        dto.setRefCode(doHeaderDTO.getBillId());

        return dto;
    }

    /**
     * Map DoDetailsDTO → List<InvTransactionDTO>.
     * <p>
     * DoDetailsDTO.invOrganizationId = warehouseId.
     * siteId lấy từ Warehouse entity.
     */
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
                    txDTO.setItemId(detail.getItemId());
                    txDTO.setQuantity(detail.getQuantity());
                    txDTO.setWarehouseId(detail.getInvOrganizationId());
                    txDTO.setLocationId(detail.getInvOrganizationId());

                    Item item = itemMap.get(detail.getItemId());
                    if (item != null && item.getGoodsGroupId() != null) {
                        Category goodsGroupCategory = goodsGroupCategoryMap.get(item.getGoodsGroupId());
                        if (goodsGroupCategory != null) {
                            txDTO.setDebit(goodsGroupCategory.getCogsAccount()); // Nợ Tài khoản giá vốn
                            txDTO.setCredit(goodsGroupCategory.getAccountId()); // Có Tài khoản kho
                        }
                    }

                    txDTO.setUnit(detail.getConvertUnitCode());
                    Warehouse warehouse = warehouseMap.get(detail.getInvOrganizationId());
                    txDTO.setSiteId(warehouse != null ? warehouse.getSiteId() : null);
                    txDTO.setUnitCost(
                            detail.getUnitPrice() != null ? detail.getUnitPrice().doubleValue() : 0.0
                    );
                    txDTO.setTotalAmount(detail.getTotalPrice());

                    return txDTO;
                })
                .collect(Collectors.toList());
    }

    /**
     * Tạo mã phiếu InvHeader từ billId POS.
     * Format: POS-{billId} — phân biệt với phiếu thường + dùng để lookup khi cancel.
     */
    private String buildInvCode(String billId) {
        return "POS-" + billId;
    }
}
