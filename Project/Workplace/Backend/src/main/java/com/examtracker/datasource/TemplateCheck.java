package com.examtracker.datasource;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
class TemplateCheck implements ApplicationRunner {
    private final SourceService sources;

    @Override
    public void run(ApplicationArguments args) {
        if (args.containsOption("reset-super-password")) return;
        int count = sources.updates().size();
        if (count > 0) log.info("{} source template updates await administrator review", count);
    }
}
