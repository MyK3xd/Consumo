package com.consumo.storage;

import com.consumo.model.AdditionalChargeAllocation;
import com.consumo.model.AllocationMethod;
import com.consumo.model.HouseholdWaterChargeLine;
import com.consumo.model.HouseholdWaterStatement;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.model.WaterReconciliation;
import com.consumo.repository.WaterBillingRepository;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CSV-backed implementation of {@link WaterBillingRepository} storing finalized billing snapshots
 * across {@code water_bills.csv}, {@code water_bill_statements.csv}, and {@code water_bill_charges.csv}.
 */
public final class CsvWaterBillingRepository implements WaterBillingRepository {

    public static final List<String> LEGACY_BILLS_HEADER = List.of(
            "bill_id",
            "billing_period",
            "previous_reading_date",
            "current_reading_date",
            "main_prev_reading",
            "main_curr_reading",
            "main_consumption",
            "combined_household_consumption",
            "unaccounted_water",
            "exceeds_main_flag",
            "applied_rate",
            "rate_overridden",
            "basic_charges",
            "environmental_charges",
            "sc_discount",
            "provider_subtotal",
            "total_household_collections",
            "owner_remaining_responsibility",
            "excess_collections",
            "status",
            "finalized_date"
    );

    public static final List<String> BILLS_HEADER = List.of(
            "bill_id",
            "billing_period",
            "previous_reading_date",
            "current_reading_date",
            "main_prev_reading",
            "main_curr_reading",
            "main_consumption",
            "combined_household_consumption",
            "unaccounted_water",
            "exceeds_main_flag",
            "applied_rate",
            "rate_overridden",
            "basic_charges",
            "environmental_charges",
            "sc_discount",
            "provider_subtotal",
            "total_household_collections",
            "owner_remaining_responsibility",
            "excess_collections",
            "status",
            "finalized_date",
            "provider_name",
            "sewer_charge",
            "vat"
    );

    public static final List<String> PROVIDER_ITEMS_HEADER = List.of(
            "provider_item_id",
            "bill_id",
            "description",
            "item_type",
            "amount"
    );

    public static final List<String> STATEMENTS_HEADER = List.of(
            "statement_id",
            "bill_id",
            "consumer_id",
            "household_name_snapshot",
            "previous_reading",
            "current_reading",
            "consumption",
            "applied_rate",
            "water_charge",
            "additional_charges_total",
            "total_amount_due"
    );

    public static final List<String> CHARGES_HEADER = List.of(
            "allocation_row_id",
            "charge_id",
            "bill_id",
            "description",
            "total_charge_amount",
            "allocation_method",
            "is_environmental_charge",
            "consumer_id",
            "allocated_amount"
    );

    private static final Pattern BILL_ID_PATTERN = Pattern.compile("^WB(\\d+)$");
    private static final Pattern STATEMENT_ID_PATTERN = Pattern.compile("^WS(\\d+)$");
    private static final Pattern CHARGE_ID_PATTERN = Pattern.compile("^AC(\\d+)$");
    private static final Pattern ALLOC_ROW_ID_PATTERN = Pattern.compile("^CA(\\d+)$");
    private static final Pattern PROVIDER_ITEM_ID_PATTERN = Pattern.compile("^PI(\\d+)$");

    private final Path billsFile;
    private final Path statementsFile;
    private final Path chargesFile;
    private final Path providerItemsFile;
    private final BiConsumer<Path, String> fileWriter;
    private final MultiFileTransaction internalTransaction;

    private List<WaterBillingCycle> cachedCycles = List.of();
    private int highestBillSeq;
    private int highestStatementSeq;
    private int highestChargeSeq;

    public CsvWaterBillingRepository(StorageConfig config) {
        this(config, CsvFileSupport::writeAtomically);
    }

    CsvWaterBillingRepository(StorageConfig config, BiConsumer<Path, String> fileWriter) {
        Objects.requireNonNull(config, "StorageConfig must not be null.");
        this.billsFile = config.getWaterBillsFile();
        this.statementsFile = config.getWaterBillStatementsFile();
        this.chargesFile = config.getWaterBillChargesFile();
        this.providerItemsFile = config.getWaterBillProviderItemsFile();
        this.fileWriter = Objects.requireNonNull(fileWriter, "File writer must not be null.");
        this.internalTransaction = new MultiFileTransaction(
                List.of(billsFile, statementsFile, chargesFile, providerItemsFile),
                this::reload
        );
        reload();
    }

    public synchronized void reload() {
        LoadedWaterData data = loadAndValidateInternal(billsFile, statementsFile, chargesFile, providerItemsFile);
        cachedCycles = List.copyOf(data.cycles());
        highestBillSeq = Math.max(highestBillSeq, data.maxBillSeq());
        highestStatementSeq = Math.max(highestStatementSeq, data.maxStatementSeq());
        highestChargeSeq = Math.max(highestChargeSeq, data.maxChargeSeq());
    }

    @Override
    public synchronized List<WaterBillingCycle> findAll() {
        return cachedCycles;
    }

    @Override
    public synchronized Optional<WaterBillingCycle> findById(String billId) {
        if (billId == null || billId.isBlank()) {
            return Optional.empty();
        }
        String normalized = billId.trim();
        return cachedCycles.stream()
                .filter(c -> c.billId().equals(normalized))
                .findFirst();
    }

    @Override
    public synchronized String nextBillId() {
        int next = highestBillSeq + 1;
        highestBillSeq = next;
        return String.format("WB%03d", next);
    }

    @Override
    public synchronized String nextStatementId() {
        int next = highestStatementSeq + 1;
        highestStatementSeq = next;
        return String.format("WS%03d", next);
    }

    @Override
    public synchronized String nextChargeId() {
        int next = highestChargeSeq + 1;
        highestChargeSeq = next;
        return String.format("AC%03d", next);
    }

    @Override
    public synchronized WaterBillingCycle save(WaterBillingCycle cycle) {
        Objects.requireNonNull(cycle, "WaterBillingCycle must not be null.");
        int billNum = parseSeq(cycle.billId(), BILL_ID_PATTERN, "WB001", StorageConfig.WATER_BILLS_FILE_NAME, -1);

        Map<String, WaterBillingCycle> byId = new LinkedHashMap<>();
        for (WaterBillingCycle item : cachedCycles) {
            byId.put(item.billId(), item);
        }
        WaterBillingCycle existingRecord = byId.get(cycle.billId());
        if (existingRecord != null && existingRecord.status() == WaterBillStatus.FINALIZED) {
            throw new StorageException(
                    "Finalized water billing cycle '" + cycle.billId()
                            + "' is immutable and cannot be modified."
            );
        }
        byId.put(cycle.billId(), cycle);

        List<WaterBillingCycle> allCycles = List.copyOf(byId.values());
        writeAll(allCycles);
        cachedCycles = allCycles;

        highestBillSeq = Math.max(highestBillSeq, billNum);
        for (HouseholdWaterStatement s : cycle.householdStatements()) {
            highestStatementSeq = Math.max(
                    highestStatementSeq,
                    parseSeq(s.statementId(), STATEMENT_ID_PATTERN, "WS001", StorageConfig.WATER_BILL_STATEMENTS_FILE_NAME, -1)
            );
        }
        for (AdditionalChargeAllocation c : cycle.additionalCharges()) {
            highestChargeSeq = Math.max(
                    highestChargeSeq,
                    parseSeq(c.chargeId(), CHARGE_ID_PATTERN, "AC001", StorageConfig.WATER_BILL_CHARGES_FILE_NAME, -1)
            );
        }
        return cycle;
    }

    /**
     * Validates all three water billing CSV files and their cross-file bill ID integrity.
     * Used by {@link StorageInitializer} and {@link com.consumo.backup.BackupService}.
     */
    public static List<WaterBillingCycle> loadAndValidateFiles(
            Path billsFile,
            Path statementsFile,
            Path chargesFile
    ) {
        return loadAndValidateInternal(billsFile, statementsFile, chargesFile, null).cycles();
    }

    public static List<WaterBillingCycle> loadAndValidateFiles(
            Path billsFile,
            Path statementsFile,
            Path chargesFile,
            Path providerItemsFile
    ) {
        return loadAndValidateInternal(billsFile, statementsFile, chargesFile, providerItemsFile).cycles();
    }

    private void writeAll(List<WaterBillingCycle> cycles) {
        List<List<String>> billRows = new ArrayList<>();
        List<List<String>> statementRows = new ArrayList<>();
        List<List<String>> chargeRows = new ArrayList<>();
        List<List<String>> providerItemRows = new ArrayList<>();

        int allocRowCounter = 1;
        int providerItemCounter = 1;
        for (WaterBillingCycle cycle : cycles) {
            billRows.add(List.of(
                    cycle.billId(),
                    cycle.billingPeriodLabel(),
                    cycle.previousReadingDate().toString(),
                    cycle.currentReadingDate().toString(),
                    cycle.mainPreviousReading().toPlainString(),
                    cycle.mainCurrentReading().toPlainString(),
                    cycle.mainConsumption().toPlainString(),
                    cycle.combinedHouseholdConsumption().toPlainString(),
                    cycle.unaccountedWater().toPlainString(),
                    Boolean.toString(cycle.householdConsumptionExceedsMain()),
                    cycle.appliedRate().toPlainString(),
                    Boolean.toString(cycle.rateOverridden()),
                    cycle.providerBill().basicCharges().toPlainString(),
                    cycle.providerBill().environmentalCharges().toPlainString(),
                    cycle.providerBill().seniorCitizenDiscount().toPlainString(),
                    cycle.providerBill().providerSubtotal().toPlainString(),
                    cycle.reconciliation().totalHouseholdCollections().toPlainString(),
                    cycle.reconciliation().ownerRemainingResponsibility().toPlainString(),
                    cycle.reconciliation().excessCollections().toPlainString(),
                    cycle.status().name(),
                    cycle.finalizedDate() == null ? "" : cycle.finalizedDate().toString(),
                    cycle.providerBill().providerName(),
                    cycle.providerBill().sewerCharge().toPlainString(),
                    cycle.providerBill().vat().toPlainString()
            ));

            for (ProviderBillItem item : cycle.providerBill().customItems()) {
                String itemId = String.format("PI%04d", providerItemCounter++);
                providerItemRows.add(List.of(
                        itemId,
                        cycle.billId(),
                        item.description(),
                        item.type().name(),
                        item.amount().toPlainString()
                ));
            }

            for (HouseholdWaterStatement s : cycle.householdStatements()) {
                statementRows.add(List.of(
                        s.statementId(),
                        s.billId(),
                        s.consumerId(),
                        s.householdNameSnapshot(),
                        s.previousReading().toPlainString(),
                        s.currentReading().toPlainString(),
                        s.consumptionCubicMeters().toPlainString(),
                        s.appliedRate().toPlainString(),
                        s.waterCharge().toPlainString(),
                        s.additionalChargesTotal().toPlainString(),
                        s.totalAmountDue().toPlainString()
                ));
            }

            for (AdditionalChargeAllocation charge : cycle.additionalCharges()) {
                for (Map.Entry<String, BigDecimal> entry : charge.householdAllocations().entrySet()) {
                    String allocId = String.format("CA%04d", allocRowCounter++);
                    chargeRows.add(List.of(
                            allocId,
                            charge.chargeId(),
                            charge.billId(),
                            charge.description(),
                            charge.totalAmount().toPlainString(),
                            charge.allocationMethod().name(),
                            Boolean.toString(charge.environmentalCharge()),
                            entry.getKey(),
                            entry.getValue().toPlainString()
                    ));
                }
            }
        }

        String billsDoc = CsvCodec.formatDocument(BILLS_HEADER, billRows);
        String statementsDoc = CsvCodec.formatDocument(STATEMENTS_HEADER, statementRows);
        String chargesDoc = CsvCodec.formatDocument(CHARGES_HEADER, chargeRows);
        String providerItemsDoc = CsvCodec.formatDocument(PROVIDER_ITEMS_HEADER, providerItemRows);

        internalTransaction.execute(() -> {
            fileWriter.accept(billsFile, billsDoc);
            fileWriter.accept(statementsFile, statementsDoc);
            fileWriter.accept(chargesFile, chargesDoc);
            fileWriter.accept(providerItemsFile, providerItemsDoc);
            return null;
        });
    }

    private static LoadedWaterData loadAndValidateInternal(
            Path billsFile,
            Path statementsFile,
            Path chargesFile,
            Path providerItemsFile
    ) {
        List<List<String>> billRows = CsvFileSupport.readAndValidateDataRowsWithAcceptedHeaders(
                billsFile,
                List.of(BILLS_HEADER, LEGACY_BILLS_HEADER)
        );
        List<List<String>> statementRows = CsvFileSupport.readAndValidateDataRows(statementsFile, STATEMENTS_HEADER);
        List<List<String>> chargeRows = CsvFileSupport.readAndValidateDataRows(chargesFile, CHARGES_HEADER);
        List<List<String>> providerItemRows = (providerItemsFile != null && Files.exists(providerItemsFile))
                ? CsvFileSupport.readAndValidateDataRows(providerItemsFile, PROVIDER_ITEMS_HEADER)
                : List.of();

        int maxBillSeq = 0;
        int maxStatementSeq = 0;
        int maxChargeSeq = 0;

        record RawBillHeader(
                String billId,
                String period,
                LocalDate prevDate,
                LocalDate currDate,
                BigDecimal mainPrev,
                BigDecimal mainCurr,
                BigDecimal mainCons,
                BigDecimal combinedCons,
                BigDecimal unaccounted,
                boolean exceedsMain,
                BigDecimal appliedRate,
                boolean rateOverridden,
                ProviderWaterBill providerBill,
                WaterReconciliation reconciliation,
                WaterBillStatus status,
                LocalDate finalizedDate
        ) {
        }

        Map<String, RawBillHeader> billHeaders = new LinkedHashMap<>();
        for (int i = 0; i < billRows.size(); i++) {
            List<String> row = billRows.get(i);
            int rec = i + 2;
            String fileName = billsFile.getFileName().toString();

            String billId = row.get(0).trim();
            maxBillSeq = Math.max(maxBillSeq, parseSeq(billId, BILL_ID_PATTERN, "WB001", fileName, rec));
            if (billHeaders.containsKey(billId)) {
                throw new StorageException("Duplicate bill_id '" + billId + "' in " + fileName + " at record " + rec + ".");
            }

            String period = row.get(1).trim();
            LocalDate prevDate = parseDate(row.get(2), "previous_reading_date", fileName, rec);
            LocalDate currDate = parseDate(row.get(3), "current_reading_date", fileName, rec);
            BigDecimal mainPrev = parseDecimal(row.get(4), "main_prev_reading", fileName, rec);
            BigDecimal mainCurr = parseDecimal(row.get(5), "main_curr_reading", fileName, rec);
            BigDecimal mainCons = parseDecimal(row.get(6), "main_consumption", fileName, rec);
            BigDecimal combinedCons = parseDecimal(row.get(7), "combined_household_consumption", fileName, rec);
            BigDecimal unaccounted = parseDecimal(row.get(8), "unaccounted_water", fileName, rec);
            boolean exceedsMain = Boolean.parseBoolean(row.get(9).trim());
            BigDecimal appliedRate = parseDecimal(row.get(10), "applied_rate", fileName, rec);
            boolean rateOverridden = Boolean.parseBoolean(row.get(11).trim());

            String providerName = row.size() >= 24 && !row.get(21).isBlank()
                    ? row.get(21).trim()
                    : ProviderWaterBill.DEFAULT_PROVIDER_NAME;
            BigDecimal sewerCharge = row.size() >= 24
                    ? parseDecimal(row.get(22), "sewer_charge", fileName, rec)
                    : BigDecimal.ZERO;
            BigDecimal vat = row.size() >= 24
                    ? parseDecimal(row.get(23), "vat", fileName, rec)
                    : BigDecimal.ZERO;

            ProviderWaterBill providerBill = new ProviderWaterBill(
                    providerName,
                    parseDecimal(row.get(12), "basic_charges", fileName, rec),
                    parseDecimal(row.get(13), "environmental_charges", fileName, rec),
                    sewerCharge,
                    parseDecimal(row.get(14), "sc_discount", fileName, rec),
                    vat,
                    List.of(),
                    parseDecimal(row.get(15), "provider_subtotal", fileName, rec)
            );
            WaterReconciliation reconciliation = new WaterReconciliation(
                    providerBill.providerSubtotal(),
                    parseDecimal(row.get(16), "total_household_collections", fileName, rec),
                    parseDecimal(row.get(17), "owner_remaining_responsibility", fileName, rec),
                    parseDecimal(row.get(18), "excess_collections", fileName, rec)
            );

            WaterBillStatus status;
            try {
                status = WaterBillStatus.valueOf(row.get(19).trim());
            } catch (IllegalArgumentException ex) {
                throw new StorageException("Invalid water bill status '" + row.get(19) + "' in " + fileName + " at record " + rec + ".", ex);
            }
            String finRaw = row.get(20).trim();
            LocalDate finalizedDate = finRaw.isEmpty() ? null : parseDate(finRaw, "finalized_date", fileName, rec);

            billHeaders.put(billId, new RawBillHeader(
                    billId, period, prevDate, currDate, mainPrev, mainCurr, mainCons,
                    combinedCons, unaccounted, exceedsMain, appliedRate, rateOverridden,
                    providerBill, reconciliation, status, finalizedDate
            ));
        }

        // Parse charge allocations grouped by billId -> chargeId
        record ChargeBuilder(
                String chargeId,
                String billId,
                String description,
                BigDecimal totalAmount,
                AllocationMethod method,
                boolean environmental,
                Map<String, BigDecimal> allocations
        ) {
        }

        Map<String, Map<String, ChargeBuilder>> chargesByBill = new LinkedHashMap<>();
        Set<String> seenAllocRowIds = new HashSet<>();

        for (int i = 0; i < chargeRows.size(); i++) {
            List<String> row = chargeRows.get(i);
            int rec = i + 2;
            String fileName = chargesFile.getFileName().toString();

            String allocRowId = row.get(0).trim();
            parseSeq(allocRowId, ALLOC_ROW_ID_PATTERN, "CA0001", fileName, rec);
            if (!seenAllocRowIds.add(allocRowId)) {
                throw new StorageException("Duplicate allocation_row_id '" + allocRowId + "' in " + fileName + " at record " + rec + ".");
            }

            String chargeId = row.get(1).trim();
            maxChargeSeq = Math.max(maxChargeSeq, parseSeq(chargeId, CHARGE_ID_PATTERN, "AC001", fileName, rec));
            String billId = row.get(2).trim();
            if (!billHeaders.containsKey(billId)) {
                throw new StorageException("Charge row '" + allocRowId + "' references unknown bill_id '" + billId + "' in " + fileName + " at record " + rec + ".");
            }

            String description = row.get(3).trim();
            BigDecimal totalChargeAmount = parseDecimal(row.get(4), "total_charge_amount", fileName, rec);
            AllocationMethod method;
            try {
                method = AllocationMethod.valueOf(row.get(5).trim());
            } catch (IllegalArgumentException ex) {
                throw new StorageException("Invalid allocation_method '" + row.get(5) + "' in " + fileName + " at record " + rec + ".", ex);
            }
            boolean isEnv = Boolean.parseBoolean(row.get(6).trim());
            String consumerId = row.get(7).trim();
            BigDecimal allocatedAmount = parseDecimal(row.get(8), "allocated_amount", fileName, rec);

            Map<String, ChargeBuilder> billChargeMap = chargesByBill.computeIfAbsent(billId, k -> new LinkedHashMap<>());
            ChargeBuilder builder = billChargeMap.computeIfAbsent(
                    chargeId,
                    k -> new ChargeBuilder(chargeId, billId, description, totalChargeAmount, method, isEnv, new LinkedHashMap<>())
            );
            builder.allocations().put(consumerId, allocatedAmount);
        }

        // Convert ChargeBuilders into immutable AdditionalChargeAllocation lists per bill
        Map<String, List<AdditionalChargeAllocation>> finalChargesByBill = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, ChargeBuilder>> entry : chargesByBill.entrySet()) {
            List<AdditionalChargeAllocation> list = new ArrayList<>();
            for (ChargeBuilder cb : entry.getValue().values()) {
                list.add(new AdditionalChargeAllocation(
                        cb.chargeId(),
                        cb.billId(),
                        cb.description(),
                        cb.totalAmount(),
                        cb.method(),
                        cb.environmental(),
                        cb.allocations()
                ));
            }
            finalChargesByBill.put(entry.getKey(), list);
        }

        // Parse household statements grouped by billId
        Map<String, List<HouseholdWaterStatement>> statementsByBill = new LinkedHashMap<>();
        Set<String> seenStatementIds = new HashSet<>();

        for (int i = 0; i < statementRows.size(); i++) {
            List<String> row = statementRows.get(i);
            int rec = i + 2;
            String fileName = statementsFile.getFileName().toString();

            String statementId = row.get(0).trim();
            maxStatementSeq = Math.max(maxStatementSeq, parseSeq(statementId, STATEMENT_ID_PATTERN, "WS001", fileName, rec));
            if (!seenStatementIds.add(statementId)) {
                throw new StorageException("Duplicate statement_id '" + statementId + "' in " + fileName + " at record " + rec + ".");
            }

            String billId = row.get(1).trim();
            RawBillHeader header = billHeaders.get(billId);
            if (header == null) {
                throw new StorageException("Statement '" + statementId + "' references unknown bill_id '" + billId + "' in " + fileName + " at record " + rec + ".");
            }

            String consumerId = row.get(2).trim();
            String householdNameSnapshot = row.get(3).trim();
            BigDecimal prevReading = parseDecimal(row.get(4), "previous_reading", fileName, rec);
            BigDecimal currReading = parseDecimal(row.get(5), "current_reading", fileName, rec);
            BigDecimal consumption = parseDecimal(row.get(6), "consumption", fileName, rec);
            BigDecimal appliedRate = parseDecimal(row.get(7), "applied_rate", fileName, rec);
            BigDecimal waterCharge = parseDecimal(row.get(8), "water_charge", fileName, rec);
            BigDecimal addChargesTotal = parseDecimal(row.get(9), "additional_charges_total", fileName, rec);
            BigDecimal totalDue = parseDecimal(row.get(10), "total_amount_due", fileName, rec);

            // Reattach this household's additional charge lines from the bill's allocations
            List<HouseholdWaterChargeLine> lines = new ArrayList<>();
            for (AdditionalChargeAllocation allocation : finalChargesByBill.getOrDefault(billId, List.of())) {
                BigDecimal share = allocation.householdAllocations().get(consumerId);
                if (share != null) {
                    lines.add(new HouseholdWaterChargeLine(allocation.description(), share));
                }
            }

            HouseholdWaterStatement statement = new HouseholdWaterStatement(
                    statementId,
                    billId,
                    consumerId,
                    householdNameSnapshot,
                    header.period(),
                    header.prevDate(),
                    header.currDate(),
                    prevReading,
                    currReading,
                    consumption,
                    appliedRate,
                    waterCharge,
                    lines,
                    addChargesTotal,
                    totalDue
            );
            statementsByBill.computeIfAbsent(billId, k -> new ArrayList<>()).add(statement);
        }

        // Parse custom provider bill items grouped by billId
        Map<String, List<ProviderBillItem>> providerItemsByBill = new LinkedHashMap<>();
        Set<String> seenProviderItemIds = new HashSet<>();
        for (int i = 0; i < providerItemRows.size(); i++) {
            List<String> row = providerItemRows.get(i);
            int rec = i + 2;
            String fileName = providerItemsFile.getFileName().toString();

            String itemId = row.get(0).trim();
            parseSeq(itemId, PROVIDER_ITEM_ID_PATTERN, "PI0001", fileName, rec);
            if (!seenProviderItemIds.add(itemId)) {
                throw new StorageException("Duplicate provider_item_id '" + itemId + "' in " + fileName + " at record " + rec + ".");
            }

            String billId = row.get(1).trim();
            if (!billHeaders.containsKey(billId)) {
                throw new StorageException("Provider bill item '" + itemId + "' references unknown bill_id '" + billId + "' in " + fileName + " at record " + rec + ".");
            }

            String description = row.get(2).trim();
            ProviderBillItemType itemType;
            try {
                itemType = ProviderBillItemType.valueOf(row.get(3).trim());
            } catch (IllegalArgumentException ex) {
                throw new StorageException("Invalid provider bill item_type '" + row.get(3) + "' in " + fileName + " at record " + rec + ".", ex);
            }
            BigDecimal amount = parseDecimal(row.get(4), "amount", fileName, rec);
            try {
                providerItemsByBill.computeIfAbsent(billId, k -> new ArrayList<>())
                        .add(new ProviderBillItem(description, amount, itemType));
            } catch (IllegalArgumentException ex) {
                throw new StorageException("Invalid provider bill item in " + fileName + " at record " + rec + ": " + ex.getMessage(), ex);
            }
        }

        // Assemble full WaterBillingCycle snapshots
        List<WaterBillingCycle> cycles = new ArrayList<>(billHeaders.size());
        for (RawBillHeader h : billHeaders.values()) {
            List<ProviderBillItem> customItems = providerItemsByBill.getOrDefault(h.billId(), List.of());
            ProviderWaterBill fullProviderBill = customItems.isEmpty()
                    ? h.providerBill()
                    : new ProviderWaterBill(
                            h.providerBill().providerName(),
                            h.providerBill().basicCharges(),
                            h.providerBill().environmentalCharges(),
                            h.providerBill().sewerCharge(),
                            h.providerBill().seniorCitizenDiscount(),
                            h.providerBill().vat(),
                            customItems,
                            h.providerBill().providerSubtotal()
                    );
            cycles.add(new WaterBillingCycle(
                    h.billId(),
                    h.period(),
                    h.prevDate(),
                    h.currDate(),
                    h.mainPrev(),
                    h.mainCurr(),
                    h.mainCons(),
                    h.combinedCons(),
                    h.unaccounted(),
                    h.exceedsMain(),
                    h.appliedRate(),
                    h.rateOverridden(),
                    fullProviderBill,
                    finalChargesByBill.getOrDefault(h.billId(), List.of()),
                    statementsByBill.getOrDefault(h.billId(), List.of()),
                    h.reconciliation(),
                    h.status(),
                    h.finalizedDate()
            ));
        }

        return new LoadedWaterData(cycles, maxBillSeq, maxStatementSeq, maxChargeSeq);
    }

    private static int parseSeq(String id, Pattern pattern, String example, String fileName, int rec) {
        Matcher m = pattern.matcher(id);
        if (!m.matches()) {
            String loc = rec > 0 ? " in " + fileName + " at record " + rec : "";
            throw new StorageException("Invalid ID format '" + id + "'" + loc + ". Expected format like " + example + ".");
        }
        int num = Integer.parseInt(m.group(1));
        if (num <= 0) {
            throw new StorageException("ID numeric sequence must be positive: " + id);
        }
        return num;
    }

    private static LocalDate parseDate(String raw, String field, String fileName, int rec) {
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new StorageException("Invalid " + field + " '" + raw + "' in " + fileName + " at record " + rec + ".", ex);
        }
    }

    private static BigDecimal parseDecimal(String raw, String field, String fileName, int rec) {
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new StorageException("Invalid " + field + " '" + raw + "' in " + fileName + " at record " + rec + ".", ex);
        }
    }

    private record LoadedWaterData(
            List<WaterBillingCycle> cycles,
            int maxBillSeq,
            int maxStatementSeq,
            int maxChargeSeq
    ) {
    }
}
