package com.xdp.inv.config;

import com.xdp.lib.tenant.TenantManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.support.DefaultBatchConfiguration;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;


@Slf4j
@Configuration
@EnableBatchProcessing
public class BatchConfig extends DefaultBatchConfiguration {

    @Autowired
    TenantManager tenantManager;
    
    @Value("${spring.batch.jdbc.schema:public}")
    private String batchSchema;
    
    @Value("${spring.batch.jdbc.table-prefix:batch_inv_}")
    private String tablePrefix;

    @Override
    protected DataSource getDataSource() {
        DataSource dataSource = tenantManager.getDefaultDatasource();
        log.info("Using DataSource for Spring Batch JobRepository: {}", dataSource.getClass().getSimpleName());
        return dataSource;
    }

    @Override
    protected PlatformTransactionManager getTransactionManager() {
        return new org.springframework.jdbc.datasource.DataSourceTransactionManager(getDataSource());
    }

    @Override
    protected String getTablePrefix() {
        log.info("Using table prefix: {}", tablePrefix.toUpperCase());
        return tablePrefix.toUpperCase();
    }

    @EventListener(ContextRefreshedEvent.class)
    public void initializeBatchTables() {
        try {
            // Đợi một chút để TenantManager setup xong
            Thread.sleep(1000);
            
            DataSource dataSource = getDataSource();
            if (dataSource == null) {
                log.warn("DataSource chưa sẵn sàng, bỏ qua khởi tạo batch tables");
                return;
            }
            
            JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
            
            // Tạo schema nếu chưa tồn tại
            try {
                String createSchemaSQL = "CREATE SCHEMA IF NOT EXISTS " + batchSchema;
                jdbcTemplate.execute(createSchemaSQL);
                log.info("Đã tạo/kiểm tra schema batch: {}", batchSchema);
            } catch (Exception e) {
                log.warn("Không thể tạo schema (có thể đã tồn tại): {}", e.getMessage());
            }
            
            // Tạo các bảng Spring Batch nếu chưa tồn tại
            createBatchTablesIfNotExists(jdbcTemplate);
            
        } catch (Exception e) {
            log.error("Lỗi khi khởi tạo batch tables: {}", e.getMessage(), e);
        }
    }
    
    private void createBatchTablesIfNotExists(JdbcTemplate jdbcTemplate) {
        String prefix = batchSchema + "." + tablePrefix.toLowerCase();
        
        try {
            // Kiểm tra xem bảng đã tồn tại chưa
            String checkTableSQL = "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = ? AND table_name = ?";
            Integer count = jdbcTemplate.queryForObject(checkTableSQL, Integer.class, batchSchema, tablePrefix.toLowerCase() + "job_instance");
            
            if (count == 0) {
                log.info("Tạo các bảng Spring Batch trong schema: {} với prefix: {}", batchSchema, tablePrefix);
                
                // Tạo các sequences trước
                createBatchSequences(jdbcTemplate, batchSchema, tablePrefix.toLowerCase());
                
                // Tạo bảng JOB_INSTANCE
                String jobInstanceTable = String.format(
                    "CREATE TABLE %sjob_instance (" +
                    "job_instance_id BIGINT PRIMARY KEY DEFAULT nextval('%s.%sjob_seq'), " +
                    "version BIGINT, " +
                    "job_name VARCHAR(100) NOT NULL, " +
                    "job_key VARCHAR(32) NOT NULL, " +
                    "CONSTRAINT job_inst_un UNIQUE (job_name, job_key)" +
                    ")", prefix, batchSchema, tablePrefix.toLowerCase());
                jdbcTemplate.execute(jobInstanceTable);
                
                // Tạo bảng JOB_EXECUTION
                String jobExecutionTable = String.format(
                    "CREATE TABLE %sjob_execution (" +
                    "job_execution_id BIGINT PRIMARY KEY DEFAULT nextval('%s.%sjob_execution_seq'), " +
                    "version BIGINT, " +
                    "job_instance_id BIGINT NOT NULL, " +
                    "create_time TIMESTAMP NOT NULL, " +
                    "start_time TIMESTAMP DEFAULT NULL, " +
                    "end_time TIMESTAMP DEFAULT NULL, " +
                    "status VARCHAR(10), " +
                    "exit_code VARCHAR(2500), " +
                    "exit_message VARCHAR(2500), " +
                    "last_updated TIMESTAMP, " +
                    "CONSTRAINT job_exec_fk FOREIGN KEY (job_instance_id) REFERENCES %sjob_instance(job_instance_id)" +
                    ")", prefix, batchSchema, tablePrefix.toLowerCase(), prefix);
                jdbcTemplate.execute(jobExecutionTable);
                
                // Tạo bảng JOB_EXECUTION_PARAMS
                String jobExecutionParamsTable = String.format(
                    "CREATE TABLE %sjob_execution_params (" +
                    "job_execution_id BIGINT NOT NULL, " +
                    "parameter_name VARCHAR(100) NOT NULL, " +
                    "parameter_type VARCHAR(100) NOT NULL, " +
                    "parameter_value VARCHAR(2500), " +
                    "identifying CHAR(1) NOT NULL, " +
                    "CONSTRAINT job_exec_params_fk FOREIGN KEY (job_execution_id) REFERENCES %sjob_execution(job_execution_id)" +
                    ")", prefix, prefix);
                jdbcTemplate.execute(jobExecutionParamsTable);
                
                // Tạo bảng STEP_EXECUTION
                String stepExecutionTable = String.format(
                    "CREATE TABLE %sstep_execution (" +
                    "step_execution_id BIGINT PRIMARY KEY DEFAULT nextval('%s.%sstep_execution_seq'), " +
                    "version BIGINT NOT NULL, " +
                    "step_name VARCHAR(100) NOT NULL, " +
                    "job_execution_id BIGINT NOT NULL, " +
                    "create_time TIMESTAMP NOT NULL, " +
                    "start_time TIMESTAMP DEFAULT NULL, " +
                    "end_time TIMESTAMP DEFAULT NULL, " +
                    "status VARCHAR(10), " +
                    "commit_count BIGINT, " +
                    "read_count BIGINT, " +
                    "filter_count BIGINT, " +
                    "write_count BIGINT, " +
                    "read_skip_count BIGINT, " +
                    "write_skip_count BIGINT, " +
                    "process_skip_count BIGINT, " +
                    "rollback_count BIGINT, " +
                    "exit_code VARCHAR(2500), " +
                    "exit_message VARCHAR(2500), " +
                    "last_updated TIMESTAMP, " +
                    "CONSTRAINT job_exec_step_fk FOREIGN KEY (job_execution_id) REFERENCES %sjob_execution(job_execution_id)" +
                    ")", prefix, batchSchema, tablePrefix.toLowerCase(), prefix);
                jdbcTemplate.execute(stepExecutionTable);
                
                // Tạo bảng JOB_EXECUTION_CONTEXT
                String jobExecutionContextTable = String.format(
                    "CREATE TABLE %sjob_execution_context (" +
                    "job_execution_id BIGINT PRIMARY KEY, " +
                    "short_context VARCHAR(2500) NOT NULL, " +
                    "serialized_context TEXT, " +
                    "CONSTRAINT job_exec_ctx_fk FOREIGN KEY (job_execution_id) REFERENCES %sjob_execution(job_execution_id)" +
                    ")", prefix, prefix);
                jdbcTemplate.execute(jobExecutionContextTable);
                
                // Tạo bảng STEP_EXECUTION_CONTEXT
                String stepExecutionContextTable = String.format(
                    "CREATE TABLE %sstep_execution_context (" +
                    "step_execution_id BIGINT PRIMARY KEY, " +
                    "short_context VARCHAR(2500) NOT NULL, " +
                    "serialized_context TEXT, " +
                    "CONSTRAINT step_exec_ctx_fk FOREIGN KEY (step_execution_id) REFERENCES %sstep_execution(step_execution_id)" +
                    ")", prefix, prefix);
                jdbcTemplate.execute(stepExecutionContextTable);
                
                log.info("Đã tạo thành công {} bảng và sequences Spring Batch với prefix: {}", 6, prefix);
            } else {
                log.info("Các bảng Spring Batch đã tồn tại trong schema: {} với prefix: {}", batchSchema, tablePrefix);
            }
        } catch (Exception e) {
            log.error("Lỗi khi tạo bảng Spring Batch: {}", e.getMessage(), e);
        }
    }
    
    private void createBatchSequences(JdbcTemplate jdbcTemplate, String schema, String prefix) {
        try {
            // Tạo sequence cho job_instance_id
            String jobInstanceSeqSQL = String.format(
                "CREATE SEQUENCE IF NOT EXISTS %s.%sjob_seq START WITH 1 INCREMENT BY 1", 
                schema, prefix);
            jdbcTemplate.execute(jobInstanceSeqSQL);
            
            // Tạo sequence cho job_execution_id  
            String jobExecutionSeqSQL = String.format(
                "CREATE SEQUENCE IF NOT EXISTS %s.%sjob_execution_seq START WITH 1 INCREMENT BY 1", 
                schema, prefix);
            jdbcTemplate.execute(jobExecutionSeqSQL);
            
            // Tạo sequence cho step_execution_id
            String stepExecutionSeqSQL = String.format(
                "CREATE SEQUENCE IF NOT EXISTS %s.%sstep_execution_seq START WITH 1 INCREMENT BY 1", 
                schema, prefix);
            jdbcTemplate.execute(stepExecutionSeqSQL);
            
            log.info("Đã tạo thành công các sequences cho Spring Batch trong schema: {}", schema);
        } catch (Exception e) {
            log.error("Lỗi khi tạo sequences Spring Batch: {}", e.getMessage(), e);
        }
    }
}

