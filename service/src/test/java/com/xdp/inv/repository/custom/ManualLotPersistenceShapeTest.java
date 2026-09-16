package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.PreparedStatement;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ManualLotPersistenceShapeTest {

    private final RequestContext context = RequestContext.builder()
            .companyId(11L)
            .requester("lot-test")
            .build();

    @Test
    void invTransactionInsertAndUpdateBindEverySqlParameter() throws Exception {
        InvTransactionCustomRepo repository = invTransactionRepository();
        InvTransactionDTO row = InvTransactionDTO.builder()
                .id(101L)
                .useManualLot(true)
                .selectedLotCatalogId(201L)
                .build();

        assertAllParametersBound(repository.getInsertSql().toString(),
                statement -> repository.insertPrePared(statement, context, row));
        assertAllParametersBound(repository.getUpdateSql().toString(),
                statement -> repository.updatePrePared(statement, context, row));
        assertAllParametersBound(repository.getUpdateSqlByLot().toString(),
                statement -> repository.updateLotPrePared(statement, context, row));

        assertThat(repository.getInsertSql().toString())
                .contains("use_manual_lot", "selected_lot_catalog_id")
                .doesNotContain("lot_code_snapshot", "lot_binding_id");
        assertThat(repository.getUpdateSqlByLot().toString()).doesNotContain("lot_binding_id");
    }

    @Test
    void lotMasterInsertAndUpdateBindCatalogAndBinding() throws Exception {
        LotMasterCustomRepo repository = lotMasterRepository();
        LotMasterDTO row = LotMasterDTO.builder()
                .id(401L)
                .lotCatalogId(201L)
                .lotBindingId(301L)
                .build();

        assertAllParametersBound(repository.getInsertSql().toString(),
                statement -> repository.insertPrePared(statement, context, row));
        assertAllParametersBound(repository.getUpdateSql().toString(),
                statement -> repository.updatePrePared(statement, context, row));

        assertThat(repository.getInsertSql().toString()).contains("lot_catalog_id", "lot_binding_id");
        assertThat(repository.getUpdateSql().toString()).contains("lot_catalog_id = ?", "lot_binding_id = ?");
    }

    private static void assertAllParametersBound(String sql, Binder binder) throws Exception {
        int placeholderCount = Math.toIntExact(sql.chars().filter(character -> character == '?').count());
        Set<Integer> indexes = new HashSet<>();
        PreparedStatement statement = (PreparedStatement) Proxy.newProxyInstance(
                ManualLotPersistenceShapeTest.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, arguments) -> {
                    if (method.getName().startsWith("set") && arguments != null && arguments.length > 0
                            && arguments[0] instanceof Integer index) {
                        indexes.add(index);
                    }
                    return defaultValue(method.getReturnType());
                });

        binder.bind(statement);

        assertThat(indexes).containsExactlyInAnyOrderElementsOf(
                java.util.stream.IntStream.rangeClosed(1, placeholderCount).boxed().toList());
    }

    private static Object defaultValue(Class<?> returnType) {
        if (!returnType.isPrimitive()) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0F;
        }
        if (returnType == double.class) {
            return 0D;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
    }

    private static InvTransactionCustomRepo invTransactionRepository() {
        return new InvTransactionCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_service";
            }
        };
    }

    private static LotMasterCustomRepo lotMasterRepository() {
        return new LotMasterCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_service";
            }
        };
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement statement) throws Exception;
    }
}
