package com.xdp.inv.batch;


import com.xdp.inv.batch.core.BatchImportProcessor;
import com.xdp.inv.batch.core.BatchProcessorFactory;
import com.xdp.inv.batch.core.BatchProgressListener;
import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;


@Slf4j
@Service
public class BatchImportService {

    @Autowired
    private BatchProcessorFactory processorFactory;

    @Autowired
    private BatchProgressListener progressListener;


    @Autowired
    @Qualifier("virtualThreadExecutor")
    private Executor virtualThreadExecutor;
    // Configuration constants
    private static final int DEFAULT_TIMEOUT_SECONDS = 600;
    private static final int DEFAULT_MAX_CONCURRENT_JOBS = 10;

    public <T, R> BatchResult<R> importFromList(RequestContext context, Class<?> entityClass, List<T> dataList, Map<String,Object> params) throws Exception {
        log.info("Starting list import with processor: {} with {} items for company: {}",
                ApplicationConstants.ReaderType.list, dataList != null ? dataList.size() : 0, context.getCompanyId());
        BatchImportProcessor<T, R> processor = processorFactory.getProcessor(entityClass.getSimpleName());
        if (processor == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.batch_processor_not_found);
        }
        return processor.processData(context, dataList,params);
    }


}
