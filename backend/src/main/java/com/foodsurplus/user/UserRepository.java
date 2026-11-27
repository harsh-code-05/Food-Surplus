package com.foodsurplus.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * JDBC repository for the {@code users} table.
 */
@Repository
public class UserRepository {

    private static final String USER_COLUMNS = "id, email, password_hash, display_name, phone, role, google_sub";
    private static final RowMapper<UserRecord> USER_ROW_MAPPER = UserRepository::mapUser;

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRecord> findByEmail(String normalizedEmail) {
        return jdbc.sql("""
                SELECT id, email, password_hash, display_name, phone, role, google_sub
                FROM users
                WHERE lower(email) = ?
                """)
                .param(normalizedEmail)
                .query(USER_ROW_MAPPER)
                .optional();
    }

    public Optional<UserRecord> findById(long id) {
        return jdbc.sql("""
                SELECT id, email, password_hash, display_name, phone, role, google_sub
                FROM users
                WHERE id = ?
                """)
                .param(id)
                .query(USER_ROW_MAPPER)
                .optional();
    }

    public Optional<UserRecord> findByGoogleSub(String googleSub) {
        return jdbc.sql("""
                SELECT id, email, password_hash, display_name, phone, role, google_sub
                FROM users
                WHERE google_sub = ?
                """)
                .param(googleSub)
                .query(USER_ROW_MAPPER)
                .optional();
    }

    public boolean existsByEmail(String normalizedEmail) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM users WHERE lower(email) = ?
                )
                """)
                .param(normalizedEmail)
                .query(Boolean.class)
                .single();
    }

    public UserRecord insert(String email, String passwordHash, String displayName, String phone, UserRole role) {
        return jdbc.sql("""
                INSERT INTO users (email, password_hash, display_name, phone, role)
                VALUES (?, ?, ?, ?, ?)
                RETURNING """ + " " + USER_COLUMNS)
                .params(email, passwordHash, displayName, phone, role.name())
                .query(USER_ROW_MAPPER)
                .single();
    }

    public UserRecord insertGoogleUser(String email, String googleSub, String displayName, UserRole role) {
        return jdbc.sql("""
                INSERT INTO users (email, password_hash, display_name, phone, role, google_sub)
                VALUES (?, NULL, ?, NULL, ?, ?)
                RETURNING """ + " " + USER_COLUMNS)
                .params(email, displayName, role.name(), googleSub)
                .query(USER_ROW_MAPPER)
                .single();
    }

    public Optional<UserRecord> linkGoogleSub(long userId, String googleSub) {
        return jdbc.sql("""
                UPDATE users
                SET google_sub = ?
                WHERE id = ? AND google_sub IS NULL
                RETURNING """ + " " + USER_COLUMNS)
                .params(googleSub, userId)
                .query(USER_ROW_MAPPER)
                .optional();
    }

    /**
     * Inserts a user only if no existing row matches {@code lower(email)}, avoiding race conditions on bootstrap.
     */
    public boolean insertIfAbsent(String email, String passwordHash, String displayName, String phone, UserRole role) {
        int rows = jdbc.sql("""
                INSERT INTO users (email, password_hash, display_name, phone, role)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT ((lower(email))) DO NOTHING
                """)
                .params(email, passwordHash, displayName, phone, role.name())
                .update();
        return rows == 1;
    }

    private static UserRecord mapUser(ResultSet rs, int rowNum) throws SQLException {
        return new UserRecord(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getString("display_name"),
                rs.getString("phone"),
                UserRole.valueOf(rs.getString("role")),
                rs.getString("google_sub"));
    }
}
