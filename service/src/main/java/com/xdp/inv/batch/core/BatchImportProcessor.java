package com.xdp.inv.batch.core;

import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.batch.dto.ValidationResult;
import com.xdp.inv.dto.RequestContext;

import java.util.List;
import java.util.Map;

public interface BatchImportProcessor<T, R> {
    String getType();

    List<R> transformData(RequestContext context, List<T> sourceData) throws Exception;
    BatchResult<R> processFromList(RequestContext context, List<T> dataList, Map<String, Object> parameters) throws Exception;
    ValidationResult validateData(RequestContext context, List<T> dataList) throws Exception;

    BatchResult<R> processData(RequestContext context, List<T> data, Map<String, Object> parameters) throws Exception;

}
