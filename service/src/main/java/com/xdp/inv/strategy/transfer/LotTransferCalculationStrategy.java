package com.xdp.inv.strategy.transfer;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.LotTransactionTransferDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.custom.LotHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

import static com.xdp.inv.utils.ApplicationConstants.STATUS_REJECTED;

@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotTransferCalculationStrategy implements CalculationStrategy<InvHeader> {

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    final LotTransactionCustomRepo customRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;

    final LotService lotService;
    final CodeGeneratorService codeGeneratorService;

    @Override
    public String getType() {
        return "INV";
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, InvHeader invHeader, boolean isThrow) {
        Map<String, Object> result = Map.of("status", "success");

        if (ObjectUtils.isEmpty(invHeader)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_inv_header_not_found, isThrow);
        }

        Long invHeaderId = invHeader.getId();
        if (ObjectUtils.isEmpty(invHeaderId) || invHeaderId <= 0) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_inv_header_not_found, isThrow);
        }

        if (!Objects.equals(invHeader.getTransCode(), "INV-TRN")) {
            return result;
        }

        if (Set.of(STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.STATUS_APPROVED).contains(invHeader.getStatus())
        ) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions =
                customRepo.getListBy(context, invHeaderId, ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L));

        // Gom lai du lieu IDs
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        lotTransactions.forEach(dto -> {
            LotTransactionTransferDTO transferDTO = dto.getLotTransactionTransferDTO();
            if (ObjectUtils.isEmpty(transferDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
                return;
            } else {
                Optional.ofNullable(transferDTO.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(transferDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            }
            Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
        });

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Lay danh sach LotMaster can dieu chinh
        List<LotMaster> lotMasters =
                lotService.findDataForAdjustLot(context, lotIds, itemIds, siteIds, warehouseIds);

        // Map LotMaster theo key
        Map<String, LotMaster> lotMasterByMap = lotMasters.stream()
                .collect(Collectors.toMap(
                        lm -> StringUtils.buildMultiKey(lm.getId(), lm.getItemId(), lm.getSiteId(), lm.getWarehouseId()),
                        lm -> lm
                ));

        if (ObjectUtils.isEmpty(lotMasterByMap)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_not_found, isThrow);
        }

        List<LotMaster> processLotMasters = new ArrayList<>();
        List<LotHistory> processLotHistories = new ArrayList<>();
        Date now = new Date();

        // Xu ly dieu chinh LotMaster & LotHistory
        lotTransactions.forEach(dto -> {
            String sourceKey = StringUtils.buildMultiKey(dto.getLotId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            LotTransactionTransferDTO transferDTO = dto.getLotTransactionTransferDTO();

            String targetKey = StringUtils.buildMultiKey(dto.getLotId(), dto.getItemId(), transferDTO.getSiteId(), transferDTO.getWarehouseId());

            LotMaster source = lotMasterByMap.get(sourceKey);
            if (ObjectUtils.isEmpty(source)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_lot_source, isThrow);
                return;
            }
            if (source.getAvailable() <= 0D) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.lot_transaction_validate_insufficient_availability, isThrow);
                return;
            }

            // Source: Giam về 0, Luu ban cu + Lich su
            LotMaster oldSource = MapperUtils.copy(source, new LotMaster());
            adjustLotToZero(source);
            processLotMasters.add(source);
            processLotHistories.addAll(List.of(
                    buildHistory(oldSource, invHeader, now, ApplicationConstants.Command.DECREASE.name()),
                    buildHistory(source, invHeader, now, ApplicationConstants.Command.DECREASE.name())
            ));

            // Target: Cong so luong, luu ban cu + Lich su
            LotMaster target = lotMasterByMap.get(targetKey);
            if (ObjectUtils.isEmpty(target)) {
                // Tao lo dich
                target = MapperUtils.copy(source, new LotMaster());
                String code = generateCode(context, Map.of("ITEM", target.getItemCode()));
                target.setCode(code);
                target.setTransCode(invHeader.getTransCode());
                target.setId(snowflakeId.nextId());
                target.setWarehouseId(transferDTO.getWarehouseId());
                target.setStatus(ApplicationConstants.STATE_ACTIVE);
            }

            LotMaster oldTarget = MapperUtils.copy(target, new LotMaster());
            mergeLot(target, oldSource);
            processLotMasters.add(target);
            processLotHistories.addAll(List.of(
                    buildHistory(oldTarget, invHeader, now, ApplicationConstants.Command.INCREASE.name()),
                    buildHistory(target, invHeader, now, ApplicationConstants.Command.INCREASE.name())
            ));
        });

        isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        try (Connection connection = DataSourceUtils.getConnection(dataSource)) {
            connection.setAutoCommit(false);

            saveBatch("LotMaster", processLotMasters.size(), c -> lotMasterCustomRepo.processSaveAll(c, context, processLotMasters), connection, context);
            saveBatch("LotHistory", processLotHistories.size(), c -> lotHistoryCustomRepo.processSaveAll(c, context, processLotHistories), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> LotTransferCalculationStrategy.calculate() ---> Catch: {}", e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        }

        return result;
    }

    private void adjustLotToZero(LotMaster lot) {
        lot.setAvailable(0D);
        lot.setQuantity(0D);
        lot.setTotalAmount(BigDecimal.ZERO);
    }

    private void mergeLot(LotMaster target, LotMaster from) {
        target.setAvailable(target.getAvailable() + from.getAvailable());
        target.setQuantity(target.getQuantity() + from.getQuantity());
        target.setTotalAmount(BigDecimal.valueOf(target.getUnitCost() * target.getQuantity()));
    }

    private LotHistory buildHistory(LotMaster lot, InvHeader invHeader, Date now, String command) {
        LotHistory history = MapperUtils.copy(lot, new LotHistory());
        history.setId(snowflakeId.nextId());
        history.setLotMasterId(lot.getId());
        history.setTransCode(invHeader.getTransCode());
        history.setTransDate(now);
        history.setParentId(lot.getId());
        history.setParentType(LotMaster.class.getSimpleName());
        history.setTotalAmount(BigDecimal.valueOf(lot.getQuantity() * lot.getUnitCost()));
        history.setStatus(ApplicationConstants.STATE_ACTIVE);
        history.setAction(invHeader.getTransaction());
        history.setCommand(command);
        return history;
    }

    private void saveBatch(String label, int size, ThrowingConsumer<Connection, Exception> action,
                           Connection connection, RequestContext context) throws Exception {
        log.info("---> LotTransferCalculationStrategy.saveBatch() ---> {} ---> uid: {}, size: {}",
                label, context.getRequester(), size);
        action.accept(connection);
    }

    private String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return codeGeneratorService.generateCode(context, "Lot", null, request);
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    @FunctionalInterface
    private interface ThrowingConsumer<T, E extends Exception> {
        void accept(T t) throws E;
    }

}
