package com.xdp.inv.batch.core;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DataReaderFactory {

    private final Map<String, DataReader<?>> readers = new ConcurrentHashMap<>();

    @Autowired
    public DataReaderFactory(List<DataReader<?>> readerList) {
        for (DataReader<?> reader : readerList) {
            readers.put(reader.getType(), reader);
        }
    }

    /**
     * Get reader by type
     */
    @SuppressWarnings("unchecked")
    public <T> DataReader<T> getReader(String readerType) {
        DataReader<?> reader = readers.get(readerType);
        if (reader == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.batch_reader_not_found);
        }
        return (DataReader<T>) reader;
    }

    /**
     * Check if reader type exists
     */
    public boolean hasReader(String type) {
        return readers.containsKey(type);
    }

    /**
     * Get all available reader types
     */
    public List<String> getAvailableReaderTypes() {
        return List.copyOf(readers.keySet());
    }
}
