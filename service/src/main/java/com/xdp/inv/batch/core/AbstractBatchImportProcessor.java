package com.xdp.inv.batch.core;

import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.support.ListItemReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Map;

/**
 * Abstract base class for batch import processors implementing Template Method pattern.
 * Provides common workflow and delegates data source handling to readers.
 * Now uses DataReaderFactory instead of DataSourceStrategyFactory.
 */
@Slf4j
public abstract class AbstractBatchImportProcessor<T, R> implements BatchImportProcessor<T, R> {

    @Autowired
    protected DataReaderFactory dataReaderFactory;

    @Autowired
    protected TenantManager tenantManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    protected BatchExecutionContextManager contextManager;

    @Autowired
    protected JobRepository jobRepository;

    @Override
    public BatchResult<R> processFromList(RequestContext context, List<T> data, Map<String, Object> parameters) throws Exception {
        log.info("Processing list import for processor: {}, items: {}", getType(), data.size());
        // Get appropriate data reader
        DataReader<T> reader = dataReaderFactory.getReader(ApplicationConstants.ReaderType.list.name());
        reader.validateSource(context, data);
        // Process data
        return processData(context, data, parameters);
    }


    protected Job createBatchJob(RequestContext context, List<R> data, Long batchId) throws Exception {

        return new JobBuilder("job_" + batchId, jobRepository)
                .start(importStep(context, data))
                .listener(contextManager) // Add context manager as job listener
                .build();
    }

    protected Step importStep(RequestContext context, List<R> data) {
        return new StepBuilder("itemImportStep", jobRepository)
                .<R, R>chunk(100, transactionManager)
                .reader(itemReader(data))
                .processor(itemProcessor())
                .writer(itemWriter())
                .listener(contextManager) // Add context manager as step listener
                .build();
    }

    @StepScope
    protected ItemReader<R> itemReader(List<R> data) {
        return new ListItemReader<R>(data);
    }

    @StepScope
    protected abstract ItemProcessor<R, R> itemProcessor();

    @StepScope
    public abstract ItemWriter<R> itemWriter();
}
