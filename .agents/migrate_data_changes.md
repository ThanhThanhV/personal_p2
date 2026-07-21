# PO to Warehouse (INV) GR Voucher Data Migration & Verification (Final Reference Architecture)

This document summarizes the final batch-processing implementation for bulk checking and syncing of Goods Receipt (GR) vouchers from PO to Warehouse.

---

## 📂 Implementation Directory (`migrate_data`)

All components are encapsulated within the package `com.xdp.inv.migrate`:
- Package location: [migrate](file:///D:/Source_Code/xdp-v2/scm/scm-inv-service/service/src/main/java/com/xdp/inv/migrate)

---

## 🛠️ Created and Modified Components

### 1. SCM-PO Modifications
- **JPA Entity `GrHeader`**: Added a boolean column `is_synced` (default `false`) with Lombok `@Builder.Default` to prevent compiler warnings. Initialized to `false` when creating a new record.
  - File: [GrHeader.java](file:///D:/Source_Code/xdp-v2/scm/scm-po-service/service/src/main/java/com/xdp/po/model/GrHeader.java)
- **DTO `GrHeaderDTO`**: Added the `isSynced` field.
  - File: [GrHeaderDTO.java](file:///D:/Source_Code/xdp-v2/scm/scm-po-service/service/src/main/java/com/xdp/po/dto/GrHeaderDTO.java)
- **Search DTOs (`ReportSearch`, `HistoryOrderReportSearch`)**: Added `@EqualsAndHashCode(callSuper = true)` annotations, fully resolving all inheritance compiler warnings.
  - Files: [ReportSearch.java](file:///D:/Source_Code/xdp-v2/scm/scm-po-service/service/src/main/java/com/xdp/po/dto/search/ReportSearch.java) | [HistoryOrderReportSearch.java](file:///D:/Source_Code/xdp-v2/scm/scm-po-service/service/src/main/java/com/xdp/po/dto/search/HistoryOrderReportSearch.java)

### 2. SCM-INV Additions (Batch-Optimized, Modular & Warning-Free)
- **Migration & Verification Orchestrator Service**: Manages checking and bulk-processing of 20,000+ data rows entirely in memory using Spring JDBC batch templates.
  - File: [MigrateDataService.java](file:///D:/Source_Code/xdp-v2/scm/scm-inv-service/service/src/main/java/com/xdp/inv/migrate/MigrateDataService.java)
  - **Key Operations**:
    - **No Value Rounding**: Kept exact double precision values for all calculated and converted quantities (`lotAvailableInPoUnit`, `lotUsedInPoUnit`) by removing the rounding logic completely.
    - **JSON Request Body & List Queries**: Refactored API endpoints to accept a JSON body (`Map<String, Object>`) rather than separate query parameters. This allows users to pass a list of voucher codes (`codes` or `grHeaderCodes`) to check or sync, fallbacking to all unsynced ones if omitted.
    - **PO vs Warehouse Quantity Comparison & Inverse Unit Conversion**:
      - Computes the conversion rate dynamically: `conversionRate = syncedQuantity / poQuantity`.
      - Computes the current remaining and used quantities **in the original PO units** (e.g. converting pieces back to boxes) using:
        - `lotAvailableInPoUnit = lotAvailableQty / conversionRate` (exact double precision).
        - `lotUsedInPoUnit = lotUsedQty / conversionRate` (exact double precision).
      - Returns `poQuantity`, `poUnit`, `syncedQuantity`, `syncedUnit`, `lotAvailableInPoUnit`, and `lotUsedInPoUnit` for side-by-side comparison.
    - **Upgraded Check Validation & Warning Status**: Vouchers already in the warehouse database are returned with a status of **`warning`** (instead of `skipped`) during check operations to clearly notify the user. When checking a specific code list, the system queries the PO database ignoring the `is_synced` filter so that already synced vouchers can still be examined.
    - **Usage Verification Check (`showUsed`)**: When the `showUsed` flag is passed as `true`, the check API queries the database to compare the original synced quantities with current stock records.
      - Resolves and fetches `inv_header` and `inv_transaction`.
      - Inspects the corresponding **`lot_master`** (`available` vs `quantity`) to see if the lot was used and how much remains.
      - Inspects **`item_warehouse`** and **`item_site`** states to return current warehouse/site availability and on-hand figures.
    - **NPE Safe Boxing/Unboxing Handling**: Fixed potential auto-unboxing NullPointerExceptions on `siteId` and `quantity` by mapping ternary default values to objects (`Long.valueOf(0L)`).
    - **Corrected `gr_transaction` Column Mappings**: Mapped `gr_header_id` query constraints to the correct column name **`header_id`** matching SCM PO's `GrTransaction` entity schema.
    - **Method Decomposition & Modularization**: Split the massive `syncData` method into cohesive, highly readable, and maintainable helper functions.
    - **In-Memory Cache Loading**: Instead of querying database tables inside a loop, it gathers required items, exchange rates, site cost stats, warehouse inventory states, and ledger accounting templates using exactly **8 SQL queries** at the start of execution.
    - **REST Fallback (No Rollbacks)**: Calls `executeErpMdService.getTransByCode` with in-memory caching if the cross-schema configuration query does not find a match.
- **REST Controller**: Exposes the check and sync execution endpoints accepting `@RequestBody` JSON maps.
  - File: [MigrateDataController.java](file:///D:/Source_Code/xdp-v2/scm/scm-inv-service/service/src/main/java/com/xdp/inv/migrate/MigrateDataController.java)
  - **Swagger Integration**: Equipped with full `@Operation` tags, descriptions, request body parameters, and JSON payload examples for both `/check` and `/sync` endpoints.

---

## 🚀 Exposed API Endpoints

### 1. Data Validation Check
- **Endpoint**: `POST /migrate-data/check`
- **Headers**:
  - `cid` (Company ID, default `0`)
  - `uid` (User ID, default `system`)
- **JSON Body**:
  ```json
  {
    "codes": ["GR-2026-0001", "GR-2026-0002"],
    "showUsed": true
  }
  ```
- **Description**: Runs validation checks on approved GR vouchers in memory without persisting any database changes.
- **Dry-run Validations Covered**: Normal validation checks (COA, items, unit conversions, negative quantities).
- **Warning Details**: Synced vouchers are output with status `"warning"` alongside comparative PO vs Warehouse quantities.

### 2. Run Data Sync Migration
- **Endpoint**: `POST /migrate-data/sync`
- **Headers**: Same as above
- **JSON Body**:
  ```json
  {
    "codes": ["GR-2026-0001"],
    "key": "vip.hieuboy"
  }
  ```
- **Description**: Syncs unsynced approved PO GR vouchers to the warehouse. Utilizes sequential locking (`ReentrantLock`) so that parallel API calls wait for each other.

### 3. Data Rollback
- **Endpoint**: `POST /migrate-data/rollback`
- **Headers**: Same as above
- **JSON Body**:
  ```json
  {
    "codes": ["GR-2026-0001"],
    "month": 7,
    "year": 2026,
    "application": "scm-po-service",
    "check": false,
    "key": "vip.hieuboy"
  }
  ```
- **Description**: Rolls back synced vouchers, deletes generated history rows, restores stock balances to the state prior to synchronization, and marks them as unsynced in the PO database. Supports rollback by specific `codes`, or all matching vouchers for a given `month`/`year`, and optionally filtering by `application`.
- **Reference Check**: Checks if the target lots have been consumed by other transactions (GI, TRN, ADJ, ADJ-IN, ADJ-OUT with status 1 or 2) before allowing rollback.

---

## 🔒 Concurrency & Transaction Integrity

- **Wait Queue Locking**: Multi-click lock control prevents duplicate migrations. Subsequent blocked requests will query 0 unsynced records once the previous run finishes.
- **Set-Based Transactions**: The execution of all batch writes is wrapped in a single database transaction.
- **Validation Isolation**: Individual vouchers with validation errors are identified in memory and excluded from the DB insert batch. They are marked as `FAILED` in `log_sync_data` while successful vouchers are persisted together.
- **Logging Persistence**: Sync logs are written at the end of execution to capture failure diagnostics.
