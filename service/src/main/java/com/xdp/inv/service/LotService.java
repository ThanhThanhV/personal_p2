package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.ItemTransactionWithItemProjection;
import com.xdp.inv.dto.response.LotCreationResponse;
import com.xdp.inv.model.CodeGenerator;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotDetail;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemTransactionRepo;
import com.xdp.inv.repository.LotDetailRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;
    private final ItemService itemService;
    private final ItemTransactionRepo itemTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final LotDetailRepo lotDetailRepo;
    private final CodeGeneratorService codeGeneratorService;
    /**
     * Tạo nhiều lot từ invHeader
     */
    @Transactional
    public void createLotsFromInvHeader(RequestContext context, Long invHeaderId) {
        log.info("Bắt đầu tạo lot từ invHeader: {}", invHeaderId);
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        if (!invHeader.getStatus().equals(ApplicationConstants.ENTITY_DRAFT)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.header_approve_not_create_lot);
        }
        removeAllLot(context, invHeaderId);
        // Lấy danh sách item transactions với thông tin item và invHeader
        List<ItemTransactionWithItemProjection> itemTransactions = itemTransactionRepo.findItemTransactionsWithItemForLot(context.getCompanyId(), invHeader.getId());
        if (itemTransactions.isEmpty()) {
            log.warn("Không tìm thấy item transactions cho invHeader: {}", invHeaderId);
            return;
        }
        // Tối ưu hóa: Lấy CodeGenerator một lần và sinh tất cả codes cùng lúc
        CodeGenerator generator = codeGeneratorService.getBaseGenerator(context.getCompanyId(), LotMaster.class.getSimpleName()).orElseThrow(()->new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found));
        // Tạo params cho code generation (sử dụng params từ transaction đầu tiên làm template)
        ItemTransactionWithItemProjection firstTransaction = itemTransactions.get(0);

        itemService.findById(context, firstTransaction.getItemId());

        Map<String, String> baseParams = new HashMap<>();
        baseParams.put("INV", firstTransaction.getInvHeaderCode());
        baseParams.put("ITEM", firstTransaction.getItemCode());
        baseParams.put("WH", firstTransaction.getToWarehouse() != null ? firstTransaction.getToWarehouse().toString() : "");
        // Sinh tất cả codes cùng lúc
        List<String> lotCodes =new ArrayList<>();
//                codeGeneratorService.generateMultipleCodes(context, generator, baseParams, itemTransactions.size());

        List<LotCreationResponse.LotInfo> lotInfos = new ArrayList<>();

        for (int i = 0; i < itemTransactions.size(); i++) {
            ItemTransactionWithItemProjection transaction = itemTransactions.get(i);
            try {
                // Tạo LotMaster với code đã được sinh sẵn
                LotMaster lotMaster = createLotMasterWithCode(context, transaction, lotCodes.get(i));
                LotMaster savedLotMaster = lotMasterRepo.save(lotMaster);

                // Tạo LotDetail
                LotDetail lotDetail = createLotDetail(context, savedLotMaster, transaction);
                lotDetailRepo.save(lotDetail);

                log.info("Đã tạo thành công lot cho item: {}, lotId: {}, lotCode: {}",
                        transaction.getItemCode(), savedLotMaster.getId(), lotCodes.get(i));

            } catch (Exception e) {
                log.error("Lỗi khi tạo lot cho item: {}, error: {}", transaction.getItemCode(), e.getMessage(), e);
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_creation_failed);
            }
        }
        log.info("Hoàn thành tạo lot từ invHeader: {}, số lượng lot đã tạo: {}", invHeaderId, lotInfos.size());
    }

    public void removeAllLot(RequestContext context, Long invHeaderId) {
        lotMasterRepo.deleteByHeaderId(context.getCompanyId(), invHeaderId);
    }

    /**
     * Tạo LotMaster với code đã được sinh sẵn
     */
    private LotMaster createLotMasterWithCode(RequestContext context, ItemTransactionWithItemProjection transaction, String lotCode) {
        Date expiredDate = null;
        // Validate shelfLife
        if (transaction.getShelfLife() != null && transaction.getShelfLife() > 0) {
            expiredDate = calculateExpiredDate(transaction.getTransDate(), transaction.getShelfLife());
        }

        return LotMaster.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(1) // Active
                .code(lotCode)
                .invTransactionId(transaction.getId())
                .itemCode(transaction.getItemCode())
                .itemId(transaction.getItemId())
                .receiverDate(transaction.getTransDate())
                .siteId(transaction.getToSite())
                .warehouseId(transaction.getToWarehouse())
                .expiredDate(expiredDate)
                .originQuantity(transaction.getQuantity())
                .available(transaction.getQuantity()) // Ban đầu available = originQuantity
                .build();
    }

    /**
     * Tạo LotMaster từ ItemTransactionWithItemProjection
     */
    private LotMaster createLotMaster(RequestContext context, ItemTransactionWithItemProjection transaction) {
        Date expiredDate = null;
        // Validate shelfLife
        if (transaction.getShelfLife() != null && transaction.getShelfLife() > 0) {
            expiredDate = calculateExpiredDate(transaction.getTransDate(), transaction.getShelfLife());
        }

        // Tạo code cho lot sử dụng CodeGeneratorService với pattern mặc định
        // Sử dụng pattern mặc định "LOT_{YYYY}{MM}{DD}_{SEQ}" thay vì null
        CodeGenerator generator = codeGeneratorService.getOrCreateByPattern(context, LotMaster.class.getSimpleName(), null);

        // Tạo params cho code generation
        Map<String, String> params = new HashMap<>();
        params.put("INV", transaction.getInvHeaderCode());
        params.put("ITEM", transaction.getItemCode());
        params.put("SITE", transaction.getToSite() != null ? transaction.getToSite().toString() : "");
        params.put("WH", transaction.getToWarehouse() != null ? transaction.getToWarehouse().toString() : "");

        String lotCode = codeGeneratorService.generateCode(context, generator, params);

        return LotMaster.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(1) // Active
                .code(lotCode)
                .invTransactionId(transaction.getId())
                .itemCode(transaction.getItemCode())
                .itemId(transaction.getItemId())
                .receiverDate(transaction.getTransDate())
                .siteId(transaction.getToSite())
                .warehouseId(transaction.getToWarehouse())
                .expiredDate(expiredDate)
                .originQuantity(transaction.getQuantity())
                .available(transaction.getQuantity()) // Ban đầu available = originQuantity
                .build();
    }

    /**
     * Tạo LotDetail từ ItemTransactionWithItemProjection
     */
    private LotDetail createLotDetail(RequestContext context, LotMaster lotMaster, ItemTransactionWithItemProjection transaction) {
        return LotDetail.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(1) // Active
                .lotMasterId(lotMaster.getId())
                .itemId(transaction.getItemId())
                .transDate(transaction.getTransDate())
                .quality(transaction.getQuantity())
                .invoiceNo(transaction.getInvoiceNo())
                .unit(transaction.getUnit())
                .build();
    }

    /**
     * Tính ngày hết hạn dựa trên ngày nhập hàng và shelfLife
     */
    private Date calculateExpiredDate(Date receiverDate, Integer shelfLife) {
        if (shelfLife == null || shelfLife <= 0) {
            return null;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(receiverDate);
        calendar.add(Calendar.DAY_OF_MONTH, shelfLife);
        return calendar.getTime();
    }


}
