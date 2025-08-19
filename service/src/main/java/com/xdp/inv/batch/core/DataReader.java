package com.xdp.inv.batch.core;

import com.xdp.inv.dto.RequestContext;

import java.util.List;

/**
 * Simplified DataReader interface for reading data from different sources
 */
public interface DataReader<T> {

    List<T> readData(RequestContext context, List<T> parameters) throws Exception;

    void validateSource(RequestContext context, List<T> parameters) throws Exception;

    String getType();
}
