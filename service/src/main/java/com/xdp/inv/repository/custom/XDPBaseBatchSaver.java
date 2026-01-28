package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

@Slf4j
public class XDPBaseBatchSaver {

    @FunctionalInterface
    public interface PreparedSetter<T> {
        void setValues(PreparedStatement ps, RequestContext context, T entity) throws SQLException;
    }

    public static <T> void processSaveAll(
            Connection connection,
            RequestContext context,
            List<T> records,
            String label,
            XDPBaseSqlProvider sqlProvider,
            PreparedSetter<T> insertSetter,
            PreparedSetter<T> updateSetter,
            Predicate<T> isNewPredicate,
            Consumer<T> beforeInsert
    ) {
        if (ObjectUtils.isEmpty(records)) {
            log.error("---> {}.processSaveAll() ---> not_found_data_save", label);
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.not_found_data_save_with.getMsg(),
                    label
            );
        }

        int batchSize = sqlProvider.getBatchSize();

        String insertSql = sqlProvider.getInsertSql().toString();
        String updateSql = sqlProvider.getUpdateSql().toString();

        List<T> inserts = new ArrayList<>();
        List<T> updates = new ArrayList<>();

        for (T record : records) {
            // log.info("---> {} ---> Record: {}", label, JsonObject.mapFrom(record).toString());
            if (isNewPredicate.test(record)) {
                inserts.add(record);
            } else {
                updates.add(record);
            }
        }

        try (
                PreparedStatement psInsert = connection.prepareStatement(insertSql);
                PreparedStatement psUpdate = connection.prepareStatement(updateSql)
        ) {

            // ================= INSERT =================
            int insertCount = 0;
            for (T record : inserts) {
                if (beforeInsert != null) {
                    beforeInsert.accept(record);
                }

                insertSetter.setValues(psInsert, context, record);
                psInsert.addBatch();
                insertCount++;

                if (insertCount % batchSize == 0) {
                    psInsert.executeBatch();
                }
            }
            if (insertCount > 0) {
                psInsert.executeBatch();
            }

            // ================= UPDATE =================
            int updateCount = 0;
            for (T record : updates) {
                updateSetter.setValues(psUpdate, context, record);
                psUpdate.addBatch();
                updateCount++;

                if (updateCount % batchSize == 0) {
                    psUpdate.executeBatch();
                }
            }
            if (updateCount > 0) {
                psUpdate.executeBatch();
            }

            log.info(
                    "---> {}.processSaveAll() ---> Insert: {}, Update: {}",
                    label, insertCount, updateCount
            );

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());

            String messageDetail = MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(),
                    new Object[]{message}
            );

            log.error("---> {}.processSaveAll() ---> Error: {}", label, messageDetail, e);
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(),
                    message
            );
        }
    }

    public static <ID> void processDeleteAll(
            Connection connection,
            RequestContext context,
            Set<ID> ids,
            String label,
            XDPBaseSqlProvider sqlProvider,
            PreparedSetter<ID> deleteSetter
    ) {
        if (ObjectUtils.isEmpty(ids)) {
            log.error("---> {}.processDeleteAll() ---> not_found_data_delete", label);
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_delete);
        }

        int batchSize = sqlProvider.getBatchSize();
        StringBuilder deleteSql = sqlProvider.getDeleteSql();

        try (PreparedStatement psDelete = connection.prepareStatement(deleteSql.toString())) {
            int count = 0;

            for (ID id : ids) {
                deleteSetter.setValues(psDelete, context, id);
                psDelete.addBatch();
                count++;

                if (count % batchSize == 0) {
                    psDelete.executeBatch();
                }
            }

            psDelete.executeBatch();
            log.info("---> {}.processDeleteAll() ---> Count: {}", label, count);

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> {}.processDeleteAll() ---> Error: {}", label, messageDetail);
            throw new BusinessException("1997", messageDetail, e);
        }
    }

    public static <ID> void processDeleteAllOther(
            Connection connection,
            RequestContext context,
            Set<ID> ids,
            String label,
            XDPBaseSqlProvider sqlProvider,
            PreparedSetter<ID> deleteSetter,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(ids)) {
            log.error("---> {}.processDeleteAll() ---> not_found_data_delete", label);
            if (isThrow) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_delete);
            }
            return;
        }

        int batchSize = sqlProvider.getBatchSize();
        StringBuilder deleteSql = sqlProvider.getDeleteOtherSql();

        try (PreparedStatement psDelete = connection.prepareStatement(deleteSql.toString())) {
            int count = 0;

            for (ID id : ids) {
                deleteSetter.setValues(psDelete, context, id);
                psDelete.addBatch();
                count++;

                if (count % batchSize == 0) {
                    psDelete.executeBatch();
                }
            }

            psDelete.executeBatch();
            log.info("---> {}.processDeleteAllOther() ---> Count: {}", label, count);

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> {}.processDeleteAll() ---> Error: {}", label, messageDetail);
            throw new BusinessException("1997", messageDetail, e);
        }
    }

}
