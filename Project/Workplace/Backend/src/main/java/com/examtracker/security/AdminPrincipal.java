package com.examtracker.security;

import com.examtracker.admin.AdminAccount;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;

public class AdminPrincipal extends User {
    private final long id;
    private final long version;

    public AdminPrincipal(AdminAccount account) {
        super(account.getUsername(), account.getPasswordHash(), account.isEnabled(), true, true, true,
                AuthorityUtils.createAuthorityList("ROLE_" + account.getRole().name()));
        id = account.getId();
        version = account.getVersion();
    }

    public long id() { return id; }
    public long version() { return version; }
}
