package kr.skct.practice.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AuthUserRepository {
    public record User(UUID id, String email, String displayName, String avatarUrl) {}

    private final JdbcClient jdbc;

    public AuthUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public User upsertGoogle(String subject, String email, String displayName, String avatarUrl, boolean emailVerified) {
        UUID id = UUID.randomUUID();
        return jdbc.sql("""
                INSERT INTO users (id, provider, provider_subject, email, display_name, avatar_url, email_verified)
                VALUES (:id, 'google', :subject, :email, :displayName, :avatarUrl, :emailVerified)
                ON CONFLICT (provider, provider_subject) DO UPDATE SET
                    email = EXCLUDED.email,
                    display_name = EXCLUDED.display_name,
                    avatar_url = EXCLUDED.avatar_url,
                    email_verified = EXCLUDED.email_verified,
                    updated_at = now(),
                    last_login_at = now()
                RETURNING id, email, display_name, avatar_url
                """)
                .param("id", id)
                .param("subject", subject)
                .param("email", email)
                .param("displayName", displayName)
                .param("avatarUrl", avatarUrl)
                .param("emailVerified", emailVerified)
                .query(User.class)
                .single();
    }

    public Optional<User> findGoogle(String subject) {
        return jdbc.sql("""
                SELECT id, email, display_name, avatar_url
                FROM users
                WHERE provider = 'google' AND provider_subject = :subject
                """)
                .param("subject", subject)
                .query(User.class)
                .optional();
    }
}
