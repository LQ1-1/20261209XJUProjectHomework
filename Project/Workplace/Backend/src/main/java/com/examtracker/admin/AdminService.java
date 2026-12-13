package com.examtracker.admin;

import static com.examtracker.admin.AdminAccount.Role.*;
import static org.springframework.http.HttpStatus.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Transactional
public class AdminService {
    private final AdminMapper mapper;
    private final PasswordEncoder encoder;

    public record View(Long id, String username, AdminAccount.Role role, boolean enabled,
                       boolean mustChangePassword, long version) {
        public static View from(AdminAccount account) {
            return new View(account.getId(), account.getUsername(), account.getRole(), account.isEnabled(),
                    account.isMustChangePassword(), account.getVersion());
        }
    }

    public void bootstrap(String name, String password) {
        if (mapper.superAdmin() != null) return;
        if (name == null || password == null) {
            throw new IllegalStateException("First start requires SUPER_ADMIN_USERNAME and SUPER_ADMIN_PASSWORD");
        }
        insert(null, name, password, SUPER_ADMIN);
    }

    public List<View> list() {
        return mapper.selectList(null).stream().map(View::from).toList();
    }

    public View create(Long actor, String username, String password) {
        return insert(actor, username, password, ADMIN);
    }

    private View insert(Long actor, String name, String password, AdminAccount.Role role) {
        if (name == null || !name.matches("[a-zA-Z0-9._-]{1,64}")) throw new ResponseStatusException(BAD_REQUEST);
        var account = new AdminAccount();
        account.setUsername(name);
        account.setPasswordHash(hash(password));
        account.setRole(role);
        account.setEnabled(true);
        account.setMustChangePassword(role == ADMIN);
        account.setCreatedBy(actor);
        account.setUpdatedBy(actor);
        try {
            mapper.insert(account);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT);
        }
        mapper.log(actor, "CREATE_" + role, account.getId());
        return View.from(account);
    }

    public void setEnabled(Long actor, long id, long version, boolean enabled) {
        var account = editableAdmin(id, version);
        account.setEnabled(enabled);
        update(account, actor, enabled ? "ENABLE_ADMIN" : "DISABLE_ADMIN");
    }

    public void reset(Long actor, long id, long version, String temporary) {
        var account = editableAdmin(id, version);
        account.setPasswordHash(hash(temporary));
        account.setMustChangePassword(true);
        update(account, actor, "RESET_ADMIN_PASSWORD");
    }

    public void recoverSuper(String temporary) {
        var account = mapper.superAdmin();
        if (account == null) throw new IllegalStateException("Super administrator not initialized");
        account.setPasswordHash(hash(temporary));
        account.setMustChangePassword(true);
        update(account, null, "RECOVER_SUPER_PASSWORD");
    }

    public void change(long actor, long version, String current, String replacement) {
        var account = mapper.selectById(actor);
        if (account == null || !account.isEnabled() || account.getVersion() != version)
            throw new ResponseStatusException(UNAUTHORIZED);
        if (current == null || !encoder.matches(current, account.getPasswordHash()) || current.equals(replacement))
            throw new ResponseStatusException(BAD_REQUEST);
        account.setPasswordHash(hash(replacement));
        account.setMustChangePassword(false);
        update(account, actor, "CHANGE_PASSWORD");
    }

    private AdminAccount editableAdmin(long id, long version) {
        var account = mapper.selectById(id);
        if (account == null) throw new ResponseStatusException(NOT_FOUND);
        if (account.getRole() != ADMIN) throw new ResponseStatusException(FORBIDDEN);
        if (account.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        return account;
    }

    private void update(AdminAccount account, Long actor, String action) {
        account.setUpdatedBy(actor);
        if (mapper.updateById(account) != 1) throw new ResponseStatusException(CONFLICT);
        mapper.log(actor, action, account.getId());
    }

    private String hash(String password) {
        if (password == null || password.isBlank() || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(BAD_REQUEST, "Password must be at least 12 characters and at most 72 UTF-8 bytes");
        return encoder.encode(password);
    }
}
