package org.lucoenergia.conluz.architecture;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which capability each guard method is reported as, and which are deliberately not reported at all.
 *
 * <p>This is a test oracle: nothing in production reads it, and putting it in {@code src/main} would
 * ship a class with no runtime consumer. What it buys is that a new endpoint cannot quietly arrive
 * without somebody deciding whether its decision belongs in a response — {@link CapabilityCoverageArchTest}
 * fails the build until this file names the guard.</p>
 *
 * <p>Keyed by method <em>name</em>, not signature, because that is what a {@code @PreAuthorize}
 * expression carries. One name can map to several capabilities: {@code canReadSupply} is both the
 * supply's own {@code canRead} and the plant's {@code canReadSupply}, {@code canReadSharingAgreement}
 * is both the agreement's {@code canRead} and a coefficient period's {@code canReadSharingAgreement}, and
 * {@code canManageSharingAgreement} is two overloads reported on two different resources.</p>
 */
final class CapabilityInventory {

    private CapabilityInventory() {
    }

    /**
     * A capability as a client sees it: which resource's {@code capabilities} object carries it, and
     * under what name.
     */
    record Capability(String resource, String field) {
        @Override
        public String toString() {
            return resource + "." + field;
        }
    }

    static final String PLATFORM = "platform";
    static final String COMMUNITY = "community";
    static final String SUPPLY = "supply";
    static final String PLANT = "plant";
    static final String SHARING_AGREEMENT = "sharingAgreement";
    static final String USER = "user";
    static final String MEMBERSHIP = "membership";
    static final String PARTITION_COEFFICIENT = "partitionCoefficient";
    static final String PLATFORM_ADMIN = "platformAdmin";

    private static final Map<String, Set<Capability>> REPORTED = new LinkedHashMap<>();
    private static final Map<String, String> SERVER_ONLY = new LinkedHashMap<>();
    private static final Set<Capability> WITHOUT_GUARD = new LinkedHashSet<>();

    static {
        // --- platform ---
        report("canCreateCommunity", capability(PLATFORM, "canCreateCommunity"));
        report("canListUsers", capability(PLATFORM, "canListUsers"));
        report("canListPlatformAdmins", capability(PLATFORM, "canListPlatformAdmins"));
        report("canManagePlatformAdminInvitations",
                capability(PLATFORM, "canInvitePlatformAdmins"),
                capability(PLATFORM_ADMIN, "canResendInvitation"),
                capability(PLATFORM_ADMIN, "canRevokeInvitation"));
        report("canSyncPrices", capability(PLATFORM, "canSyncPrices"));

        // --- community ---
        report("canReadCommunity", capability(COMMUNITY, "canRead"));
        report("canUpdateCommunity", capability(COMMUNITY, "canUpdate"));
        report("canEnableCommunity", capability(COMMUNITY, "canEnable"));
        report("canDisableCommunity", capability(COMMUNITY, "canDisable"));
        report("canManageCommunityAdmins", capability(COMMUNITY, "canManageAdmins"));
        report("canManageCommunity", capability(COMMUNITY, "canManage"));
        // The same callers as canManageCommunity, so the same capability; only the denial of a
        // non-member platform admin differs (404 rather than 403), which a boolean does not report.
        report("canManageCommunityContact", capability(COMMUNITY, "canManage"));
        report("canReadCommunityProduction", capability(COMMUNITY, "canReadProduction"));
        report("canListSupplies", capability(COMMUNITY, "canListSupplies"));
        report("canListPlants", capability(COMMUNITY, "canListPlants"));

        // Community-wide rules that a membership also reports, because they are what a client needs
        // to decide whether to offer the control on one row of the roster.
        report("canManageMemberships",
                capability(COMMUNITY, "canManageMemberships"),
                capability(MEMBERSHIP, "canUpdateRole"));
        // Decided on the target as well, since the caller's own membership is refused (MEM-034), so only the
        // membership reports it.
        report("canDeleteMembership", capability(MEMBERSHIP, "canDelete"));
        report("canRegisterMembers", capability(COMMUNITY, "canRegisterMembers"));
        report("canManageMembershipInvestment",
                capability(COMMUNITY, "canManageMembershipInvestment"),
                capability(MEMBERSHIP, "canManageInvestment"));
        report("canReadMembershipPrivateData", capability(MEMBERSHIP, "canReadPayback"));
        report("canInviteMembers",
                capability(COMMUNITY, "canInviteMembers"),
                capability(MEMBERSHIP, "canInvite"));
        // Decided on the membership in hand, its role included, so only the membership reports it.
        report("canChangeMemberState",
                capability(MEMBERSHIP, "canEnable"),
                capability(MEMBERSHIP, "canDisable"));
        // Any membership of the community may be edited, so the decision is the community's; it is reported on each
        // membership, where a client offers the edit.
        report("canEditMemberRecord", capability(MEMBERSHIP, "canEditRecord"));

        // --- supply ---
        // Also the plant's canReadSupply: PlantResponse.supply is a reference carrying no owner, so
        // the plant reports whether following it would succeed.
        report("canReadSupply", capability(SUPPLY, "canRead"), capability(PLANT, "canReadSupply"));
        report("canEditSupply", capability(SUPPLY, "canEdit"), capability(SUPPLY, "canDelete"));
        report("canTransferSupplyOwnership", capability(SUPPLY, "canTransferOwnership"));
        report("canImportSupplyHourlyCurve", capability(SUPPLY, "canImportHourlyCurve"));
        report("canReadSupplyPartitionCoefficients", capability(SUPPLY, "canReadPartitionCoefficients"));
        report("canCreatePlant", capability(SUPPLY, "canCreatePlant"));

        // --- plant ---
        report("canReadPlant", capability(PLANT, "canRead"));
        report("canManagePlant", capability(PLANT, "canManage"));
        report("canListSharingAgreements", capability(PLANT, "canListSharingAgreements"));
        // Two overloads share this name. The one-argument form asks about the plant (may the caller
        // create an agreement under it); the two-argument form asks about one agreement.
        report("canManageSharingAgreement",
                capability(PLANT, "canManageSharingAgreements"),
                capability(SHARING_AGREEMENT, "canManage"));
        // Also the coefficient period's canReadSharingAgreement: PartitionCoefficientResponse.sharingAgreement
        // is a reference, so the period reports whether following it would succeed -- the same shape
        // as the plant's canReadSupply.
        report("canReadSharingAgreement",
                capability(SHARING_AGREEMENT, "canRead"),
                capability(PARTITION_COEFFICIENT, "canReadSharingAgreement"));

        // --- user ---
        report("canReadUser", capability(USER, "canRead"));
        report("canRevokePlatformAdmin",
                capability(USER, "canRevokePlatformAdmin"),
                capability(PLATFORM_ADMIN, "canRevoke"));
        // Also the membership's canListSupplies: the roster offers a member's supplies on their row, and
        // MembershipResponse.user is a reference carrying no capabilities (#448).
        report("canListSuppliesOfUser",
                capability(USER, "canListSupplies"),
                capability(MEMBERSHIP, "canListSupplies"));

        // --- reported to nobody ---
        serverOnly("isCommunityAdminOfSupply",
                "Shapes a response body rather than gating a request: the partition-coefficient "
                        + "history passes it as includePending. A client that knew it would learn "
                        + "nothing it cannot see in the response itself.");
        serverOnly("isMemberOfCommunity",
                "The rule behind canReadCommunityProduction and canListSupplies, which are what the "
                        + "endpoints use and what the community reports. Naming it again would report "
                        + "one decision twice.");
        serverOnly("visibleCommunityIds",
                "A scope for a query, not a decision about an object. The listing it scopes reports "
                        + "its own capabilities on each item it returns.");
        serverOnly("adminCommunityIds",
                "As visibleCommunityIds: it chooses which rows a listing loads, and each row then "
                        + "carries its own capabilities.");
        serverOnly("visibleSuppliesOfUser",
                "As visibleCommunityIds: it bounds which of a user's supplies the listing returns, "
                        + "after canListSuppliesOfUser -- reported as user.canListSupplies -- has let "
                        + "the request through. Each returned supply carries its own capabilities.");
        serverOnly("visibleUsers",
                "As visibleCommunityIds: it bounds which users GET /users returns, and which of their "
                        + "memberships each row carries, after canListUsers -- reported as "
                        + "platform.canListUsers -- has let the request through. Each returned user "
                        + "carries its own capabilities.");
        serverOnly("canReadCommunityContact",
                "canReadCommunity -- reported as community.canRead -- and, beyond it, the holder of a suspended "
                        + "membership of the community (MEM-043). That holder is never sent the community, so no "
                        + "capability could reach them: they learn of it through the current user's "
                        + "suspendedMemberships, which exists to offer this one read.");
        serverOnly("canChangeCommunityAdminState",
                "canManageCommunityAdmins -- reported as community.canManageAdmins -- with the caller's own "
                        + "membership left out (MEM-043). Which row is the caller's own is a fact the client "
                        + "already has, and the admins listing carries no capabilities per row.");
        serverOnly("isCurrentUser",
                "A fact the client already has -- it knows who it is. The rules that care about it "
                        + "(canRevokePlatformAdmin and friends) fold it in and are reported themselves.");

        // --- capabilities with no guard of their own ---
        // Creating a plant always names a supply, so no endpoint asks this question community-wide.
        // The community reports it anyway, because a client has to decide whether to offer the
        // action before any supply is chosen.
        withoutGuard(capability(COMMUNITY, "canCreatePlants"));

        // No endpoint asks whether the caller may administer the platform: the capability gates a
        // surface -- the communities administration page, the platform overview, the landing route
        // -- and every endpoint behind that surface reports its own decision. The client still needs
        // a name for "may I open this at all", which is what this is.
        withoutGuard(capability(PLATFORM, "canAdministerPlatform"));
    }

    static Map<String, Set<Capability>> reported() {
        return Map.copyOf(REPORTED);
    }

    static Map<String, String> serverOnly() {
        return Map.copyOf(SERVER_ONLY);
    }

    static Set<Capability> withoutGuard() {
        return Set.copyOf(WITHOUT_GUARD);
    }

    static Set<String> knownGuardMethods() {
        Set<String> names = new LinkedHashSet<>(REPORTED.keySet());
        names.addAll(SERVER_ONLY.keySet());
        return names;
    }

    /** Every capability this inventory claims exists, wherever it comes from. */
    static Set<Capability> allCapabilities() {
        Set<Capability> all = new LinkedHashSet<>(WITHOUT_GUARD);
        REPORTED.values().forEach(all::addAll);
        return all;
    }

    private static Capability capability(String resource, String field) {
        return new Capability(resource, field);
    }

    private static void report(String guardMethod, Capability... capabilities) {
        REPORTED.put(guardMethod, new LinkedHashSet<>(Set.of(capabilities)));
    }

    private static void serverOnly(String guardMethod, String reason) {
        SERVER_ONLY.put(guardMethod, reason);
    }

    private static void withoutGuard(Capability capability) {
        WITHOUT_GUARD.add(capability);
    }
}
