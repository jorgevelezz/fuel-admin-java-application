package com.fuel.admin.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.fuel.admin.auth.AuthController.LoginResponse;
import com.fuel.admin.config.AdminProperties;

/**
 * Entra quien tiene su correo en la lista de administradores Y rol admin activo en fuel_api.app_user.
 * La clave se comprueba contra el hash que ya guarda fuel-api (solo lectura); el panel emite su propio JWT
 * sin estado (no hay refresh token porque no puede escribir en la base).
 */
@Service
public class AuthService {

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwt;
    private final AdminProperties props;
    private final Clock clock;

    public AuthService(JdbcTemplate jdbc, PasswordEncoder encoder, JwtEncoder jwt, AdminProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
        this.props = props;
        this.clock = clock;
    }

    public Optional<LoginResponse> login(String email, String password) {
        String mail = email.trim().toLowerCase(Locale.ROOT);
        if (props.adminEmails().stream().noneMatch(a -> a.trim().equalsIgnoreCase(mail))) {
            return Optional.empty();
        }
        List<String> hashes = jdbc.queryForList(
                "SELECT password_hash FROM fuel_api.app_user "
                        + "WHERE lower(email) = ? AND role = 'admin' AND status = 'active' AND password_hash IS NOT NULL",
                String.class, mail);
        if (hashes.isEmpty() || !encoder.matches(password, hashes.get(0))) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Duration ttl = Duration.ofHours(props.tokenHours());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(mail)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        String token = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return Optional.of(new LoginResponse(token, ttl.toSeconds(), mail));
    }
}
