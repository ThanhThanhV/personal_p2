package com.xdp.inv.strategy.adjust;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.LotHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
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
import java.sql.SQLException;
import java.util.*;

import static com.xdp.inv.utils.ApplicationConstants.STATUS_REJECTED;

/**
 * Transaction - Adjust - Inventory: Dieu chinh Giao dich
 * Type: ADJ-IN (Tang) hoac ADJ-OUT (Giam)
 * Khi phe duyet ---> Tinh toan lai So luong So tien vao LotMaster va LotHistory
 */
@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAdjustCalculationStrategy implements CalculationStrategy<InvHeader> {

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    final LotTransactionRepo repo;
    final LotMasterRepo lotMasterRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;

    @Override
    public String getType() {
        return ApplicationConstants.LotAction.ADJ.name();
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

        if (!Objects.equals(invHeader.getTransCode(), ApplicationConstants.LotAction.ADJ.name())) {
            return result;
        }

        if (Set.of(STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.STATUS_APPROVED).contains(invHeader.getStatus())
        ) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        // Lay command tu transCode
        String command = ApplicationConstants.AdjustmentType.fromCode(invHeader.getTransCode())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions =
                repo.getLotTransactionBy(context.getCompanyId(), invHeaderId);

        // Gom lai du lieu IDs
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        lotTransactions.forEach(dto -> {
            String key = StringUtils.buildMultiKey(
                    dto.getLotId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId()
            );
            lotTransactionMap.put(key, dto);

            Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
        });

        // Lay danh sach LotMaster can dieu chinh
        List<LotMaster> lotMasters =
                lotMasterRepo.findDataForAdjustLot(
                        context.getCompanyId(), lotIds, itemIds,
                        siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
                );

        if (ObjectUtils.isEmpty(lotMasters)) {
            return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
        }

        List<LotMaster> processLotMasters = new ArrayList<>();
        List<LotHistory> processLotHistories = new ArrayList<>();

        // Xu ly tung Lot
        lotMasters.forEach(entity -> {
            String key = StringUtils.buildMultiKey(
                    entity.getId(), entity.getItemId(), entity.getSiteId(), entity.getWarehouseId()
            );
            LotTransactionDTO lotTransactionDTO = lotTransactionMap.get(key);
            if (ObjectUtils.isEmpty(lotTransactionDTO)) {
                ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_support_state, isThrow);
                return;
            }

            // Tao ra du lieu cu
            LotMaster oldEntity = MapperUtils.copy(entity, new LotMaster());

            // Dieu chinh So luong & Don gia
            double adjustQty = Optional.ofNullable(lotTransactionDTO.getQuantity()).orElse(0D);
            double quantity = entity.getQuantity() + adjustQty;

            entity.setAvailable(quantity);
            entity.setTotalAmount(BigDecimal.valueOf(entity.getAvailable() * entity.getUnitCost()));
            processLotMasters.add(entity);

            // Tao ra du lieu lich su cu va moi
            LotHistory newHistory = buildLotHistory(entity, invHeader, command);
            newHistory.setQuantity(quantity);
            newHistory.setTotalAmount(BigDecimal.valueOf(newHistory.getQuantity() * newHistory.getUnitCost()));

            LotHistory oldHistory = buildLotHistory(oldEntity, invHeader, command);
            processLotHistories.add(newHistory);
            processLotHistories.add(oldHistory);
        });

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Tao ra 1 ket noi de chay cac Batch du lieu, khi co loi xay ra Rollback toan bo
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            // Xu ly luu tru du lieu
            log.info("---> LotTransactionService.processSave() ---> LotMaster ---> uid: {}, size: {}", context.getRequester(), processLotMasters.size());
            lotMasterCustomRepo.processSaveAll(connection, context, processLotMasters);

            // Xu ly luu tru du lieu
            log.info("---> LotTransactionService.processSave() ---> LotHistory ---> uid: {}, size: {}", context.getRequester(), processLotHistories.size());
            lotHistoryCustomRepo.processSaveAll(connection, context, processLotHistories);

            connection.commit();
        } catch (Exception e) {
            log.error("---> LotTransactionService.processSave() ---> Catch 1: {}", e.getMessage(), e);
            try {
                connection.rollback();
                throw new BusinessException("1997", e.getMessage());
            } catch (SQLException ex) {
                log.error("---> LotTransactionService.processSave() ---> Catch 2: {}", ex.getMessage(), ex);
                throw new RuntimeException(ex);
            }
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

    /*private LotMaster buildOldLotMaster(LotMaster entity) {
        LotMaster oldLot = MapperUtils.copy(entity, new LotMaster());
        oldLot.setId(snowflakeId.nextId());
        oldLot.setStatus(ApplicationConstants.STATE_INACTIVE);
        return oldLot;
    }*/

    private LotHistory buildLotHistory(LotMaster source, InvHeader invHeader, String command) {
        LotHistory history = MapperUtils.copy(source, new LotHistory());
        history.setId(snowflakeId.nextId());
        history.setLotMasterId(source.getId());
        history.setTransCode(invHeader.getTransCode());
        history.setTransDate(new Date());
        history.setParentId(source.getId());
        history.setParentType(LotMaster.class.getSimpleName());
        history.setTotalAmount(BigDecimal.valueOf(source.getQuantity() * source.getUnitCost()));
        history.setStatus(ApplicationConstants.STATE_ACTIVE);
        history.setAction(invHeader.getTransaction());
        history.setCommand(command);
        return history;
    }

}
