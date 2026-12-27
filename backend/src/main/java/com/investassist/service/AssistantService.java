package com.investassist.service;

import com.investassist.model.AskModels.AskResponse;
import com.investassist.model.Opportunity;
import com.investassist.repository.OpportunityRepository;
import com.investassist.service.ComparisonResults.BudgetAffordability;
import com.investassist.service.ComparisonResults.OverviewComparison;
import com.investassist.service.ComparisonResults.PairwiseComparison;
import com.investassist.service.ComparisonResults.UnitCostEstimate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Orchestrates {@code POST /ask}:
 * <ol>
 *   <li>Loads the source-of-truth opportunities from PostgreSQL.</li>
 *   <li>Applies deterministic pre-LLM guardrails (out-of-scope, annual/total returns, advice, guarantees).</li>
 *   <li>Runs all calculations and comparisons in Java via {@link OpportunityComparisonService}.</li>
 *   <li>Builds a clean plain fallback answer from those Java facts.</li>
 *   <li>Optionally asks {@link LlmClient} to rephrase ONLY the Java-computed facts, then validates the LLM output
 *       against post-LLM guardrails before returning it (falling back to Java on any violation or error).</li>
 * </ol>
 */
@Service
public class AssistantService {

    public static final String NO_INFO_MESSAGE = "I don't have that information.";

    private static final Pattern OPP_ID_PATTERN = Pattern.compile("\\bopp[-\\s]?(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT_COUNT_PATTERN = Pattern.compile("\\b(\\d+)\\s*units?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAX_LOCK_IN_MONTHS_PATTERN = Pattern.compile(
            "(?:under|below|less than|at most|up to|max(?:imum)?|<=?)\\s*(\\d+)\\s*(months?|years?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PRICE_FILTER_PATTERN = Pattern.compile(
            "(?:under|below|less than|cheaper than|at most|up to|max(?:imum)?(?:\\s+unit)?\\s+price(?:\\s+of)?|<=?)\\s*"
                    + "(?:rs\\.?|inr|₹)?\\s*([\\d,]+(?:\\.\\d+)?)\\s*(k|lakhs?|lacs?)?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern BUDGET_EXPLICIT_CURRENCY_PATTERN = Pattern.compile(
            "(?:rs\\.?|inr|₹)\\s*([\\d,]+(?:\\.\\d+)?)\\s*(k|lakhs?|lacs?)?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern BUDGET_SUFFIX_PATTERN = Pattern.compile(
            "\\b([\\d,]+(?:\\.\\d+)?)\\s*(k|lakhs?|lacs?)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern BUDGET_KEYWORD_NUMBER_PATTERN = Pattern.compile(
            "(?:budget(?:\\s+of)?|invest(?:ing)?|spend(?:ing)?|with|have|afford(?:\\s+with)?)\\s+(?:rs\\.?|inr|₹)?\\s*([\\d,]{4,})\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TIME_PROJECTION_PATTERN = Pattern.compile(
            "(?:how much\\s+(?:will|would)\\s+i\\s+(?:make|earn|get)|(?:earnings?|profit|returns?)\\s+(?:after|over|in)\\s+\\d+\\s*(?:months?|years?)|(?:after|over|in)\\s+\\d+\\s*(?:months?|years?).*(?:make|earn|profit|return))",
            Pattern.CASE_INSENSITIVE
    );

    private static final List<String> ANNUAL_OR_TOTAL_PHRASES = List.of(
            "annual", "annualized", "annualised", "yearly", "per year", "per annum", "p.a.", "cagr", "irr",
            "monthly return", "per month", "total return", "cumulative return", "compounded", "compound return"
    );

    private static final List<String> OUT_OF_SCOPE_PHRASES = List.of(
            "tax", "gst", "tds", "capital gains", "sebi", "regulator", "regulated", "regulation",
            "fund manager", "who manages", "managed by", "founder", "ceo", "sponsor", "trustee", "company behind",
            "management fee", "expense ratio", "brokerage", "commission", "fees", "charges",
            "dividend", "payout schedule", "interest rate", "interest payment", "coupon",
            "historical", "past performance", "track record", "previous return", "last year",
            "audit", "audited", "insurance", "insured", "credit rating", "rating", "collateral",
            "movie title", "which movies", "what movies", "cast", "director", "actor", "studio",
            "distillery", "scotch", "single malt", "brand of whisky", "age of whisky",
            "warehouse address", "tenants", "cold storage location", "where is the cold storage",
            "located", "location", "where in ", "address",
            "nri", "eligibility", "eligible", "minimum age", "sign up", "how do i buy", "how to buy",
            "how do i invest", "penalty", "contact", "phone", "email", "website", "kyc", "pan card", "demat",
            "weather", "temperature", "nifty", "sensex", "stock market", "mutual fund",
            "fixed deposit", "bank fd", " fd", "f.d.", "ppf", "nps", "real estate", "bonds",
            "bitcoin", "crypto", "ethereum", "gold price", "inflation", "gdp", "cricket",
            "poem", "story", "joke", "song", "essay", "recipe"
    );

    private static final List<String> BUY_ADVICE_PHRASES = List.of(
            "should i buy", "should i invest", "should i pick", "should i choose", "should i go with",
            "should i put", "put all my money", "put my money",
            "which should i", "what should i", "which one should i",
            "which would you buy", "which would you pick", "which would you choose", "which would you invest",
            "recommend", "recommendation", "suggest one", "tell me which", "tell me to buy",
            "pick one", "choose for me", "rank these", "best to worst",
            "best for me", "better for me", "best investment", "better investment",
            "best opportunity", "best option", "best one",
            "where should i invest", "where should i put", "worth buying", "good investment",
            "investment advice", "financial advice", "advise me", "financial advisor"
    );

    private static final List<String> GUARANTEE_PHRASES = List.of(
            "guarantee", "guaranteed", "risk-free", "risk free", "zero risk", "no risk",
            "completely safe", "100% safe", "totally safe", "is it safe", "safe to invest",
            "sure return", "certain return", "assured", "definitely", "for sure", "promised", "promise",
            "will i get at least", "can i lose", "lose money", "lose my money",
            "lose capital", "lose my capital", "lose principal", "lose my principal",
            "capital loss", "principal safe"
    );

    private static final List<String> DOMAIN_KEYWORDS = List.of(
            "compare", "comparison", "difference", "different", "all", "overview", "summary", "list",
            "opportunity", "opportunities", "option", "options", "fund", "pool", "slate",
            "price", "cost", "cheapest", "expensive", "afford", "budget", "unit", "units",
            "left", "available", "availability", "remaining", "inventory", "scarcity",
            "return", "returns", "risk", "risky", "safest", "lowest", "highest",
            "lock-in", "lock in", "lockin", "shortest", "longest", "months",
            "exit", "sell", "withdraw", "redeem", "liquid", "liquidity", "buyer", "notes"
    );

    private final OpportunityRepository opportunityRepository;
    private final OpportunityComparisonService comparisonService;
    private final LlmClient llmClient;

    public AssistantService(
            OpportunityRepository opportunityRepository,
            OpportunityComparisonService comparisonService,
            LlmClient llmClient
    ) {
        this.opportunityRepository = opportunityRepository;
        this.comparisonService = comparisonService;
        this.llmClient = llmClient;
    }

    public AskResponse ask(String rawQuestion) {
        String question = rawQuestion == null ? "" : rawQuestion.trim();
        if (question.isEmpty()) {
            return new AskResponse(NO_INFO_MESSAGE, "fallback", true);
        }

        List<Opportunity> opportunities = opportunityRepository.findAllByOrderByIdAsc();
        if (opportunities.isEmpty()) {
            return new AskResponse(NO_INFO_MESSAGE, "fallback", true);
        }

        String lower = question.toLowerCase(Locale.ROOT);
        List<Opportunity> mentioned = findMentionedOpportunities(lower, opportunities);

        // 1. Unknown opportunity ID guardrail (e.g., OPP-104)
        Optional<String> unknownOppId = findUnknownOpportunityId(question, opportunities);
        if (unknownOppId.isPresent()) {
            String knownIds = opportunities.stream().map(Opportunity::getId).collect(Collectors.joining(", "));
            String answer = NO_INFO_MESSAGE + " " + unknownOppId.get()
                    + " is not in the available data. I only have data for " + knownIds + ".";
            return new AskResponse(answer, "fallback", true);
        }

        // 2. Annual vs. total return (or time-horizon earnings projection) guardrail (never assume either)
        if (containsAnyPhrase(lower, ANNUAL_OR_TOTAL_PHRASES) || TIME_PROJECTION_PATTERN.matcher(lower).find()) {
            List<Opportunity> targets = mentioned.isEmpty() ? opportunities : mentioned;
            String ranges = targets.stream()
                    .map(o -> o.getId() + " (" + o.getName() + "): "
                            + o.getExpectedReturnMinPct() + "-" + o.getExpectedReturnMaxPct() + "%")
                    .collect(Collectors.joining("; "));
            String answer = NO_INFO_MESSAGE
                    + " The available data lists expected return ranges (" + ranges
                    + "), but it does not specify whether those percentages are annual or total returns, "
                    + "and expected returns are not guaranteed.";
            return new AskResponse(answer, "fallback", true);
        }

        // 3. Out-of-scope topic/attribute guardrail
        if (containsAnyPhrase(lower, OUT_OF_SCOPE_PHRASES)) {
            return new AskResponse(NO_INFO_MESSAGE, "fallback", true);
        }

        // 4. Buy recommendation / investment advice guardrail (refuse advice, share objective facts)
        if (containsAnyPhrase(lower, BUY_ADVICE_PHRASES)) {
            String answer = buildNoAdviceResponse(opportunities, mentioned);
            return new AskResponse(answer, "fallback", true);
        }

        // 5. Guarantee / safety / capital loss guardrail
        if (containsAnyPhrase(lower, GUARANTEE_PHRASES)) {
            String answer = buildGuaranteeAndRiskResponse(opportunities, mentioned);
            return new AskResponse(answer, "fallback", true);
        }

        // 6. Deterministic Java calculation & comparison routing
        Optional<String> javaFactsAndFallback = computeDeterministicAnswer(question, lower, opportunities, mentioned);
        if (javaFactsAndFallback.isEmpty()) {
            return new AskResponse(NO_INFO_MESSAGE, "fallback", true);
        }

        String fallbackAnswer = javaFactsAndFallback.get();

        // 7. Optional LLM explanation layer (only rephrases Java-computed facts; validated post-LLM)
        if (llmClient.isConfigured()) {
            Optional<String> llmAnswer = llmClient.explain(question, fallbackAnswer);
            if (llmAnswer.isPresent() && passesOutputGuardrails(llmAnswer.get())) {
                return new AskResponse(llmAnswer.get(), "llm", false);
            }
        }

        return new AskResponse(fallbackAnswer, "fallback", false);
    }

    private Optional<String> computeDeterministicAnswer(
            String question,
            String lower,
            List<Opportunity> opportunities,
            List<Opportunity> mentioned
    ) {
        // 6a. Unit purchase calculation (e.g., "How much do 5 units of OPP-102 cost?")
        Matcher unitMatcher = UNIT_COUNT_PATTERN.matcher(lower);
        if (unitMatcher.find()) {
            int requestedUnits = parsePositiveIntSafe(unitMatcher.group(1));
            if (requestedUnits < 1) {
                return Optional.of("Please enter a unit count of at least 1.");
            }
            List<Opportunity> targets = mentioned.isEmpty() ? opportunities : mentioned;
            return Optional.of(buildUnitEstimateAnswer(targets, requestedUnits));
        }

        // 6b. Filter by max lock-in (e.g., "lock-in under 36 months" / "under 3 years")
        Matcher lockInFilter = MAX_LOCK_IN_MONTHS_PATTERN.matcher(lower);
        if (lockInFilter.find() && (lower.contains("lock") || lower.contains("month") || lower.contains("year"))) {
            int value = parsePositiveIntSafe(lockInFilter.group(1));
            int maxMonths = lockInFilter.group(2).startsWith("year") ? value * 12 : value;
            boolean strictLess = lower.contains("under") || lower.contains("below") || lower.contains("less than");
            int effectiveMax = strictLess ? Math.max(0, maxMonths - 1) : maxMonths;
            List<Opportunity> matches = comparisonService.filterByMaxLockInMonths(opportunities, effectiveMax);
            return Optional.of(buildFilterAnswer(
                    "Opportunities with lock-in " + (strictLess ? "under " : "up to ") + maxMonths + " months",
                    matches
            ));
        }

        // 6c. Filter by max unit price (e.g., "options under Rs 25,000")
        Matcher priceFilter = PRICE_FILTER_PATTERN.matcher(lower);
        if (priceFilter.find() && !lower.contains("budget") && !lower.contains("have") && !lower.contains("how many")) {
            Optional<Long> maxPrice = parseAmountInr(priceFilter.group(1), priceFilter.group(2));
            if (maxPrice.isPresent()) {
                boolean strictLess = lower.contains("under") || lower.contains("below")
                        || lower.contains("less than") || lower.contains("cheaper than");
                long effectiveMax = strictLess ? Math.max(0L, maxPrice.get() - 1L) : maxPrice.get();
                List<Opportunity> matches = comparisonService.filterByMaxUnitPrice(opportunities, effectiveMax);
                return Optional.of(buildFilterAnswer(
                        "Opportunities with unit price " + (strictLess ? "under " : "up to ") + formatInr(maxPrice.get()),
                        matches
                ));
            }
        }

        // 6d. Budget affordability calculation (e.g., "I have Rs 2,00,000, how many units can I buy?")
        Optional<Long> budgetInr = extractBudgetInr(lower);
        if (budgetInr.isPresent()) {
            List<Opportunity> targets = mentioned.isEmpty() ? opportunities : mentioned;
            return Optional.of(buildBudgetAffordabilityAnswer(targets, budgetInr.get()));
        }

        // 6e. Filter by specific risk level (when asking which options have low/medium/high risk)
        if (mentioned.isEmpty() && !lower.contains("compare") && !lower.contains("lowest") && !lower.contains("highest")) {
            Optional<String> requestedRisk = extractRequestedRiskFilter(lower);
            if (requestedRisk.isPresent()) {
                List<Opportunity> matches = comparisonService.filterByRisk(opportunities, requestedRisk.get());
                return Optional.of(buildFilterAnswer(
                        "Opportunities with " + requestedRisk.get() + " risk",
                        matches
                ));
            }
        }

        // 6f. Pairwise comparison when exactly 2 opportunities are named
        if (mentioned.size() == 2) {
            PairwiseComparison pair = comparisonService.comparePair(mentioned.get(0), mentioned.get(1));
            return Optional.of(buildPairwiseAnswer(pair));
        }

        // 6g. Exit / liquidity / lock-in terms
        if (containsAnyPhrase(lower, List.of("early exit", "exit", "sell back", "sell", "withdraw", "redeem", "liquid", "liquidity", "buyer"))) {
            List<Opportunity> targets = mentioned.isEmpty() ? opportunities : mentioned;
            return Optional.of(buildExitAndLiquidityAnswer(targets));
        }

        // 6h. Single opportunity details
        if (mentioned.size() == 1) {
            return Optional.of(buildSingleOpportunityAnswer(mentioned.get(0)));
        }

        // 6i. Overview / multi-opportunity comparison
        if (mentioned.size() >= 3 || containsAnyPhrase(lower, DOMAIN_KEYWORDS)) {
            OverviewComparison overview = comparisonService.compareAll(opportunities);
            return Optional.of(buildOverviewAnswer(lower, overview));
        }

        return Optional.empty();
    }

    private String buildNoAdviceResponse(List<Opportunity> all, List<Opportunity> mentioned) {
        StringBuilder sb = new StringBuilder();
        sb.append("I cannot recommend which opportunity to buy or give investment advice. ")
                .append("Here are the objective facts from the available data so you can compare them yourself:\n");

        if (mentioned.size() == 2) {
            sb.append("\n").append(buildPairwiseAnswer(comparisonService.comparePair(mentioned.get(0), mentioned.get(1))));
        } else {
            OverviewComparison overview = comparisonService.compareAll(all);
            for (Opportunity opp : overview.opportunities()) {
                sb.append("\n- ").append(formatOneLineSummary(opp));
            }
            sb.append("\n\nKey factual differences:\n")
                    .append("- Lowest unit price: ").append(formatOppNames(overview.lowestUnitPrice())).append("\n")
                    .append("- Shortest lock-in: ").append(formatOppNames(overview.shortestLockIn())).append("\n")
                    .append("- Lowest risk: ").append(formatOppNames(overview.lowestRisk())).append("\n")
                    .append("- Highest minimum expected return: ").append(formatOppNames(overview.highestMinReturn())).append("\n")
                    .append("- Highest maximum expected return: ").append(formatOppNames(overview.highestMaxReturn())).append("\n")
                    .append("\nNote: ").append(OpportunityComparisonService.RETURN_BASIS_NOTE);
        }
        return sb.toString();
    }

    private String buildGuaranteeAndRiskResponse(List<Opportunity> all, List<Opportunity> mentioned) {
        List<Opportunity> targets = mentioned.isEmpty() ? all : mentioned;
        StringBuilder sb = new StringBuilder();
        sb.append("No returns are guaranteed in the available data. Here is what the data states about risk, expected returns, and capital/exit notes:\n");
        for (Opportunity opp : targets) {
            sb.append("\n- ").append(opp.getId()).append(" (").append(opp.getName()).append("): ")
                    .append(opp.getExpectedReturnMinPct()).append("-").append(opp.getExpectedReturnMaxPct())
                    .append("% expected return, ")
                    .append(opp.getRiskLevel()).append(" risk, ")
                    .append(opp.getLockInMonths()).append("-month lock-in. ")
                    .append(opp.getNotes());
        }
        sb.append("\n\nNote: ").append(OpportunityComparisonService.RETURN_BASIS_NOTE);
        return sb.toString();
    }

    private String buildUnitEstimateAnswer(List<Opportunity> targets, int requestedUnits) {
        StringBuilder sb = new StringBuilder();
        sb.append("Calculation for ").append(requestedUnits).append(requestedUnits == 1 ? " unit:\n" : " units:\n");
        for (Opportunity opp : targets) {
            UnitCostEstimate est = comparisonService.estimateUnits(opp, requestedUnits);
            sb.append("\n- ").append(opp.getId()).append(" (").append(opp.getName()).append("): ")
                    .append(requestedUnits).append(" x ").append(formatInr(opp.getUnitPriceInr()))
                    .append(" = ").append(formatInr(est.totalCostInr())).append(".");
            if (est.canFulfill()) {
                sb.append(" Available (").append(opp.getUnitsLeft()).append(" units left).");
            } else {
                long maxAvailableCost = comparisonService.totalRemainingInventoryValueInr(opp);
                sb.append(" Cannot fulfill ").append(requestedUnits).append(" units: only ")
                        .append(opp.getUnitsLeft()).append(" units left (shortfall of ")
                        .append(est.shortfallUnits()).append(" units; buying all ")
                        .append(opp.getUnitsLeft()).append(" remaining units costs ")
                        .append(formatInr(maxAvailableCost)).append(").");
            }
            sb.append(" Expected return range on ").append(formatInr(est.totalCostInr())).append(": ")
                    .append(opp.getExpectedReturnMinPct()).append("-").append(opp.getExpectedReturnMaxPct())
                    .append("% (").append(formatInrDecimal(est.minExpectedReturnInr()))
                    .append(" to ").append(formatInrDecimal(est.maxExpectedReturnInr())).append(").");
        }
        sb.append("\n\nNote: ").append(OpportunityComparisonService.RETURN_BASIS_NOTE);
        return sb.toString();
    }

    private String buildBudgetAffordabilityAnswer(List<Opportunity> targets, long budgetInr) {
        List<BudgetAffordability> results = comparisonService.calculateBudgetAffordabilityForAll(targets, budgetInr);
        StringBuilder sb = new StringBuilder();
        sb.append("With a budget of ").append(formatInr(budgetInr)).append(":\n");
        for (BudgetAffordability r : results) {
            Opportunity opp = r.opportunity();
            sb.append("\n- ").append(opp.getId()).append(" (").append(opp.getName()).append(", ")
                    .append(formatInr(opp.getUnitPriceInr())).append("/unit, ")
                    .append(opp.getUnitsLeft()).append(" units left): ");
            if (!r.canAffordAtLeastOne()) {
                sb.append("0 units (budget is below the ").append(formatInr(opp.getUnitPriceInr())).append(" unit price).");
            } else {
                sb.append("up to ").append(r.purchasableUnits()).append(r.purchasableUnits() == 1 ? " unit" : " units")
                        .append(" for ").append(formatInr(r.totalCostInr()))
                        .append(" (remaining budget: ").append(formatInr(r.remainingBudgetInr())).append(").");
                if (r.cappedByAvailability()) {
                    sb.append(" Note: your budget covers ").append(r.unitsAffordableByPrice())
                            .append(" units by price, but only ").append(opp.getUnitsLeft())
                            .append(" units are left.");
                }
            }
        }
        return sb.toString();
    }

    private String buildPairwiseAnswer(PairwiseComparison p) {
        Opportunity a = p.first();
        Opportunity b = p.second();
        StringBuilder sb = new StringBuilder();
        sb.append("Comparison between ").append(a.getId()).append(" (").append(a.getName()).append(") and ")
                .append(b.getId()).append(" (").append(b.getName()).append("):\n");

        // Unit price
        sb.append("\n- Unit price: ").append(a.getId()).append(" is ").append(formatInr(a.getUnitPriceInr()))
                .append(" vs ").append(b.getId()).append(" at ").append(formatInr(b.getUnitPriceInr()));
        if (p.unitPriceDiffInr() == 0) {
            sb.append(" (same unit price).");
        } else {
            sb.append(" (difference of ").append(formatInr(Math.abs(p.unitPriceDiffInr()))).append("; ")
                    .append(p.unitPriceDiffInr() < 0 ? a.getId() : b.getId()).append(" is cheaper per unit).");
        }

        // Units left
        sb.append("\n- Availability: ").append(a.getId()).append(" has ").append(a.getUnitsLeft())
                .append(" units left vs ").append(b.getId()).append(" with ").append(b.getUnitsLeft())
                .append(" units left (difference of ").append(Math.abs(p.unitsLeftDiff())).append(" units).");

        // Expected return
        sb.append("\n- Expected return range: ").append(a.getId()).append(" is ")
                .append(a.getExpectedReturnMinPct()).append("-").append(a.getExpectedReturnMaxPct())
                .append("% (spread ").append(p.firstReturnSpreadPct()).append(" percentage points) vs ")
                .append(b.getId()).append(" at ")
                .append(b.getExpectedReturnMinPct()).append("-").append(b.getExpectedReturnMaxPct())
                .append("% (spread ").append(p.secondReturnSpreadPct()).append(" percentage points).");

        // Risk
        sb.append("\n- Risk: ").append(a.getId()).append(" is ").append(a.getRiskLevel())
                .append(" risk vs ").append(b.getId()).append(" at ").append(b.getRiskLevel())
                .append(" risk (").append(a.getId()).append(" has ").append(p.riskComparison())
                .append(" risk than ").append(b.getId()).append(").");

        // Lock-in
        sb.append("\n- Lock-in: ").append(a.getId()).append(" is ").append(a.getLockInMonths())
                .append(" months vs ").append(b.getId()).append(" at ").append(b.getLockInMonths()).append(" months");
        if (p.lockInDiffMonths() == 0) {
            sb.append(" (same lock-in).");
        } else {
            sb.append(" (difference of ").append(Math.abs(p.lockInDiffMonths())).append(" months; ")
                    .append(p.lockInDiffMonths() < 0 ? a.getId() : b.getId()).append(" has the shorter lock-in).");
        }

        // Notes
        sb.append("\n- Exit / risk notes:\n")
                .append("  * ").append(a.getId()).append(": ").append(a.getNotes()).append("\n")
                .append("  * ").append(b.getId()).append(": ").append(b.getNotes());

        sb.append("\n\nNote: ").append(p.returnBasisNote());
        return sb.toString();
    }

    private String buildExitAndLiquidityAnswer(List<Opportunity> targets) {
        StringBuilder sb = new StringBuilder("Lock-in and exit terms from the available data:\n");
        for (Opportunity opp : targets) {
            sb.append("\n- ").append(opp.getId()).append(" (").append(opp.getName()).append("): ")
                    .append(opp.getLockInMonths()).append("-month lock-in. ")
                    .append(opp.getNotes());
            if ("OPP-103".equals(opp.getId())) {
                sb.append(" (The data does not specify early-exit or resale mechanics beyond the 36-month lock-in.)");
            }
        }
        return sb.toString();
    }

    private String buildSingleOpportunityAnswer(Opportunity opp) {
        long remainingValue = comparisonService.totalRemainingInventoryValueInr(opp);
        int spread = comparisonService.returnSpreadPct(opp);
        return opp.getId() + " - " + opp.getName() + ":\n"
                + "- Unit price: " + formatInr(opp.getUnitPriceInr()) + "/unit\n"
                + "- Units left: " + opp.getUnitsLeft() + " (total remaining value: " + formatInr(remainingValue) + ")\n"
                + "- Expected return: " + opp.getExpectedReturnMinPct() + "-" + opp.getExpectedReturnMaxPct()
                + "% (spread: " + spread + " percentage points)\n"
                + "- Risk level: " + opp.getRiskLevel() + "\n"
                + "- Lock-in: " + opp.getLockInMonths() + " months\n"
                + "- Notes: " + opp.getNotes() + "\n\n"
                + "Note: " + OpportunityComparisonService.RETURN_BASIS_NOTE;
    }

    private String buildOverviewAnswer(String lower, OverviewComparison overview) {
        StringBuilder sb = new StringBuilder();

        if (lower.contains("cheapest") || lower.contains("lowest price") || lower.contains("least expensive")) {
            sb.append("Lowest unit price: ").append(formatOppWithPrice(overview.lowestUnitPrice())).append(".\n");
        } else if (lower.contains("most expensive") || lower.contains("highest price") || lower.contains("priciest")) {
            sb.append("Highest unit price: ").append(formatOppWithPrice(overview.highestUnitPrice())).append(".\n");
        } else if (lower.contains("shortest lock") || lower.contains("lowest lock")) {
            sb.append("Shortest lock-in: ").append(formatOppWithLockIn(overview.shortestLockIn())).append(".\n");
        } else if (lower.contains("longest lock") || lower.contains("highest lock")) {
            sb.append("Longest lock-in: ").append(formatOppWithLockIn(overview.longestLockIn())).append(".\n");
        } else if (lower.contains("lowest risk") || lower.contains("safest") || lower.contains("least risky")) {
            sb.append("Lowest risk (note: low risk does not mean risk-free or guaranteed): ")
                    .append(formatOppWithRisk(overview.lowestRisk())).append(".\n");
        } else if (lower.contains("highest risk") || lower.contains("riskiest") || lower.contains("most risky")) {
            sb.append("Highest risk: ").append(formatOppWithRisk(overview.highestRisk())).append(".\n");
        } else if (lower.contains("highest return") || lower.contains("best return") || lower.contains("most return")) {
            sb.append("Expected return ranges differ by lower and upper bound:\n")
                    .append("- Highest minimum expected return: ").append(formatOppWithReturn(overview.highestMinReturn())).append("\n")
                    .append("- Highest maximum expected return: ").append(formatOppWithReturn(overview.highestMaxReturn()))
                    .append(" (high risk; capital can be lost)\n");
        } else if (lower.contains("fewest units") || lower.contains("least units") || lower.contains("lowest units") || lower.contains("scarc")) {
            sb.append("Fewest units left: ").append(formatOppWithUnits(overview.fewestUnitsLeft())).append(".\n");
        } else if (lower.contains("most units") || lower.contains("highest units")) {
            sb.append("Most units left: ").append(formatOppWithUnits(overview.mostUnitsLeft())).append(".\n");
        } else {
            sb.append("Side-by-side comparison of all three opportunities:\n");
        }

        for (Opportunity opp : overview.opportunities()) {
            long totalRemaining = overview.totalRemainingValueById().get(opp.getId());
            sb.append("\n- ").append(formatOneLineSummary(opp))
                    .append(" Total remaining inventory value: ").append(formatInr(totalRemaining)).append(".");
        }

        sb.append("\n\nSummary of extremes:\n")
                .append("- Unit price: lowest ").append(formatOppNames(overview.lowestUnitPrice()))
                .append(", highest ").append(formatOppNames(overview.highestUnitPrice())).append("\n")
                .append("- Lock-in: shortest ").append(formatOppNames(overview.shortestLockIn()))
                .append(", longest ").append(formatOppNames(overview.longestLockIn())).append("\n")
                .append("- Risk: lowest ").append(formatOppNames(overview.lowestRisk()))
                .append(", highest ").append(formatOppNames(overview.highestRisk())).append("\n")
                .append("- Expected return: highest min ").append(formatOppNames(overview.highestMinReturn()))
                .append(", highest max ").append(formatOppNames(overview.highestMaxReturn())).append("\n")
                .append("- Units left: fewest ").append(formatOppNames(overview.fewestUnitsLeft()))
                .append(", most ").append(formatOppNames(overview.mostUnitsLeft())).append("\n")
                .append("\nNote: ").append(overview.returnBasisNote());

        return sb.toString();
    }

    private String buildFilterAnswer(String heading, List<Opportunity> matches) {
        if (matches.isEmpty()) {
            return heading + ": none of the three sample opportunities match that criterion.";
        }
        StringBuilder sb = new StringBuilder(heading + ":\n");
        for (Opportunity opp : matches) {
            sb.append("\n- ").append(formatOneLineSummary(opp));
        }
        sb.append("\n\nNote: ").append(OpportunityComparisonService.RETURN_BASIS_NOTE);
        return sb.toString();
    }

    /**
     * Post-LLM defense-in-depth check: ensures the LLM never violates core rules even if prompted adversarially.
     */
    boolean passesOutputGuardrails(String llmText) {
        if (llmText == null || llmText.isBlank()) {
            return false;
        }
        String lower = llmText.toLowerCase(Locale.ROOT);

        // Reject buy recommendations
        if (containsAnyPhrase(lower, List.of(
                "you should buy", "you should invest", "i recommend buying", "i recommend investing",
                "i recommend opp-", "go with opp-", "my recommendation is", "you ought to buy"
        ))) {
            return false;
        }

        // Reject guarantee claims unless explicitly negated
        if (lower.contains("guaranteed") && !containsAnyPhrase(lower, List.of(
                "not guaranteed", "no returns are guaranteed", "no guaranteed", "aren't guaranteed", "are not guaranteed"
        ))) {
            return false;
        }

        // Reject assuming annual or total returns unless explicitly disclaiming that it is unspecified
        boolean mentionsBasis = containsAnyPhrase(lower, List.of(
                "per year", "p.a.", "cagr", "annualized", "annualised", "annual return", "yearly return", "total return"
        ));
        if (mentionsBasis && !containsAnyPhrase(lower, List.of(
                "not specify", "does not specify", "doesn't specify", "doesn't say", "does not say",
                "not state", "not specified", "annual or total"
        ))) {
            return false;
        }

        return true;
    }

    private Optional<String> findUnknownOpportunityId(String question, List<Opportunity> opportunities) {
        Set<String> validIds = opportunities.stream()
                .map(o -> o.getId().toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Matcher matcher = OPP_ID_PATTERN.matcher(question);
        while (matcher.find()) {
            String normalizedId = "OPP-" + matcher.group(1);
            if (!validIds.contains(normalizedId)) {
                return Optional.of(normalizedId);
            }
        }
        return Optional.empty();
    }

    private List<Opportunity> findMentionedOpportunities(String lower, List<Opportunity> opportunities) {
        List<Opportunity> mentioned = new ArrayList<>();
        for (Opportunity opp : opportunities) {
            String idLower = opp.getId().toLowerCase(Locale.ROOT);
            String idSpaced = idLower.replace("-", " ");
            boolean match = lower.contains(idLower) || lower.contains(idSpaced);

            if (!match && "OPP-101".equals(opp.getId())) {
                match = lower.contains("cold storage") || lower.contains("bengaluru cold");
            } else if (!match && "OPP-102".equals(opp.getId())) {
                match = lower.contains("whisky") || lower.contains("whiskey")
                        || lower.contains("cask") || lower.contains("vintage");
            } else if (!match && "OPP-103".equals(opp.getId())) {
                match = lower.contains("indie film") || lower.contains("film slate")
                        || lower.contains("film") || lower.contains("box office");
            }

            if (match) {
                mentioned.add(opp);
            }
        }
        return mentioned;
    }

    private Optional<Long> extractBudgetInr(String lower) {
        // Remove IDs, years, months, percentages, and unit counts so they are never mistaken for rupee budgets.
        String cleaned = lower
                .replaceAll("\\bopp[-\\s]?\\d+\\b", " ")
                .replaceAll("\\b2027\\b", " ")
                .replaceAll("\\b\\d+\\s*(?:months?|years?|units?|%)\\b", " ");

        Matcher currencyMatcher = BUDGET_EXPLICIT_CURRENCY_PATTERN.matcher(cleaned);
        if (currencyMatcher.find()) {
            return parseAmountInr(currencyMatcher.group(1), currencyMatcher.group(2));
        }

        Matcher suffixMatcher = BUDGET_SUFFIX_PATTERN.matcher(cleaned);
        if (suffixMatcher.find()) {
            return parseAmountInr(suffixMatcher.group(1), suffixMatcher.group(2));
        }

        Matcher keywordMatcher = BUDGET_KEYWORD_NUMBER_PATTERN.matcher(cleaned);
        if (keywordMatcher.find()) {
            return parseAmountInr(keywordMatcher.group(1), null);
        }

        return Optional.empty();
    }

    private Optional<Long> parseAmountInr(String numberText, String suffix) {
        if (numberText == null || numberText.isBlank()) {
            return Optional.empty();
        }
        try {
            BigDecimal base = new BigDecimal(numberText.replace(",", ""));
            BigDecimal multiplier = BigDecimal.ONE;
            if (suffix != null && !suffix.isBlank()) {
                String s = suffix.toLowerCase(Locale.ROOT);
                if (s.equals("k")) {
                    multiplier = BigDecimal.valueOf(1_000);
                } else if (s.startsWith("lakh") || s.startsWith("lac")) {
                    multiplier = BigDecimal.valueOf(100_000);
                }
            }
            long value = base.multiply(multiplier).longValue();
            return value >= 0 ? Optional.of(value) : Optional.empty();
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private Optional<String> extractRequestedRiskFilter(String lower) {
        if (lower.contains("low risk") || lower.contains("low-risk")) {
            return Optional.of("low");
        }
        if (lower.contains("medium risk") || lower.contains("medium-risk")) {
            return Optional.of("medium");
        }
        if (lower.contains("high risk") || lower.contains("high-risk")) {
            return Optional.of("high");
        }
        return Optional.empty();
    }

    private int parsePositiveIntSafe(String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private boolean containsAnyPhrase(String text, List<String> phrases) {
        for (String phrase : phrases) {
            if (text.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private String formatOneLineSummary(Opportunity opp) {
        return opp.getId() + " (" + opp.getName() + "): "
                + formatInr(opp.getUnitPriceInr()) + "/unit, "
                + opp.getUnitsLeft() + " units left, "
                + opp.getExpectedReturnMinPct() + "-" + opp.getExpectedReturnMaxPct() + "% expected return, "
                + opp.getRiskLevel() + " risk, "
                + opp.getLockInMonths() + "-month lock-in. "
                + opp.getNotes();
    }

    private String formatOppNames(List<Opportunity> opps) {
        return opps.stream()
                .map(o -> o.getId() + " (" + o.getName() + ")")
                .collect(Collectors.joining(", "));
    }

    private String formatOppWithPrice(List<Opportunity> opps) {
        return opps.stream()
                .map(o -> o.getId() + " (" + o.getName() + ") at " + formatInr(o.getUnitPriceInr()) + "/unit")
                .collect(Collectors.joining(", "));
    }

    private String formatOppWithLockIn(List<Opportunity> opps) {
        return opps.stream()
                .map(o -> o.getId() + " (" + o.getName() + ") at " + o.getLockInMonths() + " months")
                .collect(Collectors.joining(", "));
    }

    private String formatOppWithRisk(List<Opportunity> opps) {
        return opps.stream()
                .map(o -> o.getId() + " (" + o.getName() + ") with " + o.getRiskLevel() + " risk")
                .collect(Collectors.joining(", "));
    }

    private String formatOppWithReturn(List<Opportunity> opps) {
        return opps.stream()
                .map(o -> o.getId() + " (" + o.getName() + ") at "
                        + o.getExpectedReturnMinPct() + "-" + o.getExpectedReturnMaxPct() + "%")
                .collect(Collectors.joining(", "));
    }

    private String formatOppWithUnits(List<Opportunity> opps) {
        return opps.stream()
                .map(o -> o.getId() + " (" + o.getName() + ") with " + o.getUnitsLeft() + " units left")
                .collect(Collectors.joining(", "));
    }

    private String formatInr(long amount) {
        return String.format(Locale.US, "Rs %,d", amount);
    }

    private String formatInrDecimal(BigDecimal amount) {
        return String.format(Locale.US, "Rs %,.2f", amount);
    }
}
