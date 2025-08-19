package com.xdp.inv.batch;


import com.xdp.inv.batch.core.DataReader;
import com.xdp.inv.batch.core.DataReaderFactory;
import com.xdp.inv.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
public class DataReadingService {

    @Autowired
    private DataReaderFactory dataReaderFactory;

    public <T> List<T> readFromList(RequestContext context, List<T> raws) throws Exception {
        if (raws == null || raws.isEmpty()) {
            log.warn("Data list is null or empty for company: {}", context.getCompanyId());
            return List.of();
        }
        log.info("Reading from list: {} items for company: {}", raws.size(), context.getCompanyId());

        DataReader<T> reader = dataReaderFactory.getReader("DATA_LIST");
        reader.validateSource(context, raws);
        return reader.readData(context, raws);
    }

}
