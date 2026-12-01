package org.lucoenergia.conluz.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.architecture.supplyactivity.fixture.CutsAtOutPeriods;
import org.lucoenergia.conluz.architecture.supplyactivity.fixture.IgnoresOutPeriods;
import org.lucoenergia.conluz.domain.admin.community.membership.energymetrics.MembershipEnergyMetricsScope;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;
import org.lucoenergia.conluz.infrastructure.admin.community.energy.CommunityEnergyScopeResolverImpl;
import org.lucoenergia.conluz.infrastructure.consumption.GetSupplyEnergyMetricsServiceImpl;
import org.lucoenergia.conluz.infrastructure.consumption.ReferenceMonthResolverImpl;
import org.lucoenergia.conluz.infrastructure.production.plant.surplusclaim.GetPlantSurplusClaimServiceImpl;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Architecture test keeping production figures from counting a supply as if it had never left its community (#652,
 * ADR-0007 §4). Three paths treat every supply as active during a whole period; they exist for unit tests and for the
 * figures that do not cut by activity yet, and a figure that called one would silently ignore out periods.
 *
 * <ul>
 *     <li>{@link SupplyActivity#always}: only the reference month resolution behind the overload below, and the
 *     test-only scope constructor, build one.</li>
 *     <li>The {@link MembershipEnergyMetricsScope} constructor without activities: never called.</li>
 *     <li>{@link ReferenceMonthResolver#resolveLatestPublishedMonth(List, java.time.ZoneId)}: only the plant surplus
 *     claim, which sums every supply its agreements held by design, and the community figures until #646 cuts them.
 *     </li>
 * </ul>
 */
public class SupplyActivityDefaultsArchTest extends BaseArchTest {

    static final String MESSAGE = "Count a supply only while it is in its community: resolve its activity with "
            + "SupplyActivityResolver instead of treating it as always active";

    /** Each allowed caller, with the path it may call. */
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            ReferenceMonthResolverImpl.class.getName(), Set.of("always"),
            MembershipEnergyMetricsScope.class.getName(), Set.of("always"),
            GetPlantSurplusClaimServiceImpl.class.getName(), Set.of("resolveLatestPublishedMonth"),
            CommunityEnergyScopeResolverImpl.class.getName(), Set.of("resolveLatestPublishedMonth"),
            // The single-supply figures, until #652 cuts them as well.
            GetSupplyEnergyMetricsServiceImpl.class.getName(), Set.of("resolveLatestPublishedMonth"));

    @Test
    void productionCodeNeverTreatsASupplyAsAlwaysActive() {
        rule(resideInAPackage(BASE_PACKAGE + "..")).check(IMPORTED_CLASSES);
    }

    @Test
    void theRuleFails_forEachPathThatIgnoresOutPeriods() {
        JavaClasses classes = new ClassFileImporter().importClasses(IgnoresOutPeriods.class);

        EvaluationResult result = rule(resideInAPackage(IgnoresOutPeriods.class.getPackageName())).evaluate(classes);

        assertEquals(3, result.getFailureReport().getDetails().size(),
                () -> String.join("\n", result.getFailureReport().getDetails()));
    }

    @Test
    void theRulePasses_forTheOverloadsThatTakeTheActivity() {
        JavaClasses classes = new ClassFileImporter().importClasses(CutsAtOutPeriods.class);

        EvaluationResult result = rule(resideInAPackage(CutsAtOutPeriods.class.getPackageName())).evaluate(classes);

        assertFalse(result.hasViolation(), () -> String.join("\n", result.getFailureReport().getDetails()));
    }

    static ArchRule rule(DescribedPredicate<? super JavaClass> scope) {
        return noClasses()
                .that(scope)
                .should().callCodeUnitWhere(ignoresOutPeriods())
                .as(MESSAGE);
    }

    private static DescribedPredicate<JavaCall<?>> ignoresOutPeriods() {
        return DescribedPredicate.describe("a path that treats every supply as always active", call -> {
            String owner = call.getTargetOwner().getFullName();
            String name = call.getName();
            List<String> parameters = call.getTarget().getRawParameterTypes().stream()
                    .map(JavaClass::getFullName).toList();
            boolean always = owner.equals(SupplyActivity.class.getName()) && name.equals("always");
            boolean scopeWithoutActivities = owner.equals(MembershipEnergyMetricsScope.class.getName())
                    && name.equals("<init>") && parameters.size() == 2;
            boolean monthWithoutActivities = name.equals("resolveLatestPublishedMonth")
                    && parameters.equals(List.of(List.class.getName(), "java.time.ZoneId"))
                    && call.getTargetOwner().isAssignableTo(ReferenceMonthResolver.class);
            if (!always && !scopeWithoutActivities && !monthWithoutActivities) {
                return false;
            }
            String caller = call.getOriginOwner().getFullName();
            return !ALLOWED.getOrDefault(caller, Set.of()).contains(name);
        });
    }
}
