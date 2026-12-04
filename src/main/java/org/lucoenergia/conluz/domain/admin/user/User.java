package org.lucoenergia.conluz.domain.admin.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.lucoenergia.conluz.domain.admin.community.CommunityMembership;
import org.lucoenergia.conluz.domain.shared.uuid.ValidUUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;


public class User implements UserDetails {

    @NotNull
    @ValidUUID
    private UUID id;
    @NotBlank
    private String personalId;
    /**
     * The BCrypt hash of the password, or {@code null} if the account has none.
     */
    private String password;
    /**
     * The account's own number, or {@code null} if it has none: an account registered by a community admin
     * has none, because the member number belongs to the member record.
     */
    @Min(value = 0)
    private Integer number;
    @NotBlank
    private String fullName;
    private String address;
    /**
     * The email address, or {@code null} if the account has none.
     */
    @Email
    private String email;
    private String phoneNumber;
    @NotNull
    private Boolean enabled;
    private Boolean isPlatformAdmin;
    private boolean mustChangePassword;
    private Instant passwordChangedAt;
    private Instant disabledAt;
    private List<CommunityMembership> memberships = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public void initializeUuid() {
        this.setId(UUID.randomUUID());
    }

    public String getPersonalId() {
        return personalId;
    }

    public void setPersonalId(String personalId) {
        this.personalId = personalId;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Integer getNumber() {
        return number;
    }

    public void setNumber(Integer number) {
        this.number = number;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public void enable() {
        this.setEnabled(true);
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public Boolean isPlatformAdmin() {
        return isPlatformAdmin != null && isPlatformAdmin;
    }

    public void setPlatformAdmin(Boolean isPlatformAdmin) {
        this.isPlatformAdmin = isPlatformAdmin;
    }

    /**
     * Whether the user's current password was chosen by someone else and must be replaced by the user. While it is
     * set, every request but reading the current user, changing the password and logging out is refused (#342).
     */
    public boolean mustChangePassword() {
        return mustChangePassword;
    }

    public void setMustChangePassword(boolean mustChangePassword) {
        this.mustChangePassword = mustChangePassword;
    }

    public void requirePasswordChange() {
        this.setMustChangePassword(true);
    }

    /**
     * When the user last changed their own password, or {@code null} if they never did. Tokens issued before
     * this instant are no longer accepted.
     */
    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public void setPasswordChangedAt(Instant passwordChangedAt) {
        this.passwordChangedAt = passwordChangedAt;
    }

    /**
     * When the user was last disabled, or {@code null} if they never were. Enabling the user again does not
     * clear it: tokens issued before this instant are no longer accepted.
     */
    public Instant getDisabledAt() {
        return disabledAt;
    }

    public void setDisabledAt(Instant disabledAt) {
        this.disabledAt = disabledAt;
    }

    public List<CommunityMembership> getMemberships() {
        return memberships;
    }

    public void setMemberships(List<CommunityMembership> memberships) {
        this.memberships = memberships;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (Boolean.TRUE.equals(isPlatformAdmin)) {
            authorities.add(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"));
        }
        return authorities;
    }

    @Override
    public String getPassword() {
        return password;
    }

    /**
     * Whether the account has a password. An account without one cannot log in (ACC-001).
     */
    public boolean hasPassword() {
        return password != null;
    }

    @Override
    public String getUsername() {
        return getPersonalId();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }


    public static class Builder {
        private final User user;

        public Builder() {
            user = new User();
        }

        public Builder id(UUID uuid) {
            user.id = uuid;
            return this;
        }

        public Builder personalId(String id) {
            user.personalId = id;
            return this;
        }

        public Builder password(String password) {
            user.password = password;
            return this;
        }

        public Builder number(Integer number) {
            user.number = number;
            return this;
        }

        public Builder fullName(String fullName) {
            user.fullName = fullName;
            return this;
        }

        public Builder address(String address) {
            user.address = address;
            return this;
        }

        public Builder email(String email) {
            user.email = email;
            return this;
        }

        public Builder phoneNumber(String phoneNumber) {
            user.phoneNumber = phoneNumber;
            return this;
        }

        public Builder enabled(Boolean enabled) {
            user.enabled = enabled;
            return this;
        }

        public Builder isPlatformAdmin(Boolean isPlatformAdmin) {
            user.isPlatformAdmin = isPlatformAdmin;
            return this;
        }

        public User build() {
            return user;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof User user)) return false;
        return Objects.equals(getId(), user.getId()) && Objects.equals(getPersonalId(), user.getPersonalId()) && Objects.equals(getNumber(), user.getNumber());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getId(), getPersonalId(), getNumber());
    }
}
