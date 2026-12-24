package com.investassist.service;

import com.investassist.model.Opportunity;
import com.investassist.service.ComparisonResults.BudgetAffordability;
import com.investassist.service.ComparisonResults.OverviewComparison;
import com.investassist.service.ComparisonResults.PairwiseComparison;
import com.investassist.service.ComparisonResults.UnitCostEstimate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;
import org.springframework.stereotype.Service;

/**
 * Pure, deterministic Java service for all opportunity calculations and comparisons.
 *
 * <p>Design rule: Calculations and comparisons happen here in Java, never in an LLM.
 * Expected return percentages are never assumed to be annual or total.</p>
 */
@Service
public class OpportunityComparisonService {

    public static final String RETURN_BASIS_NOTE =
            "The available data does not specify whether expected return percentages are annual or total, "
                    + "and expected returns are not guaranteed.";

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public UnitCostEstimate estimateUnits(Opportunity opportunity, int requestedUnits) {
        Objects.requireNonNull(opportunity, "opportunity must not be null");
        if (requestedUnits < 1) {
            throw new IllegalArgumentException("requestedUnits must be at least 1");
        }

        long totalCostInr = (long) requestedUnits * opportunity.getUnitPriceInr();
        boolean canFulfill = requestedUnits <= opportunity.getUnitsLeft();
        int shortfallUnits = Math.max(0, requestedUnits - opportunity.getUnitsLeft());

        BigDecimal minReturnInr = percentageOf(totalCostInr, opportunity.getExpectedReturnMinPct());
        BigDecimal maxReturnInr = percentageOf(totalCostInr, opportunity.getExpectedReturnMaxPct());

        return new UnitCostEstimate(
                opportunity,
                requestedUnits,
                totalCostInr,
                canFulfill,
                shortfallUnits,
                minReturnInr,
                maxReturnInr,
                RETURN_BASIS_NOTE
        );
    }

    public BudgetAffordability calculateBudgetAffordability(Opportunity opportunity, long budgetInr) {
        Objects.requireNonNull(opportunity, "opportunity must not be null");
        if (budgetInr < 0) {
            throw new IllegalArgumentException("budgetInr must not be negative");
        }

        long unitsAffordableByPrice = budgetInr / opportunity.getUnitPriceInr();
        long purchasableUnits = Math.min(unitsAffordableByPrice, opportunity.getUnitsLeft());
        long totalCostInr = purchasableUnits * opportunity.getUnitPriceInr();
        long remainingBudgetInr = budgetInr - totalCostInr;
        boolean cappedByAvailability = unitsAffordableByPrice > opportunity.getUnitsLeft();
        boolean canAffordAtLeastOne = purchasableUnits >= 1;

        return new BudgetAffordability(
                opportunity,
                budgetInr,
                unitsAffordableByPrice,
                purchasableUnits,
                totalCostInr,
                remainingBudgetInr,
                cappedByAvailability,
                canAffordAtLeastOne
        );
    }

    public List<BudgetAffordability> calculateBudgetAffordabilityForAll(
            List<Opportunity> opportunities,
            long budgetInr
    ) {
        validateNotEmpty(opportunities);
        if (budgetInr < 0) {
            throw new IllegalArgumentException("budgetInr must not be negative");
        }
        return opportunities.stream()
                .map(opp -> calculateBudgetAffordability(opp, budgetInr))
                .toList();
    }

    public PairwiseComparison comparePair(Opportunity first, Opportunity second) {
        Objects.requireNonNull(first, "first opportunity must not be null");
        Objects.requireNonNull(second, "second opportunity must not be null");

        long unitPriceDiffInr = (long) first.getUnitPriceInr() - second.getUnitPriceInr();
        int lockInDiffMonths = first.getLockInMonths() - second.getLockInMonths();
        int unitsLeftDiff = first.getUnitsLeft() - second.getUnitsLeft();
        int firstSpreadPct = returnSpreadPct(first);
        int secondSpreadPct = returnSpreadPct(second);

        int rankComparison = Integer.compare(riskRank(first.getRiskLevel()), riskRank(second.getRiskLevel()));
        String riskComparison = rankComparison < 0 ? "lower" : (rankComparison > 0 ? "higher" : "same");

        return new PairwiseComparison(
                first,
                second,
                unitPriceDiffInr,
                lockInDiffMonths,
                unitsLeftDiff,
                firstSpreadPct,
                secondSpreadPct,
                riskComparison,
                RETURN_BASIS_NOTE
        );
    }

    public OverviewComparison compareAll(List<Opportunity> opportunities) {
        validateNotEmpty(opportunities);

        Map<String, Long> totalRemainingValueById = new LinkedHashMap<>();
        for (Opportunity opp : opportunities) {
            totalRemainingValueById.put(opp.getId(), totalRemainingInventoryValueInr(opp));
        }

        return new OverviewComparison(
                List.copyOf(opportunities),
                findMinBy(opportunities, Opportunity::getUnitPriceInr),
                findMaxBy(opportunities, Opportunity::getUnitPriceInr),
                findMinBy(opportunities, Opportunity::getLockInMonths),
                findMaxBy(opportunities, Opportunity::getLockInMonths),
                findMinBy(opportunities, opp -> riskRank(opp.getRiskLevel())),
                findMaxBy(opportunities, opp -> riskRank(opp.getRiskLevel())),
                findMaxBy(opportunities, Opportunity::getExpectedReturnMinPct),
                findMaxBy(opportunities, Opportunity::getExpectedReturnMaxPct),
                findMinBy(opportunities, Opportunity::getUnitsLeft),
                findMaxBy(opportunities, Opportunity::getUnitsLeft),
                Collections.unmodifiableMap(totalRemainingValueById),
                RETURN_BASIS_NOTE
        );
    }

    public List<Opportunity> filterByRisk(List<Opportunity> opportunities, String riskLevel) {
        validateNotEmpty(opportunities);
        int targetRank = riskRank(riskLevel);
        return opportunities.stream()
                .filter(opp -> riskRank(opp.getRiskLevel()) == targetRank)
                .toList();
    }

    public List<Opportunity> filterByMaxLockInMonths(List<Opportunity> opportunities, int maxMonths) {
        validateNotEmpty(opportunities);
        if (maxMonths < 0) {
            throw new IllegalArgumentException("maxMonths must not be negative");
        }
        return opportunities.stream()
                .filter(opp -> opp.getLockInMonths() <= maxMonths)
                .toList();
    }

    public List<Opportunity> filterByMaxUnitPrice(List<Opportunity> opportunities, long maxPriceInr) {
        validateNotEmpty(opportunities);
        if (maxPriceInr < 0) {
            throw new IllegalArgumentException("maxPriceInr must not be negative");
        }
        return opportunities.stream()
                .filter(opp -> opp.getUnitPriceInr() <= maxPriceInr)
                .toList();
    }

    public long totalRemainingInventoryValueInr(Opportunity opportunity) {
        Objects.requireNonNull(opportunity, "opportunity must not be null");
        return (long) opportunity.getUnitPriceInr() * opportunity.getUnitsLeft();
    }

    public int returnSpreadPct(Opportunity opportunity) {
        Objects.requireNonNull(opportunity, "opportunity must not be null");
        return opportunity.getExpectedReturnMaxPct() - opportunity.getExpectedReturnMinPct();
    }

    public int riskRank(String riskLevel) {
        if (riskLevel == null) {
            throw new IllegalArgumentException("riskLevel must not be null");
        }
        return switch (riskLevel.trim().toLowerCase(Locale.ROOT)) {
            case "low" -> 1;
            case "medium" -> 2;
            case "high" -> 3;
            default -> throw new IllegalArgumentException("Unknown risk level: " + riskLevel);
        };
    }

    private BigDecimal percentageOf(long amountInr, int pct) {
        return BigDecimal.valueOf(amountInr)
                .multiply(BigDecimal.valueOf(pct))
                .divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private void validateNotEmpty(List<Opportunity> opportunities) {
        if (opportunities == null || opportunities.isEmpty()) {
            throw new IllegalArgumentException("opportunities must not be null or empty");
        }
    }

    private List<Opportunity> findMinBy(List<Opportunity> opportunities, ToIntFunction<Opportunity> extractor) {
        int min = opportunities.stream().mapToInt(extractor).min().orElseThrow();
        return opportunities.stream().filter(opp -> extractor.applyAsInt(opp) == min).toList();
    }

    private List<Opportunity> findMaxBy(List<Opportunity> opportunities, ToIntFunction<Opportunity> extractor) {
        int max = opportunities.stream().mapToInt(extractor).max().orElseThrow();
        return opportunities.stream().filter(opp -> extractor.applyAsInt(opp) == max).toList();
    }
}
