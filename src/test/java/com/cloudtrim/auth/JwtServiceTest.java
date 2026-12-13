package com.cloudtrim.auth;

import com.cloudtrim.tenant.Tenant;
import com.cloudtrim.user.User;
import com.cloudtrim.user.UserRole;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    private static final String SECRET = "a-secure-test-secret-key-that-is-at-least-32-bytes";
    private final UUID tenantId = UUID.randomUUID();

    @Test
    void parsesValidTokenAndExtractsTenantAndRole() {
        JwtService jwtService = new JwtService(SECRET, 60);
        Claims claims = jwtService.parseAndValidate(jwtService.generateToken(user()));

        assertEquals(tenantId, jwtService.tenantId(claims));
        assertEquals("ADMIN", jwtService.role(claims));
        assertEquals("admin@example.test", claims.get("email", String.class));
    }

    @Test
    void extractsViewerRoleFromToken() {
        JwtService jwtService = new JwtService(SECRET, 60);
        User viewer = new User(UUID.randomUUID(), new Tenant(tenantId, "Tenant", "tenant"),
                "viewer@example.test", "hash", UserRole.VIEWER);

        assertEquals("VIEWER", jwtService.role(jwtService.parseAndValidate(jwtService.generateToken(viewer))));
    }

    @Test
    void rejectsTamperedSignature() {
        JwtService jwtService = new JwtService(SECRET, 60);
        String token = jwtService.generateToken(user());
        String replacement = token.endsWith("a") ? "b" : "a";

        assertThrows(RuntimeException.class, () -> jwtService.parseAndValidate(
                token.substring(0, token.length() - 1) + replacement));
    }

    @Test
    void rejectsExpiredToken() {
        JwtService jwtService = new JwtService(SECRET, -1);

        assertThrows(RuntimeException.class,
                () -> jwtService.parseAndValidate(jwtService.generateToken(user())));
    }

    private User user() {
        return new User(UUID.randomUUID(), new Tenant(tenantId, "Tenant", "tenant"),
                "admin@example.test", "hash", UserRole.ADMIN);
    }
}
