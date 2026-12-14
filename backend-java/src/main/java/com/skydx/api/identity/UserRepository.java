package com.skydx.api.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserAccount> findById(UUID id) {
        return jdbc.sql("SELECT id, display_name, account_type, status FROM users WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> new UserAccount(
                        rs.getObject("id", UUID.class),
                        rs.getString("display_name"),
                        UserAccount.AccountType.valueOf(rs.getString("account_type")),
                        UserAccount.Status.valueOf(rs.getString("status"))))
                .optional();
    }
}
