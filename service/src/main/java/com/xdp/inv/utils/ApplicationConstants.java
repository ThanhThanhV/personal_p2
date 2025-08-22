package com.xdp.inv.utils;

import com.xdp.lib.utils.BusinessState;
import com.xdp.lib.utils.Constants;
import lombok.Getter;

public class ApplicationConstants extends Constants {

    public static final Integer APPROVED = 1;
    public static final Integer PENDING = 2;
    public static final Integer REJECTED = 3;
    public static final Integer CANCELED = 4;
    public static final Integer INIT = 5;

    public enum ReaderType{
        excel,rest,list
    }

    public enum SequencePolicy{
        common,per_object
    }

    public enum SequenceReset{
        daily,none,over_max_sequence
    }


    public enum CodeGenerateEntity{
        Item, Lot, LotTransaction, Header,Statistic
    }

    @Getter
    public enum KeyMapper {
        id("id"), code("code"), states("states"), isInit("isInit"), isComplete("isComplete"), to("to"), subject("subject"), content("content"), title("title"),
        from("from"), cid("cid"), application("application"), refId("refId"), refType("refType"), web("web"), email("email"), status("status"), type("type"),
        startDate("startDate"), endDate("endDate"), parentCode("parentCode"), data("data"), name("name"), parentId("parentId"), description("description"), keyword("keyword"),
        rootId("rootId"), task("task"), log("log"), info("info"), projectCode("projectCode"), message("message"), totalEffort("totalEffort"), percentComplete("percentComplete"),
        startTime("startTime"), endTime("endTime"), effort("effort"), percent("percent"), parent("parent"), week("week");

        final String key;

        KeyMapper(String key) {
            this.key = key;
        }
    }

    @Getter
    public enum ValidationCode implements BusinessState {
        import_error("3000", "import_error", "import_error"),
        event_not_found("4001", "event_not_found", "event_not_found"),
        calculator_method_not_found("4002", "calculator_method_not_found", "calculator_method_not_found"),
        category_type_required("4003", "category_type_required", "category_type_required"),
        category_code_required("4004", "category_code_required", "category_code_required"),
        category_type_code_exits("4005", "category_type_code_exits", "category_type_code_exits"),
        category_name_required("4006", "category_name_required", "category_name_required"),
        category_not_exist_required("4007", "category_not_exist_required", "category_not_exist_required"),

        // Site validation codes
        site_code_exists("4010", "site_code_exists", "site_code_exists"),
        site_code_required("4011", "site_code_required", "site_code_required"),
        site_name_required("4012", "site_name_required", "site_name_required"),

        // Warehouse validation codes
        warehouse_not_in_site("4018", "warehouse_not_in_site", "warehouse_not_in_site"),
        warehouse_not_found_or_inactive("4019", "warehouse_not_found_or_inactive", "warehouse_not_found_or_inactive"),
        warehouse_code_exists("4020", "warehouse_code_exists", "warehouse_code_exists"),
        warehouse_code_required("4021", "warehouse_code_required", "warehouse_code_required"),
        warehouse_name_required("4022", "warehouse_name_required", "warehouse_name_required"),
        warehouse_site_required("4023", "warehouse_site_required", "warehouse_site_required"),
        // Additional warehouse validation codes
        warehouse_type_required("4024", "warehouse_type_required", "warehouse_type_required"),
        warehouse_invalid_child_type("4025", "warehouse_invalid_child_type", "warehouse_invalid_child_type"),
        warehouse_bin_no_children("4026", "warehouse_bin_no_children", "warehouse_bin_no_children"),
        warehouse_invalid_type("4027", "warehouse_invalid_type", "warehouse_invalid_type"),
        warehouse_dimension_unit_required("4028", "warehouse_dimension_unit_required", "warehouse_dimension_unit_required"),
        warehouse_weight_unit_required("4029", "warehouse_weight_unit_required", "warehouse_weight_unit_required"),
        // Transaction Type validation codes
        transaction_type_code_exists("4030", "transaction_type_code_exists", "transaction_type_code_exists"),
        transaction_type_code_required("4031", "transaction_type_code_required", "transaction_type_code_required"),
        transaction_type_name_required("4032", "transaction_type_name_required", "transaction_type_name_required"),
        transaction_type_module_required("4033", "transaction_type_module_required", "transaction_type_module_required"),
        transaction_type_direction_required("4034", "transaction_type_direction_required", "transaction_type_direction_required"),

        // Item validation codes
        item_code_exists("4040", "item_code_exists", "item_code_exists"),
        item_code_required("4041", "item_code_required", "item_code_required"),
        item_name_required("4042", "item_name_required", "item_name_required"),
        item_category_required("4043", "item_category_required", "item_category_required"),
        item_unit_required("4044", "item_unit_required", "item_unit_required"),
        item_code_invalid("4045", "item_code_invalid", "item_code_invalid"),
        item_goods_type_required("4046", "item_goods_type_required", "item_goods_type_required"),
        item_goods_group_required("4047", "item_goods_type_required", "item_goods_type_required"),
        item_price_method_required("4048", "item_goods_type_required", "item_goods_type_required"),
        item_not_found_or_inactive("4049", "item_not_found_or_inactive", "item_not_found_or_inactive"),

        // InvHeader validation codes
        inv_header_code_exists("4050", "inv_header_code_exists", "inv_header_code_exists"),
        inv_header_code_required("4051", "inv_header_code_required", "inv_header_code_required"),
        inv_header_trans_date_required("4052", "inv_header_trans_date_required", "inv_header_trans_date_required"),
        inv_header_from_site_required("4053", "inv_header_from_site_required", "inv_header_from_site_required"),
        inv_header_to_site_required("4054", "inv_header_to_site_required", "inv_header_to_site_required"),
        inv_header_warehouse_site_mismatch("4055", "inv_header_warehouse_site_mismatch", "inv_header_warehouse_site_mismatch"),
        inv_header_same_warehouse("4056", "inv_header_same_warehouse", "inv_header_same_warehouse"),
        inv_header_site_required("4057", "inv_header_site_required", "inv_header_site_required"),
        inv_header_warehouse_required("4058", "inv_header_warehouse_required", "inv_header_warehouse_required"),
        inv_header_from_warehouse_site_required("4059", "inv_header_from_warehouse_site_required", "inv_header_from_warehouse_site_required"),
        inv_header_to_warehouse_site_required("4060", "inv_header_to_warehouse_site_required", "inv_header_to_warehouse_site_required"),
        // ItemTransaction validation codes
        item_transaction_inv_header_required("4061", "item_transaction_inv_header_required", "item_transaction_inv_header_required"),
        item_transaction_item_id_required("4062", "item_transaction_item_id_required", "item_transaction_item_id_required"),
        item_transaction_quantity_required("4063", "item_transaction_quantity_required", "item_transaction_quantity_required"),
        item_transaction_unit_required("4064", "item_transaction_unit_required", "item_transaction_unit_required"),
        item_transaction_unit_cost_required("4065", "item_transaction_unit_cost_required", "item_transaction_unit_cost_required"),
        item_transaction_list_empty("4066", "item_transaction_list_empty", "item_transaction_list_empty"),

        // Batch validation codes
        batch_processor_not_found("4071", "batch_processor_not_found", "batch_processor_not_found"),
        batch_reader_not_found("4072", "batch_reader_not_found", "batch_reader_not_found"),
        batch_source_type_unknown("4073", "batch_source_type_unknown", "batch_source_type_unknown"),
        batch_request_context_required("4074", "batch_request_context_required", "batch_request_context_required"),
        batch_request_context_invalid("4075", "batch_request_context_invalid", "batch_request_context_invalid"),
        batch_company_id_required("4076", "batch_company_id_required", "batch_company_id_required"),
        batch_requester_required("4077", "batch_requester_required", "batch_requester_required"),
        batch_data_list_null("4078", "batch_data_list_null", "batch_data_list_null"),
        batch_data_list_empty("4079", "batch_data_list_empty", "batch_data_list_empty"),
        batch_data_list_size_exceeded("4080", "batch_data_list_size_exceeded", "batch_data_list_size_exceeded"),
        batch_data_item_null("4081", "batch_data_item_null", "batch_data_item_null"),
        batch_file_path_required("4082", "batch_file_path_required", "batch_file_path_required"),
        batch_file_not_exists("4083", "batch_file_not_exists", "batch_file_not_exists"),
        batch_file_not_readable("4084", "batch_file_not_readable", "batch_file_not_readable"),
        batch_file_empty("4085", "batch_file_empty", "batch_file_empty"),
        batch_api_url_empty("4086", "batch_api_url_empty", "batch_api_url_empty"),
        batch_api_url_invalid("4087", "batch_api_url_invalid", "batch_api_url_invalid"),
        batch_requests_empty("4088", "batch_requests_empty", "batch_requests_empty"),
        batch_ids_empty("4089", "batch_ids_empty", "batch_ids_empty"),
        batch_ids_not_found("4090", "batch_ids_not_found", "batch_ids_not_found"),
        batch_generator_not_found("4091", "batch_generator_not_found", "batch_generator_not_found"),
        batch_disruptor_not_found("4092", "batch_disruptor_not_found", "batch_disruptor_not_found"),
        batch_event_type_not_registered("4093", "batch_event_type_not_registered", "batch_event_type_not_registered"),
        // Batch processing validation codes
        batch_processor_type_required("4100", "batch_processor_type_required", "batch_processor_type_required"),
        batch_unsupported_processor_type("4101", "batch_unsupported_processor_type", "batch_unsupported_processor_type"),
        batch_source_type_required("4102", "batch_source_type_required", "batch_source_type_required"),
        batch_unsupported_source_type("4103", "batch_unsupported_source_type", "batch_unsupported_source_type"),
        batch_parameters_required("4104", "batch_parameters_required", "batch_parameters_required"),
        batch_cannot_detect_source_type("4105", "batch_cannot_detect_source_type", "batch_cannot_detect_source_type"),
        batch_invalid_data_source("4106", "batch_invalid_data_source", "batch_invalid_data_source"),
        batch_invalid_api_url("4107", "batch_invalid_api_url", "batch_invalid_api_url"),
        batch_invalid_api_key("4108", "batch_invalid_api_key", "batch_invalid_api_key"),
        batch_empty_data_source("4109", "batch_empty_data_source", "batch_empty_data_source"),
        batch_external_api_error("4110", "batch_external_api_error", "batch_external_api_error"),
        batch_file_not_found("4111", "batch_file_not_found", "batch_file_not_found"),
        batch_invalid_file_format("4112", "batch_invalid_file_format", "batch_invalid_file_format"),
        batch_sheet_not_found("4113", "batch_sheet_not_found", "batch_sheet_not_found"),
        batch_header_row_not_found("4114", "batch_header_row_not_found", "batch_header_row_not_found"),
        batch_file_read_error("4115", "batch_file_read_error", "batch_file_read_error"),
        batch_api_read_error("4116", "batch_api_read_error", "batch_api_read_error"),
        batch_empty_file("4117", "batch_empty_file", "batch_empty_file"),
        // Lot validation codes
        lot_inv_header_not_found("4070", "lot_inv_header_not_found", "lot_inv_header_not_found"),
        lot_item_not_found("4071", "lot_item_not_found", "lot_item_not_found"),
        lot_item_transaction_empty("4072", "lot_item_transaction_empty", "lot_item_transaction_empty"),
        lot_creation_failed("4073", "lot_creation_failed", "lot_creation_failed"),
        lot_invalid_shelf_life("4074", "lot_invalid_shelf_life", "lot_invalid_shelf_life"),
        lot_invalid_code_pattern("4075", "lot_invalid_code_pattern", "lot_invalid_code_pattern"),
        lot_pattern_missing_sequence("4076", "lot_pattern_missing_sequence", "lot_pattern_missing_sequence"),
        lot_pattern_invalid_chars("4077", "lot_pattern_invalid_chars", "lot_pattern_invalid_chars"),

        // Code Generator validation codes
        code_generator_not_found("4080", "code_generator_not_found", "code_generator_not_found"),
        code_generator_already_exists("4081", "code_generator_already_exists", "code_generator_already_exists"),


        header_approve_not_create_lot("4091", "header_approve_not_create_lot", "header_approve_not_create_lot"),
        type_required("4092", "type_required", "type_required"),
        workflow_code_required("4093", "workflow_code_required", "workflow_code_required"),
        entity_required("4094", "entity_required", "entity_required"),
        config_duplicate("4095", "config_duplicate", "config_duplicate"),
        not_found_config_workflow("4096", "not_found_config_workflow", "not_found_config_workflow"),
        inv_header_not_init("4097", "inv_header_not_init", "inv_header_not_init"),
        invalid_request("4098", "inv_header_not_init", "invalid_request"),
        inv_header_not_pending("4099", "inv_header_not_pending", "inv_header_not_pending"),
        ;


        String code;
        String title;
        String msg;

        ValidationCode(String code, String title, String msg) {
            this.code = code;
            this.msg = msg;
            this.title = title;
        }

        ValidationCode(String msg) {
            this.msg = msg;
        }
    }
}