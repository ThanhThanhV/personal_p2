package com.xdp.inv.batch.processor;

import com.xdp.inv.batch.core.AbstractBatchImportProcessor;
import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.batch.dto.ValidationResult;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.generator.CodeGeneratorFactory;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.service.CategoryService;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.lib.utils.SnowflakeId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.annotation.BeforeStep;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.database.ItemPreparedStatementSetter;
import org.springframework.batch.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
public class ItemBatchImportProcessor extends AbstractBatchImportProcessor<ItemImportDataRequest, Item> {

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CodeGeneratorFactory codeGeneratorFactory;

    @Override
    public String getType() {
        return Item.class.getSimpleName().toLowerCase();
    }

    @Override
    public ValidationResult validateData(RequestContext context, List<ItemImportDataRequest> dataList) throws Exception {
        ValidationResult result = new ValidationResult();
        Set<Long> categories = new HashSet<>();
        dataList.forEach(item -> {
            result.incrementTotalValidated();
            if (item.getName() == null || item.getName().trim().isEmpty()) {
                result.addError("itemName", "Item name is required", item.getId());
            }
            if (item.getGoodsTypeId() == null) {
                result.addError("goodsTypeId", "GoodsTypeId is required", item.getId());
            }
            categories.add(item.getGoodsGroupId());
            categories.add(item.getGoodsTypeId());
            categories.add(item.getGoodsOriginId());
            if (result.isValid()) {
                result.incrementValidCount();
            }
        });
                 Map<Long, Category> categoryMap = categoryService.findByIds(context, categories).collect(Collectors.toMap(Category::getId, item->item));
         
         // Pre-generate codes để validate và kiểm tra duplicate
         dataList.forEach(item->{
             if (item.getCode() == null || item.getCode().trim().isEmpty()) {
                 Map<String, Object> params = new ConcurrentHashMap<>();
                 Category type = categoryMap.get(item.getGoodsTypeId());
                 Category group = categoryMap.get(item.getGoodsGroupId());
                 Category origin = categoryMap.get(item.getGoodsOriginId());
                 
                 params.put("type", type);
                 params.put("group", group);
                 params.put("origin", origin);
                 
                 // Generate code với sequence riêng cho mỗi type combination
                 String generatedCode = codeGeneratorFactory.getCode(context, Item.class, params);
                 item.setCode(generatedCode);
                 
                 log.debug("Generated code: {} for type: {}, group: {}, origin: {}", 
                     generatedCode, 
                     type != null ? type.getCode() : "null", 
                     group != null ? group.getCode() : "null", 
                     origin != null ? origin.getCode() : "null");
             }
         });
        return result;
    }


    public List<Item> transformData(RequestContext context, List<ItemImportDataRequest> raws) throws Exception {
        return raws.stream().map(raw -> Item.of(context, raw)).toList();
    }


    @Override
    public BatchResult<Item> processData(RequestContext context, List<ItemImportDataRequest> data, Map<String, Object> parameters) throws Exception {
        // Validate data
        ValidationResult validationResult = validateData(context, data);
        if (!validationResult.isValid()) {
            return BatchResult.<Item>builder()
                    .success(false)
                    .message("Data validation failed")
                    .build();
        }
        // Transform data from ItemImportDataRequest to Item
        List<Item> items = transformData(context, data);
        // Create and execute batch job
        Long batchId = SnowflakeId.getInstance().nextId();
        log.info("Creating batch job with batchId: {}, items count: {}", batchId, items.size());
        Job job = createBatchJob(context, items, batchId);
        log.info("Created job: {}", job.getName());
        // Execute job
        JobExecution jobExecution = jobRepository.createJobExecution(job.getName(), new JobParametersBuilder()
                .addLong("companyId", context.getCompanyId())
                .addString("requester", context.getRequester())
                .addLong("batchId", batchId)
                .toJobParameters());
        log.info("Created JobExecution with ID: {}", jobExecution.getId());
        job.execute(jobExecution);
        log.info("Job execution completed with status: {}", jobExecution.getStatus());
        return BatchResult.<Item>builder()
                .success(true)
                .message("Batch job executed successfully")
                .batchId(batchId)
                .totalProcessed(items.size())
                .build();
    }

    @Override
    protected ItemProcessor<Item, Item> itemProcessor() {
        return item -> {
            // Có thể thêm logic xử lý bổ sung ở đây
            log.debug("Processing item: {}", item.getCode());
            return item;
        };
    }

    @Override
    @StepScope
    public ItemWriter<Item> itemWriter(RequestContext context) {
        log.info("Creating ContextAwareItemWriter for context: {}", context.getCompanyId());
        return new ContextAwareItemWriter(context);
    }

    /**
     * ItemWriter implementation sử dụng JobExecutionContext để lấy RequestContext
     */
    private class ContextAwareItemWriter implements ItemWriter<Item> {
        private StepExecution stepExecution;
        private RequestContext context;

        public ContextAwareItemWriter(RequestContext context) {
            this.context = context;
        }

        @BeforeStep
        public void beforeStep(StepExecution stepExecution) {
            this.stepExecution = stepExecution;
        }

        @Override
        public void write(Chunk<? extends Item> chunk) throws Exception {
            log.info("ContextAwareItemWriter.write called with {} items", chunk.size());

            // Lấy RequestContext từ JobExecutionContext
            if (context == null) {
                log.error("RequestContext is null!");
                throw new IllegalStateException("RequestContext not found in JobExecutionContext");
            }
            log.debug("Using context for company: {}", context.getCompanyId());
            try {
                // Set tenant context
                tenantManager.setCurrentTenant(context.getCompanyId().toString());
                // Create JDBC writer with current tenant datasource
                ItemWriter<Item> jdbcWriter = new JdbcBatchItemWriterBuilder<Item>()
                        .dataSource(tenantManager.getCurrentDataSource())
                        .sql("INSERT INTO inventory.item (id,company_id, code, name, description, goods_type_id, goods_group_id, goods_property_id, " +
                                "goods_origin_id, unit, sku, pricing_method, lead_time, safety_stock, shelf_life, " +
                                "min_on_hand, max_on_hand, status, create_date, create_by,modified_date,update_by) " +
                                "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                        .itemPreparedStatementSetter(new ItemPreparedStatementSetter<Item>() {
                            @Override
                            public void setValues(Item item, java.sql.PreparedStatement ps) throws java.sql.SQLException {
                                ps.setLong(1, item.getId() != null ? item.getId() : 0L);
                                ps.setLong(2, item.getCompanyId() != null ? item.getCompanyId() : 0L);
                                ps.setString(3, item.getCode());
                                ps.setString(4, item.getName());
                                ps.setString(5, item.getDescription());
                                ps.setLong(6, item.getGoodsTypeId() != null ? item.getGoodsTypeId() : 0L);
                                ps.setLong(7, item.getGoodsGroupId() != null ? item.getGoodsGroupId() : 0L);
                                ps.setLong(8, item.getGoodsPropertyId() != null ? item.getGoodsPropertyId() : 0L);
                                ps.setLong(9, item.getGoodsOriginId() != null ? item.getGoodsOriginId() : 0L);
                                ps.setString(10, item.getUnit());
                                ps.setString(11, item.getSku());
                                ps.setString(12, item.getPricingMethod());
                                ps.setInt(13, item.getLeadTime() != null ? item.getLeadTime() : 0);
                                ps.setLong(14, item.getSafetyStock() != null ? item.getSafetyStock() : 0L);
                                ps.setInt(15, item.getShelfLife() != null ? item.getShelfLife() : 0);
                                ps.setInt(16, item.getMinOnHand() != null ? item.getMinOnHand() : 0);
                                ps.setInt(17, item.getMaxOnHand() != null ? item.getMaxOnHand() : 0);
                                ps.setInt(18, item.getStatus() != null ? item.getStatus() : 1);
                                ps.setTimestamp(19, item.getCreateDate() != null ?
                                        new java.sql.Timestamp(item.getCreateDate().getTime()) :
                                        new java.sql.Timestamp(System.currentTimeMillis()));
                                ps.setString(20, item.getCreateBy());
                                ps.setTimestamp(21, item.getModifiedDate() != null ?
                                        new java.sql.Timestamp(item.getModifiedDate().getTime()) :
                                        new java.sql.Timestamp(System.currentTimeMillis()));
                                ps.setString(22, item.getUpdateBy() != null ? item.getUpdateBy() : item.getCreateBy());
                            }
                        })
                        .build();
                jdbcWriter.write(chunk);
                log.debug("Successfully wrote {} items for company: {}", chunk.size(), context.getCompanyId());
            } catch (Exception ex) {
                log.error("Error writing items for company: {}", context.getCompanyId(), ex);
                throw ex;
            }
        }
    }
}
