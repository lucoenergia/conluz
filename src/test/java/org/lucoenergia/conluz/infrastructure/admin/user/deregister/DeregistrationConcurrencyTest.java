package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.MembershipLastActiveAdminException;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.UpdateMembershipRoleService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.GetPlatformAdminsRepository;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.LastPlatformAdminException;
import org.lucoenergia.conluz.domain.admin.user.platformadmin.ManagePlatformAdminRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.user.AccountStateTestSupport;
import org.lucoenergia.conluz.infrastructure.admin.user.UserRepository;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.lucoenergia.conluz.infrastructure.shared.db.LockWaitTestSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deregistrations, and a deregistration and a demotion, at the same time, ordered with the lock wait of
 * {@link LockWaitTestSupport}: the first holds its transaction open until the second is blocked, or has finished
 * because nothing blocked it. Not transactional itself, so that each flow commits as a request's own transaction does.
 * The password check runs before the transaction and takes no lock, so the deregistration's transaction is called
 * directly (ACC-025).
 */
class DeregistrationConcurrencyTest extends BaseIntegrationTest {

    @Autowired
    private CurrentUserDeregistration deregistration;
    @Autowired
    private UpdateMembershipRoleService updateMembershipRoleService;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private ManagePlatformAdminRepository managePlatformAdminRepository;
    @Autowired
    private GetPlatformAdminsRepository getPlatformAdminsRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> users = new CopyOnWriteArrayList<>();
    private final List<UUID> communities = new CopyOnWriteArrayList<>();
    private final List<EnabledPlatformAdmin> setAside = new ArrayList<>();

    @AfterEach
    void deleteTheDataAndRestoreThePlatformAdmins() {
        for (UUID user : users) {
            jdbcTemplate.update("DELETE FROM community_memberships WHERE user_id = ?", user);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", user);
        }
        for (UUID community : communities) {
            jdbcTemplate.update("DELETE FROM communities WHERE id = ?", community);
        }
        // Restored as they were, disabled_at included, which no repository method writes back
        for (EnabledPlatformAdmin admin : setAside) {
            jdbcTemplate.update("UPDATE users SET enabled = true, disabled_at = ? WHERE id = ?", admin.disabledAt(),
                    admin.id());
        }
    }

    @Test
    @DisplayName("ACC-025 the last two active admins of a community deregistering at the same time: exactly one "
            + "succeeds, and one active admin remains")
    void theLastTwoActiveAdminsDeregistering_onlyOneSucceeds() throws Exception {
        Community community = newCommunity();
        User first = newAdminOf(community);
        User second = newAdminOf(community);

        Throwable secondOutcome = LockWaitTestSupport.runWhileHeld(transactionManager, jdbcTemplate,
                () -> deregistration.deregister(UserId.of(first.getId())),
                () -> deregistration.deregister(UserId.of(second.getId())));

        assertThat(secondOutcome).isInstanceOf(MembershipLastActiveAdminException.class);
        assertThat(hasPassword(first)).isFalse();
        assertThat(hasPassword(second)).isTrue();
        assertThat(activeAdmins(community)).isEqualTo(1);
    }

    @Test
    @DisplayName("ACC-025 a deregistration and a demotion of the last two active admins at the same time: exactly one "
            + "succeeds, and one active admin remains")
    void aDeregistrationAndADemotion_onlyOneSucceeds() throws Exception {
        Community community = newCommunity();
        User leaving = newAdminOf(community);
        User demoting = newAdminOf(community);

        Throwable secondOutcome = LockWaitTestSupport.runWhileHeld(transactionManager, jdbcTemplate,
                () -> deregistration.deregister(UserId.of(leaving.getId())),
                () -> updateMembershipRoleService.updateRole(community.getId(), demoting.getId(),
                        CommunityRole.COMMUNITY_MEMBER, UserId.of(demoting.getId())));

        assertThat(secondOutcome).isInstanceOf(MembershipLastActiveAdminException.class);
        assertThat(activeAdmins(community)).isEqualTo(1);
    }

    @Test
    @DisplayName("ACC-025 the last two enabled platform admins deregistering at the same time: exactly one succeeds, "
            + "and one enabled platform admin remains")
    void theLastTwoPlatformAdminsDeregistering_onlyOneSucceeds() throws Exception {
        setAsideTheOtherEnabledPlatformAdmins();
        User first = newPlatformAdmin();
        User second = newPlatformAdmin();

        Throwable secondOutcome = LockWaitTestSupport.runWhileHeld(transactionManager, jdbcTemplate,
                () -> deregistration.deregister(UserId.of(first.getId())),
                () -> deregistration.deregister(UserId.of(second.getId())));

        assertThat(secondOutcome).isInstanceOf(LastPlatformAdminException.class);
        assertThat(getPlatformAdminsRepository.countPlatformAdmins()).isEqualTo(1);
        assertThat(hasPassword(second)).isTrue();
    }

    /**
     * Platform admins committed by other test classes, such as the default one, would count too: they are disabled
     * for the test, so the two it creates are the only enabled ones, and enabled again afterwards.
     */
    private void setAsideTheOtherEnabledPlatformAdmins() {
        for (User admin : getPlatformAdminsRepository.findAll()) {
            if (admin.isEnabled()) {
                setAside.add(new EnabledPlatformAdmin(admin.getId(), jdbcTemplate.queryForObject(
                        "SELECT disabled_at FROM users WHERE id = ?", Timestamp.class, admin.getId())));
                AccountStateTestSupport.markDisabled(userRepository, admin.getId(), Instant.now());
            }
        }
        assertThat(getPlatformAdminsRepository.countPlatformAdmins()).isZero();
    }

    private Community newCommunity() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        communities.add(community.getId());
        return community;
    }

    private User newUser() {
        User user = UserMother.randomUser();
        user.enable();
        createUserRepository.create(user);
        users.add(user.getId());
        return user;
    }

    private User newAdminOf(Community community) {
        User user = newUser();
        createMembershipRepository.create(community.getId(), user.getId(), CommunityRole.COMMUNITY_ADMIN);
        return user;
    }

    /**
     * A platform admin with no membership: the one whose deregistration succeeds is deleted with it (MEM-040).
     */
    private User newPlatformAdmin() {
        User user = newUser();
        managePlatformAdminRepository.grant(UserId.of(user.getId()));
        return user;
    }

    private boolean hasPassword(User user) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT password IS NOT NULL FROM users WHERE id = ?", Boolean.class, user.getId()));
    }

    private long activeAdmins(Community community) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM community_memberships m JOIN users u ON u.id = "
                + "m.user_id WHERE m.community_id = ? AND m.role = 'COMMUNITY_ADMIN' AND m.accepted_at IS NOT NULL "
                + "AND m.enabled AND u.enabled AND u.password IS NOT NULL", Long.class, community.getId());
    }

    private record EnabledPlatformAdmin(UUID id, Timestamp disabledAt) {
    }
}
