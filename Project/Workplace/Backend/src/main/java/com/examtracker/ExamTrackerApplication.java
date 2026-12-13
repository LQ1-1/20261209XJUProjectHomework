package com.examtracker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Arrays;
import java.util.TimeZone;
import org.springframework.boot.WebApplicationType;

@SpringBootApplication
public class ExamTrackerApplication {
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        var app = new SpringApplication(ExamTrackerApplication.class);
        if (Arrays.asList(args).contains("--reset-super-password")) {
            app.setWebApplicationType(WebApplicationType.NONE);
            app.run(args).close();
        } else {
            app.run(args);
        }
    }
}
