package org.lucoenergia.conluz.infrastructure.shared.security.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.auth.Token;
import org.lucoenergia.conluz.domain.admin.user.auth.VerifiedToken;
import org.lucoenergia.conluz.infrastructure.shared.time.MutableClock;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Tokens survive the change of the library jjwt serialises them with, from Jackson to Gson (#679): a token issued
 * before it is still accepted, read with the same claims, and a token issued after it is written the same way.
 */
class JwtSerializationTest {

    private static final String SECRET_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final Instant ISSUED_AT = Instant.parse("2026-01-01T10:00:00.400Z");
    private static final UUID USER_ID = UUID.fromString("3f2b8c1e-5d4a-4e6f-9a7b-1c2d3e4f5a6b");

    /**
     * Issued by {@link JwtAuthRepository} with jjwt-jackson, with {@link #SECRET_KEY}, at {@link #ISSUED_AT}, for
     * {@link #USER_ID}, valid for 60 minutes. Its payload is
     * {@code {"sub":"3f2b8c1e-…","jti":"18df884c-…","iat":1767261600,"exp":1767265200}}. Not a secret: it is signed
     * with the test key, which is all zeros.
     */
    private static final String TOKEN_ISSUED_WITH_JACKSON = "eyJhbGciOiJIUzI1NiJ9." // gitleaks:allow
            + "eyJzdWIiOiIzZjJiOGMxZS01ZDRhLTRlNmYtOWE3Yi0xYzJkM2U0ZjVhNmIiLCJqdGkiOiIxOGRmODg0Yy05OWEzLTQ2MDctODky"
            + "MS05Nzc1M2M3NDA0MTYiLCJpYXQiOjE3NjcyNjE2MDAsImV4cCI6MTc2NzI2NTIwMH0."
            + "m0MSmWtRjbQr5-GUT_B5DFYOSCfWouS289IzqRwWvY8";
    private static final String JTI = "18df884c-99a3-4607-8921-97753c740416";

    private JwtAuthRepository repository;

    @BeforeEach
    void createRepository() {
        JwtConfiguration configuration = Mockito.mock(JwtConfiguration.class);
        when(configuration.getSecretKey()).thenReturn(SECRET_KEY);
        when(configuration.getExpirationTime()).thenReturn(60);
        repository = new JwtAuthRepository(configuration, new MutableClock(ISSUED_AT));
    }

    @Test
    void aTokenIssuedWithJacksonIsStillAccepted() {
        Token token = Token.of(TOKEN_ISSUED_WITH_JACKSON);

        assertThat(repository.verify(token)).isEqualTo(new VerifiedToken(USER_ID, JTI));
        assertThat(repository.getJtiFromToken(token)).isEqualTo(Optional.of(JTI));
        assertThat(repository.getExpirationDate(token)).isEqualTo(Date.from(Instant.parse("2026-01-01T11:00:00Z")));
    }

    @Test
    void theClaimsOfATokenIssuedWithJacksonAreReadAsBefore() {
        Claims claims = Jwts.parserBuilder()
                .setSigningKey(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET_KEY)))
                .setClock(() -> Date.from(ISSUED_AT))
                .build()
                .parseClaimsJws(TOKEN_ISSUED_WITH_JACKSON)
                .getBody();

        assertThat(claims.getSubject()).isEqualTo(USER_ID.toString());
        assertThat(claims.getId()).isEqualTo(JTI);
        assertThat(claims.getIssuedAt()).isEqualTo(Date.from(Instant.parse("2026-01-01T10:00:00Z")));
        assertThat(claims.getExpiration()).isEqualTo(Date.from(Instant.parse("2026-01-01T11:00:00Z")));
        // Read raw, the dates are a Double with Gson where they were an Integer with Jackson: only the accessors
        // above are used, which convert either
        assertThat(claims.get(Claims.ISSUED_AT)).isInstanceOf(Number.class)
                .extracting(value -> ((Number) value).longValue()).isEqualTo(1767261600L);
        assertThat(claims.get(Claims.EXPIRATION)).isInstanceOf(Number.class)
                .extracting(value -> ((Number) value).longValue()).isEqualTo(1767265200L);
    }

    @Test
    void aTokenIssuedNowWritesItsClaimsAsWithJackson() {
        String token = repository.getToken(new User.Builder().id(USER_ID).build()).getToken();

        String[] parts = token.split("\\.");
        assertThat(decode(parts[0])).isEqualTo("{\"alg\":\"HS256\"}");
        assertThat(decode(parts[1])).matches("\\{\"sub\":\"" + USER_ID + "\",\"jti\":\"[0-9a-f-]{36}\","
                + "\"iat\":1767261600,\"exp\":1767265200}");
    }

    private static String decode(String part) {
        return new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8);
    }
}
