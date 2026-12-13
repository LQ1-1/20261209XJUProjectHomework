package com.examtracker.admin;

import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class AdminBootstrap implements ApplicationRunner {
    private final AdminService admins;
    private final Environment environment;

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("reset-super-password")) {
            admins.bootstrap(environment.getProperty("SUPER_ADMIN_USERNAME"),
                    environment.getProperty("SUPER_ADMIN_PASSWORD"));
            return;
        }
        var console = System.console();
        if (console == null) throw new IllegalStateException("Interactive terminal required");
        char[] first = console.readPassword("Temporary password: ");
        char[] second = console.readPassword("Repeat password: ");
        try {
            if (first == null || !Arrays.equals(first, second)) throw new IllegalArgumentException("Passwords do not match");
            admins.recoverSuper(new String(first));
        } finally {
            if (first != null) Arrays.fill(first, ' ');
            if (second != null) Arrays.fill(second, ' ');
        }
    }
}
