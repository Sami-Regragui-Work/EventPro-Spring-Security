package com.eventpro.config;

import com.eventpro.security.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@ConfigurationProperties(prefix = "app.security")
@Validated
public record SecurityUsersProperties(List<Account> accounts, boolean seedDevAccounts) {

    public SecurityUsersProperties {
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }

    public record Account(@NotBlank String email, @NotBlank String password, @NotNull Role role) {
    }
}
