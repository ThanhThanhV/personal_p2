package com.xdp.inv.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.BusinessState;
import com.xdp.lib.utils.Constants;
import lombok.Getter;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

public class ApplicationConstants extends Constants {

    public static Integer TASK_INIT = 0;
    public static Integer TASK_IN_PROCESS = 1;
    public static Integer TASK_COMPLETED = 2;
    public static Integer TASK_CANCEL = 3;

    public static final Integer STATUS_PENDING = 2;
    public static final Integer STATUS_APPROVED = 1;
    public static final Integer STATUS_REJECTED = 3;
    public static final Integer STATUS_CANCELLED = 4;
    public static final Integer STATUS_NEW = 5;

    public static final String TASK_REFERENCE_KEY = "references";

    @Getter
    public enum DependencyType {
        FS("0"), // Finish-to-Start
        SS("1"), // Start-to-Start
        FF("2"), // Finish-to-Finish
        SF("3");  // Start-to-Finish
        final String key;
        private static final Map<String, DependencyType> mapper = Arrays.stream(values()).collect(Collectors.toMap(DependencyType::getKey, type -> type));

        DependencyType(String key) {
            this.key = key;
        }

        public static DependencyType getByKey(String key) {
            DependencyType type = mapper.get(key);
            if (type == null) {
                throw new BusinessException("Invalid dependency type key: " + key);
            }
            return type;
        }
    }

    public enum TaskTarget {
        ESTIMATED_TIME, REMAINING_TIME
    }

    public static final String FIELD_KEY_DELIMITER = "#";

    public enum TaskEvent {
        CHANGE_INVOLVES, WORK_LOG, CHANGE_STATE, UPDATE, CREATE, DELETE, COMPLETE, REOPEN, ASSIGN, UNASSIGN, ADD_COMMENT, DELETE_COMMENT, DEADLINE, PERCENT
    }

    public enum SLA {
        complete, feedback, effort, plan
    }

    public enum TaskType {
        TASK, TICKET, CHANGE, PROBLEM
    }

    public enum ValueMethod {
        FIFO, LIFO, DATE, AVG
    }

    public enum TransactionType {
        in, out, transfer
    }

    public enum ScheduleType {
        ONCE, DAILY, WEEKLY, MONTHLY, YEARLY
    }

    public enum AssignmentType {
        ROUND_ROBIN, RANDOM, FIXED, LOAD_BALANCED
    }

    public enum TimeGroupType {
        company,
        org,
        team,
        project,
        employee
    }

    public enum TagColor {

    }

    public enum TicketType {
        TICKET,
        PROBLEM,
        CHANGE,
        TASK
    }

    public enum EntityRequestOrder {
        WORK_LOG
    }

    public enum RefAppType {
        PROJECT,
        PHASE,
        WPK,
        ORG
    }

    public enum ConfigType {
        state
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
        event_not_found("4001", "event_not_found", "event_not_found"),
        calculator_method_not_found("4002", "calculator_method_not_found", "calculator_method_not_found"),
        category_type_required("4003", "category_type_required", "category_type_required"),
        category_code_required("4004", "category_code_required", "category_code_required"),
        category_type_code_exits("4005", "category_type_code_exits", "category_type_code_exits"),

        // Site validation codes
        site_code_exists("4010", "site_code_exists", "site_code_exists"),
        site_code_required("4011", "site_code_required", "site_code_required"),
        site_name_required("4012", "site_name_required", "site_name_required"),

        // Warehouse validation codes
        warehouse_code_exists("4020", "warehouse_code_exists", "warehouse_code_exists"),
        warehouse_code_required("4021", "warehouse_code_required", "warehouse_code_required"),
        warehouse_name_required("4022", "warehouse_name_required", "warehouse_name_required"),
        warehouse_site_required("4023", "warehouse_site_required", "warehouse_site_required"),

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


        batch_insert_error("4067", "batch_insert_error", "batch_insert_error"),
        batch_insert_rollback("4068", "batch_insert_rollback", "batch_insert_rollback"),
        batch_insert_custom_size_error("4069", "batch_insert_custom_size_error", "batch_insert_custom_size_error"),

        // Additional warehouse validation codes
        warehouse_type_required("4024", "warehouse_type_required", "warehouse_type_required"),
        warehouse_invalid_child_type("4025", "warehouse_invalid_child_type", "warehouse_invalid_child_type"),
        warehouse_bin_no_children("4026", "warehouse_bin_no_children", "warehouse_bin_no_children"),
        warehouse_invalid_type("4027", "warehouse_invalid_type", "warehouse_invalid_type"),
        warehouse_dimension_unit_required("4028", "warehouse_dimension_unit_required", "warehouse_dimension_unit_required"),
        warehouse_weight_unit_required("4029", "warehouse_weight_unit_required", "warehouse_weight_unit_required"),
        warehouse_volume_unit_required("4030", "warehouse_volume_unit_required", "warehouse_volume_unit_required");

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