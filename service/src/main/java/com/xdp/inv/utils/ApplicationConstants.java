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
        CHANGE_INVOLVES, WORK_LOG, CHANGE_STATE, UPDATE, CREATE, DELETE, COMPLETE, REOPEN, ASSIGN, UNASSIGN, ADD_COMMENT, DELETE_COMMENT, DEADLINE,PERCENT
    }

    public enum SLA {
        complete, feedback, effort, plan
    }

    public enum TaskType {
        TASK, TICKET, CHANGE, PROBLEM
    }

    public enum ValueMethod{
        FIFO,LIFO, DATE, AVG
    }

    public enum TransactionType{
        in,out,transfer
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
        event_not_found("4001", "event_not_found", "Event not found"),
        calculator_method_not_found("4002", "calculator_method_not_found", "Calculator method not found"),
        category_type_required("4003", "category_type_required", "Category type is required"),
        category_code_required("4004", "category_code_required", "Category code is required"),
        category_type_code_exits("4005", "category_type_code_exits", "Category with this type and code already exists"),

        // Site validation codes
        site_code_exists("4010", "site_code_exists", "Site with this code already exists"),
        site_code_required("4011", "site_code_required", "Site code is required"),
        site_name_required("4012", "site_name_required", "Site name is required"),

        // Warehouse validation codes
        warehouse_code_exists("4020", "warehouse_code_exists", "Warehouse with this code already exists"),
        warehouse_code_required("4021", "warehouse_code_required", "Warehouse code is required"),
        warehouse_name_required("4022", "warehouse_name_required", "Warehouse name is required"),
        warehouse_site_required("4023", "warehouse_site_required", "Warehouse site is required"),

        // Transaction Type validation codes
        transaction_type_code_exists("4030", "transaction_type_code_exists", "Transaction type with this code already exists"),
        transaction_type_code_required("4031", "transaction_type_code_required", "Transaction type code is required"),
        transaction_type_name_required("4032", "transaction_type_name_required", "Transaction type name is required"),
        transaction_type_module_required("4033", "transaction_type_module_required", "Transaction type module is required"),
        transaction_type_direction_required("4034", "transaction_type_direction_required", "Transaction type direction is required"),

        // Item validation codes
        item_code_exists("4040", "item_code_exists", "Item with this code already exists"),
        item_code_required("4041", "item_code_required", "Item code is required"),
        item_name_required("4042", "item_name_required", "Item name is required"),
        item_category_required("4043", "item_category_required", "Item category is required"),
        item_unit_required("4044", "item_unit_required", "Item unit is required"),
        
        // Additional warehouse validation codes
        warehouse_type_required("4024", "warehouse_type_required", "Warehouse type is required"),
        warehouse_invalid_child_type("4025", "warehouse_invalid_child_type", "Invalid child warehouse type for the given parent type"),
        warehouse_bin_no_children("4026", "warehouse_bin_no_children", "Bin type warehouse cannot have children"),
        warehouse_invalid_type("4027", "warehouse_invalid_type", "Invalid warehouse type"),
        warehouse_dimension_unit_required("4028", "warehouse_dimension_unit_required", "Dimension unit is required when dimensions are specified"),
        warehouse_weight_unit_required("4029", "warehouse_weight_unit_required", "Weight unit is required when max weight is specified"),
        warehouse_volume_unit_required("4030", "warehouse_volume_unit_required", "Volume unit is required when max volume is specified");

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