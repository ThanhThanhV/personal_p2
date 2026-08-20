package com.xdp.inv.job.service.business;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.transaction.Transactional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PartitionMaintenanceService {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final JdbcTemplate jdbcTemplate;

    @Transactional
    public void createMonthlyPartitions(LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null || toDate == null) {
            throw new IllegalArgumentException("fromDate and toDate are required");
        }

        if (toDate.isBefore(fromDate)) {
            throw new IllegalArgumentException("toDate must be after or equal fromDate");
        }

        LocalDate month = fromDate.withDayOfMonth(1);
        LocalDate endMonth = toDate.withDayOfMonth(1);

        while (!month.isAfter(endMonth)) {
            for (ApplicationConstants.PartitionTable partitionTable : ApplicationConstants.PartitionTable.values()) {
                createPartition(
                        dbSchema,
                        partitionTable.getTable(),
                        partitionTable.getPartitionColumn(),
                        month
                );
            }

            month = month.plusMonths(1);
        }
    }

    @Transactional
    public void createMonthlyPartitions() {
        LocalDate currentMonth = LocalDate.now().withDayOfMonth(1);

        createMonthlyPartitions(currentMonth);
    }

    /**
     * Bảo đảm toàn bộ partition phục vụ tính tồn của một tháng đã tồn tại.
     * Hàm idempotent nên luồng rebuild có thể gọi trước mỗi tháng mà không tạo trùng.
     */
    @Transactional
    public void createMonthlyPartitions(LocalDate monthDate) {
        if (monthDate == null) {
            throw new IllegalArgumentException("monthDate is required");
        }

        LocalDate currentMonth = monthDate.withDayOfMonth(1);

        for (ApplicationConstants.PartitionTable partitionTable : ApplicationConstants.PartitionTable.values()) {
            createPartition(
                    dbSchema,
                    partitionTable.getTable(),
                    partitionTable.getPartitionColumn(),
                    currentMonth
            );
        }
    }

    /**
     * Chỉ bảo đảm partition của bảng tổng hợp tồn tháng.
     * Luồng WarehouseMonthlySummary không được tự ý tác động cấu trúc các bảng lịch sử nghiệp vụ.
     */
    @Transactional
    public void createWarehouseMonthlySummaryPartition(LocalDate monthDate) {
        if (monthDate == null) {
            throw new IllegalArgumentException("monthDate is required");
        }

        ApplicationConstants.PartitionTable summaryTable =
                ApplicationConstants.PartitionTable.WAREHOUSE_MONTHLY_SUMMARY;
        createPartition(
                dbSchema,
                summaryTable.getTable(),
                summaryTable.getPartitionColumn(),
                monthDate.withDayOfMonth(1)
        );
    }

    private void createPartition(
            String schema,
            String table,
            String partitionColumn,
            LocalDate month
    ) {
        String partitionName = "%s_%s".formatted(
                table,
                month.format(DateTimeFormatter.ofPattern("yyyy_MM"))
        );

        LocalDate nextMonth = month.plusMonths(1);

        // Fast path for normal rebuilds. Do not take an advisory lock or execute
        // ALTER TABLE when the partition is already ready; both are unnecessary
        // and repeated DDL can block concurrent inventory traffic.
        if (partitionExists(schema, table, partitionName)) {
            ensureReplicaIdentity(schema, partitionName);
            log.debug("Partition already exists table={}, partition={}", table, partitionName);
            return;
        }

        // Missing partitions require DDL and therefore strong PostgreSQL locks.
        // Fail with a clear lock-timeout error instead of making the rebuild and
        // concurrent inventory requests wait indefinitely.
        jdbcTemplate.execute("SET LOCAL lock_timeout = '10s'");
        jdbcTemplate.queryForObject(
                "SELECT 1 FROM pg_advisory_xact_lock(hashtext(?))",
                Integer.class,
                "%s.%s:partition-maintenance".formatted(schema, table)
        );
        ensurePartitioned(schema, table, partitionColumn);

        // Đường chạy lại thông thường chỉ cần kiểm tra metadata, không lấy thêm DB lock.
        if (partitionExists(schema, table, partitionName)) {
            ensureReplicaIdentity(schema, partitionName);
            log.debug("Partition already exists table={}, partition={}", table, partitionName);
            return;
        }

        // Đã giữ advisory lock của bảng cha nên check/create không thể chạy đua giữa các công ty.
        String sql = """
                CREATE TABLE %s.%s
                PARTITION OF %s.%s
                FOR VALUES FROM ('%s') TO ('%s')
                """.formatted(
                schema,
                partitionName,
                schema,
                table,
                month,
                nextMonth
        );

        jdbcTemplate.execute(sql);
        ensureReplicaIdentity(schema, partitionName);

        log.info(
                "Created partition table={}, column={}, partition={}, from={}, to={}",
                table,
                partitionColumn,
                partitionName,
                month,
                nextMonth
        );
    }

    private void ensureReplicaIdentity(String schema, String partitionName) {
        Boolean replicaIdentityFull = jdbcTemplate.queryForObject("""
                SELECT c.relreplident = 'f'
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = ?
                  AND c.relname = ?
                """, Boolean.class, schema, partitionName);
        if (Boolean.TRUE.equals(replicaIdentityFull)) {
            return;
        }
        jdbcTemplate.execute("ALTER TABLE %s.%s REPLICA IDENTITY FULL"
                .formatted(schema, partitionName));
    }

    private boolean partitionExists(
            String schema,
            String parentTable,
            String partitionName
    ) {
        String sql = """
                SELECT COUNT(1)
                FROM pg_inherits i
                JOIN pg_class parent
                    ON parent.oid = i.inhparent
                JOIN pg_class child
                    ON child.oid = i.inhrelid
                JOIN pg_namespace n
                    ON n.oid = child.relnamespace
                WHERE n.nspname = ?
                  AND parent.relname = ?
                  AND child.relname = ?
                """;

        Integer count = jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                schema,
                parentTable,
                partitionName
        );

        return count != null && count > 0;
    }

    private void ensurePartitioned(
            String schema,
            String table,
            String partitionColumn
    ) {
        String sql = """
                SELECT pg_get_partkeydef(c.oid)
                FROM pg_partitioned_table pt
                JOIN pg_class c
                    ON c.oid = pt.partrelid
                JOIN pg_namespace n
                    ON n.oid = c.relnamespace
                WHERE n.nspname = ?
                  AND c.relname = ?
                """;

        String partKey;

        try {
            partKey = jdbcTemplate.queryForObject(
                    sql,
                    String.class,
                    schema,
                    table
            );
        } catch (EmptyResultDataAccessException e) {
            bootstrapEmptyWarehouseMonthlySummary(schema, table, partitionColumn);
            partKey = jdbcTemplate.queryForObject(sql, String.class, schema, table);
        }

        if (partKey == null || !partKey.contains(partitionColumn)) {
            throw new IllegalStateException(
                    "Table %s.%s is not partitioned by column %s, actual partition key: %s"
                            .formatted(schema, table, partitionColumn, partKey)
            );
        }

        if ("warehouse_monthly_summary".equals(table)) {
            // Bucket tồn trực tiếp tại kho không có location, vì vậy location_id phải nullable.
            // ALTER trên parent được PostgreSQL áp dụng nhất quán cho các partition con.
            Boolean locationIdNotNull = jdbcTemplate.queryForObject("""
                    SELECT a.attnotnull
                    FROM pg_attribute a
                    JOIN pg_class c ON c.oid = a.attrelid
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE n.nspname = ?
                      AND c.relname = ?
                      AND a.attname = 'location_id'
                      AND NOT a.attisdropped
                    """, Boolean.class, schema, table);
            if (Boolean.TRUE.equals(locationIdNotNull)) {
                jdbcTemplate.execute("ALTER TABLE %s.%s ALTER COLUMN location_id DROP NOT NULL"
                        .formatted(schema, table));
            }
        }
    }

    /**
     * PostgreSQL không hỗ trợ ALTER trực tiếp bảng thường thành bảng partitioned.
     * Chỉ bảng tổng hợp tháng được bootstrap tự động và chỉ khi bảng hoàn toàn rỗng.
     */
    private void bootstrapEmptyWarehouseMonthlySummary(
            String schema,
            String table,
            String partitionColumn
    ) {
        if (!"warehouse_monthly_summary".equals(table) || !"month_date".equals(partitionColumn)) {
            throw new IllegalStateException("Table %s.%s is not a partitioned table".formatted(schema, table));
        }

        jdbcTemplate.execute("LOCK TABLE %s.%s IN ACCESS EXCLUSIVE MODE".formatted(schema, table));
        Long rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM %s.%s".formatted(schema, table), Long.class);
        if (rowCount != null && rowCount > 0) {
            throw new IllegalStateException(
                    "Không thể chuyển %s.%s sang partition vì bảng đang có %d dòng"
                            .formatted(schema, table, rowCount));
        }

        String backupTable = table + "_partition_bootstrap";
        Integer backupExists = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = ? AND c.relname = ?
                """, Integer.class, schema, backupTable);
        if (backupExists != null && backupExists > 0) {
            throw new IllegalStateException("Bảng bootstrap còn tồn tại: %s.%s".formatted(schema, backupTable));
        }

        jdbcTemplate.execute("ALTER TABLE %s.%s RENAME TO %s".formatted(schema, table, backupTable));
        jdbcTemplate.execute("""
                CREATE TABLE %s.%s
                (LIKE %s.%s INCLUDING DEFAULTS INCLUDING CONSTRAINTS INCLUDING STORAGE INCLUDING COMMENTS)
                PARTITION BY RANGE (%s)
                """.formatted(schema, table, schema, backupTable, partitionColumn));
        // Không dùng CASCADE: có phụ thuộc ngoài dự kiến thì toàn bộ transaction phải rollback.
        jdbcTemplate.execute("DROP TABLE %s.%s".formatted(schema, backupTable));

        jdbcTemplate.execute("""
                ALTER TABLE %s.%s ADD CONSTRAINT warehouse_monthly_summary_unq
                UNIQUE (company_id, month_date, site_id, warehouse_id, location_type, location_id, item_id)
                """.formatted(schema, table));
        jdbcTemplate.execute("CREATE INDEX warehouse_monthly_summary_idx_id ON %s.%s (id)"
                .formatted(schema, table));
        jdbcTemplate.execute("CREATE INDEX warehouse_monthly_summary_idx_item ON %s.%s (company_id, item_id, month_date)"
                .formatted(schema, table));
        jdbcTemplate.execute("CREATE INDEX warehouse_monthly_summary_idx_warehouse ON %s.%s (company_id, warehouse_id, month_date)"
                .formatted(schema, table));
        jdbcTemplate.execute("CREATE INDEX warehouse_monthly_summary_idx_location ON %s.%s (company_id, warehouse_id, location_id, month_date)"
                .formatted(schema, table));
        jdbcTemplate.execute("CREATE INDEX warehouse_monthly_summary_idx_site ON %s.%s (company_id, site_id, month_date)"
                .formatted(schema, table));
        jdbcTemplate.execute("CREATE INDEX warehouse_monthly_summary_idx_status ON %s.%s (company_id, status)"
                .formatted(schema, table));

        log.info("Bootstrapped empty table {}.{} as RANGE partitioned table by {}",
                schema, table, partitionColumn);
    }

}
