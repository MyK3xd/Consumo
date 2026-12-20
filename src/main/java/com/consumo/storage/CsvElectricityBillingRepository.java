package com.consumo.storage;

import com.consumo.model.AllocationMethod;
import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.ElectricityChargeAllocation;
import com.consumo.model.HouseholdElectricityChargeLine;
import com.consumo.model.HouseholdElectricityStatement;
import com.consumo.model.ProviderBillItem;
import com.consumo.model.ProviderBillItemType;
import com.consumo.model.ProviderElectricityBill;
import com.consumo.model.ElectricityReconciliation;
import com.consumo.repository.ElectricityBillingRepository;

import java.math.BigDecimal;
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
 * CSV-backed implementation of {@link ElectricityBillingRepository} persisting immutable
 * finalized electricity billing snapshots across four coordinated UTF-8 CSV files:
 * {@code electricity_bills.csv}, {@code electricity_bill_statements.csv},
 * {@code electricity_bill_charges.csv}, and {@code electricity_bill_provider_items.csv}.
 */
public final class CsvElectricityBillingRepository implements ElectricityBillingRepository {

    public static final List<String> BILLS_HEADER = List.of(
            "bill_id",
            "billing_period",
            "previous_reading_date",
            "current_reading_date",
            "main_prev_reading",
            "main_curr_reading",
            "main_consumption",
            "combined_household_consumption",
            "unaccounted_electricity",
            "exceeds_main_flag",
            "applied_rate",
            "rate_overridden",
            "provider_name",
            "generation",
            "transmission",
            "system_loss",
            "distribution",
            "sc_discount",
            "government_taxes",
            "universal_charges",
            "fit_all",
            "gea_all",
            "lifeline",
            "lifeline_type",
            "other_charges",
            "provider_subtotal",
            "total_household_collections",
            "owner_remaining_responsibility",
            "excess_collections",
            "status",
            "finalized_date"
    );

    public static final List<String> STATEMENTS_HEADER = List.of(
            "statement_id",
            "bill_id",
            "consumer_id",
            "household_name_snapshot",
            "previous_reading",
            "current_reading",
            "consumption_kwh",
            "applied_rate",
            "electricity_charge",
            "additional_charges_total",
            "total_amount_due"
    );

    public static final List<String> CHARGES_HEADER = List.of(
            "allocation_row_id",
            "charge_id",
            "bill_id",
            "source_key",
            "description",
            "total_charge_amount",
            "allocation_method",
            "is_provider_component",
            "consumer_id",
            "allocated_amount"
    );

    public static final List<String> PROVIDER_ITEMS_HEADER = List.of(
            "provider_item_id",
            "bill_id",
            "description",
            "item_type",
            "amount"
    );

    private static final Pattern BILL_ID_PATTERN = Pattern.compile("^EB(\\d+)$");
    private static final Pattern STATEMENT_ID_PATTERN = Pattern.compile("^ES(\\d+)$");
    private static final Pattern CHARGE_ID_PATTERN = Pattern.compile("^EC(\\d+)$");
    private static final Pattern ALLOC_ROW_ID_PATTERN = Pattern.compile("^ECA(\\d+)$");
    private static final Pattern PROVIDER_ITEM_ID_PATTERN = Pattern.compile("^EPI(\\d+)$");

    private final Path billsFile;
    private final Path statementsFile;
    private final Path chargesFile;
    private final Path providerItemsFile;
    private final BiConsumer<Path, String> fileWriter;
    private final MultiFileTransaction internalTransaction;

    private List<ElectricityBillingCycle> cachedCycles = List.of();
    private int highestBillSeq;
    private int highestStatementSeq;
    private int highestChargeSeq;

    public CsvElectricityBillingRepository(StorageConfig config) {
        this(
                Objects.requireNonNull(config, "StorageConfig must not be null.").getElectricityBillsFile(),
                config.getElectricityBillStatementsFile(),
                config.getElectricityBillChargesFile(),
                config.getElectricityBillProviderItemsFile(),
                CsvFileSupport::writeAtomically
        );
    }

    public CsvElectricityBillingRepository(
            Path billsFile,
            Path statementsFile,
            Path chargesFile,
            Path providerItemsFile
    ) {
        this(billsFile, statementsFile, chargesFile, providerItemsFile, CsvFileSupport::writeAtomically);
    }

    CsvElectricityBillingRepository(
            Path billsFile,
            Path statementsFile,
            Path chargesFile,
            Path providerItemsFile,
            BiConsumer<Path, String> fileWriter
    ) {
        this.billsFile = Objects.requireNonNull(billsFile, "Electricity bills CSV path must not be null.");
        this.statementsFile = Objects.requireNonNull(statementsFile, "Electricity statements CSV path must not be null.");
        this.chargesFile = Objects.requireNonNull(chargesFile, "Electricity charges CSV path must not be null.");
        this.providerItemsFile = Objects.requireNonNull(providerItemsFile, "Electricity provider items CSV path must not be null.");
        this.fileWriter = Objects.requireNonNull(fileWriter, "File writer must not be null.");
        this.internalTransaction = new MultiFileTransaction(
                List.of(this.billsFile, this.statementsFile, this.chargesFile, this.providerItemsFile),
                () -> {}
        );
        reload();
    }

    private record LoadedElectricityData(
            List<ElectricityBillingCycle> cycles,
            int maxBillSeq,
            int maxStatementSeq,
            int maxChargeSeq
    ) {
    }

    public synchronized void reload() {
        LoadedElectricityData loaded = loadAndValidateInternal(billsFile, statementsFile, chargesFile, providerItemsFile);
        cachedCycles = List.copyOf(loaded.cycles());
        highestBillSeq = Math.max(highestBillSeq, loaded.maxBillSeq());
        highestStatementSeq = Math.max(highestStatementSeq, loaded.maxStatementSeq());
        highestChargeSeq = Math.max(highestChargeSeq, loaded.maxChargeSeq());
    }

    @Override
    public synchronized List<ElectricityBillingCycle> findAll() {
        return cachedCycles;
    }

    @Override
    public synchronized Optional<ElectricityBillingCycle> findById(String billId) {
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
        return String.format("EB%03d", next);
    }

    @Override
    public synchronized String nextStatementId() {
        int next = highestStatementSeq + 1;
        highestStatementSeq = next;
        return String.format("ES%03d", next);
    }

    @Override
    public synchronized String nextChargeId() {
        int next = highestChargeSeq + 1;
        highestChargeSeq = next;
        return String.format("EC%03d", next);
    }

    @Override
    public synchronized ElectricityBillingCycle save(ElectricityBillingCycle cycle) {
        Objects.requireNonNull(cycle, "ElectricityBillingCycle must not be null.");
        int billSeq = parseSeq(cycle.billId(), BILL_ID_PATTERN, "EB001", StorageConfig.ELECTRICITY_BILLS_FILE_NAME, -1);

        Map<String, ElectricityBillingCycle> byId = new LinkedHashMap<>();
        for (ElectricityBillingCycle existing : cachedCycles) {
            byId.put(existing.billId(), existing);
        }
        ElectricityBillingCycle previous = byId.get(cycle.billId());
        if (previous != null && previous.status() == ElectricityBillStatus.FINALIZED) {
            throw new StorageException(
                    "Electricity bill '" + cycle.billId() + "' is finalized and cannot be overwritten."
            );
        }

        byId.put(cycle.billId(), cycle);
        List<ElectricityBillingCycle> updated = List.copyOf(byId.values());
        writeAll(updated);

        cachedCycles = updated;
        highestBillSeq = Math.max(highestBillSeq, billSeq);
        for (HouseholdElectricityStatement s : cycle.householdStatements()) {
            highestStatementSeq = Math.max(
                    highestStatementSeq,
                    parseSeq(s.statementId(), STATEMENT_ID_PATTERN, "ES001", StorageConfig.ELECTRICITY_BILL_STATEMENTS_FILE_NAME, -1)
            );
        }
        for (ElectricityChargeAllocation c : cycle.additionalCharges()) {
            highestChargeSeq = Math.max(
                    highestChargeSeq,
                    parseSeq(c.chargeId(), CHARGE_ID_PATTERN, "EC001", StorageConfig.ELECTRICITY_BILL_CHARGES_FILE_NAME, -1)
            );
        }
        return cycle;
    }

    public static List<ElectricityBillingCycle> loadAndValidateFiles(
            Path billsFile,
            Path statementsFile,
            Path chargesFile,
            Path providerItemsFile
    ) {
        return loadAndValidateInternal(billsFile, statementsFile, chargesFile, providerItemsFile).cycles();
    }

    private void writeAll(List<ElectricityBillingCycle> cycles) {
        List<List<String>> billRows = new ArrayList<>();
        List<List<String>> statementRows = new ArrayList<>();
        List<List<String>> chargeRows = new ArrayList<>();
        List<List<String>> providerItemRows = new ArrayList<>();

        int allocRowCounter = 1;
        int providerItemCounter = 1;
        for (ElectricityBillingCycle cycle : cycles) {
            ProviderElectricityBill pb = cycle.providerBill();
            billRows.add(List.of(
                    cycle.billId(),
                    cycle.billingPeriodLabel(),
                    cycle.previousReadingDate().toString(),
                    cycle.currentReadingDate().toString(),
                    cycle.mainPreviousReading().toPlainString(),
                    cycle.mainCurrentReading().toPlainString(),
                    cycle.mainConsumption().toPlainString(),
                    cycle.combinedHouseholdConsumption().toPlainString(),
                    cycle.unaccountedElectricity().toPlainString(),
                    Boolean.toString(cycle.householdConsumptionExceedsMain()),
                    cycle.appliedRate().toPlainString(),
                    Boolean.toString(cycle.rateOverridden()),
                    pb.providerName(),
                    pb.generation().toPlainString(),
                    pb.transmission().toPlainString(),
                    pb.systemLoss().toPlainString(),
                    pb.distribution().toPlainString(),
                    pb.seniorCitizenDiscount().toPlainString(),
                    pb.governmentTaxes().toPlainString(),
                    pb.universalCharges().toPlainString(),
                    pb.fitAll().toPlainString(),
                    pb.geaAll().toPlainString(),
                    pb.lifeline().toPlainString(),
                    pb.lifelineType().name(),
                    pb.otherCharges().toPlainString(),
                    pb.providerSubtotal().toPlainString(),
                    cycle.reconciliation().totalHouseholdCollections().toPlainString(),
                    cycle.reconciliation().ownerRemainingResponsibility().toPlainString(),
                    cycle.reconciliation().excessCollections().toPlainString(),
                    cycle.status().name(),
                    cycle.finalizedDate() == null ? "" : cycle.finalizedDate().toString()
            ));

            for (ProviderBillItem item : pb.customItems()) {
                String itemId = String.format("EPI%04d", providerItemCounter++);
                providerItemRows.add(List.of(
                        itemId,
                        cycle.billId(),
                        item.description(),
                        item.type().name(),
                        item.amount().toPlainString()
                ));
            }

            for (HouseholdElectricityStatement s : cycle.householdStatements()) {
                statementRows.add(List.of(
                        s.statementId(),
                        s.billId(),
                        s.consumerId(),
                        s.householdNameSnapshot(),
                        s.previousReading().toPlainString(),
                        s.currentReading().toPlainString(),
                        s.consumptionKwh().toPlainString(),
                        s.appliedRate().toPlainString(),
                        s.electricityCharge().toPlainString(),
                        s.additionalChargesTotal().toPlainString(),
                        s.totalAmountDue().toPlainString()
                ));
            }

            for (ElectricityChargeAllocation c : cycle.additionalCharges()) {
                for (Map.Entry<String, BigDecimal> entry : c.householdAllocations().entrySet()) {
                    String rowId = String.format("ECA%04d", allocRowCounter++);
                    chargeRows.add(List.of(
                            rowId,
                            c.chargeId(),
                            c.billId(),
                            c.sourceKey(),
                            c.description(),
                            c.totalAmount().toPlainString(),
                            c.allocationMethod().name(),
                            Boolean.toString(c.providerComponentSource()),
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

    private static LoadedElectricityData loadAndValidateInternal(
            Path billsFile,
            Path statementsFile,
            Path chargesFile,
            Path providerItemsFile
    ) {
        List<List<String>> billRows = CsvFileSupport.readAndValidateDataRows(billsFile, BILLS_HEADER);
        List<List<String>> statementRows = CsvFileSupport.readAndValidateDataRows(statementsFile, STATEMENTS_HEADER);
        List<List<String>> chargeRows = CsvFileSupport.readAndValidateDataRows(chargesFile, CHARGES_HEADER);
        List<List<String>> providerItemRows = CsvFileSupport.readAndValidateDataRows(providerItemsFile, PROVIDER_ITEMS_HEADER);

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
                ProviderElectricityBill providerBill,
                ElectricityReconciliation reconciliation,
                ElectricityBillStatus status,
                LocalDate finalizedDate
        ) {
        }

        Map<String, RawBillHeader> billHeaders = new LinkedHashMap<>();
        for (int i = 0; i < billRows.size(); i++) {
            List<String> row = billRows.get(i);
            int rec = i + 2;
            String fileName = billsFile.getFileName().toString();

            String billId = row.get(0).trim();
            maxBillSeq = Math.max(maxBillSeq, parseSeq(billId, BILL_ID_PATTERN, "EB001", fileName, rec));
            if (billHeaders.containsKey(billId)) {
                throw new StorageException("Duplicate electricity bill_id '" + billId + "' in " + fileName + " at record " + rec + ".");
            }

            String period = row.get(1).trim();
            LocalDate prevDate = parseDate(row.get(2), "previous_reading_date", fileName, rec);
            LocalDate currDate = parseDate(row.get(3), "current_reading_date", fileName, rec);
            BigDecimal mainPrev = parseDecimal(row.get(4), "main_prev_reading", fileName, rec);
            BigDecimal mainCurr = parseDecimal(row.get(5), "main_curr_reading", fileName, rec);
            BigDecimal mainCons = parseDecimal(row.get(6), "main_consumption", fileName, rec);
            BigDecimal combinedCons = parseDecimal(row.get(7), "combined_household_consumption", fileName, rec);
            BigDecimal unaccounted = parseDecimal(row.get(8), "unaccounted_electricity", fileName, rec);
            boolean exceedsMain = parseBooleanStrict(row.get(9), "exceeds_main_flag", fileName, rec);
            BigDecimal appliedRate = parseDecimal(row.get(10), "applied_rate", fileName, rec);
            boolean rateOverridden = parseBooleanStrict(row.get(11), "rate_overridden", fileName, rec);
            String providerName = row.get(12).trim();
            BigDecimal generation = parseDecimal(row.get(13), "generation", fileName, rec);
            BigDecimal transmission = parseDecimal(row.get(14), "transmission", fileName, rec);
            BigDecimal systemLoss = parseDecimal(row.get(15), "system_loss", fileName, rec);
            BigDecimal distribution = parseDecimal(row.get(16), "distribution", fileName, rec);
            BigDecimal scDiscount = parseDecimal(row.get(17), "sc_discount", fileName, rec);
            BigDecimal govTaxes = parseDecimal(row.get(18), "government_taxes", fileName, rec);
            BigDecimal universalCharges = parseDecimal(row.get(19), "universal_charges", fileName, rec);
            BigDecimal fitAll = parseDecimal(row.get(20), "fit_all", fileName, rec);
            BigDecimal geaAll = parseDecimal(row.get(21), "gea_all", fileName, rec);
            BigDecimal lifeline = parseDecimal(row.get(22), "lifeline", fileName, rec);
            ProviderBillItemType lifelineType = parseEnum(ProviderBillItemType.class, row.get(23), "lifeline_type", fileName, rec);
            BigDecimal otherCharges = parseDecimal(row.get(24), "other_charges", fileName, rec);
            BigDecimal providerSub = parseDecimal(row.get(25), "provider_subtotal", fileName, rec);
            BigDecimal collections = parseDecimal(row.get(26), "total_household_collections", fileName, rec);
            BigDecimal ownerResp = parseDecimal(row.get(27), "owner_remaining_responsibility", fileName, rec);
            BigDecimal excess = parseDecimal(row.get(28), "excess_collections", fileName, rec);
            ElectricityBillStatus status = parseEnum(ElectricityBillStatus.class, row.get(29), "status", fileName, rec);
            String finRaw = row.get(30).trim();
            LocalDate finalizedDate = finRaw.isEmpty() ? null : parseDate(finRaw, "finalized_date", fileName, rec);

            ProviderElectricityBill providerBill;
            try {
                providerBill = new ProviderElectricityBill(
                        providerName, generation, transmission, systemLoss, distribution,
                        scDiscount, govTaxes, universalCharges, fitAll, geaAll,
                        lifeline, lifelineType, otherCharges, List.of(), providerSub
                );
            } catch (IllegalArgumentException ex) {
                throw new StorageException("Invalid electricity provider bill in " + fileName + " at record " + rec + ": " + ex.getMessage(), ex);
            }

            ElectricityReconciliation reconciliation = new ElectricityReconciliation(
                    providerSub, collections, ownerResp, excess
            );

            billHeaders.put(billId, new RawBillHeader(
                    billId, period, prevDate, currDate, mainPrev, mainCurr, mainCons,
                    combinedCons, unaccounted, exceedsMain, appliedRate, rateOverridden,
                    providerBill, reconciliation, status, finalizedDate
            ));
        }

        // Load custom provider bill items grouped by bill_id
        Map<String, List<ProviderBillItem>> providerItemsByBill = new LinkedHashMap<>();
        Set<String> seenProviderItemIds = new HashSet<>();
        for (int i = 0; i < providerItemRows.size(); i++) {
            List<String> row = providerItemRows.get(i);
            int rec = i + 2;
            String fileName = providerItemsFile.getFileName().toString();

            String itemId = row.get(0).trim();
            parseSeq(itemId, PROVIDER_ITEM_ID_PATTERN, "EPI0001", fileName, rec);
            if (!seenProviderItemIds.add(itemId)) {
                throw new StorageException("Duplicate provider_item_id '" + itemId + "' in " + fileName + " at record " + rec + ".");
            }
            String billId = row.get(1).trim();
            if (!billHeaders.containsKey(billId)) {
                throw new StorageException("Provider item '" + itemId + "' in " + fileName + " references unknown bill_id '" + billId + "'.");
            }
            String description = row.get(2).trim();
            ProviderBillItemType itemType = parseEnum(ProviderBillItemType.class, row.get(3), "item_type", fileName, rec);
            BigDecimal amount = parseDecimal(row.get(4), "amount", fileName, rec);

            try {
                providerItemsByBill
                        .computeIfAbsent(billId, k -> new ArrayList<>())
                        .add(new ProviderBillItem(description, amount, itemType));
            } catch (IllegalArgumentException ex) {
                throw new StorageException("Invalid electricity provider item in " + fileName + " at record " + rec + ": " + ex.getMessage(), ex);
            }
        }

        // Load charge allocation rows grouped by (bill_id -> charge_id)
        record ChargeBuilder(
                String chargeId,
                String billId,
                String sourceKey,
                String description,
                BigDecimal totalAmount,
                AllocationMethod method,
                boolean isProviderComponent,
                Map<String, BigDecimal> householdAllocations
        ) {
        }

        Map<String, Map<String, ChargeBuilder>> chargesByBill = new LinkedHashMap<>();
        Set<String> seenAllocRowIds = new HashSet<>();
        Map<String, String> chargeIdToBill = new LinkedHashMap<>();

        for (int i = 0; i < chargeRows.size(); i++) {
            List<String> row = chargeRows.get(i);
            int rec = i + 2;
            String fileName = chargesFile.getFileName().toString();

            String allocRowId = row.get(0).trim();
            parseSeq(allocRowId, ALLOC_ROW_ID_PATTERN, "ECA0001", fileName, rec);
            if (!seenAllocRowIds.add(allocRowId)) {
                throw new StorageException("Duplicate allocation_row_id '" + allocRowId + "' in " + fileName + " at record " + rec + ".");
            }

            String chargeId = row.get(1).trim();
            maxChargeSeq = Math.max(maxChargeSeq, parseSeq(chargeId, CHARGE_ID_PATTERN, "EC001", fileName, rec));

            String billId = row.get(2).trim();
            if (!billHeaders.containsKey(billId)) {
                throw new StorageException("Electricity charge row '" + allocRowId + "' in " + fileName + " references unknown bill_id '" + billId + "'.");
            }
            String existingBillForCharge = chargeIdToBill.putIfAbsent(chargeId, billId);
            if (existingBillForCharge != null && !existingBillForCharge.equals(billId)) {
                throw new StorageException("Duplicate electricity charge_id '" + chargeId + "' referenced across multiple bills in " + fileName + ".");
            }

            String sourceKey = row.get(3).trim();
            String description = row.get(4).trim();
            BigDecimal totalAmount = parseDecimal(row.get(5), "total_charge_amount", fileName, rec);
            AllocationMethod method = parseEnum(AllocationMethod.class, row.get(6), "allocation_method", fileName, rec);
            boolean isProviderComponent = parseBooleanStrict(row.get(7), "is_provider_component", fileName, rec);
            String consumerId = row.get(8).trim();
            BigDecimal allocatedAmount = parseDecimal(row.get(9), "allocated_amount", fileName, rec);

            Map<String, ChargeBuilder> billCharges = chargesByBill.computeIfAbsent(billId, k -> new LinkedHashMap<>());
            ChargeBuilder builder = billCharges.computeIfAbsent(
                    chargeId,
                    k -> new ChargeBuilder(chargeId, billId, sourceKey, description, totalAmount, method, isProviderComponent, new LinkedHashMap<>())
            );
            if (builder.householdAllocations().containsKey(consumerId)) {
                throw new StorageException(
                        "Duplicate consumer allocation '" + consumerId + "' for electricity charge '" + chargeId + "' in " + fileName + "."
                );
            }
            builder.householdAllocations().put(consumerId, allocatedAmount);
        }

        // Convert ChargeBuilders into immutable ElectricityChargeAllocation lists
        Map<String, List<ElectricityChargeAllocation>> finalChargesByBill = new LinkedHashMap<>();
        Map<String, Map<String, List<HouseholdElectricityChargeLine>>> chargeLinesByBillAndConsumer = new LinkedHashMap<>();

        for (Map.Entry<String, Map<String, ChargeBuilder>> entry : chargesByBill.entrySet()) {
            String billId = entry.getKey();
            List<ElectricityChargeAllocation> list = new ArrayList<>();
            Map<String, List<HouseholdElectricityChargeLine>> perConsumer = new LinkedHashMap<>();
            for (ChargeBuilder cb : entry.getValue().values()) {
                ElectricityChargeAllocation alloc = new ElectricityChargeAllocation(
                        cb.chargeId(),
                        cb.billId(),
                        cb.sourceKey(),
                        cb.description(),
                        cb.totalAmount(),
                        cb.method(),
                        cb.isProviderComponent(),
                        cb.householdAllocations()
                );
                list.add(alloc);
                for (Map.Entry<String, BigDecimal> share : alloc.householdAllocations().entrySet()) {
                    perConsumer
                            .computeIfAbsent(share.getKey(), k -> new ArrayList<>())
                            .add(new HouseholdElectricityChargeLine(alloc.description(), share.getValue()));
                }
            }
            finalChargesByBill.put(billId, list);
            chargeLinesByBillAndConsumer.put(billId, perConsumer);
        }

        // Load household statements
        Map<String, List<HouseholdElectricityStatement>> statementsByBill = new LinkedHashMap<>();
        Set<String> seenStatementIds = new HashSet<>();

        for (int i = 0; i < statementRows.size(); i++) {
            List<String> row = statementRows.get(i);
            int rec = i + 2;
            String fileName = statementsFile.getFileName().toString();

            String statementId = row.get(0).trim();
            maxStatementSeq = Math.max(maxStatementSeq, parseSeq(statementId, STATEMENT_ID_PATTERN, "ES001", fileName, rec));
            if (!seenStatementIds.add(statementId)) {
                throw new StorageException("Duplicate electricity statement_id '" + statementId + "' in " + fileName + " at record " + rec + ".");
            }

            String billId = row.get(1).trim();
            RawBillHeader header = billHeaders.get(billId);
            if (header == null) {
                throw new StorageException("Electricity statement '" + statementId + "' in " + fileName + " references unknown bill_id '" + billId + "'.");
            }

            String consumerId = row.get(2).trim();
            String householdName = row.get(3).trim();
            BigDecimal prevReading = parseDecimal(row.get(4), "previous_reading", fileName, rec);
            BigDecimal currReading = parseDecimal(row.get(5), "current_reading", fileName, rec);
            BigDecimal consumption = parseDecimal(row.get(6), "consumption_kwh", fileName, rec);
            BigDecimal appliedRate = parseDecimal(row.get(7), "applied_rate", fileName, rec);
            BigDecimal elecCharge = parseDecimal(row.get(8), "electricity_charge", fileName, rec);
            BigDecimal addlTotal = parseDecimal(row.get(9), "additional_charges_total", fileName, rec);
            BigDecimal totalDue = parseDecimal(row.get(10), "total_amount_due", fileName, rec);

            List<HouseholdElectricityChargeLine> lines = chargeLinesByBillAndConsumer
                    .getOrDefault(billId, Map.of())
                    .getOrDefault(consumerId, List.of());

            HouseholdElectricityStatement statement = new HouseholdElectricityStatement(
                    statementId,
                    billId,
                    consumerId,
                    householdName,
                    header.period(),
                    header.prevDate(),
                    header.currDate(),
                    prevReading,
                    currReading,
                    consumption,
                    appliedRate,
                    elecCharge,
                    lines,
                    addlTotal,
                    totalDue
            );
            statementsByBill.computeIfAbsent(billId, k -> new ArrayList<>()).add(statement);
        }

        List<ElectricityBillingCycle> cycles = new ArrayList<>(billHeaders.size());
        for (RawBillHeader h : billHeaders.values()) {
            List<ProviderBillItem> customItems = providerItemsByBill.getOrDefault(h.billId(), List.of());
            ProviderElectricityBill fullProviderBill = customItems.isEmpty()
                    ? h.providerBill()
                    : new ProviderElectricityBill(
                            h.providerBill().providerName(),
                            h.providerBill().generation(),
                            h.providerBill().transmission(),
                            h.providerBill().systemLoss(),
                            h.providerBill().distribution(),
                            h.providerBill().seniorCitizenDiscount(),
                            h.providerBill().governmentTaxes(),
                            h.providerBill().universalCharges(),
                            h.providerBill().fitAll(),
                            h.providerBill().geaAll(),
                            h.providerBill().lifeline(),
                            h.providerBill().lifelineType(),
                            h.providerBill().otherCharges(),
                            customItems,
                            h.providerBill().providerSubtotal()
                    );
            cycles.add(new ElectricityBillingCycle(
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

        return new LoadedElectricityData(cycles, maxBillSeq, maxStatementSeq, maxChargeSeq);
    }

    private static int parseSeq(String id, Pattern pattern, String example, String fileName, int rec) {
        Matcher m = pattern.matcher(id);
        if (!m.matches()) {
            String loc = rec > 0 ? " in " + fileName + " at record " + rec : "";
            throw new StorageException("Invalid ID '" + id + "'" + loc + ". Expected format like " + example + ".");
        }
        int num = Integer.parseInt(m.group(1));
        if (num <= 0) {
            throw new StorageException("ID sequence must be positive: " + id);
        }
        return num;
    }

    private static BigDecimal parseDecimal(String raw, String field, String fileName, int rec) {
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new StorageException("Invalid decimal for " + field + " ('" + raw + "') in " + fileName + " at record " + rec + ".", ex);
        }
    }

    private static LocalDate parseDate(String raw, String field, String fileName, int rec) {
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new StorageException("Invalid date for " + field + " ('" + raw + "') in " + fileName + " at record " + rec + ".", ex);
        }
    }

    private static boolean parseBooleanStrict(String raw, String field, String fileName, int rec) {
        String s = raw.trim();
        if ("true".equalsIgnoreCase(s)) {
            return true;
        }
        if ("false".equalsIgnoreCase(s)) {
            return false;
        }
        throw new StorageException("Invalid boolean for " + field + " ('" + raw + "') in " + fileName + " at record " + rec + ".");
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, String field, String fileName, int rec) {
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new StorageException("Invalid " + field + " ('" + raw + "') in " + fileName + " at record " + rec + ".", ex);
        }
    }
}
