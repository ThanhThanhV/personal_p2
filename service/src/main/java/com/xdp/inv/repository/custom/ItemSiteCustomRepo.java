package com.xdp.inv.repository.custom;

import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSiteCustomRepo extends AbstractSqlProvider {

    private final ConfigService configService;

    public String getName() {
        return ItemSiteCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(17, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_site( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, type, site_id, item_id, unit, available, last_cost, average_cost, standard_cost, description) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_site SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                type = ?, site_id = ?, item_id = ?, unit = ?, available = ?, \s
                last_cost = ?, average_cost = ?, standard_cost = ?, description = ?
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_site WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemSiteDTO> records) {
        // Chốt lại cấu hình ngay trước batch ghi kết quả mô phỏng/calculation. Trong các vòng bind
        // có sẵn chỉ đối chiếu dữ liệu RAM; không query hoặc tự sửa siteId để che lỗi tính toán.
        boolean company = configService.isCompany(context);
        try {
            XDPBaseBatchSaver.processSaveAll(
                    connection,
                    context,
                    records,
                    getName(),
                    this,
                    (statement, request, record) -> {
                        validateCalculatedScope(company, record);
                        insertPrePared(statement, request, record);
                    },
                    (statement, request, record) -> {
                        validateCalculatedScope(company, record);
                        updatePrePared(statement, request, record);
                    },
                    ItemSiteDTO::isNew,
                    record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))
            );
        } catch (BusinessException failure) {
            // EXCLUDE là hàng rào cuối khi hai transaction cùng tạo tồn ở hai cấp khác nhau.
            // Giữ nguyên cause để điều tra, nhưng trả thông báo đổi cấu hình thay vì lỗi SQL kỹ thuật.
            if (failure.getCause() instanceof SQLException cause && "23P01".equals(cause.getSQLState())) {
                BusinessException conflict = new BusinessException(
                        ApplicationConstants.ValidationCode.item_site_config_changed);
                conflict.initCause(failure);
                throw conflict;
            }
            throw failure;
        }
    }

    static void validateCalculatedScope(boolean company, ItemSiteDTO record) {
        if (record.getSiteId() == null || record.getSiteId() < 0 || company != (record.getSiteId() == 0)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_site_config_changed);
        }
        if (record.getAvailable() == null || record.getAvailable().signum() < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_site_stock_insufficient,
                    "-", record.getItemCode(), record.getItemName(), record.getSiteCode(), "-",
                    record.getAvailable(), record.getUnit());
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        JdbcParameterBinder.bind(preparedStatement,
                context.getCompanyId(),
                Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()),
                0,
                dto.getId(),
                DbSanitizer.clean(dto.getType()),
                dto.getSiteId(),
                dto.getItemId(),
                DbSanitizer.clean(dto.getUnit()),
                dto.getAvailable(),
                dto.getLastCost(),
                dto.getAverageCost(),
                dto.getStandardCost(),
                DbSanitizer.clean(dto.getDescription()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                DbSanitizer.clean(dto.getType()),
                dto.getSiteId(),
                dto.getItemId(),
                DbSanitizer.clean(dto.getUnit()),
                dto.getAvailable(),
                dto.getLastCost(),
                dto.getAverageCost(),
                dto.getStandardCost(),
                DbSanitizer.clean(dto.getDescription()),
                context.getCompanyId(),
                dto.getId());
    }

}
