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

        for (ApplicationConstants.PartitionTable partitionTable : ApplicationConstants.PartitionTable.values()) {
            createPartition(
                    dbSchema,
                    partitionTable.getTable(),
                    partitionTable.getPartitionColumn(),
                    currentMonth
            );
        }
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

        ensurePartitioned(schema, table, partitionColumn);

        if (partitionExists(schema, table, partitionName)) {
            log.info(
                    "Partition already exists table={}, partition={}",
                    table,
                    partitionName
            );
            return;
        }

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

        log.info(
                "Created partition table={}, column={}, partition={}, from={}, to={}",
                table,
                partitionColumn,
                partitionName,
                month,
                nextMonth
        );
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
            throw new IllegalStateException(
                    "Table %s.%s is not a partitioned table"
                            .formatted(schema, table),
                    e
            );
        }

        if (partKey == null || !partKey.contains(partitionColumn)) {
            throw new IllegalStateException(
                    "Table %s.%s is not partitioned by column %s, actual partition key: %s"
                            .formatted(schema, table, partitionColumn, partKey)
            );
        }
    }

}