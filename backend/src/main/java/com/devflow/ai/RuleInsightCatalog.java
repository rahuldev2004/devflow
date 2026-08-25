package com.devflow.ai;

import com.devflow.entity.FindingCategory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Everything the reviewer knows, keyed by rule id.
 *
 * <p>Assembled once at startup from {@link SecurityInsights} and {@link CodeInsights},
 * split the same way the rule catalogs are split so that adding a rule and adding its
 * explanation are edits to files that sit next to each other.
 *
 * <p>A missing insight falls back to the category, and that fallback is the reason this
 * class logs. Degrading quietly to generic text is the right runtime behaviour - a
 * review with one vague paragraph beats a failed review - but it is the wrong build
 * behaviour, because nobody notices prose getting slightly worse. The warning is what
 * makes it noticeable, and {@code .tools/verify_insights.py} turns it into a failure.
 */
@Slf4j
@Component
public class RuleInsightCatalog {

    private final Map<String, RuleInsight> byRuleId;
    private final Map<FindingCategory, RuleInsight> byCategory;

    public RuleInsightCatalog() {
        Map<String, RuleInsight> insights = new HashMap<>();
        SecurityInsights.register(insights);
        CodeInsights.register(insights);
        this.byRuleId = Map.copyOf(insights);
        this.byCategory = fallbacks();
        log.debug("Loaded {} rule insight(s)", byRuleId.size());
    }

    /**
     * The insight for a rule, or the category's generic one.
     *
     * @param category used only for the fallback, so a rule id nobody has written an
     *                 insight for still produces category-appropriate prose rather than
     *                 an empty explanation
     */
    public RuleInsight forRule(String ruleId, FindingCategory category) {
        RuleInsight insight = ruleId == null ? null : byRuleId.get(ruleId);
        if (insight != null) {
            return insight;
        }
        log.warn("No insight for rule {} - falling back to the {} default", ruleId, category);
        return byCategory.get(category == null ? FindingCategory.QUALITY : category);
    }

    /** For the completeness check, and for the diagnostics endpoint. */
    public Set<String> ruleIds() {
        return byRuleId.keySet();
    }

    public int size() {
        return byRuleId.size();
    }

    /**
     * Deliberately vague, because a fallback that pretends to specific knowledge is
     * worse than one that admits it has none. Each says what the category means and
     * where to look, and the confidence numbers are low to match.
     */
    private static Map<FindingCategory, RuleInsight> fallbacks() {
        Map<FindingCategory, RuleInsight> map = new EnumMap<>(FindingCategory.class);

        map.put(FindingCategory.SECURITY, RuleInsight.of(
                """
                A security rule matched here, which means this line is reachable from \
                somewhere an attacker can influence, or it hands something sensitive to a \
                place it should not go. Security findings differ from the rest in one way \
                that matters: the cost of being wrong is not proportional to the size of \
                the mistake.""",
                """
                Treat the finding as true until you have shown otherwise, and if a \
                credential is involved, rotate it before anything else - removing it from \
                the source leaves a working copy in the git history.""",
                50));

        map.put(FindingCategory.PERFORMANCE, RuleInsight.of(
                """
                A performance rule matched here. These findings are usually about growth \
                rather than current timing: the code is fast on the data it was written \
                against and gets slower in proportion to something that will increase.""",
                """
                Work out what this scales with - rows, iterations, request volume - and \
                whether that number is bounded. If it is not, the fix is to bound it \
                rather than to make each unit faster.""",
                50));

        map.put(FindingCategory.MAINTAINABILITY, RuleInsight.of(
                """
                A maintainability rule matched here. Nothing is broken; the cost is paid by \
                whoever reads or changes this next, which over a file's life is many more \
                people than wrote it.""",
                """
                Judge it against how often this code changes. A complicated method nobody \
                touches is cheaper to leave alone than a moderately complicated one that \
                is edited every sprint.""",
                45));

        map.put(FindingCategory.QUALITY, RuleInsight.of(
                """
                A quality rule matched here. These are the findings where the code works \
                and still says something misleading - a swallowed error, a stale comment, \
                a name that describes the old behaviour.""",
                """
                Fix it if the change is smaller than the explanation would be. Otherwise \
                leave a note saying why it stays, so the next reader is not left \
                wondering whether it was noticed.""",
                45));

        return map;
    }
}
