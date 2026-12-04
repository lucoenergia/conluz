package org.lucoenergia.conluz.architecture;

import org.lucoenergia.conluz.domain.admin.user.deregister.DeregisterCurrentUserService;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.membership.invitation.BulkSendInvitationService;
import org.lucoenergia.conluz.domain.admin.community.membership.accept.AcceptInvitationService;
import org.lucoenergia.conluz.domain.admin.community.membership.register.ImportMembersService;
import org.lucoenergia.conluz.domain.admin.operator.GetOperatorContactService;
import org.lucoenergia.conluz.domain.admin.supply.create.ImportSuppliesService;
import org.lucoenergia.conluz.domain.admin.supply.sync.DatadisSuppliesSyncService;
import org.lucoenergia.conluz.domain.admin.community.access.CommunityAccessGuard;
import org.lucoenergia.conluz.domain.admin.user.auth.throttle.AuthenticationThrottleService;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisMonthlyAggregationService;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.ImportSupplyHourlyCurveService;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisYearlyAggregationService;
import org.lucoenergia.conluz.domain.datadis.sync.DatadisSyncService;
import org.lucoenergia.conluz.domain.price.sync.SyncDailyPricesService;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionMonthlyAggregationService;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionYearlyAggregationService;
import org.lucoenergia.conluz.domain.production.huawei.aggregate.HuaweiProductionMonthlyAggregationService;
import org.lucoenergia.conluz.domain.production.huawei.aggregate.HuaweiProductionYearlyAggregationService;
import org.lucoenergia.conluz.domain.production.huawei.sync.SyncHuaweiProductionService;
import org.lucoenergia.conluz.infrastructure.admin.supply.tariff.EstimatedSupplyTariffResolver;
import org.lucoenergia.conluz.infrastructure.consumption.shelly.aggregate.ShellyConsumptionsHourlyAggregatorService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * Architecture test to ensure that all classes annotated with @Service also have @Transactional annotation.
 * 
 * <p>This test enforces the architectural rule that all service classes should be transactional by default.
 * This helps prevent issues with transaction management and ensures consistent behavior across the application.</p>
 * 
 * <p>There are cases where services should not be transactional, such as:</p>
 * <ul>
 *   <li>Services that call external APIs where transactions don't make sense</li>
 *   <li>Services that need custom transaction behavior</li>
 * </ul>
 * 
 * <p>For these cases, you can add the class to the EXCEPTIONS set in the static initializer block.</p>
 * 
 * <p>Usage:</p>
 * <pre>
 * // To add an exception programmatically:
 * ServiceTransactionalArchitectureTest.addException("YourServiceClassName");
 * 
 * // Or add it directly to the EXCEPTIONS set in the static initializer block:
 * static {
 *     EXCEPTIONS.add("YourServiceClassName");
 * }
 * </pre>
 */
public class ServiceTransactionalArchTest extends BaseArchTest {

    // Set of classes that are exempt from the rule
    private static final Set<String> EXCEPTIONS = new HashSet<>();

    // Classes with a class-level @Transactional default that is also flipped per-method purely
    // to toggle readOnly (rather than being split into separate read/write classes). Tracked
    // follow-up debt — do not add new entries; split the class instead.
    private static final Set<String> MIXING_EXCEPTIONS = Set.of(
            "PartitionCoefficientServiceImpl",
            "AuthServiceImpl"
    );

    static {
        // Add classes that are exempt from the @Transactional requirement
        // For example, services that don't modify data or have custom transaction handling
        addException(DatadisSyncService.class.getSimpleName());
        addException(SyncDailyPricesService.class.getSimpleName());
        addException(SyncHuaweiProductionService.class.getSimpleName());
        addException(ShellyConsumptionsHourlyAggregatorService.class.getSimpleName());
        addException(DatadisMonthlyAggregationService.class.getSimpleName());
        addException(DatadisYearlyAggregationService.class.getSimpleName());
        addException(DatadisProductionMonthlyAggregationService.class.getSimpleName());
        addException(DatadisProductionYearlyAggregationService.class.getSimpleName());
        addException(HuaweiProductionMonthlyAggregationService.class.getSimpleName());
        addException(HuaweiProductionYearlyAggregationService.class.getSimpleName());
        addException(CommunityAccessGuard.class.getSimpleName());
        addException(EstimatedSupplyTariffResolver.class.getSimpleName());
        // Holds its counters in memory and never touches the database
        addException(AuthenticationThrottleService.class.getSimpleName());
        // Invites each membership in a transaction of its own (FirstInvitationStep), so that the locks are held for
        // one membership at a time and each email is handed over as soon as its invitation commits
        addException(BulkSendInvitationService.class.getSimpleName());
        // Registers each row in a transaction of its own (MemberImportRowStep), so that a row that fails keeps the
        // rows registered before and after it, and the locks are held for one row at a time
        addException(ImportMembersService.class.getSimpleName());
        // Creates each row's supply in a transaction of its own (CreateSupplyService), so that a row that fails keeps
        // the rows created before and after it
        addException(ImportSuppliesService.class.getSimpleName());
        // Accepts each kind of invitation in a transaction of its own (CommunityInvitationAcceptance,
        // PlatformAdminInvitationAcceptance), so that a wrong confirmation code is counted and committed before the
        // refusal is thrown
        addException(AcceptInvitationService.class.getSimpleName());
        // Checks the password with no transaction open, so that a wrong one takes no lock, and deregisters in a
        // transaction of its own (CurrentUserDeregistration)
        addException(DeregisterCurrentUserService.class.getSimpleName());
        // Calls Datadis with no transaction open, and writes each supply in a transaction of its own
        // (DatadisSupplyUpdateStep), so that a supply that fails keeps the supplies written before and after it
        addException(DatadisSuppliesSyncService.class.getSimpleName());
        // Returns configuration validated at startup and never touches the database
        addException(GetOperatorContactService.class.getSimpleName());
        // Writes only to InfluxDB, which has no transactions; its reads of the supply and the plants run in their
        // repositories' own read-only transactions, so none is held open while the file is stored and re-aggregated
        addException(ImportSupplyHourlyCurveService.class.getSimpleName());
        // Add more exceptions as needed
    }

    @Test
    void servicesAreTransactional() {

        ArchRule rule;

        if (EXCEPTIONS.isEmpty()) {
            rule = classes()
                    .that().areAnnotatedWith(Service.class)
                    .should(beAnnotatedWithTransactional());
        } else {
            rule = classes()
                    .that().areAnnotatedWith(Service.class)
                    .and().haveNameNotMatching(".*(" + String.join("|", EXCEPTIONS) + ").*")
                    .should(beAnnotatedWithTransactional());
        }

        rule.check(IMPORTED_CLASSES);
    }

    @Test
    void serviceClassesDoNotMixTransactionalModes() {
        classes()
                .that().areAnnotatedWith(Service.class)
                .and().areAnnotatedWith(Transactional.class)
                .and().haveNameNotMatching(".*(" + String.join("|", MIXING_EXCEPTIONS) + ").*")
                .should(TransactionalMixingCondition.notMixReadOnlyAndWriteMethods())
                .check(IMPORTED_CLASSES);
    }

    private ArchCondition<com.tngtech.archunit.core.domain.JavaClass> beAnnotatedWithTransactional() {
        return new ArchCondition<>("be annotated with @Transactional") {
            @Override
            public void check(com.tngtech.archunit.core.domain.JavaClass javaClass, ConditionEvents events) {
                boolean hasTransactional = javaClass.isAnnotatedWith(Transactional.class);

                if (!hasTransactional) {
                    String message = String.format(
                            "Class %s is annotated with @Service but not with @Transactional",
                            javaClass.getName());
                    events.add(SimpleConditionEvent.violated(javaClass, message));
                }
            }
        };
    }

    /**
     * Add a class to the exception list.
     * This method is provided for convenience to add exceptions programmatically.
     * 
     * @param className the fully qualified name of the class to exempt
     */
    public static void addException(String className) {
        EXCEPTIONS.add(className);
    }
}
