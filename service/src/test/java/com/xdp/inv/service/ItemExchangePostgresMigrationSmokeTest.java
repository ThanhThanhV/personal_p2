package com.xdp.inv.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.sql.DriverManager;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

/** Chay SQL migration PostgreSQL tren bang tam cua phien, khong tac dong bang nghiep vu. */
@EnabledIfEnvironmentVariable(named = "ITEM_EXCHANGE_DB_MIGRATION_TEST", matches = "true")
class ItemExchangePostgresMigrationSmokeTest {
    @Test void completeMigrationChainUpgradesLegacySchemaWithoutMissingColumns() throws Exception {
        try (var connection = DriverManager.getConnection(required("AUDIT_DB_URL"), required("AUDIT_DB_USER"), required("AUDIT_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                try (var sql = connection.createStatement()) {
                    sql.execute("SET LOCAL statement_timeout='30s'");
                    sql.execute("CREATE TEMP TABLE item(id bigint,company_id bigint,code text,unit text,serial_required boolean)");
                    sql.execute("CREATE TEMP TABLE item_exchange(id bigint PRIMARY KEY,company_id bigint,item_id bigint,rate numeric(38,6),quantity_step numeric(38,12),from_unit text,to_unit text,lock boolean,version bigint,status integer,create_by text,create_date timestamptz,update_by text,modified_date timestamptz)");
                    sql.execute("CREATE TEMP TABLE item_exchange_history(id bigint PRIMARY KEY,company_id bigint,item_exchange_id bigint,item_id bigint,rate numeric(38,12),quantity_step numeric(38,12),from_unit text,to_unit text,lock boolean,change_source text,version bigint,status integer,create_by text,create_date timestamptz,update_by text,modified_date timestamptz)");
                    sql.execute("CREATE TEMP TABLE inv_transaction(id bigint PRIMARY KEY,quantity numeric(38,6),unit text)");
                    sql.execute("INSERT INTO pg_temp.item VALUES(1,137,'SERIAL-EA','EA',true),(2,137,'WEIGHT-KG','KG',false)");
                    sql.execute("INSERT INTO pg_temp.item_exchange(id,company_id,item_id,rate,quantity_step,from_unit,to_unit,lock,version,status) VALUES(10,137,1,10,0.5,'BOX','EA',false,0,1),(11,137,2,10,2,'BAG','KG',false,0,1)");
                    sql.execute("INSERT INTO pg_temp.item_exchange_history(id,company_id,item_exchange_id,item_id,rate,quantity_step,from_unit,to_unit,lock,change_source,version,status) VALUES(1000,137,10,1,10,0.5,'BOX','EA',false,'UI_API',0,1)");
                    sql.execute("INSERT INTO pg_temp.inv_transaction VALUES(100,2,'BOX')");

                    for (String migration : java.util.List.of(
                            "V20260918_01__harden_item_exchange_quantity_and_history.sql",
                            "V20260918_02__backfill_item_exchange_base_and_history.sql",
                            "V20260918_03__repair_item_exchange_base_and_serial_policy.sql",
                            "V20260918_04__add_missing_transaction_conversion_snapshot.sql")) {
                        sql.execute(migration(migration));
                    }

                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange WHERE whole_quantity_only IS NOT NULL")).isEqualTo(4);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange WHERE from_unit=to_unit AND rate=1 AND lock=true AND status=1")).isEqualTo(2);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange WHERE item_id=1 AND whole_quantity_only IS TRUE")).isEqualTo(2);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange WHERE item_id=2 AND from_unit='BAG' AND whole_quantity_only IS TRUE")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange WHERE item_id=2 AND from_unit='KG' AND whole_quantity_only IS FALSE")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange_history")).isEqualTo(4);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.item_exchange_history WHERE id=1000 AND whole_quantity_only IS FALSE")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM pg_temp.inv_transaction WHERE base_quantity IS NULL AND base_unit IS NULL")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM information_schema.columns WHERE table_schema LIKE 'pg_temp_%' AND table_name='item_exchange' AND column_name='whole_quantity_only' AND data_type='boolean'")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM information_schema.columns WHERE table_schema LIKE 'pg_temp_%' AND table_name='item_exchange_history' AND column_name='whole_quantity_only' AND data_type='boolean'")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM information_schema.columns WHERE table_schema LIKE 'pg_temp_%' AND table_name='item_exchange_history' AND column_name='rate' AND numeric_precision=38 AND numeric_scale=12")).isEqualTo(1);
                    assertThat(count(sql, "SELECT count(*) FROM information_schema.columns WHERE table_schema LIKE 'pg_temp_%' AND table_name IN ('item_exchange','item_exchange_history') AND column_name='quantity_step'")).isZero();
                    assertThat(count(sql, "SELECT count(*) FROM information_schema.columns WHERE table_schema LIKE 'pg_temp_%' AND table_name='inv_transaction' AND column_name IN ('base_quantity','base_unit')")).isEqualTo(2);

                    var savepoint = connection.setSavepoint();
                    assertThatThrownBy(() -> sql.execute("INSERT INTO pg_temp.item_exchange(id,company_id,item_id,rate,whole_quantity_only,from_unit,to_unit) VALUES(99,137,1,0,true,'PALLET','EA')"))
                            .isInstanceOf(java.sql.SQLException.class);
                    connection.rollback(savepoint);
                }
            } finally {
                connection.rollback();
            }
        }
    }
    @Test void repairIsIdempotentPreservesRatesAndSnapshotsAndWritesHistoryAtomically() throws Exception {
        try (var connection = DriverManager.getConnection(required("AUDIT_DB_URL"), required("AUDIT_DB_USER"), required("AUDIT_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                try (var sql = connection.createStatement()) {
                    sql.execute("SET LOCAL statement_timeout='15s'");
                    sql.execute("CREATE TEMP TABLE item(id bigint,company_id bigint,unit text,serial_required boolean)");
                    sql.execute("CREATE TEMP TABLE item_exchange(id bigint PRIMARY KEY,company_id bigint,item_id bigint,rate numeric(38,12),whole_quantity_only boolean,from_unit text,to_unit text,lock boolean,version bigint,status integer,create_by text,create_date timestamptz,update_by text,modified_date timestamptz)");
                    sql.execute("CREATE TEMP TABLE item_exchange_history(id bigint PRIMARY KEY,company_id bigint,item_exchange_id bigint,item_id bigint,rate numeric(38,12),whole_quantity_only boolean,from_unit text,to_unit text,lock boolean,change_source text,version bigint,status integer,create_by text,create_date timestamptz,update_by text,modified_date timestamptz)");
                    sql.execute("INSERT INTO pg_temp.item VALUES(1,137,'EA',true),(2,137,'KG',false),(1,138,'EA',false)");
                    sql.execute("INSERT INTO pg_temp.item_exchange(id,company_id,item_id,rate,whole_quantity_only,from_unit,to_unit,lock,version,status) VALUES(10,137,1,1,false,'EA','EA',false,0,0),(11,137,1,10,false,'BOX','EA',false,0,1),(12,137,2,1,false,'KG','KG',true,0,1),(13,138,1,10,false,'BOX','EA',false,0,1)");
                    String migration;
                    try (var stream = getClass().getResourceAsStream("/db/migration/V20260918_03__repair_item_exchange_base_and_serial_policy.sql")) {
                        assertThat(stream).isNotNull();
                        migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service.", "pg_temp.");
                    }
                    sql.execute(migration);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange_history")).isEqualTo(2);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange WHERE id=10 AND lock=true AND status=1 AND whole_quantity_only IS TRUE AND version=1")).isEqualTo(1);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange WHERE id=11 AND rate=10 AND whole_quantity_only IS TRUE AND version=1")).isEqualTo(1);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange WHERE id IN (12,13) AND version=0")).isEqualTo(2);
                    sql.execute(migration);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange_history")).isEqualTo(2);
                    // Chi them cot snapshot lich su, khong tu suy dien lai du lieu giao dich cu.
                    sql.execute("CREATE TEMP TABLE inv_transaction(id bigint PRIMARY KEY,quantity numeric(38,6),unit text)");
                    sql.execute("INSERT INTO pg_temp.inv_transaction VALUES(1,2,'BOX')");
                    String snapshotMigration;
                    try (var stream = getClass().getResourceAsStream("/db/migration/V20260918_04__add_missing_transaction_conversion_snapshot.sql")) {
                        assertThat(stream).isNotNull();
                        snapshotMigration = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service.", "pg_temp.");
                    }
                    sql.execute(snapshotMigration);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.inv_transaction WHERE base_quantity IS NULL AND base_unit IS NULL AND quantity=2 AND unit='BOX'")).isEqualTo(1);
                    sql.execute("UPDATE pg_temp.inv_transaction SET base_quantity=24,base_unit='EA'");
                    sql.execute(snapshotMigration);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.inv_transaction WHERE base_quantity=24 AND base_unit='EA'")).isEqualTo(1);
                    sql.execute("UPDATE pg_temp.item_exchange SET status=0 WHERE id=10");
                    sql.execute("ALTER TABLE pg_temp.item_exchange_history ADD CONSTRAINT reject_repair_fixture CHECK(item_exchange_id<>10) NOT VALID");
                    var savepoint = connection.setSavepoint();
                    assertThatThrownBy(() -> sql.execute(migration)).isInstanceOf(java.sql.SQLException.class);
                    connection.rollback(savepoint);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange WHERE id=10 AND status=0 AND version=1")).isEqualTo(1);
                    assertThat(count(sql,"SELECT count(*) FROM pg_temp.item_exchange_history")).isEqualTo(2);
                }
            } finally { connection.rollback(); }
        }
    }
    private String migration(String file) throws Exception {
        try (var stream = getClass().getResourceAsStream("/db/migration/" + file)) {
            assertThat(stream).as(file).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("scm_inv_service.", "pg_temp.");
        }
    }
    private static long count(java.sql.Statement sql,String query) throws Exception {
        try(var result=sql.executeQuery(query)){assertThat(result.next()).isTrue();return result.getLong(1);}
    }
    private static String required(String name){var value=System.getenv(name);assertThat(value).as(name+" configured").isNotBlank();return value;}
}
