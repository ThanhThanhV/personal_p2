package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.mobile.dto.filter.LotTransactionMobileFilter;
import com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO;
import com.xdp.inv.mobile.dto.response.LotTransactionMobileResponse;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotTransactionMobileService {

    final LotTransactionCustomRepo customRepo;
    final InvHeaderRepo invHeaderRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvHeaderService invHeaderService;
    final InvAuditService invAuditService;
    final MdInventoryCatalog mdCatalog;
    final LotService lotService;


    public Page<LotTransactionMobileResponse> search(RequestContext context, LotTransactionMobileFilter search, Pageable pageable) {
        Set<Long> keywordItemIds = mdCatalog.itemIdsForSqlLike(context, search.getKeyword(), null);
        if (keywordItemIds.isEmpty()) keywordItemIds = Set.of(-2L);
        Page<String> page = lotTransactionRepo.searchMobileRefCode(context.getCompanyId(),
                search.getKeyword(), keywordItemIds,
                mdCatalog.itemIdsForExactCode(context, search.getItemCode()),
                search.getLotCode(),
                search.getStatus(),
                pageable);

        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        List<LotTransactionMobileDTO> transactions = lotTransactionRepo.findByRefCodeIn(context.getCompanyId(), page.getContent());
        mdCatalog.enrichCatalogRows(context, transactions);

        Map<String, List<LotTransactionMobileDTO>> transactionMap = transactions.stream()
                .collect(Collectors.groupingBy(
                        LotTransactionMobileDTO::getRefCode
                ));

        List<LotTransactionMobileResponse> responses = page.getContent()
                .stream()
                .map(refCode -> {
                    List<LotTransactionMobileDTO> rows = transactionMap.getOrDefault(
                            refCode,
                            Collections.emptyList()
                    );

                    LotTransactionMobileDTO source = rows.stream()
                            .filter(this::isSource)
                            .findFirst()
                            .orElse(null);

                    LotTransactionMobileDTO destination = rows.stream()
                            .filter(this::isDestination)
                            .findFirst()
                            .orElse(null);

                    return mapToResponse(refCode, source, destination);
                }).toList();

        return new PageImpl<>(responses, pageable, page.getTotalElements());
    }

    @Transactional
    public void deleteBy(RequestContext context, LotTransactionRequest request) {
        InvHeader invHeader = invHeaderService.findById(context, request.getInvHeaderId());

        String refType =
                (Objects.equals(ApplicationConstants.TransactionType.TRN.getValue(), invHeader.getTransaction()))
                        ? ApplicationConstants.LotAction.TRANSFER.name()
                        : ApplicationConstants.Symbol.HASHTAG.getValue();

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        Set<Long> headerIds = ObjectUtils.isNotEmpty(invHeader.getId()) ? Set.of(invHeader.getId()) : Set.of(-1L);
        List<LotTransactionDTO> existDTOs = customRepo.getListBy(context, headerIds, refType, request.getIds());
        mdCatalog.enrichCatalogRows(context, existDTOs);

        if (ObjectUtils.isEmpty(existDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_delete);
        }

        Set<Long> deleteIds = existDTOs.stream()
                .flatMap(dto -> {
                    Stream<Long> transferId = Optional.ofNullable(dto.getLotTransactionTransferDTO())
                            .map(LotTransactionTransferDTO::getId).stream();
                    return Stream.concat(Stream.of(dto.getId()), transferId);
                })
                .collect(Collectors.toSet());

        customRepo.deleteByIds(context, deleteIds);

        // Cap nhap tong tien
        String transferType = Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())
                ? ApplicationConstants.TransferType.SOURCE.getValue()
                : ApplicationConstants.Symbol.HASHTAG.getValue();
        invHeaderService.updateTotalAmountByLotTrans(context, invHeader.getId(), transferType, deleteIds);
    }

    @Transactional
    public InfoResponse processSave(RequestContext context, Long invHeaderId, LotTransactionRequest request) {
        if (ObjectUtils.isEmpty(request)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        boolean showError = request.isShowError();
        InfoResponse response = InfoResponse.builder().error(false).build();
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        Set<Long> deleteIds = request.getDeleteIds();
        List<LotTransactionDTO> DTOs = request.getTransactions();

        if (ObjectUtils.isEmpty(DTOs) && ObjectUtils.isEmpty(deleteIds)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        boolean hasDeletes = ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L);
        if (ObjectUtils.isEmpty(DTOs)) {
            if (hasDeletes) {
                invHeaderService.calculateTotalAmountByLotTrans(context, invHeader, deleteIds);
                lotTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
                lotTransactionRepo.flush();
                invHeaderService.writeFinalHeader(context, invHeader);
            }
            return response;
        }

        Set<String> itemCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        DTOs.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id < 0) {
                dto.setId(newId);
            }

            if (ObjectUtils.isNotEmpty(dto.getItemCode())) {
                itemCodes.add(dto.getItemCode());
            }

            if (ObjectUtils.isNotEmpty(dto.getLotCode())) {
                lotCodes.add(dto.getLotCode());
            }
        });

        // Thong tin kiem ke
        InvAudit invAudit = invAuditService.findByIdEntity(context, Long.parseLong(invHeader.getRefCode()));

        // Lay du lieu cu de cap nhap
        /*Map<String, LotTransaction> existTransactionByMap = new HashMap<>();
        lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeaderId, deleteIds)
                .forEach(entity -> {
                    String key = StringUtils.buildMultiKey(entity.getLotCode(), entity.getItemCode());
                    existTransactionByMap.put(key, entity);
                });*/

        Map<Long, LotTransaction> existTransactionByMap;
        try (Stream<LotTransaction> stream = lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeaderId, deleteIds)) {
            existTransactionByMap = stream.collect(Collectors.toMap(LotTransaction::getId, transaction -> transaction, (existing, replacement) -> existing));
        }

        // Lay va xu lu danh sach Item
        Map<String, ItemDTO> itemByMap = mdCatalog.itemsByCodes(context, itemCodes);

        // Lay va xu lu danh sach Lot
        Map<String, LotMaster> lotByMap;
        try (Stream<LotMaster> stream = lotService.findByCodes(context, lotCodes)) {
            lotByMap = stream.collect(Collectors.toMap(LotMaster::getCode, lot -> lot, (existing, replacement) -> existing));
        }

        List<LotTransaction> processEntities = new ArrayList<>();

        DTOs.forEach(dto -> {
            Long id = dto.getId();

            LotTransaction transaction = existTransactionByMap.get(id);
            if (ObjectUtils.isEmpty(transaction)) {
                ItemDTO item = itemByMap.get(dto.getItemCode());
                if (ObjectUtils.isEmpty(item)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "item",
                            ApplicationConstants.ValidationCode.item_not_found_or_inactive
                    );
                }

                LotMaster lotMaster = lotByMap.get(dto.getLotCode());
                if (ObjectUtils.isEmpty(lotMaster)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "lotMaster",
                            ApplicationConstants.ValidationCode.lot_not_found
                    );
                } else {
                    dto.setLotCode(lotMaster.getCode());
                    dto.setUnit(Optional.ofNullable(dto.getUnit()).orElse(lotMaster.getUnit()));
                    dto.setUnitCost(Optional.ofNullable(dto.getUnitCost()).orElse(lotMaster.getUnitCost()));
                }

                dto.setAction(invHeader.getTransaction());
                dto.setInvHeaderId(invHeader.getId());
                dto.setTransCode(invHeader.getTransCode());
                dto.setSiteId(invAudit.getSiteId());
                dto.setWarehouseId(invAudit.getWarehouseId());
                dto.setQuantity(dto.getDifferentQuantity());
                transaction = LotTransaction.create(context, invHeader, dto);
            } else {
                transaction.setUnitCost(dto.getUnitCost());
                transaction.setUpdateBy(context.getRequester());
                transaction.setModifiedDate(Instant.now());
            }

            // Xac nhan 1 lan nua
            validateConfirm(showError, infoMessages, id, transaction);

            processEntities.add(transaction);

            // Cap nhap du lieu giao dich
            existTransactionByMap.put(transaction.getId(), transaction);
        });

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
            return response;
        }

        // Xu ly tong tien
        processTotalAmount(existTransactionByMap.values().stream().toList(), invHeader);

        // Xóa/sửa cùng request chỉ chốt header một lần; validation lỗi không xóa dở dữ liệu.
        if (hasDeletes) lotTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
        lotTransactionRepo.saveAll(processEntities);
        lotTransactionRepo.flush();
        invHeaderService.writeFinalHeader(context, invHeader);

        return response;
    }

    private void validateConfirm(
            boolean showError, Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id, LotTransaction entity
    ) {
        if (ObjectUtils.isEmpty(entity.getSiteId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "site",
                    ApplicationConstants.ValidationCode.lot_transaction_not_blank_site_code
            );
        }
        if (ObjectUtils.isEmpty(entity.getWarehouseId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "warehouse",
                    ApplicationConstants.ValidationCode.lot_transaction_not_blank_warehouse_code
            );
        }
    }

    private void processTotalAmount(List<LotTransaction> transactions, InvHeader header) {
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (LotTransaction transaction : transactions) {
            BigDecimal unitCost = Optional.ofNullable(transaction.getUnitCost()).orElse(BigDecimal.ZERO);
            BigDecimal quantity = Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO);
            totalAmount = totalAmount.add(unitCost.multiply(quantity));
        }
        header.setTotalAmount(totalAmount);

    }

    private boolean isSource(LotTransactionMobileDTO transaction) {
        return "source".equals(transaction.getRefType());
    }

    private boolean isDestination(LotTransactionMobileDTO transaction) {
        return "target".equals(transaction.getRefType());
    }

    private LotTransactionMobileResponse mapToResponse(
            String refCode,
            LotTransactionMobileDTO source,
            LotTransactionMobileDTO destination
    ) {
        LotTransactionMobileDTO main =
                source != null ? source : destination;

        LotTransactionMobileResponse response =
                new LotTransactionMobileResponse();

        response.setRefCode(refCode);

        if (main != null) {
            response.setLotCode(main.getLotCode());
            response.setAvailableQuantity(main.getAvailableQuantity());
            response.setTransferQuantity(main.getTransferQuantity());
            response.setUnitPrice(main.getUnitPrice());
            response.setUnit(main.getUnit());
        }

        if (source != null) {
            response.setSourceWarehouse(source.getWarehouseCode());
            //response.setSourceSite(source.getSiteCode());
            response.setSourceLocation(source.getLocationCode());
        }

        if (destination != null) {
            response.setDestinationWarehouse(destination.getWarehouseCode());
            //response.setDestinationSite(destination.getSiteCode());
            response.setDestinationLocation(destination.getLocationCode());
        }

        return response;
    }
}
